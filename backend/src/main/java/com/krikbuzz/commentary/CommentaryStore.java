package com.krikbuzz.commentary;

import com.krikbuzz.match.scoring.DeliveryType;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The balls still waiting for a line, and the lines. {@code balls.commentary_status = 'PENDING'} is the to-do list. */
@Repository
class CommentaryStore {
    record Line(BallFacts ball, String text, String source) { }

    static final String FALLBACK = "fallback";
    private static final int RECENT_SECONDS = 120; // older lines are stored, but not worth a live message

    private static final String FACTS = """
            b.id, b.match_id, b.seq, b.over_number, b.ball_number, b.delivery_type, b.total_runs, b.batter_runs, b.bye_runs,
            b.leg_bye_runs, b.dismissal_type, b.created_at > now() - make_interval(secs => %d) AS recent
            """.formatted(RECENT_SECONDS);

    private static final RowMapper<BallFacts> BALL = (rs, n) -> new BallFacts(rs.getLong("id"), rs.getString("match_id"),
            rs.getLong("seq"), rs.getInt("over_number"), rs.getInt("ball_number"),
            DeliveryType.valueOf(rs.getString("delivery_type")).name(), rs.getInt("total_runs"), rs.getInt("batter_runs"),
            rs.getInt("bye_runs"), rs.getInt("leg_bye_runs"), rs.getString("dismissal_type"), rs.getBoolean("recent"));

    private final JdbcClient jdbc;

    CommentaryStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reserves fresh balls for this server until the lease ends. SKIP LOCKED: a second server doing the same at this
     * moment takes other balls instead of waiting.
     */
    List<BallFacts> claimFresh(Collection<String> matches, Duration maxAge, Duration lease, int limit) {
        return jdbc.sql("""
                        UPDATE balls b SET commentary_claimed_until = now() + make_interval(secs => :lease)
                        FROM (SELECT id FROM balls
                              WHERE commentary_status = 'PENDING' AND match_id IN (:matches)
                                AND created_at > now() - make_interval(secs => :age)
                                AND (commentary_claimed_until IS NULL OR commentary_claimed_until < now())
                              ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED) c
                        WHERE b.id = c.id RETURNING\s""" + FACTS)
                .param("lease", lease.toSeconds()).param("matches", matches).param("age", maxAge.toSeconds())
                .param("limit", limit).query(BALL).list();
    }

    /** Balls for which AI is no longer an option, oldest first. */
    List<BallFacts> overdue(Duration minAge, int limit) {
        return jdbc.sql("SELECT " + FACTS + """
                        FROM balls b
                        WHERE b.commentary_status = 'PENDING' AND b.created_at <= now() - make_interval(secs => :age)
                          AND (b.commentary_claimed_until IS NULL OR b.commentary_claimed_until < now())
                        ORDER BY b.id LIMIT :limit""")
                .param("age", minAge.toSeconds()).param("limit", limit).query(BALL).list();
    }

    /**
     * Stores the lines and ticks their balls off, in one statement. The primary key on ball_id means that when two
     * servers write a line for the same ball, the first one stays.
     *
     * @return ids of the balls whose line was stored by this call
     */
    List<Long> save(List<Line> lines) {
        return jdbc.sql("""
                        WITH saved AS (
                            INSERT INTO ai_commentaries (ball_id, text, source)
                            SELECT * FROM unnest(:ids::bigint[], :texts::text[], :sources::text[])
                            ON CONFLICT (ball_id) DO NOTHING RETURNING ball_id, source)
                        UPDATE balls b SET commentary_claimed_until = NULL,
                            commentary_status = CASE WHEN s.source = :fallback THEN 'FALLBACK' ELSE 'GENERATED' END
                        FROM saved s WHERE b.id = s.ball_id RETURNING b.id""")
                .param("ids", lines.stream().map(l -> l.ball().id()).toArray(Long[]::new))
                .param("texts", lines.stream().map(Line::text).toArray(String[]::new))
                .param("sources", lines.stream().map(Line::source).toArray(String[]::new))
                .param("fallback", FALLBACK).query(Long.class).list();
    }
}
