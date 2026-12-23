package com.krikbuzz.match.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.DeliveryType;
import com.krikbuzz.match.scoring.Dismissal;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DeliveryGeneratorTest {
    @Test
    void producesEveryKindOfOutcomeAtAPlausibleRate() {
        List<Delivery> all = Stream.generate(new DeliveryGenerator(new Random(42))::next).limit(50_000).toList();

        assertThat(all).extracting(Delivery::type).contains(DeliveryType.values());
        assertThat(all).extracting(Delivery::dismissal).contains(Dismissal.values());
        assertThat(all).extracting(Delivery::batterRuns).contains(0, 1, 2, 3, 4, 6);
        double runsPerOver = 6.0 * all.stream().mapToInt(Delivery::total).sum() / all.stream().filter(Delivery::legal).count();
        assertThat(runsPerOver).isBetween(6.0, 10.0);
    }

    @Test
    void sameSeedGivesTheSameMatch() {
        var a = new DeliveryGenerator(new Random(7));
        var b = new DeliveryGenerator(new Random(7));
        for (int i = 0; i < 500; i++) assertThat(a.next()).isEqualTo(b.next());
    }
}
