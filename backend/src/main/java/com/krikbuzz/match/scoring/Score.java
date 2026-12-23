package com.krikbuzz.match.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Innings totals. Immutable: applying a delivery returns a new score. No database or clock, so it is easy to test. */
public record Score(int runs, int wickets, int legalBalls, int extras) {
    public static final int BALLS_PER_OVER = 6;
    private static final int ALL_OUT = 10;

    public Score plus(Delivery d) {
        return new Score(
                runs + d.total(),
                wickets + (d.dismissal() == null ? 0 : 1),
                legalBalls + (d.legal() ? 1 : 0),
                extras + d.extras());
    }

    /** The over the next delivery belongs to, counting from 1. */
    public int nextOver() { return legalBalls / BALLS_PER_OVER + 1; }

    /** The next delivery's number within its over, 1 to 6. Unchanged after a wide or no-ball. */
    public int nextBall() { return legalBalls % BALLS_PER_OVER + 1; }

    /** @param target runs needed to win, or null in the first innings */
    public boolean inningsOver(int oversPerInnings, Integer target) {
        return wickets == ALL_OUT
                || legalBalls == oversPerInnings * BALLS_PER_OVER
                || (target != null && runs >= target);
    }

    /** Cricket notation: "4.2" is 4 overs and 2 balls, not 4.2 overs. */
    public String overs() { return legalBalls / BALLS_PER_OVER + "." + legalBalls % BALLS_PER_OVER; }

    /** Runs per six legal balls. Dividing by the text "4.2" would be wrong. */
    public BigDecimal runRate() {
        if (legalBalls == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return BigDecimal.valueOf((long) runs * BALLS_PER_OVER)
                .divide(BigDecimal.valueOf(legalBalls), 2, RoundingMode.HALF_UP);
    }
}
