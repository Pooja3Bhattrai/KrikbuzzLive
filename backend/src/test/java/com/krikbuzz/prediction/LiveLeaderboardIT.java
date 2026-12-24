package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.BallIngestionService;
import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.prediction.PredictionViews.PredictionRequest;
import com.krikbuzz.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The whole chain: over ends, predictions are scored in the background, and connected fans get the new leaderboard. */
@TestPropertySource(properties = "krikbuzz.predictions.auto-score=true")
@DirtiesContext // stops the background scorer before other tests run
class LiveLeaderboardIT extends IntegrationTest {
    @LocalServerPort int port;
    @Autowired PredictionService predictions;
    @Autowired BallIngestionService ingestion;

    @Test
    void fansSeeTheNewLeaderboardAfterAnOver() throws Exception {
        seedMatch("push");
        UUID fan = UUID.randomUUID();
        jdbc.update("INSERT INTO users VALUES (?, 'fan@example.com', 'Asha', 'hash', 'FAN', now())", fan);
        predictions.submit("push", fan, new PredictionRequest(1, 1, "6-10"));
        var received = new LinkedBlockingQueue<String>();
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=push"), new WebSocket.Listener() {
                    private final StringBuilder partial = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        partial.append(data);
                        if (last) {
                            received.add(partial.toString());
                            partial.setLength(0);
                        }
                        ws.request(1);
                        return null;
                    }
                }).join();
        for (int i = 0; i < 6; i++) ingestion.ingest("push", UUID.randomUUID(), Delivery.runs(1));

        JsonNode message;
        do {
            String text = received.poll(10, TimeUnit.SECONDS);
            assertThat(text).as("leaderboard message").isNotNull();
            message = new ObjectMapper().readTree(text);
        } while (!message.get("type").asText().equals("leaderboard"));
        assertThat(message.get("runs").asInt()).isEqualTo(6);
        assertThat(message.at("/leaderboard/0/name").asText()).isEqualTo("Asha");
        assertThat(message.at("/leaderboard/0/points").asInt()).isEqualTo(10);
        socket.abort();
    }
}
