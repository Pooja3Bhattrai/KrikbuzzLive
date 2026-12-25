package com.krikbuzz.ratelimit;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;

/** At most {@code max} attempts in any period as long as {@code window}. */
public record Limit(@Min(1) int max, @NotNull Duration window) { }
