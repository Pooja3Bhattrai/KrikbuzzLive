package com.krikbuzz.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchViews.BallView;
import com.krikbuzz.match.MatchViews.BatterView;
import com.krikbuzz.match.MatchViews.BowlerView;
import com.krikbuzz.match.MatchViews.SnapshotView;
import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.Dismissal;
import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MatchEngineIT extends IntegrationTest {
    @Autowired BallIngestionService ingestion;
    @Autowired SimulatorService simulator;
    @Autowired MatchReader reader;

    @BeforeEach
    void seed() {
        seedDemoMatch();
    }

    private long ingest(Delivery delivery) {
        return ingestion.ingest("demo", UUID.randomUUID(), delivery);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private static <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        var start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (var f : futures) results.add(f.get());
            return results;
        }
    }

    @Test
    void everyTotalAgreesWithTheStoredBallsAcrossSeveralGames() {
        simulator.bowlNow("demo", 900);
        assertThat(count("SELECT max(innings_number) FROM innings")).isGreaterThanOrEqualTo(6);

        assertThat(count("""
                SELECT count(*) FROM innings i LEFT JOIN LATERAL (
                    SELECT coalesce(sum(total_runs), 0) r, count(dismissal_type) w, count(*) FILTER (WHERE legal) l,
                           coalesce(sum(extra_runs), 0) e
                    FROM balls b WHERE b.match_id = i.match_id AND b.innings_number = i.innings_number) t ON true
                WHERE (i.runs, i.wickets, i.legal_balls, i.extras) IS DISTINCT FROM (t.r, t.w, t.l, t.e)"""))
                .as("innings whose totals differ from their balls").isZero();

        assertThat(count("""
                SELECT count(*) FROM (SELECT b.score_runs, sum(total_runs) OVER w AS r, b.score_legal_balls,
                    count(*) FILTER (WHERE legal) OVER w AS l
                    FROM balls b WINDOW w AS (PARTITION BY innings_number ORDER BY seq)) x
                WHERE score_runs <> r OR score_legal_balls <> l""")).as("balls with a wrong score snapshot").isZero();

        assertThat(count("""
                SELECT count(*) FROM (SELECT count(*) FILTER (WHERE legal) l FROM balls b
                    JOIN innings i USING (match_id, innings_number) WHERE i.status = 'COMPLETED'
                    AND b.over_number < (SELECT max(over_number) FROM balls x WHERE x.innings_number = b.innings_number)
                    GROUP BY b.innings_number, b.over_number) o WHERE l <> 6"""))
                .as("finished overs without exactly six legal balls").isZero();

        assertThat(count("""
                SELECT count(*) FROM innings i JOIN innings p ON p.innings_number = i.innings_number - 1
                WHERE (i.innings_number % 2 = 0 AND i.target <> p.runs + 1)
                   OR (i.innings_number % 2 = 1 AND i.target IS NOT NULL)
                   OR i.batting_team = p.batting_team""")).as("wrong target or batting side").isZero();

        assertThat(count("SELECT count(*) FROM (SELECT dismissed_player_id FROM balls WHERE dismissal_type IS NOT NULL "
                + "GROUP BY innings_number, dismissed_player_id HAVING count(*) > 1) x")).as("batters out twice").isZero();
        assertThat(count("SELECT max(overs) FROM (SELECT count(DISTINCT over_number) overs FROM balls "
                + "GROUP BY innings_number, bowler_id) x")).as("overs by one bowler").isLessThanOrEqualTo(4);
    }

    @Test
    void scorecardAddsUpToTheScore() {
        simulator.bowlNow("demo", 60);
        var card = reader.scorecard("demo");
        var innings = card.match().innings();
        int extras = innings.extras();
        assertThat(card.batting().stream().mapToInt(BatterView::runs).sum() + extras).isEqualTo(innings.runs());
        assertThat(card.batting().stream().filter(BatterView::out).count()).isEqualTo(innings.wickets());
        assertThat(card.batting().stream().filter(BatterView::onStrike).count()).isEqualTo(1);
        long byes = count("SELECT coalesce(sum(bye_runs + leg_bye_runs), 0) FROM balls WHERE innings_number = " + innings.number());
        assertThat(card.bowling().stream().mapToLong(BowlerView::runs).sum() + byes).isEqualTo(innings.runs());
    }

    /** Regression: with separate reads, a ball bowled in between was in the list but not in the figures. */
    @Test
    void snapshotsTakenDuringPlayAlwaysAgreeWithThemselves() throws Exception {
        ingest(Delivery.runs(1));
        try (var bowler = Executors.newSingleThreadExecutor()) {
            Future<Long> bowling = bowler.submit(() -> simulator.bowlNow("demo", 400)); // several innings
            int taken = 0;
            while (!bowling.isDone() || taken == 0) {
                SnapshotView now = reader.snapshot("demo", 200);
                var innings = now.match().innings();
                var balls = now.balls().stream().filter(b -> b.innings() == innings.number()).toList();
                assertThat(now.balls().getLast().seq()).as("version").isEqualTo(now.match().lastSeq());
                assertThat(balls.stream().mapToInt(BallView::runs).sum()).as("runs in the list").isEqualTo(innings.runs());
                assertThat(now.batting().stream().mapToInt(BatterView::runs).sum() + innings.extras())
                        .as("batting plus extras").isEqualTo(innings.runs());
                assertThat(now.batting().stream().filter(BatterView::out).count()).as("wickets").isEqualTo(innings.wickets());
                assertThat(now.bowling().stream().map(b -> b.overs().split("\\."))
                        .mapToInt(o -> Integer.parseInt(o[0]) * 6 + Integer.parseInt(o[1])).sum())
                        .as("legal balls bowled").isEqualTo(innings.legalBalls());
                taken++;
            }
            bowling.get();
            assertThat(taken).as("snapshots taken during play").isGreaterThan(20);
        }
    }

    @Test
    void snapshotIsPublicAndUsesTheSameShapes() throws Exception {
        ingest(Delivery.runs(4));
        mvc.perform(get("/api/matches/demo/snapshot?balls=5")).andExpect(status().isOk())
                .andExpect(jsonPath("$.match.lastSeq").value(1))
                .andExpect(jsonPath("$.batting[0].runs").value(4))
                .andExpect(jsonPath("$.bowling[0].overs").value("0.1"))
                .andExpect(jsonPath("$.balls[0].seq").value(1));
        mvc.perform(get("/api/matches/nope/snapshot")).andExpect(status().isNotFound());
        mvc.perform(get("/api/matches/demo/snapshot?balls=501")).andExpect(status().isBadRequest());
    }

    @Test
    void concurrentProducersGetUniqueGaplessSequenceNumbers() throws Exception {
        List<Long> seqs = inParallel(40, () -> ingest(Delivery.runs(1)));
        assertThat(seqs).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 40).boxed().toList());
        assertThat(count("SELECT runs FROM innings")).as("no lost updates").isEqualTo(40);
    }

    @Test
    void aRetriedEventIsScoredOnceEvenWhenCopiesArriveTogether() throws Exception {
        UUID event = UUID.randomUUID();
        List<Long> seqs = inParallel(10, () -> ingestion.ingest("demo", event, Delivery.runs(4)));
        assertThat(seqs).containsOnly(1L);
        assertThat(count("SELECT runs FROM innings")).isEqualTo(4);
    }

    @Test
    void instancesTickingTogetherBowlOneBallPerInterval() throws Exception {
        assertThat(inParallel(16, () -> simulator.bowlIfDue("demo"))).containsOnlyOnce(true);
        assertThat(simulator.bowlIfDue("demo")).as("too soon").isFalse();
        jdbc.update("UPDATE balls SET created_at = created_at - interval '3 seconds'");
        assertThat(inParallel(16, () -> simulator.bowlIfDue("demo"))).containsOnlyOnce(true);
        assertThat(count("SELECT count(*) FROM balls")).isEqualTo(2);
    }

    @Test
    void aRealMatchEndsAfterTwoInningsAndRefusesSimulation() {
        jdbc.update("UPDATE matches SET simulated = false, overs_per_innings = 1");
        assertThatThrownBy(() -> simulator.bowlNow("demo", 1)).isInstanceOf(ApiException.class);
        for (int i = 0; i < 6; i++) ingest(Delivery.runs(1)); // target 7
        ingest(Delivery.runs(6));
        assertThat(count("SELECT count(*) FROM matches WHERE status = 'COMPLETED'")).isZero(); // 6 is a tie, not a win
        ingest(Delivery.wide(1)); // a wide can win the match
        assertThat(count("SELECT count(*) FROM matches WHERE status = 'COMPLETED'")).isEqualTo(1);
        assertThatThrownBy(() -> ingest(Delivery.runs(1))).hasMessage("This match is not live");
        assertThat(count("SELECT last_seq FROM matches")).as("the refused ball used no number").isEqualTo(8);
    }

    @Test
    void replayReturnsExactlyTheMissedBallsInOrder() throws Exception {
        simulator.bowlNow("demo", 10);
        assertThat(reader.balls("demo", 6L, 500).balls()).extracting(BallView::seq).containsExactly(7L, 8L, 9L, 10L);
        assertThat(reader.balls("demo", 10L, 500).balls()).isEmpty();
        assertThat(reader.balls("demo", null, 3).balls()).extracting(BallView::seq).containsExactly(8L, 9L, 10L);

        var page = reader.balls("demo", 0L, 4);
        assertThat(page.balls()).extracting(BallView::seq).containsExactly(1L, 2L, 3L, 4L);
        assertThat(page.hasMore()).isTrue();
        assertThat(reader.balls("demo", 6L, 4).hasMore()).isFalse();
    }

    @Test
    void ballJsonDescribesTheDelivery() throws Exception {
        ingest(Delivery.noBall(4));
        ingest(Delivery.wicket(Dismissal.CAUGHT));
        mvc.perform(get("/api/matches/demo/balls?since=0")).andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].runs").value(5))
                .andExpect(jsonPath("$.balls[0].legal").value(false))
                .andExpect(jsonPath("$.balls[0].score.overs").value("0.0"))
                .andExpect(jsonPath("$.balls[0].commentaryStatus").value("PENDING"))
                .andExpect(jsonPath("$.balls[1].wicket").value(true))
                .andExpect(jsonPath("$.balls[1].ball").value(1))
                .andExpect(jsonPath("$.balls[1].dismissedPlayer").value("Ranveer Singh"))
                .andExpect(jsonPath("$.balls[1].score.wickets").value(1));
        mvc.perform(get("/api/matches")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("demo")).andExpect(jsonPath("$[0].innings.runs").value(5));
    }

    @Test
    void badReadsAreRejected() throws Exception {
        mvc.perform(get("/api/matches/nope/balls?since=0")).andExpect(status().isNotFound());
        mvc.perform(get("/api/matches/nope")).andExpect(status().isNotFound());
        mvc.perform(get("/api/matches/demo/balls?since=-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/matches/demo/balls?since=abc")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/matches/demo/balls?limit=501")).andExpect(status().isBadRequest());
    }
}
