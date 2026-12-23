package com.krikbuzz.match.scoring;

/** The two batters, by batting order (1 to 11). */
public record Crease(int striker, int nonStriker) {
    public static final Crease OPENERS = new Crease(1, 2);

    /**
     * Who faces the next ball. Order matters: replace the batter who is out, swap for odd runs, then swap for the end
     * of the over. Batters come in strictly by batting order, so the new one follows from the wicket count.
     *
     * @param after the score including this delivery
     */
    public Crease after(Delivery d, Score after) {
        int a = striker;
        int b = nonStriker;
        if (d.dismissal() != null) {
            int next = after.wickets() + 2; // first wicket brings in number 3
            if (next > 11) {
                return this; // all out
            }
            if (d.nonStrikerOut()) {
                b = next;
            } else {
                a = next;
            }
        }
        boolean endOfOver = d.legal() && after.legalBalls() % Score.BALLS_PER_OVER == 0;
        boolean swap = (d.runsCrossed() % 2 == 1) != endOfOver; // two swaps cancel out
        return swap ? new Crease(b, a) : new Crease(a, b);
    }
}
