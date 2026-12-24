package com.krikbuzz.prediction;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.OverLock;
import com.krikbuzz.prediction.PredictionViews.MyPredictions;
import com.krikbuzz.prediction.PredictionViews.OverRef;
import com.krikbuzz.prediction.PredictionViews.PredictionRequest;
import com.krikbuzz.prediction.PredictionViews.PredictionView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionService {
    /** Where the match is. The next ball belongs to currentOver, which may or may not have started. */
    private record Position(boolean finished, boolean simulated, int oversPerInnings, int innings, int currentOver,
                            boolean currentOverStarted) {

        OverRef nextOpenOver() {
            if (finished) {
                return null;
            }
            int over = currentOverStarted ? currentOver + 1 : currentOver;
            if (over <= oversPerInnings) {
                return new OverRef(innings, over);
            }
            return hasInnings(innings + 1) ? new OverRef(innings + 1, 1) : null;
        }

        boolean hasInnings(int number) { return simulated || number <= 2; }
    }

    private static final String VIEW_SQL = """
            SELECT p.*, r.actual_runs, r.points,
                   CASE WHEN r.prediction_id IS NOT NULL THEN 'SCORED'
                        WHEN EXISTS (SELECT 1 FROM balls b WHERE b.match_id = p.match_id
                                     AND b.innings_number = p.innings_number AND b.over_number = p.over_number) THEN 'LOCKED'
                        WHEN i.status = 'COMPLETED' THEN 'VOID'
                        ELSE 'OPEN' END AS status
            FROM predictions p
            LEFT JOIN prediction_results r ON r.prediction_id = p.id
            LEFT JOIN innings i ON i.match_id = p.match_id AND i.innings_number = p.innings_number
            """;

    private final JdbcClient jdbc;
    private final OverLock overLock;

    public PredictionService(JdbcClient jdbc, OverLock overLock) {
        this.jdbc = jdbc;
        this.overLock = overLock;
    }

    /**
     * Saves a prediction if its over has not started. There is no update or delete, so it is final.
     *
     * <p>The order is what makes this safe: take the over lock, then look at the match, then insert. While we hold the
     * lock the over cannot start, so what we saw is still true when we commit.
     */
    @Transactional
    public PredictionView submit(String matchId, UUID userId, PredictionRequest request) {
        overLock.lockForPredicting(matchId, request.innings(), request.over());
        Position now = position(matchId);

        if (request.over() > now.oversPerInnings()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "An innings has only " + now.oversPerInnings() + " overs");
        }
        if (now.finished() || request.innings() < now.innings()
                || (request.innings() == now.innings() && isTooLate(request.over(), now))) {
            throw new ApiException(HttpStatus.CONFLICT, "Predictions for this over are closed");
        }
        if (request.innings() > now.innings() + 1 || !now.hasInnings(request.innings())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "You can only predict the current or the next innings");
        }

        // The unique constraint decides, so two identical requests at the same moment cannot both succeed.
        Long id = jdbc.sql("""
                        INSERT INTO predictions (user_id, match_id, innings_number, over_number, bucket)
                        VALUES (:user, :match, :innings, :over, :bucket)
                        ON CONFLICT ON CONSTRAINT uq_predictions_fan_over DO NOTHING RETURNING id""")
                .param("user", userId).param("match", matchId).param("innings", request.innings())
                .param("over", request.over()).param("bucket", request.bucket())
                .query(Long.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "You have already predicted this over"));
        return jdbc.sql(VIEW_SQL + "WHERE p.id = :id").param("id", id).query(PredictionService::view).single();
    }

    /** The caller's latest predictions, newest over first. */
    @Transactional(readOnly = true)
    public MyPredictions mine(String matchId, UUID userId, int limit) {
        OverRef next = position(matchId).nextOpenOver();
        return new MyPredictions(next, jdbc.sql(VIEW_SQL + """
                        WHERE p.user_id = :user AND p.match_id = :match
                        ORDER BY p.innings_number DESC, p.over_number DESC LIMIT :limit""")
                .param("user", userId).param("match", matchId).param("limit", limit)
                .query(PredictionService::view).list());
    }

    private static boolean isTooLate(int over, Position now) {
        return over < now.currentOver() || (over == now.currentOver() && now.currentOverStarted());
    }

    private Position position(String matchId) {
        return jdbc.sql("""
                        SELECT m.status = 'COMPLETED' AS finished, m.simulated, m.overs_per_innings, m.current_innings,
                               o.current_over,
                               EXISTS (SELECT 1 FROM balls b WHERE b.match_id = m.id AND b.innings_number = i.innings_number
                                       AND b.over_number = o.current_over) AS started
                        FROM matches m
                        JOIN innings i ON i.match_id = m.id AND i.innings_number = m.current_innings
                        CROSS JOIN LATERAL (SELECT i.legal_balls / 6 + 1 AS current_over) o
                        WHERE m.id = :match""")
                .param("match", matchId)
                .query((rs, n) -> new Position(rs.getBoolean("finished"), rs.getBoolean("simulated"),
                        rs.getInt("overs_per_innings"), rs.getInt("current_innings"), rs.getInt("current_over"),
                        rs.getBoolean("started")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));
    }

    private static PredictionView view(ResultSet rs, int row) throws SQLException {
        return new PredictionView(rs.getLong("id"), rs.getInt("innings_number"), rs.getInt("over_number"),
                rs.getString("bucket"), rs.getString("status"), rs.getObject("actual_runs", Integer.class),
                rs.getObject("points", Integer.class), rs.getTimestamp("created_at").toInstant());
    }
}
