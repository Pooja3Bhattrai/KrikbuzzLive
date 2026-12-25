package com.krikbuzz.commentary;

import com.krikbuzz.ratelimit.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. */
@Validated
@ConfigurationProperties("krikbuzz.commentary")
record CommentaryProperties(@NotNull Duration aiWindow, @NotNull Duration aiTimeout, @Min(1) int batch,
                            @NotNull @Valid Limit aiPace, @NotNull @Valid Limit aiDaily) { }
