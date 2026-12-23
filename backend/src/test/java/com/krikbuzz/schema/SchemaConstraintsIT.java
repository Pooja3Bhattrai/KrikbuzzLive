package com.krikbuzz.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krikbuzz.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Proves that the database itself refuses bad data, whatever the application code does. */
class SchemaConstraintsIT extends IntegrationTest {
    private static final UUID FAN = UUID.randomUUID();

    @BeforeEach
    void seed() {
        jdbc.update("INSERT INTO users VALUES (?, 'fan@example.com', 'Fan', 'hash', 'FAN', now())", FAN);
        for (String match : new String[] {"m1", "m2"}) {
            jdbc.update("INSERT INTO matches (id, title, venue, team_a, team_b, overs_per_innings, status, simulated) "
                    + "VALUES (?, 'T', 'V', 'A', 'B', 20, 'LIVE', true)", match);
        }
        // ids 1-3 belong to m1 and id 4 to m2
        for (int i = 1; i <= 3; i++) player("m1", i);
        player("m2", 1);
        jdbc.update("INSERT INTO innings (match_id, innings_number, batting_team, bowling_team, status, striker_id, "
                + "non_striker_id) VALUES ('m1', 1, 'A', 'B', 'LIVE', 1, 2)");
    }

    private void player(String match, int order) {
        jdbc.update("INSERT INTO players (match_id, team, name, batting_order, bowler) VALUES (?, 'A', 'P', ?, false)",
                match, order);
    }

    private void ball(long seq, UUID event, String type, int bat, int wide, int noBall, String dismissal, long striker) {
        jdbc.update("INSERT INTO balls (match_id, innings_number, seq, source_event_id, over_number, ball_number, "
                        + "delivery_type, batter_runs, wide_runs, no_ball_runs, striker_id, non_striker_id, bowler_id, "
                        + "dismissal_type, dismissed_player_id, score_runs, score_wickets, score_legal_balls) "
                        + "VALUES ('m1', 1, ?, ?, 1, 1, ?, ?, ?, ?, ?, 2, 3, ?, ?, 0, 0, 0)",
                seq, event, type, bat, wide, noBall, striker, dismissal, dismissal == null ? null : striker);
    }

    private static void rejectedBy(String constraint, Runnable insert) {
        assertThatThrownBy(insert::run).hasMessageContaining(constraint);
    }

    @Test
    void derivedColumnsAreComputedByTheDatabase() {
        ball(1, UUID.randomUUID(), "NO_BALL", 4, 0, 1, null, 1);
        var row = jdbc.queryForMap("SELECT total_runs, extra_runs, legal FROM balls");
        assertThat(row.get("total_runs")).isEqualTo(5);
        assertThat(row.get("extra_runs")).isEqualTo(1);
        assertThat(row.get("legal")).isEqualTo(false);
    }

    @Test
    void sequenceNumberAndSourceEventAreUnique() {
        UUID event = UUID.randomUUID();
        ball(1, event, "LEGAL", 1, 0, 0, null, 1);
        rejectedBy("uq_balls_seq", () -> ball(1, UUID.randomUUID(), "LEGAL", 1, 0, 0, null, 1));
        rejectedBy("uq_balls_source_event", () -> ball(2, event, "LEGAL", 1, 0, 0, null, 1));
    }

    @Test
    void impossibleDeliveriesAreRejected() {
        rejectedBy("ck_balls_delivery_runs", () -> ball(1, UUID.randomUUID(), "WIDE", 4, 1, 0, null, 1));
        rejectedBy("ck_balls_delivery_runs", () -> ball(1, UUID.randomUUID(), "LEGAL", 0, 1, 0, null, 1));
        rejectedBy("ck_balls_dismissal_allowed", () -> ball(1, UUID.randomUUID(), "NO_BALL", 0, 0, 1, "BOWLED", 1));
        ball(1, UUID.randomUUID(), "NO_BALL", 0, 0, 1, "RUN_OUT", 1);
    }

    @Test
    void playerFromAnotherMatchCannotBat() {
        rejectedBy("fk_balls_striker", () -> ball(1, UUID.randomUUID(), "LEGAL", 1, 0, 0, null, 4));
    }

    @Test
    void oneFanGetsOnePredictionPerOver() {
        String sql = "INSERT INTO predictions (user_id, match_id, innings_number, over_number, bucket) VALUES (?, 'm1', 1, ?, ?)";
        jdbc.update(sql, FAN, 5, "6-10");
        rejectedBy("uq_predictions_fan_over", () -> jdbc.update(sql, FAN, 5, "0-5"));
        rejectedBy("ck_predictions_bucket", () -> jdbc.update(sql, FAN, 6, "7-9"));
        jdbc.update(sql, FAN, 6, "11+");
    }
}
