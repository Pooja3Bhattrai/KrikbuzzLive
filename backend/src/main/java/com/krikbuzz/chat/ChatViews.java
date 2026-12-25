package com.krikbuzz.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** JSON shapes of the chat endpoints and messages. */
public final class ChatViews {
    private ChatViews() { }

    public record ChatRequest(@NotBlank(message = "Write a message first")
                              @Size(max = 300, message = "Use at most 300 characters") String text) { }

    /** The name only: a fan's email or account id is nobody else's business. */
    public record ChatMessageView(long id, String name, String text, Instant timestamp) { }

    /** @param messages oldest first
     *  @param hasMore older messages exist; ask again with before = the first id */
    public record ChatView(List<ChatMessageView> messages, boolean hasMore) { }

    /** WebSocket message. */
    record ChatPosted(String type, ChatMessageView data) { }
}
