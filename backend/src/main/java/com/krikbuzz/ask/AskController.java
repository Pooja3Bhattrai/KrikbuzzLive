package com.krikbuzz.ask;

import com.krikbuzz.ratelimit.ClientKeys;
import com.krikbuzz.ratelimit.Counter;
import com.krikbuzz.ratelimit.RateLimiter;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AskController {
    public record AskRequest(@NotBlank(message = "Ask a question first")
                             @Size(max = 200, message = "Use at most 200 characters") String question) { }

    public record AskResponse(String answer) { }

    private final AskService ask;
    private final RateLimiter limiter;
    private final AskProperties properties;

    AskController(AskService ask, RateLimiter limiter, AskProperties properties) {
        this.ask = ask;
        this.limiter = limiter;
        this.properties = properties;
    }

    @Operation(summary = "Ask about this match; every number in the answer comes from stored balls")
    @PostMapping("/api/matches/{id}/ask")
    public AskResponse ask(@PathVariable String id, @Valid @RequestBody AskRequest request, HttpServletRequest http) {
        // Public like the score, but each question can cost an AI request, so it is limited per address.
        limiter.take(new Counter("ask:" + ClientKeys.hash(ClientKeys.network(http.getRemoteAddr())), properties.limit()));
        return new AskResponse(ask.answer(id, request.question()));
    }
}
