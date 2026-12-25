package com.krikbuzz.match.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.support.IntegrationTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Regression: the scoring timer and the simulator shared one thread, so catching up on 400,000 predictions stopped the
 * match for 17.7 s. Here scoring is stuck on a real database lock, which is the same problem without the big data.
 */
@TestPropertySource(properties = {
        "krikbuzz.simulator.enabled=true", "krikbuzz.simulator.interval=500ms", "krikbuzz.predictions.auto-score=true"})
@DirtiesContext // stops the simulator before other tests run
class SimulatorIsolationIT extends IntegrationTest {
    private static final Duration STUCK_FOR = Duration.ofSeconds(6);

    @Autowired PlatformTransactionManager transactions;

    @Test
    @Timeout(60)
    void ballsKeepComingWhileScoringIsStuck() {
        seedMatch("isolated");
        UUID fan = UUID.randomUUID();
        jdbc.update("INSERT INTO users VALUES (?, 'fan@example.com', 'Asha', 'hash', 'FAN', now())", fan);
        jdbc.update("INSERT INTO leaderboard VALUES ('isolated', ?, 0, 0, 0)", fan);

        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            jdbc.queryForList("SELECT 1 FROM leaderboard WHERE user_id = ? FOR UPDATE", fan); // scoring must wait for us
            addUnscoredOver(fan);
            waitUntilScoringIsStuck();
            long before = lastSeq();
            sleep(STUCK_FOR);
            assertThat(unscoredOvers()).as("scoring is still stuck").isPositive();
            assertThat(lastSeq() - before).as("balls bowled meanwhile").isGreaterThanOrEqualTo(6);
        });

        Double longestGap = jdbc.queryForObject("""
                SELECT max(extract(epoch FROM gap)) FROM (
                    SELECT created_at - lag(created_at) OVER (ORDER BY seq) AS gap FROM balls WHERE match_id = 'isolated') g""",
                Double.class);
        assertThat(longestGap).as("longest wait for a ball, in seconds").isLessThan(3.0);

        for (int i = 0; i < 100 && pointsOf(fan) == 0; i++) sleep(Duration.ofMillis(100));
        assertThat(pointsOf(fan)).as("scoring catches up afterwards").isEqualTo(10);
    }

    /**
     * An over that finished while the server was down: committed, with no event, so only the timer can find it. Over 99
     * cannot clash with a real one. Written on its own connection, because the test's transaction stays open.
     */
    private void addUnscoredOver(UUID fan) {
        var separate = new TransactionTemplate(transactions);
        separate.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        separate.executeWithoutResult(tx -> {
            jdbc.update("""
                    INSERT INTO predictions (user_id, match_id, innings_number, over_number, bucket)
                    VALUES (?, 'isolated', 1, 99, '6-10')""", fan);
            jdbc.update("INSERT INTO over_results (match_id, innings_number, over_number, runs) VALUES ('isolated', 1, 99, 7)");
        });
    }

    private void waitUntilScoringIsStuck() {
        for (int i = 0; i < 100; i++) {
            jdbc.execute("SELECT pg_stat_clear_snapshot()"); // otherwise this transaction keeps seeing its first look
            Long waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock' AND query LIKE '%INTO leaderboard%'""", Long.class);
            if (waiting > 0) return;
            sleep(Duration.ofMillis(100));
        }
        throw new AssertionError("Scoring never reached the locked row");
    }

    private long lastSeq() {
        return jdbc.queryForObject("SELECT last_seq FROM matches WHERE id = 'isolated'", Long.class);
    }

    private long unscoredOvers() {
        return jdbc.queryForObject("SELECT count(*) FROM over_results WHERE scored_at IS NULL", Long.class);
    }

    private int pointsOf(UUID fan) {
        return jdbc.queryForObject("SELECT points FROM leaderboard WHERE user_id = ?", Integer.class, fan);
    }

    private static void sleep(Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
