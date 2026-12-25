package com.krikbuzz.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The "chat completions" format, which Gemini, Groq and OpenRouter all accept. */
class OpenAiCompatibleProvider implements AiProvider {
    private static final Duration DEFAULT_WAIT = Duration.ofMinutes(1);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final AiProperties properties;
    private final ObjectMapper json;

    OpenAiCompatibleProvider(AiProperties properties, ObjectMapper json) {
        this.properties = properties;
        this.json = json;
    }

    @Override
    public String name() { return properties.provider().name().toLowerCase(); }

    @Override
    public Reply complete(String instructions, String input, Duration timeout) throws AiException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(properties.baseUrl() + "/chat/completions"))
                .header("Authorization", "Bearer " + properties.apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body(instructions, input)))
                .build();
        // get(timeout) covers the whole exchange. HttpRequest.timeout stops counting once the headers have arrived.
        CompletableFuture<HttpResponse<String>> call = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return read(call.get(timeout.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            throw new AiException("no answer within " + timeout.toMillis() + " ms", false, null, e);
        } catch (ExecutionException e) {
            throw new AiException("connection failed: " + e.getCause(), true, null, e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("interrupted", false, null, e);
        } finally {
            call.cancel(true);
        }
    }

    private String body(String instructions, String input) {
        ObjectNode body = json.createObjectNode().put("model", properties.model()).put("temperature", 0.6);
        if (properties.reasoningEffort() != null && !properties.reasoningEffort().isBlank()) {
            body.put("reasoning_effort", properties.reasoningEffort());
        }
        body.putArray("messages")
                .add(json.createObjectNode().put("role", "system").put("content", instructions))
                .add(json.createObjectNode().put("role", "user").put("content", input));
        return body.toString();
    }

    private Reply read(HttpResponse<String> response) throws AiException {
        int status = response.statusCode();
        if (status != 200) { // the body is not logged: some services repeat the input in it
            throw new AiException("HTTP " + status, status >= 500, status == 429 ? retryAfter(response) : null, null);
        }
        try {
            JsonNode choice = json.readTree(response.body()).path("choices").path(0);
            if (choice.path("finish_reason").asText().equals("content_filter")) {
                return new Reply("", true);
            }
            String text = choice.path("message").path("content").asText("").strip();
            if (text.isEmpty()) {
                throw new AiException("empty answer", false, null, null);
            }
            return new Reply(text, false);
        } catch (JsonProcessingException e) {
            throw new AiException("answer is not JSON", false, null, e);
        }
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        return response.headers().firstValue("retry-after").filter(v -> v.matches("\\d{1,6}"))
                .map(v -> Duration.ofSeconds(Long.parseLong(v))).orElse(DEFAULT_WAIT);
    }
}
