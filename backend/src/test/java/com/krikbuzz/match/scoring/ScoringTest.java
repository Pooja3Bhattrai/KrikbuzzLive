package com.krikbuzz.match.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class ScoringTest {
    private static final Score START = new Score(0, 0, 0, 0);

    private static Score play(Delivery... deliveries) {
        Score score = START;
        for (Delivery d : deliveries) score = score.plus(d);
        return score;
    }

    @Test
    void widesAndNoBallsAddRunsButNotBalls() {
        Score score = play(Delivery.runs(1), Delivery.wide(1), Delivery.noBall(4), Delivery.runs(0));
        assertThat(score).isEqualTo(new Score(7, 0, 2, 2)); // 1 + 1 + (1+4) runs; 2 legal balls; 2 extras
        assertThat(score.overs()).isEqualTo("0.2");
        assertThat(score.nextBall()).isEqualTo(3);
    }

    @Test
    void byesAndLegByesAreExtrasOnALegalBall() {
        assertThat(play(Delivery.byes(4), Delivery.legByes(1))).isEqualTo(new Score(5, 0, 2, 5));
    }

    @Test
    void anOverNeedsSixLegalBalls() {
        Score score = play(Delivery.runs(0), Delivery.runs(0), Delivery.runs(0), Delivery.runs(0), Delivery.runs(0),
                Delivery.wide(1));
        assertThat(score.nextOver()).isEqualTo(1);
        assertThat(score.nextBall()).isEqualTo(6);
        score = score.plus(Delivery.runs(0));
        assertThat(score.overs()).isEqualTo("1.0");
        assertThat(score.nextOver()).isEqualTo(2);
        assertThat(score.nextBall()).isEqualTo(1);
    }

    @Test
    void runOutCountsTheWicketAndTheCompletedRun() {
        assertThat(play(Delivery.runOut(1, true))).isEqualTo(new Score(1, 1, 1, 0));
    }

    @Test
    void runRateUsesBallsNotOversNotation() {
        assertThat(new Score(39, 0, 26, 0).runRate()).isEqualByComparingTo("9.00"); // 4.2 overs; 39/4.2 would give 9.29
        assertThat(START.runRate()).isEqualByComparingTo("0");
    }

    @Test
    void inningsEndsWhenAllOutOutOfOversOrTargetReached() {
        assertThat(new Score(50, 10, 40, 0).inningsOver(20, null)).isTrue();
        assertThat(new Score(50, 9, 120, 0).inningsOver(20, null)).isTrue();
        assertThat(new Score(151, 3, 100, 0).inningsOver(20, 151)).isTrue();
        assertThat(new Score(150, 9, 119, 0).inningsOver(20, 151)).isFalse();
    }

    private static Crease next(Crease from, Score before, Delivery d) {
        return from.after(d, before.plus(d));
    }

    @Test
    void strikeRotatesOnOddRunsActuallyRun() {
        Crease c = Crease.OPENERS;
        assertThat(next(c, START, Delivery.runs(1))).isEqualTo(new Crease(2, 1));
        assertThat(next(c, START, Delivery.runs(2))).isEqualTo(c);
        assertThat(next(c, START, Delivery.legByes(1))).isEqualTo(new Crease(2, 1));
        assertThat(next(c, START, Delivery.wide(1))).isEqualTo(c);                  // penalty only
        assertThat(next(c, START, Delivery.wide(2))).isEqualTo(new Crease(2, 1));   // penalty + 1 run
        assertThat(next(c, START, Delivery.noBall(1))).isEqualTo(new Crease(2, 1)); // penalty + 1 run
    }

    @Test
    void strikeChangesAtTheEndOfAnOver() {
        Score fiveBalls = new Score(0, 0, 5, 0);
        assertThat(next(Crease.OPENERS, fiveBalls, Delivery.runs(0))).isEqualTo(new Crease(2, 1));
        assertThat(next(Crease.OPENERS, fiveBalls, Delivery.runs(1))).isEqualTo(Crease.OPENERS); // two swaps cancel
        assertThat(next(Crease.OPENERS, fiveBalls, Delivery.wide(1))).isEqualTo(Crease.OPENERS); // over not finished
    }

    @Test
    void newBatterReplacesWhoeverIsOut() {
        assertThat(next(Crease.OPENERS, START, Delivery.wicket(Dismissal.CAUGHT))).isEqualTo(new Crease(3, 2));
        assertThat(next(Crease.OPENERS, START, Delivery.runOut(0, true))).isEqualTo(new Crease(1, 3));
        assertThat(next(new Crease(4, 9), new Score(80, 7, 60, 0), Delivery.wicket(Dismissal.BOWLED)))
                .isEqualTo(new Crease(10, 9));
    }

    @Test
    void impossibleDeliveriesCannotBeCreated() {
        assertThatIllegalArgumentException().isThrownBy(() -> Delivery.wide(0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new Delivery(DeliveryType.NO_BALL, 0, 0, 1, 0, 0, Dismissal.BOWLED, false));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new Delivery(DeliveryType.WIDE, 0, 1, 0, 0, 0, Dismissal.CAUGHT, false));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new Delivery(DeliveryType.LEGAL, 4, 0, 0, 0, 0, Dismissal.BOWLED, false));
    }
}
