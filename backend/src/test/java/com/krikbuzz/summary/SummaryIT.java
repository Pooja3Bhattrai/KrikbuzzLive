package com.krikbuzz.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.support.FakeAi;
import com.krikbuzz.support.IntegrationTest;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(FakeAi.Config.class)
class SummaryIT extends IntegrationTest {
    @Autowired SummaryService summaries;
    @Autowired SimulatorService simulator;
    @Autowired FakeAi ai;

    @Test
    void summarisesAFinishedInningsOnceFromStoredData() throws Exception {
        seedDemoMatch();
        ai.answers((i, facts) -> "Ranveer Singh made 999 and won the cup!"); // must not be believed
        mvc.perform(get("/api/matches/demo/summary")).andExpect(status().isOk()).andExpect(jsonPath("$.summary").isEmpty());
        mvc.perform(get("/api/matches/nope/summary")).andExpect(status().isNotFound());

        while (finished() < 2) {
            simulator.bowlNow("demo", 20);
            summaries.writeMissing(Set.of("demo"));
            summaries.writeMissing(Set.of("demo"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM match_events", Integer.class)).isEqualTo(2);
        assertThat(ai.inputs).hasSize(2);

        SummaryView summary = summaries.latest("demo").orElseThrow();
        assertThat(summary.innings()).isEqualTo(2);
        assertThat(summary.highlights()).hasSize(3);
        assertThat(summary.runs()).isEqualTo(jdbc.queryForObject(
                "SELECT sum(total_runs) FROM balls WHERE innings_number = 2", Integer.class));
        assertThat(summary.wickets()).isEqualTo(jdbc.queryForObject(
                "SELECT count(dismissal_type) FROM balls WHERE innings_number = 2", Integer.class));
        assertThat(summary.text()).contains(summary.topScorer(), summary.bestBowling()).doesNotContain("999");
    }

    @Test
    void asksTheAiOnlyWhenSomebodyIsWatching() {
        seedDemoMatch();
        ai.answers((i, facts) -> "What a game! " + facts);

        finishInnings(1);
        summaries.writeMissing(Set.of());
        SummaryView unwatched = summaries.latest("demo").orElseThrow();
        assertThat(ai.inputs).isEmpty();
        assertThat(unwatched.highlights()).hasSize(3);
        assertThat(unwatched.text()).contains(unwatched.topScorer()).doesNotContain("What a game!");

        finishInnings(2);
        summaries.writeMissing(Set.of("demo"));
        assertThat(ai.inputs).hasSize(1);
        assertThat(summaries.latest("demo").orElseThrow().text()).startsWith("What a game! ");
    }

    private void finishInnings(int number) {
        while (finished() < number) {
            simulator.bowlNow("demo", 1);
        }
    }

    private int finished() {
        return jdbc.queryForObject("SELECT count(*) FROM innings WHERE status = 'COMPLETED'", Integer.class);
    }
}
