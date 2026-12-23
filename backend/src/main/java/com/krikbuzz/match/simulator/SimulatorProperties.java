package com.krikbuzz.match.simulator;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param interval minimum time between automatic balls. Below 3 s, to leave room for the poll and the write. */
@Validated
@ConfigurationProperties("krikbuzz.simulator")
public record SimulatorProperties(boolean enabled, @NotNull Duration interval) { }
