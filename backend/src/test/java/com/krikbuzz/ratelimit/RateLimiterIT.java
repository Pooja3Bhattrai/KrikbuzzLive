package com.krikbuzz.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krikbuzz.common.RateLimitedException;
import com.krikbuzz.support.IntegrationTest;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The shared limiter with the numbers chat will use, except for a shorter window. */
class RateLimiterIT extends IntegrationTest {
    private static final Counter CHAT = new Counter("chat:asha", new Limit(5, Duration.ofSeconds(2)));
    @Autowired RateLimiter limiter;

    @BeforeEach
    void clear() {
        clearRateLimits();
    }

    @Test
    void theWindowSlidesAndHammeringDoesNotProlongTheWait() throws Exception {
        limiter.take(CHAT);
        Thread.sleep(1000);
        for (int i = 0; i < 4; i++) limiter.take(CHAT);
        for (int i = 0; i < 50; i++) assertThatThrownBy(() -> limiter.take(CHAT)).isInstanceOf(RateLimitedException.class);
        Thread.sleep(1100); // the first has expired, the other four have not
        limiter.take(CHAT);
        assertThatThrownBy(() -> limiter.take(CHAT)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void exactlyFiveOfManySimultaneousRequestsPass() {
        var passed = new AtomicInteger();
        IntStream.range(0, 200).parallel().forEach(i -> {
            try {
                limiter.take(CHAT);
                passed.incrementAndGet();
            } catch (RateLimitedException e) {
                // expected for the rest
            }
        });
        assertThat(passed).hasValue(5);
    }

    @Test
    void countersDisappearByThemselves() throws Exception {
        limiter.take(CHAT);
        assertThat(rateLimitKeys()).hasSize(1);
        Thread.sleep(2200);
        assertThat(rateLimitKeys()).isEmpty();
    }
}
