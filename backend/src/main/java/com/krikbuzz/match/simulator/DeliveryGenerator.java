package com.krikbuzz.match.simulator;

import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.DeliveryType;
import com.krikbuzz.match.scoring.Dismissal;
import java.util.random.RandomGenerator;

/** Random but plausible deliveries. Seed the generator to make them repeatable. */
public class DeliveryGenerator {
    private final RandomGenerator random;

    public DeliveryGenerator(RandomGenerator random) {
        this.random = random;
    }

    public Delivery next() {
        int roll = random.nextInt(1000);
        if (roll < 340) return Delivery.runs(0);
        if (roll < 640) return Delivery.runs(1);
        if (roll < 710) return Delivery.runs(2);
        if (roll < 720) return Delivery.runs(3);
        if (roll < 825) return Delivery.runs(4);
        if (roll < 875) return Delivery.runs(6);
        if (roll < 910) return Delivery.wide(1);
        if (roll < 914) return Delivery.wide(5); // wide that reaches the boundary
        if (roll < 916) return new Delivery(DeliveryType.WIDE, 0, 1, 0, 0, 0, Dismissal.STUMPED, false);
        if (roll < 923) return Delivery.noBall(0);
        if (roll < 928) return Delivery.noBall(random.nextBoolean() ? 1 : 4);
        if (roll < 936) return Delivery.byes(1);
        if (roll < 948) return Delivery.legByes(1);
        return wicket();
    }

    private Delivery wicket() {
        int roll = random.nextInt(100);
        if (roll < 55) return Delivery.wicket(Dismissal.CAUGHT);
        if (roll < 76) return Delivery.wicket(Dismissal.BOWLED);
        if (roll < 88) return Delivery.wicket(Dismissal.LBW);
        if (roll < 92) return Delivery.wicket(Dismissal.STUMPED);
        if (roll < 93) return Delivery.wicket(Dismissal.HIT_WICKET);
        return Delivery.runOut(random.nextInt(2), random.nextBoolean());
    }
}
