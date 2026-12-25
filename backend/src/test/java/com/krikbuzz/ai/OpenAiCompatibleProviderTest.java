package com.krikbuzz.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.ai.AiProperties.Vendor;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Against a real HTTP server on this machine. */
class OpenAiCompatibleProviderTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final AtomicReference<JsonNode> body = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private HttpServer server;
    private int status = 200;
    private String answer = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\" Hello \"}}]}";
    private long stall;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            body.set(JSON.readTree(exchange.getRequestBody()));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().add("Retry-After", "7");
            byte[] bytes = answer.getBytes();
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().flush(); // headers arrive at once, the body may take its time
            try { Thread.sleep(stall); } catch (InterruptedException e) { return; }
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private AiProvider.Reply call(Duration timeout) throws AiException {
        var properties = new AiProperties(Vendor.GROQ, "secret-key", "some-model",
                "http://localhost:" + server.getAddress().getPort() + "/v1", "low", 3, Duration.ZERO);
        assertThat(properties.toString()).doesNotContain("secret-key");
        return new OpenAiCompatibleProvider(properties, JSON).complete("Be kind", "Say \"hi\"", timeout);
    }

    private AiException failure() {
        return catchThrowableOfType(AiException.class, () -> call(Duration.ofSeconds(3)));
    }

    @Test
    void sendsTheAgreedFormatAndReadsTheAnswer() throws Exception {
        assertThat(call(Duration.ofSeconds(3)).text()).isEqualTo("Hello");
        assertThat(authorization.get()).isEqualTo("Bearer secret-key");
        assertThat(body.get().get("model").asText()).isEqualTo("some-model");
        assertThat(body.get().get("reasoning_effort").asText()).isEqualTo("low");
        assertThat(body.get().at("/messages/0/role").asText()).isEqualTo("system");
        assertThat(body.get().at("/messages/1/content").asText()).isEqualTo("Say \"hi\"");
    }

    @Test
    void aStalledBodyIsAlsoATimeout() {
        stall = 3000;
        long start = System.nanoTime();
        AiException e = catchThrowableOfType(AiException.class, () -> call(Duration.ofMillis(300)));
        assertThat(e.isRetryable()).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void tellsTemporaryProblemsFromPermanentOnes() {
        status = 503;
        assertThat(failure().isRetryable()).isTrue();
        status = 401;
        assertThat(failure().isRetryable()).isFalse();
        status = 429;
        assertThat(failure().getRetryAfter()).isEqualTo(Duration.ofSeconds(7));
    }

    @Test
    void uselessAnswersAreFailures() {
        answer = "<html>";
        assertThat(failure()).isNotNull();
        answer = "{\"choices\":[]}";
        assertThat(failure()).isNotNull();
    }

    @Test
    void aRefusalByTheProvidersOwnFilterIsReported() throws Exception {
        answer = "{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{}}]}";
        assertThat(call(Duration.ofSeconds(3)).refused()).isTrue();
    }
}
