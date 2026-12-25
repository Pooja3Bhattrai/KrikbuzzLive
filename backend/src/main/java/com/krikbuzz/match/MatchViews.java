package com.krikbuzz.match;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** JSON shapes returned by the match endpoints. */
public final class MatchViews {
    private MatchViews() { }

    public record InningsView(int number, String battingTeam, String bowlingTeam, int runs, int wickets, String overs,
                              int legalBalls, int extras, BigDecimal runRate, Integer target, String status) { }

    public record MatchView(String id, String title, String venue, String teamA, String teamB, int oversPerInnings,
                            String status, boolean simulated, long lastSeq, InningsView innings) { }

    public record BatterView(String name, int runs, int balls, int fours, int sixes, boolean out, boolean atCrease,
                             boolean onStrike) { }

    public record BowlerView(String name, String overs, int runs, int wickets) { }

    public record ScorecardView(MatchView match, List<BatterView> batting, List<BowlerView> bowling) { }

    /** One moment of a match. Its version is match.lastSeq, and the last entry of balls is that same ball. */
    public record SnapshotView(MatchView match, List<BatterView> batting, List<BowlerView> bowling, List<BallView> balls) { }

    /** The score immediately after a ball. */
    public record ScoreView(int runs, int wickets, String overs, int legalBalls, BigDecimal runRate, Integer target) { }

    public record BallView(long id, String matchId, long seq, int innings, int over, int ball, String deliveryType,
                           boolean legal, int runs, int batterRuns, int extras, boolean wicket, String dismissalType,
                           String dismissedPlayer, String batter, String nonStriker, String bowler, String battingTeam,
                           ScoreView score, String commentary, String commentaryStatus, Instant timestamp) { }

    /** @param hasMore true when the page is full; ask again with since = the last seq received */
    public record BallsView(List<BallView> balls, boolean hasMore) { }
}
