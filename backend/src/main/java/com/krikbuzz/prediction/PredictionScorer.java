package com.krikbuzz.prediction;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionScorer {
    public record ScoredOver(String matchId, int innings, int over, int runs) { }

    private final JdbcClient jdbc;

    public PredictionScorer(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Scores every prediction for one finished over, or returns empty if none is waiting.
     *
     * <p>Results, leaderboard and the "done" mark are one transaction, so an over is scored completely or not at all,
     * and never twice. SKIP LOCKED lets several servers work at once, each on a different over.
     */
    @Transactional
    public Optional<ScoredOver> scoreNext() {
        Optional<ScoredOver> waiting = jdbc.sql("""
                        SELECT match_id, innings_number, over_number, runs FROM over_results WHERE scored_at IS NULL
                        ORDER BY completed_at LIMIT 1 FOR UPDATE SKIP LOCKED""")
                .query((rs, n) -> new ScoredOver(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)))
                .optional();
        waiting.ifPresent(this::score);
        return waiting;
    }

    private void score(ScoredOver over) {
        // One statement for all fans, not one query per fan. Rows are upserted in user_id order: two servers updating
        // the same fans in different orders could otherwise deadlock.
        jdbc.sql("""
                        WITH results AS (
                            INSERT INTO prediction_results (prediction_id, actual_runs, points)
                            SELECT id, :runs, CASE bucket WHEN '0-5' THEN :low WHEN '6-10' THEN :middle ELSE :high END
                            FROM predictions
                            WHERE match_id = :match AND innings_number = :innings AND over_number = :over
                            RETURNING prediction_id, points)
                        INSERT INTO leaderboard AS l (match_id, user_id, points, scored, exact)
                        SELECT p.match_id, p.user_id, r.points, 1, CASE WHEN p.bucket = :actual THEN 1 ELSE 0 END
                        FROM results r JOIN predictions p ON p.id = r.prediction_id
                        ORDER BY p.user_id
                        ON CONFLICT (match_id, user_id) DO UPDATE
                        SET points = l.points + excluded.points, scored = l.scored + 1, exact = l.exact + excluded.exact""")
                .param("runs", over.runs())
                .param("low", Bucket.LOW.pointsFor(over.runs()))
                .param("middle", Bucket.MIDDLE.pointsFor(over.runs()))
                .param("high", Bucket.HIGH.pointsFor(over.runs()))
                .param("actual", Bucket.ofRuns(over.runs()).label())
                .param("match", over.matchId()).param("innings", over.innings()).param("over", over.over())
                .update();
        jdbc.sql("""
                        UPDATE over_results SET scored_at = clock_timestamp()
                        WHERE match_id = :match AND innings_number = :innings AND over_number = :over""")
                .param("match", over.matchId()).param("innings", over.innings()).param("over", over.over())
                .update();
    }
}
