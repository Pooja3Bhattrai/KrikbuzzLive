package com.krikbuzz.auth;

import com.krikbuzz.ratelimit.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. */
@Validated
@ConfigurationProperties("krikbuzz.login-limit")
public record LoginLimitProperties(@NotNull @Valid Limit accountFromAddress, @NotNull @Valid Limit account,
                                   @NotNull @Valid Limit address) { }
