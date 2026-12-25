package com.krikbuzz.commentary;

/**
 * Everything a commentary line may be based on. Player names are left out on purpose: the page shows them next to the
 * line, and a model that never sees a name cannot mix names up.
 */
record BallFacts(long id, String matchId, long seq, int over, int ball, String deliveryType, int runs, int batterRuns,
                 int byes, int legByes, String dismissal, boolean recent) {

    boolean wicket() { return dismissal != null; }

    /** What the model gets to see. */
    String forModel(int line) {
        String how = switch (deliveryType) {
            case "WIDE" -> "wide, " + runs + " extra";
            case "NO_BALL" -> "no-ball, " + batterRuns + " off the bat, " + (runs - batterRuns) + " extra";
            default -> byes > 0 ? byes + " byes" : legByes > 0 ? legByes + " leg byes" : batterRuns + " off the bat";
        };
        return line + ": runs added " + runs + " (" + how + "); wicket: "
                + (wicket() ? dismissal.toLowerCase().replace('_', ' ') : "no");
    }
}
