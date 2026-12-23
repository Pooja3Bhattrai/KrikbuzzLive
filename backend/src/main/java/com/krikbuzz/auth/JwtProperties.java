package com.krikbuzz.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Validated at startup: the application refuses to boot with a missing or weak signing key. */
@Validated
@ConfigurationProperties("krikbuzz.jwt")
public record JwtProperties(
        @NotNull @Size(min = 32, message = "JWT_SECRET must be at least 32 characters") String secret,
        @NotBlank String issuer,
        @NotNull Duration ttl) {

    @Override
    public String toString() { // never print the secret
        return "JwtProperties[issuer=" + issuer + ", ttl=" + ttl + "]";
    }
}
