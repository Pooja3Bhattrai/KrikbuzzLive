package com.krikbuzz.ask;

import com.krikbuzz.ask.Question.Scope;
import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.match.MatchViews.BallView;
import com.krikbuzz.match.MatchViews.InningsView;
import com.krikbuzz.match.MatchViews.MatchView;
import com.krikbuzz.match.scoring.Score;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers a question from the database. Every number in every sentence comes from a query here, never from a model.
 */
@Repository
class MatchFacts {
    /** Innings to look at, and how to say it. */
    private record Range(int from, int to, String words) { }

    private record Tally(String name, int runs, int balls, int fours, int sixes, int wickets) { }

    private final JdbcClient jdbc;
    private final MatchReader matches;

    MatchFacts(JdbcClient jdbc, MatchReader matches) {
        this.jdbc = jdbc;
        this.matches = matches;
    }

    List<String> players(String matchId) {
        return jdbc.sql("SELECT name FROM players WHERE match_id = :match").param("match", matchId).query(String.class).list();
    }

    /** @return a complete sentence, or empty if the match has no such data yet. All queries see the same moment. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<String> answer(String matchId, Question q) {
        MatchView match = matches.scorecard(matchId).match();
        InningsView now = match.innings();
        Range range = range(q.scope(), now.number());
        if (range.to() > now.number()) {
            return Optional.of("The second innings of this game has not started yet.");
        }
        if (q.player() != null) {
            return player(matchId, q.player(), range(Scope.GAME, now.number()));
        }
        if (q.over() != null && (q.topic() == null || q.topic() == Topic.SCORE || q.topic() == Topic.WICKETS)) {
            return over(matchId, range.to(), q.over());
        }
        return switch (q.topic()) {
            case TOP_SCORER -> best(batters(matchId, range), Tally::runs)
                    .map(t -> names(t) + " " + (t.size() == 1 ? "is" : "are") + " the top scorer" + (t.size() == 1 ? "" : "s, level")
                            + " with " + plural(t.getFirst().runs(), "run") + (t.size() == 1 ? " off " + plural(t.getFirst().balls(), "ball") : "")
                            + " " + range.words() + ".");
            case MOST_SIXES -> best(batters(matchId, range), Tally::sixes)
                    .map(t -> names(t) + (t.size() == 1 ? " has" : " have each") + " hit the most sixes " + range.words() + ": " + t.getFirst().sixes() + ".")
                    .or(() -> Optional.of("Nobody has hit a six " + range.words() + "."));
            case MOST_FOURS -> best(batters(matchId, range), Tally::fours)
                    .map(t -> names(t) + (t.size() == 1 ? " has" : " have each") + " hit the most fours " + range.words() + ": " + t.getFirst().fours() + ".")
                    .or(() -> Optional.of("Nobody has hit a four " + range.words() + "."));
            case TOP_BOWLER -> best(bowlers(matchId, range), t -> t.wickets() * 1000 - t.runs() + 999)
                    .filter(t -> t.getFirst().wickets() > 0)
                    .map(t -> names(t) + (t.size() == 1 ? " has" : " each have") + " the best bowling figures " + range.words() + ": "
                            + plural(t.getFirst().wickets(), "wicket") + " for " + plural(t.getFirst().runs(), "run") + ".")
                    .or(() -> Optional.of("No bowler has taken a wicket " + range.words() + "."));
            case SIXES -> Optional.of(plural(count(matchId, range, "batter_runs = 6"), "six", "sixes") + " " + hit(matchId, range, 6) + range.words() + ".");
            case FOURS -> Optional.of(plural(count(matchId, range, "batter_runs = 4"), "four") + " " + hit(matchId, range, 4) + range.words() + ".");
            case WICKETS -> innings(matchId, single(range)).map(i -> i.team() + " " + (range.to() == now.number() ? "have lost " : "lost ")
                    + plural(i.wickets(), "wicket") + " " + single(range).words() + ".");
            case LAST_WICKET -> lastWicket(matchId, single(range));
            case SCORE -> innings(matchId, single(range)).map(i -> i.team() + (range.to() == now.number() ? " are " : " made ")
                    + i.runs() + "/" + i.wickets() + " after " + overs(i.legalBalls()) + " overs " + single(range).words() + ".");
            case OVERS -> Optional.of(now.overs() + " overs have been bowled in the current innings, and "
                    + plural(match.oversPerInnings() * 6 - now.legalBalls(), "ball") + " can still be bowled.");
            case RUN_RATE -> innings(matchId, single(range)).filter(i -> i.legalBalls() > 0).map(i -> "The run rate "
                    + single(range).words() + " is " + new Score(i.runs(), i.wickets(), i.legalBalls(), 0).runRate() + " runs per over, with "
                    + i.team() + " on " + i.runs() + "/" + i.wickets() + " after " + overs(i.legalBalls()) + " overs.");
            case CHASE -> Optional.of(chase(match));
            case EXTRAS -> extras(matchId, single(range));
            case LAST_OVER -> jdbc.sql("""
                            SELECT over_number, innings_number, runs FROM over_results WHERE match_id = :match
                            ORDER BY innings_number DESC, over_number DESC LIMIT 1""").param("match", matchId)
                    .query((rs, n) -> plural(rs.getInt("runs"), "run") + (rs.getInt("runs") == 1 ? " was" : " were") + " scored in the last completed over, over "
                            + rs.getInt("over_number") + (rs.getInt("innings_number") == now.number() ? "" : " of the previous innings") + ".").optional();
            case LAST_BALL -> matches.balls(matchId, null, 1).balls().stream().findFirst().map(MatchFacts::describe);
            case BATTING_NOW -> jdbc.sql("""
                            SELECT s.name || ' is on strike and ' || n.name || ' is at the other end, batting for ' || i.batting_team || '.'
                            FROM innings i JOIN players s ON s.id = i.striker_id JOIN players n ON n.id = i.non_striker_id
                            WHERE i.match_id = :match AND i.innings_number = :innings""")
                    .param("match", matchId).param("innings", now.number()).query(String.class).optional();
            case BOWLING_NOW -> matches.balls(matchId, null, 1).balls().stream().filter(b -> b.innings() == now.number()).findFirst()
                    .map(b -> b.bowler() + " bowled the most recent ball, in over " + b.over() + ", for " + now.bowlingTeam() + ".");
            case null -> Optional.empty();
        };
    }

    private Range range(Scope scope, int current) {
        int first = current % 2 == 1 ? current : current - 1; // two innings make one game of the looping demo
        return switch (scope) {
            case CURRENT -> new Range(current, current, "in the current innings");
            case PREVIOUS -> {
                if (current == 1) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "There is no previous innings yet");
                }
                yield new Range(current - 1, current - 1, "in the previous innings");
            }
            case FIRST -> new Range(first, first, "in the first innings of this game");
            case SECOND -> new Range(first + 1, first + 1, "in the second innings of this game");
            case GAME -> new Range(first, current, "in this game");
        };
    }

    /** Totals of two teams cannot be added up, so "in this match" means the current innings for them. */
    private static Range single(Range r) { return r.from() == r.to() ? r : new Range(r.to(), r.to(), "in the current innings"); }

