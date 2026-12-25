package com.krikbuzz.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalCountersTest {
    private static final List<Counter> CHAT = List.of(new Counter("chat:asha", new Limit(5, Duration.ofSeconds(10))));
    private final LocalCounters counters = new LocalCounters(100);

    @Test
    void theWindowSlides() {
        for (int i = 0; i < 5; i++) assertThat(counters.take("a" + i, CHAT, i * 1000)).isZero(); // at 0 to 4 s
        assertThat(counters.take("x", CHAT, 9_000)).isEqualTo(1_000);
        assertThat(counters.take("b", CHAT, 10_000)).as("the first one expired").isZero();
        assertThat(counters.take("x", CHAT, 10_500)).as("not all five at once").isEqualTo(500);
    }

    @Test
    void aFullCounterMeansNothingIsCountedAnywhere() {
        Counter full = new Counter("full", new Limit(1, Duration.ofSeconds(10)));
        Counter other = new Counter("other", new Limit(1, Duration.ofSeconds(10)));
        counters.take("a", List.of(full), 0);
        assertThat(counters.take("b", List.of(other, full), 0)).isPositive();
        assertThat(counters.take("c", List.of(other), 0)).isZero();
    }

    @Test
    void givingBackFreesThePlace() {
        for (int i = 0; i < 5; i++) counters.take("a" + i, CHAT, 0);
        counters.giveBack("a3", CHAT);
        assertThat(counters.take("b", CHAT, 1)).isZero();
        assertThat(counters.take("c", CHAT, 1)).isPositive();
    }

    @Test
    void inventedKeysCannotFillTheMemory() {
        for (int i = 0; i < 1000; i++) {
            counters.take("a", List.of(new Counter("k" + i, new Limit(1, Duration.ofSeconds(10)))), 0);
        }
        assertThat(counters.size()).isEqualTo(100);
    }
}
