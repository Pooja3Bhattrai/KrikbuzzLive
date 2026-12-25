package com.krikbuzz.ask;

import com.krikbuzz.ratelimit.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. */
@Validated
@ConfigurationProperties("krikbuzz.ask")
record AskProperties(@NotNull @Valid Limit limit, @NotNull Duration aiTimeout) { }
