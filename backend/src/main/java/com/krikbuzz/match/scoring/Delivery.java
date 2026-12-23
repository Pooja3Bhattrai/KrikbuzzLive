package com.krikbuzz.match.scoring;

/**
 * What happened on one ball, before it has a place in the match. An impossible delivery cannot be constructed.
 *
 * @param wideRuns      all runs from a wide: the penalty run plus any the batters ran
 * @param noBallRuns    the penalty only (1); runs off the bat go in batterRuns
 * @param dismissal     null when nobody is out
 * @param nonStrikerOut true when a run out dismissed the non-striker
 */
public record Delivery(DeliveryType type, int batterRuns, int wideRuns, int noBallRuns, int byeRuns, int legByeRuns,
                       Dismissal dismissal, boolean nonStrikerOut) {

    public Delivery {
        require(batterRuns >= 0 && wideRuns >= 0 && byeRuns >= 0 && legByeRuns >= 0, "runs cannot be negative");
        require(type == DeliveryType.WIDE ? wideRuns >= 1 : wideRuns == 0, "only a wide has wide runs, at least 1");
        require(noBallRuns == (type == DeliveryType.NO_BALL ? 1 : 0), "a no-ball costs exactly 1 penalty run");
        require(type != DeliveryType.WIDE || batterRuns + byeRuns + legByeRuns == 0, "every run on a wide is a wide");
        require((batterRuns > 0 ? 1 : 0) + (byeRuns > 0 ? 1 : 0) + (legByeRuns > 0 ? 1 : 0) <= 1,
                "runs are off the bat, byes or leg byes, never a mix");
        require(dismissal == null || Dismissal.allowedOn(type).contains(dismissal), "dismissal not possible on " + type);
        require(dismissal == null || dismissal == Dismissal.RUN_OUT || batterRuns + byeRuns + legByeRuns == 0,
                "only a run out can happen with runs completed");
        require(!nonStrikerOut || dismissal == Dismissal.RUN_OUT, "only a run out can dismiss the non-striker");
    }

    public static Delivery runs(int batterRuns) {
        return new Delivery(DeliveryType.LEGAL, batterRuns, 0, 0, 0, 0, null, false);
    }

    public static Delivery wide(int totalWideRuns) {
        return new Delivery(DeliveryType.WIDE, 0, totalWideRuns, 0, 0, 0, null, false);
    }

    public static Delivery noBall(int batterRuns) {
        return new Delivery(DeliveryType.NO_BALL, batterRuns, 0, 1, 0, 0, null, false);
    }

    public static Delivery byes(int runs) {
        return new Delivery(DeliveryType.LEGAL, 0, 0, 0, runs, 0, null, false);
    }

    public static Delivery legByes(int runs) {
        return new Delivery(DeliveryType.LEGAL, 0, 0, 0, 0, runs, null, false);
    }

    public static Delivery wicket(Dismissal dismissal) {
        return new Delivery(DeliveryType.LEGAL, 0, 0, 0, 0, 0, dismissal, false);
    }

    public static Delivery runOut(int completedRuns, boolean nonStrikerOut) {
        return new Delivery(DeliveryType.LEGAL, completedRuns, 0, 0, 0, 0, Dismissal.RUN_OUT, nonStrikerOut);
    }

    public boolean legal() { return type == DeliveryType.LEGAL; }

    public int extras() { return wideRuns + noBallRuns + byeRuns + legByeRuns; }

    public int total() { return batterRuns + extras(); }

    /** Runs that moved the batters between the ends. Penalty runs do not. */
    int runsCrossed() {
        return batterRuns + byeRuns + legByeRuns + (type == DeliveryType.WIDE ? wideRuns - 1 : 0);
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }
}
