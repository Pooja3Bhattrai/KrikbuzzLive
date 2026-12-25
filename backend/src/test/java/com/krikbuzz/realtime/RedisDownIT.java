package com.krikbuzz.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Regression: the application used to refuse to start when Redis was unreachable. */
class RedisDownIT extends IntegrationTest {
    @LocalServerPort int port;
    @Autowired SimulatorService simulator;

    @DynamicPropertySource
    static void noRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "localhost");
        registry.add("spring.data.redis.port", () -> 1); // nothing listens here
    }

    @Test
    void failedLoginsAreStillLimited() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            statuses.add(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"ghost@example.com\",\"password\":\"wrong\"}")).andReturn().getResponse().getStatus());
        }
        assertThat(statuses).containsExactly(401, 401, 401, 401, 401, 429, 429);
    }

    @Test
    void applicationStartsAndFansStillGetLiveBalls() throws Exception {
        seedMatch("no-redis");
        var received = new LinkedBlockingQueue<String>();
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=no-redis&since=0"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        received.add(data.toString());
                        ws.request(1);
                        return null;
                    }
                }).join();
        simulator.bowlNow("no-redis", 1);
        assertThat(received.poll(5, TimeUnit.SECONDS)).startsWith("{\"type\":\"ball\",\"seq\":1,");
        socket.abort();
    }
}
