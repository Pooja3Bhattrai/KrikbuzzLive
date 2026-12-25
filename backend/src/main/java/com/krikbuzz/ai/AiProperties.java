package com.krikbuzz.ai;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. Blank apiKey switches the provider off and every feature uses its fallback. */
@Validated
@ConfigurationProperties("krikbuzz.ai")
public record AiProperties(@NotNull Vendor provider, String apiKey, String model, String baseUrl, String reasoningEffort,
                           @Min(1) int failuresBeforePause, @NotNull Duration pause) {

    /** All three accept the same request format, so switching needs configuration only. */
    public enum Vendor {
        GEMINI("https://generativelanguage.googleapis.com/v1beta/openai", "gemini-3.5-flash-lite"),
        GROQ("https://api.groq.com/openai/v1", "openai/gpt-oss-20b"),
        OPENROUTER("https://openrouter.ai/api/v1", ""); // its free models change often, so AI_MODEL is required

        private final String baseUrl;
        private final String model;

        Vendor(String baseUrl, String model) {
            this.baseUrl = baseUrl;
            this.model = model;
        }
    }

    public AiProperties {
        if (hasText(apiKey) && !hasText(model) && provider.model.isEmpty()) {
            throw new IllegalArgumentException("AI_MODEL is required for " + provider);
        }
        model = hasText(model) ? model : provider.model;
        baseUrl = hasText(baseUrl) ? baseUrl : provider.baseUrl;
    }

    public boolean enabled() { return hasText(apiKey); }

    private static boolean hasText(String s) { return s != null && !s.isBlank(); }

    /** The generated one would print the key. */
    @Override
    public String toString() { return "AiProperties[" + provider + ", " + model + ", enabled=" + enabled() + "]"; }
}
