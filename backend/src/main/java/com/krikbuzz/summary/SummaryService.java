package com.krikbuzz.summary;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.ai.AiClient;
import com.krikbuzz.ai.Grounding;
import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.match.scoring.Score;
import com.krikbuzz.realtime.Announcements;
import com.krikbuzz.realtime.MatchSocketHandler;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** A summary of each finished innings. SQL finds the facts, and the model may only reword them. */
@Service
public class SummaryService {
    /** WebSocket message. */
    record SummaryMessage(String type, SummaryView data) { }

    private record Finished(String matchId, int innings, long lastSeq, String team, String opponent, int runs, int wickets,
                            int legalBalls, Integer target) { }

    private static final String EVENT = "INNINGS_SUMMARY";
    private static final Duration AI_TIMEOUT = Duration.ofSeconds(8);
    private static final String REWORD = """
            Reword this innings report as a lively paragraph. Write exactly one sentence for each sentence of the report, in the
            same order, and never merge or move them. Keep every number and every name exactly as written. Write numbers as
            digits. Add no fact, name, number or comparison. Answer with the paragraph only.""";

    private final JdbcClient jdbc;
    private final MatchReader matches;
    private final AiClient ai;
    private final ObjectMapper json;
    private final Announcements announcements;
    private final MatchSocketHandler sockets;

    SummaryService(JdbcClient jdbc, MatchReader matches, AiClient ai, ObjectMapper json, Announcements announcements,
                   MatchSocketHandler sockets) {
        this.jdbc = jdbc;
        this.matches = matches;
        this.ai = ai;
        this.json = json;
        this.announcements = announcements;
        this.sockets = sockets;
    }

