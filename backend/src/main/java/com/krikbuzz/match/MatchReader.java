package com.krikbuzz.match;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchViews.BallView;
import com.krikbuzz.match.MatchViews.BallsView;
import com.krikbuzz.match.MatchViews.BatterView;
import com.krikbuzz.match.MatchViews.BowlerView;
import com.krikbuzz.match.MatchViews.InningsView;
import com.krikbuzz.match.MatchViews.MatchView;
import com.krikbuzz.match.MatchViews.ScoreView;
import com.krikbuzz.match.MatchViews.ScorecardView;
import com.krikbuzz.match.MatchViews.SnapshotView;
import com.krikbuzz.match.scoring.Score;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read side. Plain SQL, because these are joins and aggregates that map straight to JSON. */
@Service
public class MatchReader {
    private static final String MATCH_SQL = """
            SELECT m.*, i.innings_number, i.batting_team, i.bowling_team, i.runs, i.wickets, i.legal_balls, i.extras,
                   i.target, i.status AS innings_status
            FROM matches m JOIN innings i ON i.match_id = m.id AND i.innings_number = m.current_innings
            """;

    private static final String BALL_SQL = """
            SELECT b.*, i.target, i.batting_team, s.name AS striker, n.name AS non_striker, w.name AS bowler,
                   d.name AS dismissed, c.text AS commentary
            FROM balls b
            JOIN innings i ON i.match_id = b.match_id AND i.innings_number = b.innings_number
            JOIN players s ON s.id = b.striker_id
            JOIN players n ON n.id = b.non_striker_id
            JOIN players w ON w.id = b.bowler_id
            LEFT JOIN players d ON d.id = b.dismissed_player_id
            LEFT JOIN ai_commentaries c ON c.ball_id = b.id
            WHERE b.match_id = :match
            """;

    private final JdbcClient jdbc;

    public MatchReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<MatchView> matches() {
        return jdbc.sql(MATCH_SQL + "ORDER BY m.created_at DESC, m.id").query(MatchReader::match).list();
    }

    /** REPEATABLE READ: all three queries see one moment, so the batting card always adds up to the score. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ScorecardView scorecard(String matchId) {
        MatchView match = jdbc.sql(MATCH_SQL + "WHERE m.id = :match").param("match", matchId)
                .query(MatchReader::match).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));
        int innings = match.innings().number();

        // A wide is not a ball faced; a no-ball is.
        List<BatterView> batting = jdbc.sql("""
                        SELECT p.name, p.id = i.striker_id AS on_strike, p.id IN (i.striker_id, i.non_striker_id) AS at_crease,
                               coalesce(sum(b.batter_runs), 0) AS runs,
                               count(b.id) FILTER (WHERE b.delivery_type <> 'WIDE') AS balls,
                               count(b.id) FILTER (WHERE b.batter_runs = 4) AS fours,
                               count(b.id) FILTER (WHERE b.batter_runs = 6) AS sixes,
                               EXISTS (SELECT 1 FROM balls o WHERE o.match_id = i.match_id
                                       AND o.innings_number = i.innings_number AND o.dismissed_player_id = p.id) AS is_out
                        FROM innings i
                        JOIN players p ON p.match_id = i.match_id AND p.team = i.batting_team
                                      AND p.batting_order <= i.wickets + 2
                        LEFT JOIN balls b ON b.match_id = i.match_id AND b.innings_number = i.innings_number
                                         AND b.striker_id = p.id
                        WHERE i.match_id = :match AND i.innings_number = :innings
                        GROUP BY p.id, i.id ORDER BY p.batting_order""")
                .param("match", matchId).param("innings", innings)
                .query((rs, n) -> new BatterView(rs.getString("name"), rs.getInt("runs"), rs.getInt("balls"),
                        rs.getInt("fours"), rs.getInt("sixes"), rs.getBoolean("is_out"),
                        rs.getBoolean("at_crease") && !rs.getBoolean("is_out"),
                        rs.getBoolean("on_strike") && !rs.getBoolean("is_out")))
                .list();

        // Byes and leg byes are not charged to the bowler, and a run out is not the bowler's wicket.
        List<BowlerView> bowling = jdbc.sql("""
                        SELECT p.name, count(*) FILTER (WHERE b.legal) AS legal_balls,
                               sum(b.batter_runs + b.wide_runs + b.no_ball_runs) AS runs,
                               count(*) FILTER (WHERE b.dismissal_type <> 'RUN_OUT') AS wickets
                        FROM balls b JOIN players p ON p.id = b.bowler_id
                        WHERE b.match_id = :match AND b.innings_number = :innings
                        GROUP BY p.id ORDER BY min(b.seq)""")
                .param("match", matchId).param("innings", innings)
                .query((rs, n) -> new BowlerView(rs.getString("name"),
                        new Score(0, 0, rs.getInt("legal_balls"), 0).overs(), rs.getInt("runs"), rs.getInt("wickets")))
                .list();
        return new ScorecardView(match, batting, bowling);
    }

    /**
     * The scorecard and the latest balls from one moment. As two requests, a ball bowled in between would be in the
     * list but missing from the batting and bowling figures. REPEATABLE READ gives every query here the same view.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SnapshotView snapshot(String matchId, int balls) {
        ScorecardView card = scorecard(matchId);
        return new SnapshotView(card.match(), card.batting(), card.bowling(), balls(matchId, null, balls).balls());
    }

    /**
     * Balls in ascending seq order.
     *
     * @param since return balls after this seq, or null for the most recent ones
     */
    public BallsView balls(String matchId, Long since, int limit) {
        requireMatch(matchId);
        if (since == null) {
            List<BallView> latest = jdbc.sql(BALL_SQL + "ORDER BY b.seq DESC LIMIT :limit")
                    .param("match", matchId).param("limit", limit).query(MatchReader::ball).list();
            return new BallsView(latest.reversed(), false);
        }
        List<BallView> page = jdbc.sql(BALL_SQL + "AND b.seq > :since ORDER BY b.seq LIMIT :limit")
                .param("match", matchId).param("since", since).param("limit", limit + 1) // one extra reveals "has more"
                .query(MatchReader::ball).list();
        boolean hasMore = page.size() > limit;
        return new BallsView(hasMore ? page.subList(0, limit) : page, hasMore);
    }

