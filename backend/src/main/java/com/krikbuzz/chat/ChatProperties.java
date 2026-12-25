package com.krikbuzz.chat;

import com.krikbuzz.chat.ChatModerator.WhenAiIsAway;
import com.krikbuzz.ratelimit.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Explained in application.yml. */
@Validated
@ConfigurationProperties("krikbuzz.chat")
record ChatProperties(@NotNull @Valid Limit limit, @NotNull Duration moderationTimeout, @NotNull WhenAiIsAway whenAiIsAway) { }