    private record Totals(String team, int runs, int wickets, int legalBalls, int extras) { }

    private Optional<Totals> innings(String matchId, Range r) {
        return jdbc.sql("SELECT * FROM innings WHERE match_id = :match AND innings_number = :innings")
                .param("match", matchId).param("innings", r.to())
                .query((rs, n) -> new Totals(rs.getString("batting_team"), rs.getInt("runs"), rs.getInt("wickets"),
                        rs.getInt("legal_balls"), rs.getInt("extras"))).optional();
    }

    private List<Tally> batters(String matchId, Range r) {
        return jdbc.sql("""
                        SELECT p.name, sum(b.batter_runs) AS runs, count(*) FILTER (WHERE b.delivery_type <> 'WIDE') AS balls,
                               count(*) FILTER (WHERE b.batter_runs = 4) AS fours, count(*) FILTER (WHERE b.batter_runs = 6) AS sixes
                        FROM balls b JOIN players p ON p.id = b.striker_id
                        WHERE b.match_id = :match AND b.innings_number BETWEEN :from AND :to GROUP BY p.id ORDER BY min(b.seq)""")
                .param("match", matchId).param("from", r.from()).param("to", r.to())
                .query((rs, n) -> new Tally(rs.getString("name"), rs.getInt("runs"), rs.getInt("balls"), rs.getInt("fours"),
                        rs.getInt("sixes"), 0)).list();
    }

