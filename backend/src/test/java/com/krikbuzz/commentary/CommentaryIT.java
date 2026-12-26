package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.match.BallIngestionService;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.support.FakeAi;
import com.krikbuzz.support.IntegrationTest;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(FakeAi.Config.class)
class CommentaryIT extends IntegrationTest {
    private static final Set<String> DEMO = Set.of("demo");

    @Autowired CommentaryService commentary;
    @Autowired BallIngestionService ingestion;
    @Autowired SimulatorService simulator;
    @Autowired MatchReader reader;
    @Autowired FakeAi ai;

    @BeforeEach
    void seed() {
        clearRateLimits();
        seedDemoMatch();
    }

    private void bowl(Delivery... deliveries) {
        for (Delivery d : deliveries) ingestion.ingest("demo", UUID.randomUUID(), d);
    }

    private List<String> lines() { return reader.balls("demo", 0L, 500).balls().stream().map(b -> b.commentary()).toList(); }

    private List<String> states() { return jdbc.queryForList("SELECT commentary_status FROM balls ORDER BY seq", String.class); }

    private void age() { jdbc.update("UPDATE balls SET created_at = created_at - interval '1 minute', commentary_claimed_until = NULL"); }

    @Test
    void oneRequestCoversSeveralBallsAndOnlyTrueLinesAreKept() {
        bowl(Delivery.runs(6), Delivery.runs(0), Delivery.runs(1));
        ai.answers((i, input) -> "1: Six! That is huge!\n2: A massive six over midwicket!\n3: A quick single.");
        commentary.writeWithAi(DEMO);
        assertThat(ai.inputs).hasSize(1);
        assertThat(ai.inputs.getFirst()).doesNotContain("Singh"); // the model never sees names
        assertThat(lines()).element(0).isEqualTo("Six! That is huge!");
        assertThat(lines()).element(1).asString().isNotBlank().doesNotContain("six"); // our own line instead
        assertThat(lines()).element(2).isEqualTo("A quick single.");
        assertThat(states()).containsExactly("GENERATED", "FALLBACK", "GENERATED");
    }

    @Test
    void everyBallGetsALineWhenTheAiIsDown() {
        simulator.bowlNow("demo", 250); // more than one batch
        ai.answers((i, input) -> { throw FakeAi.down(); });
        commentary.writeWithAi(DEMO);
        assertThat(states()).filteredOn(s -> s.equals("FALLBACK")).hasSize(12);
        commentary.writeFallbacks();
        assertThat(states()).filteredOn(s -> s.equals("PENDING")).hasSize(238); // still young: AI may get another chance
        age();
        commentary.writeFallbacks();
        assertThat(states()).containsOnly("FALLBACK");
        assertThat(lines()).doesNotContainNull();
    }

    @Test
    void balancesTheBudgetAndSkipsMatchesNobodyWatches() {
        bowl(Delivery.runs(1));
        ai.answers((i, input) -> "1: A quick single.");
        commentary.writeWithAi(Set.of());
        assertThat(ai.inputs).isEmpty();
        commentary.writeWithAi(DEMO);
        bowl(Delivery.runs(1));
        commentary.writeWithAi(DEMO); // within the same 10 seconds
        assertThat(ai.inputs).hasSize(1);
    }

    @Test
    void whileOneServerAsksAnotherLeavesThoseBallsAloneAndASecondLineNeverReplacesTheFirst() throws Exception {
        bowl(Delivery.runs(4));
        var asked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ai.answers((i, input) -> {
            asked.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "1: Four! Lovely.";
        });
        Thread slow = Thread.startVirtualThread(() -> commentary.writeWithAi(DEMO));
        assertThat(asked.await(5, TimeUnit.SECONDS)).isTrue();

        long start = System.nanoTime();
        simulator.bowlNow("demo", 1); // the match does not wait
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);

        clearRateLimits();
        jdbc.update("UPDATE balls SET created_at = created_at - interval '1 minute'");
        commentary.writeFallbacks(); // claimed: left alone
        assertThat(states()).containsExactly("PENDING", "FALLBACK");

        age(); // as if the lease had run out
        commentary.writeFallbacks();
        String first = lines().getFirst();
        release.countDown();
        slow.join();
        assertThat(lines().getFirst()).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_commentaries", Integer.class)).isEqualTo(2);
    }
}
