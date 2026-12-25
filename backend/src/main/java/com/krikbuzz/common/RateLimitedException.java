package com.krikbuzz.common;

import java.time.Duration;
import org.springframework.http.HttpStatus;

/** HTTP 429. GlobalExceptionHandler adds the Retry-After header. */
public class RateLimitedException extends ApiException {
    private final long retryAfterSeconds;

    public RateLimitedException(Duration wait) {
        this(Math.max(1, (wait.toMillis() + 999) / 1000)); // rounded up: retrying at that moment must work
    }

    private RateLimitedException(long seconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Try again in " + words(seconds) + ".");
        this.retryAfterSeconds = seconds;
    }

    private static String words(long seconds) {
        long amount = seconds < 60 ? seconds : (seconds + 59) / 60;
        return amount + (seconds < 60 ? " second" : " minute") + (amount == 1 ? "" : "s");
    }

    public long getRetryAfterSeconds() { return retryAfterSeconds; }
}
