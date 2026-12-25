package com.krikbuzz.ask;

/** Everything that can be answered. Each has one SQL query in {@link MatchFacts}. The text helps the AI to choose. */
enum Topic {
    TOP_SCORER("which batter has the most runs"),
    MOST_SIXES("which batter hit the most sixes"),
    MOST_FOURS("which batter hit the most fours"),
    SIXES("how many sixes the team hit"),
    FOURS("how many fours the team hit"),
    TOP_BOWLER("which bowler has the most wickets or the best figures"),
    WICKETS("how many wickets have fallen"),
    LAST_WICKET("who got out most recently and how"),
    SCORE("the team score or total runs"),
    OVERS("how many overs are bowled or left"),
    RUN_RATE("the current run rate"),
    CHASE("the target, runs needed, or required run rate"),
    EXTRAS("extras, wides, no-balls or byes"),
    LAST_OVER("runs in the last completed over"),
    LAST_BALL("what happened on the previous ball"),
    BATTING_NOW("who is batting now"),
    BOWLING_NOW("who is bowling now");

    final String meaning;

    Topic(String meaning) { this.meaning = meaning; }
}