    /** The newest summary, if an innings has finished. */
    public Optional<SummaryView> latest(String matchId) {
        matches.lastSeq(matchId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));
        return jdbc.sql("""
                        SELECT payload FROM match_events WHERE match_id = :match AND event_type = :type
                        ORDER BY after_seq DESC LIMIT 1""")
                .param("match", matchId).param("type", EVENT).query(String.class).optional().map(this::read);
    }

    /** Writes what is missing: the newest finished innings of each match. */
    void writeMissing() {
        writeMissing(sockets.watchedMatches());
    }

    /** AI rewords only what somebody is watching, because an empty stadium would use up the daily AI quota. */
    void writeMissing(Set<String> watched) {
        List<Finished> missing = jdbc.sql("""
                        SELECT i.*, (SELECT max(seq) FROM balls b WHERE b.match_id = i.match_id AND b.innings_number = i.innings_number) AS last_seq
                        FROM (SELECT DISTINCT ON (match_id) * FROM innings WHERE status = 'COMPLETED'
                              ORDER BY match_id, innings_number DESC) i
                        WHERE NOT EXISTS (SELECT 1 FROM match_events e WHERE e.match_id = i.match_id
                                          AND e.innings_number = i.innings_number AND e.event_type = :type)""")
                .param("type", EVENT)
                .query((rs, n) -> new Finished(rs.getString("match_id"), rs.getInt("innings_number"), rs.getLong("last_seq"),
                        rs.getString("batting_team"), rs.getString("bowling_team"), rs.getInt("runs"), rs.getInt("wickets"),
                        rs.getInt("legal_balls"), rs.getObject("target", Integer.class))).list();
        missing.forEach(f -> write(f, watched.contains(f.matchId())));
    }

    private void write(Finished f, boolean withAi) {
        SummaryView facts = facts(f);
        String text = withAi ? reworded(facts.text()) : facts.text();
        var summary = new SummaryView(facts.innings(), facts.battingTeam(), facts.runs(), facts.wickets(), facts.overs(),
                facts.topScorer(), facts.bestBowling(), facts.highlights(), text);
        // The unique constraint lets one server win when two write the same summary.
        int stored = jdbc.sql("""
                        INSERT INTO match_events (match_id, innings_number, after_seq, event_type, payload)
                        VALUES (:match, :innings, :seq, :type, :payload::jsonb) ON CONFLICT DO NOTHING""")
                .param("match", f.matchId()).param("innings", f.innings()).param("seq", f.lastSeq()).param("type", EVENT)
                .param("payload", toJson(summary)).update();
        if (stored == 1) {
            announcements.send(f.matchId(), new SummaryMessage("summary", summary));
        }
    }

    /** The model's wording, or the original when there is no answer or a fact has changed. */
    private String reworded(String facts) {
        return ai.complete("summary", REWORD, facts, AI_TIMEOUT).map(r -> r.text().strip())
                .filter(t -> Grounding.sameFacts(facts, t)).orElse(facts);
    }

    private SummaryView facts(Finished f) {
        String topScorer = one(f, """
                SELECT p.name || ' (' || sum(b.batter_runs) || ' off ' || count(*) FILTER (WHERE b.delivery_type <> 'WIDE') || ')'
                FROM balls b JOIN players p ON p.id = b.striker_id WHERE b.match_id = :match AND b.innings_number = :innings
                GROUP BY p.id ORDER BY sum(b.batter_runs) DESC, min(b.seq) LIMIT 1""");
        String bestBowling = one(f, """
                SELECT p.name || ' (' || count(*) FILTER (WHERE b.dismissal_type <> 'RUN_OUT') || ' for '
                       || sum(b.batter_runs + b.wide_runs + b.no_ball_runs) || ')'
                FROM balls b JOIN players p ON p.id = b.bowler_id WHERE b.match_id = :match AND b.innings_number = :innings
                GROUP BY p.id ORDER BY count(*) FILTER (WHERE b.dismissal_type <> 'RUN_OUT') DESC,
                       sum(b.batter_runs + b.wide_runs + b.no_ball_runs), min(b.seq) LIMIT 1""");
        String biggestOver = one(f, """
                SELECT 'The most expensive over was over ' || over_number || ', which cost ' || runs || ' runs.' FROM over_results
                WHERE match_id = :match AND innings_number = :innings ORDER BY runs DESC, over_number LIMIT 1""");
        String boundaries = one(f, """
                SELECT 'The batters hit ' || count(*) FILTER (WHERE batter_runs = 4) || ' fours and '
                       || count(*) FILTER (WHERE batter_runs = 6) || ' sixes.'
                FROM balls WHERE match_id = :match AND innings_number = :innings""");
        List<String> highlights = List.of(result(f), biggestOver, boundaries);
        String overs = new Score(f.runs(), f.wickets(), f.legalBalls(), 0).overs();
        String text = f.team() + " finished on " + f.runs() + "/" + f.wickets() + " in " + overs + " overs. The top scorer was "
                + topScorer + ". The best bowling came from " + bestBowling + ". " + String.join(" ", highlights);
        return new SummaryView(f.innings(), f.team(), f.runs(), f.wickets(), overs, topScorer, bestBowling, highlights, text);
    }

    private static String result(Finished f) {
        if (f.target() == null) {
            return f.opponent() + " need " + (f.runs() + 1) + " runs to win.";
        }
        if (f.runs() >= f.target()) {
            int left = 10 - f.wickets();
            return f.team() + " won by " + left + (left == 1 ? " wicket." : " wickets.");
        }
        int short_ = f.target() - 1 - f.runs();
        return short_ == 0 ? "The game ended in a tie." : f.opponent() + " won by " + short_ + (short_ == 1 ? " run." : " runs.");
    }

    private String one(Finished f, String sql) {
        return jdbc.sql(sql).param("match", f.matchId()).param("innings", f.innings()).query(String.class).single();
    }

    private String toJson(SummaryView summary) {
        try {
            return json.writeValueAsString(summary);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private SummaryView read(String payload) {
        try {
            return json.readValue(payload, SummaryView.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored summary is damaged", e);
        }
    }
}
