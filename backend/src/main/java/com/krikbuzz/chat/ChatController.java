package com.krikbuzz.chat;

import com.krikbuzz.chat.ChatViews.ChatMessageView;
import com.krikbuzz.chat.ChatViews.ChatRequest;
import com.krikbuzz.chat.ChatViews.ChatView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}/chat")
public class ChatController {
    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @Operation(summary = "Post to the match's chat; 422 when moderation blocks it, 429 after 5 messages in 10 seconds",
            security = @SecurityRequirement(name = "bearer"))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageView post(@PathVariable String id, @AuthenticationPrincipal Jwt jwt,
                                @Valid @RequestBody ChatRequest request) {
        return chat.post(id, UUID.fromString(jwt.getSubject()), request.text());
    }

    @Operation(summary = "Chat history, oldest first; without 'before', the newest messages")
    @GetMapping
    public ChatView history(@PathVariable String id, @RequestParam(required = false) @Min(1) Long before,
                            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return chat.history(id, before, limit);
    }
}