    /** Byes are not charged to the bowler, and a run out is not the bowler's wicket. */
    private List<Tally> bowlers(String matchId, Range r) {
        return jdbc.sql("""
                        SELECT p.name, sum(b.batter_runs + b.wide_runs + b.no_ball_runs) AS runs, count(*) FILTER (WHERE b.legal) AS balls,
                               count(*) FILTER (WHERE b.dismissal_type <> 'RUN_OUT') AS wickets
                        FROM balls b JOIN players p ON p.id = b.bowler_id
                        WHERE b.match_id = :match AND b.innings_number BETWEEN :from AND :to GROUP BY p.id ORDER BY min(b.seq)""")
                .param("match", matchId).param("from", r.from()).param("to", r.to())
                .query((rs, n) -> new Tally(rs.getString("name"), rs.getInt("runs"), rs.getInt("balls"), 0, 0, rs.getInt("wickets"))).list();
    }

    /** Everybody who shares the best value, or empty if it is zero. */
    private static Optional<List<Tally>> best(List<Tally> all, java.util.function.ToIntFunction<Tally> value) {
        int max = all.stream().mapToInt(value).max().orElse(0);
        return max == 0 ? Optional.empty() : Optional.of(all.stream().filter(t -> value.applyAsInt(t) == max).toList());
    }

    private int count(String matchId, Range r, String condition) {
        return jdbc.sql("SELECT count(*) FROM balls WHERE match_id = :match AND innings_number BETWEEN :from AND :to AND " + condition)
                .param("match", matchId).param("from", r.from()).param("to", r.to()).query(Integer.class).single();
    }

    private String hit(String matchId, Range r, int runs) {
        return count(matchId, r, "batter_runs = " + runs) == 1 ? "has been hit " : "have been hit ";
    }

    private Optional<String> player(String matchId, String name, Range r) {
        List<String> parts = new java.util.ArrayList<>();
        batters(matchId, r).stream().filter(t -> t.name().equals(name)).findFirst().ifPresent(t -> parts.add("scored "
                + plural(t.runs(), "run") + " off " + plural(t.balls(), "ball") + " with " + plural(t.fours(), "four") + " and "
                + plural(t.sixes(), "six", "sixes")));
        bowlers(matchId, r).stream().filter(t -> t.name().equals(name)).findFirst().ifPresent(t -> parts.add("taken "
                + plural(t.wickets(), "wicket") + " for " + plural(t.runs(), "run") + " in " + overs(t.balls()) + " overs"));
        return Optional.of(parts.isEmpty() ? name + " has not batted or bowled in this game yet."
                : name + " has " + String.join(" and ", parts) + " in this game.");
    }

    private Optional<String> over(String matchId, int innings, int over) {
        return jdbc.sql("""
                        SELECT sum(total_runs) AS runs, count(dismissal_type) AS wickets, count(*) AS deliveries,
                               EXISTS (SELECT 1 FROM over_results o WHERE o.match_id = :match AND o.innings_number = :innings
                                       AND o.over_number = :over) AS finished
                        FROM balls WHERE match_id = :match AND innings_number = :innings AND over_number = :over""")
                .param("match", matchId).param("innings", innings).param("over", over)
                .query((rs, n) -> rs.getInt("deliveries") == 0 ? "Over " + over + " has not been bowled in that innings."
                        : "Over " + over + (rs.getBoolean("finished") ? " produced " : " has produced ") + plural(rs.getInt("runs"), "run")
                                + " and " + plural(rs.getInt("wickets"), "wicket") + (rs.getBoolean("finished") ? "." : " so far."))
                .optional();
    }

