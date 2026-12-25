package com.krikbuzz.ai;

import java.time.Duration;

/** The provider gave no answer. Checked, so that a caller cannot forget its fallback. */
public class AiException extends Exception {
    private final boolean retryable;
    private final Duration retryAfter;

    public AiException(String message, boolean retryable, Duration retryAfter, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
        this.retryAfter = retryAfter;
    }

    /** True for a passing problem, such as a dropped connection. */
    public boolean isRetryable() { return retryable; }

    /** How long the provider told us to stay away, or null. */
    public Duration getRetryAfter() { return retryAfter; }
}
