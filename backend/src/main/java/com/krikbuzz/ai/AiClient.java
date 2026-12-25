package com.krikbuzz.ai;

import com.krikbuzz.ai.AiProvider.Reply;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * How the application talks to AI: with a time limit, one retry, and a circuit breaker. It never throws. Empty means
 * "use your fallback".
 *
 * <p>The breaker: after a few failures in a row, or when the provider says we asked too often, calls stop for a while.
 * Without it, every chat message during an outage would first wait for a timeout.
 */
@Component
public class AiClient {
    private static final Logger log = LoggerFactory.getLogger(AiClient.class);
    private static final Duration RETRY_DELAY = Duration.ofMillis(250);

    private final AiProvider provider; // null when no key is configured
    private final AiProperties properties;
    private final MeterRegistry metrics;
    private int failures;        // guarded by this
    private long pausedUntil = System.nanoTime(); // guarded by this

    public AiClient(ObjectProvider<AiProvider> provider, AiProperties properties, MeterRegistry metrics) {
        this.provider = provider.getIfAvailable();
        this.properties = properties;
        this.metrics = metrics;
        log.info(this.provider == null ? "No AI key: every AI feature uses its fallback"
                : "AI provider: " + this.provider.name() + ", model " + properties.model());
    }

    /** False when there is no provider, or while the breaker is open. */
    public synchronized boolean available() {
        return provider != null && System.nanoTime() - pausedUntil >= 0;
    }

    public String providerName() { return provider == null ? "none" : provider.name(); }

    /**
     * @param purpose for metrics and logs, such as "moderation"
     * @param timeout for everything, the retry included
     */
    public Optional<Reply> complete(String purpose, String instructions, String input, Duration timeout) {
        if (!available()) {
            count(purpose, "skipped");
            return Optional.empty();
        }
        long deadline = System.nanoTime() + timeout.toNanos();
        for (int attempt = 1; ; attempt++) {
            Duration left = Duration.ofNanos(deadline - System.nanoTime());
            try {
                Reply reply = provider.complete(instructions, input, left);
                succeeded();
                count(purpose, reply.refused() ? "refused" : "ok");
                return Optional.of(reply);
            } catch (AiException e) {
                boolean timeLeft = deadline - System.nanoTime() > RETRY_DELAY.multipliedBy(4).toNanos();
                if (attempt == 1 && e.isRetryable() && timeLeft && pause()) {
                    continue; // safe to repeat: a completion changes nothing on the other side
                }
                failed(purpose, e);
                count(purpose, "failed");
                return Optional.empty();
            }
        }
    }

    private static boolean pause() {
        try {
            Thread.sleep(RETRY_DELAY);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private synchronized void succeeded() { failures = 0; }

    private synchronized void failed(String purpose, AiException e) {
        failures++;
        log.warn("AI {} failed ({} in a row): {}", purpose, failures, e.getMessage());
        Duration wait = e.getRetryAfter() != null ? e.getRetryAfter()
                : failures >= properties.failuresBeforePause() ? properties.pause() : null;
        if (wait != null) {
            pausedUntil = System.nanoTime() + wait.toNanos();
            log.warn("AI paused for {} s; fallbacks are used", wait.toSeconds());
        }
    }

    private void count(String purpose, String outcome) {
        metrics.counter("krikbuzz.ai.calls", "purpose", purpose, "outcome", outcome).increment();
    }
}