    private Optional<String> lastWicket(String matchId, Range r) {
        return jdbc.sql("""
                        SELECT p.name, b.dismissal_type, b.over_number, b.score_runs, b.score_wickets
                        FROM balls b JOIN players p ON p.id = b.dismissed_player_id
                        WHERE b.match_id = :match AND b.innings_number = :innings ORDER BY b.seq DESC LIMIT 1""")
                .param("match", matchId).param("innings", r.to())
                .query((rs, n) -> "The last wicket was " + rs.getString("name") + ", " + how(rs.getString("dismissal_type")) + " in over "
                        + rs.getInt("over_number") + ", with the score at " + rs.getInt("score_runs") + "/" + rs.getInt("score_wickets") + ".")
                .optional().or(() -> Optional.of("No wicket has fallen " + r.words() + "."));
    }

    private Optional<String> extras(String matchId, Range r) {
        return jdbc.sql("""
                        SELECT coalesce(sum(extra_runs), 0) AS extras, coalesce(sum(wide_runs), 0) AS wides,
                               coalesce(sum(no_ball_runs), 0) AS no_balls, coalesce(sum(bye_runs + leg_bye_runs), 0) AS byes
                        FROM balls WHERE match_id = :match AND innings_number = :innings""")
                .param("match", matchId).param("innings", r.to())
                .query((rs, n) -> plural(rs.getInt("extras"), "extra") + " " + r.words() + ": " + rs.getInt("wides") + " from wides, "
                        + rs.getInt("no_balls") + " from no-balls, and " + rs.getInt("byes") + " from byes and leg byes.").optional();
    }

    private static String chase(MatchView match) {
        InningsView i = match.innings();
        if (i.target() == null) {
            return "There is no target yet, because " + i.battingTeam() + " are batting first.";
        }
        int needed = i.target() - i.runs();
        int balls = match.oversPerInnings() * 6 - i.legalBalls();
        if (needed <= 0) {
            return i.battingTeam() + " have reached the target of " + i.target() + ".";
        }
        return i.battingTeam() + " need " + plural(needed, "run") + " from " + plural(balls, "ball") + " to reach the target of " + i.target()
                + (balls == 0 ? "." : ". The required run rate is " + BigDecimal.valueOf(needed * 6L)
                        .divide(BigDecimal.valueOf(balls), 2, RoundingMode.HALF_UP) + ".");
    }

    private static String describe(BallView b) {
        String what = b.deliveryType().equals("WIDE") ? "a wide, " : b.deliveryType().equals("NO_BALL") ? "a no-ball, " : "";
        return "On the last ball, " + b.bowler() + " bowled to " + b.batter() + ": " + what + plural(b.runs(), "run") + " added"
                + (b.wicket() ? ", and " + b.dismissedPlayer() + " was out, " + how(b.dismissalType()) : "")
                + ". The score is " + b.score().runs() + "/" + b.score().wickets() + ".";
    }

    private static String how(String dismissal) {
        return dismissal.equals("LBW") ? "LBW" : dismissal.toLowerCase().replace('_', ' ');
    }

    private static String names(List<Tally> tallies) {
        List<String> names = tallies.stream().map(Tally::name).toList();
        return names.size() == 1 ? names.getFirst()
                : names.stream().limit(names.size() - 1).collect(Collectors.joining(", ")) + " and " + names.getLast();
    }

    private static String overs(int legalBalls) { return new Score(0, 0, legalBalls, 0).overs(); }

    private static String plural(int n, String word) { return plural(n, word, word + "s"); }

    private static String plural(int n, String one, String many) { return n + " " + (n == 1 ? one : many); }
}
