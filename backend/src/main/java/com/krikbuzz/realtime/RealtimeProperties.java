package com.krikbuzz.realtime;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. */
@Validated
@ConfigurationProperties("krikbuzz.realtime")
public record RealtimeProperties(@NotNull Duration pingInterval, @NotNull Duration pongTimeout,
                                 @NotNull Duration heartbeatInterval, @NotNull Duration sendTimeout,
                                 @NotNull Duration pollInterval, @NotNull List<String> allowedOrigins) { }