    /** The newest committed sequence number, or empty if there is no such match. */
    public Optional<Long> lastSeq(String matchId) {
        return jdbc.sql("SELECT last_seq FROM matches WHERE id = :id").param("id", matchId).query(Long.class).optional();
    }

    private void requireMatch(String matchId) {
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM matches WHERE id = :id)").param("id", matchId)
                .query(Boolean.class).single();
        if (!exists) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No such match");
        }
    }

    private static MatchView match(ResultSet rs, int row) throws SQLException {
        Score score = new Score(rs.getInt("runs"), rs.getInt("wickets"), rs.getInt("legal_balls"), rs.getInt("extras"));
        return new MatchView(rs.getString("id"), rs.getString("title"), rs.getString("venue"), rs.getString("team_a"),
                rs.getString("team_b"), rs.getInt("overs_per_innings"), rs.getString("status"),
                rs.getBoolean("simulated"), rs.getLong("last_seq"),
                new InningsView(rs.getInt("innings_number"), rs.getString("batting_team"), rs.getString("bowling_team"),
                        score.runs(), score.wickets(), score.overs(), score.legalBalls(), score.extras(),
                        score.runRate(), rs.getObject("target", Integer.class), rs.getString("innings_status")));
    }

    private static BallView ball(ResultSet rs, int row) throws SQLException {
        Score after = new Score(rs.getInt("score_runs"), rs.getInt("score_wickets"), rs.getInt("score_legal_balls"), 0);
        String dismissal = rs.getString("dismissal_type");
        return new BallView(rs.getLong("id"), rs.getString("match_id"), rs.getLong("seq"), rs.getInt("innings_number"),
                rs.getInt("over_number"), rs.getInt("ball_number"), rs.getString("delivery_type"),
                rs.getBoolean("legal"), rs.getInt("total_runs"), rs.getInt("batter_runs"), rs.getInt("extra_runs"),
                dismissal != null, dismissal, rs.getString("dismissed"), rs.getString("striker"),
                rs.getString("non_striker"), rs.getString("bowler"), rs.getString("batting_team"),
                new ScoreView(after.runs(), after.wickets(), after.overs(), after.legalBalls(), after.runRate(),
                        rs.getObject("target", Integer.class)),
                rs.getString("commentary"), rs.getString("commentary_status"),
                rs.getTimestamp("created_at").toInstant());
    }
}
