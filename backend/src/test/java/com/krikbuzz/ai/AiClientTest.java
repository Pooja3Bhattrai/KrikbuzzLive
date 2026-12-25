package com.krikbuzz.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.ai.AiProperties.Vendor;
import com.krikbuzz.ai.AiProvider.Reply;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class AiClientTest {
    private static final AiException DROPPED = new AiException("dropped", true, null, null);
    private static final AiException SLOW = new AiException("slow", false, null, null);

    private final Deque<Object> script = new ArrayDeque<>();
    private int calls;

    private AiClient client(Duration pause) {
        AiProvider provider = new AiProvider() {
            @Override public String name() { return "test"; }

            @Override public Reply complete(String instructions, String input, Duration timeout) throws AiException {
                calls++;
                if (script.poll() instanceof AiException e) throw e;
                return new Reply("ok", false);
            }
        };
        return new AiClient(provider(provider), new AiProperties(Vendor.GEMINI, "key", null, null, null, 3, pause), new SimpleMeterRegistry());
    }

    private static ObjectProvider<AiProvider> provider(AiProvider p) {
        return new ObjectProvider<>() {
            @Override public AiProvider getObject() { return p; }
            @Override public AiProvider getIfAvailable() { return p; }
            @Override public Stream<AiProvider> stream() { return Stream.ofNullable(p); }
        };
    }

    private boolean ask(AiClient c) { return c.complete("test", "", "", Duration.ofSeconds(3)).isPresent(); }

    @Test
    void aDroppedConnectionIsTriedOnceMore() {
        script.add(DROPPED);
        assertThat(ask(client(Duration.ofMinutes(1)))).isTrue();
        assertThat(calls).isEqualTo(2);
    }

    @Test
    void aSlowProviderIsNotAskedAgain() {
        script.add(SLOW);
        assertThat(ask(client(Duration.ofMinutes(1)))).isFalse();
        assertThat(calls).isEqualTo(1);
    }

    @Test
    void afterThreeFailuresNobodyWaitsForTheProviderUntilThePauseIsOver() throws Exception {
        script.addAll(List.of(SLOW, SLOW, SLOW));
        AiClient c = client(Duration.ofMillis(200));
        for (int i = 0; i < 10; i++) assertThat(ask(c)).isFalse();
        assertThat(calls).isEqualTo(3);
        Thread.sleep(250);
        assertThat(ask(c)).isTrue();
    }

    @Test
    void tooManyRequestsPausesAtOnceForAsLongAsTheProviderSays() {
        script.add(new AiException("HTTP 429", false, Duration.ofMinutes(5), null));
        AiClient c = client(Duration.ofMillis(1));
        assertThat(ask(c)).isFalse();
        assertThat(c.available()).isFalse();
        assertThat(ask(c)).isFalse();
        assertThat(calls).isEqualTo(1);
    }

    @Test
    void withoutAKeyThereIsSimplyNoAnswer() {
        var c = new AiClient(provider(null), new AiProperties(Vendor.GROQ, "", null, null, null, 3, Duration.ZERO), new SimpleMeterRegistry());
        assertThat(c.available()).isFalse();
        assertThat(ask(c)).isFalse();
    }
}
