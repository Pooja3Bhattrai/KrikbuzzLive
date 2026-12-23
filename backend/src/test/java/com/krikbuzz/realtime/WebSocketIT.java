package com.krikbuzz.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.simulator.SimulatorService;
import com.krikbuzz.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Real sockets against the running server. */
@Timeout(60)
class WebSocketIT extends IntegrationTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort int port;
    @Autowired SimulatorService simulator;
    @Autowired StringRedisTemplate redis;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Fan> fans = new ArrayList<>();
    private String match;

    @BeforeEach
    void seed() {
        match = "m-" + UUID.randomUUID();
        seedMatch(match);
    }

    @AfterEach
    void disconnect() {
        fans.forEach(f -> f.socket.abort());
    }

    private class Fan implements WebSocket.Listener {
        final BlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();
        final StringBuilder partial = new StringBuilder();
        WebSocket socket;

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                try {
                    received.add(JSON.readTree(partial.toString()));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                partial.setLength(0);
            }
            ws.request(1);
            return null;
        }

        List<Long> nextSeqs(int count) throws InterruptedException {
            List<Long> seqs = new ArrayList<>();
            while (seqs.size() < count) {
                JsonNode message = received.poll(10, TimeUnit.SECONDS);
                assertThat(message).as("message after " + seqs).isNotNull();
                if (message.get("type").asText().equals("ball")) seqs.add(message.get("seq").asLong());
            }
            return seqs;
        }
    }

    private CompletableFuture<WebSocket> dial(Fan fan, String query) {
        return http.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/ws" + query), fan);
    }

    private synchronized Fan join(Long since) {
        Fan fan = new Fan();
        fan.socket = dial(fan, "?matchId=" + match + (since == null ? "" : "&since=" + since)).join();
        fans.add(fan);
        return fan;
    }

    private static List<Long> range(long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().toList();
    }

    @Test
    void liveBallMatchesTheContractAndTheRestApi() throws Exception {
        Fan fan = join(null);
        simulator.bowlNow(match, 1);
        JsonNode message = fan.received.poll(5, TimeUnit.SECONDS);
        assertThat(message.fieldNames()).toIterable().containsExactlyInAnyOrder("type", "seq", "data");
        assertThat(message.get("type").asText()).isEqualTo("ball");
        assertThat(message.get("seq").isIntegralNumber()).isTrue();
        String rest = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/matches/" + match + "/balls?since=0")).andReturn().getResponse().getContentAsString();
        assertThat(message.get("data")).isEqualTo(JSON.readTree(rest).get("balls").get(0));
    }

    @Test
    void reconnectingFanGetsMissedBallsThenLiveOnes() throws Exception {
        simulator.bowlNow(match, 100);
        Fan fan = join(98L);
        assertThat(fan.nextSeqs(2)).containsExactly(99L, 100L);
        fan.socket.abort(); // connection lost, no goodbye
        simulator.bowlNow(match, 4);

        Fan back = join(100L);
        assertThat(back.nextSeqs(4)).containsExactly(101L, 102L, 103L, 104L);
        simulator.bowlNow(match, 2);
        assertThat(back.nextSeqs(2)).containsExactly(105L, 106L);
    }

    @Test
    void fansJoiningWhileBallsAreBowledMissNothingAndSeeNoDuplicates() throws Exception {
        int balls = 300; // more than the feed keeps in memory, so both sources are used
        Thread bowler = Thread.startVirtualThread(() -> simulator.bowlNow(match, balls));
        List<Fan> joined = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            joined.add(join(0L));
            Thread.sleep(10);
        }
        bowler.join();
        for (int i = 0; i < 20; i++) joined.add(join(0L));
        for (Fan fan : joined) {
            assertThat(fan.nextSeqs(balls)).isEqualTo(range(1, balls));
            assertThat(fan.received).isEmpty();
        }
    }

    @Test
    void fansOnlyGetTheirOwnMatch() throws Exception {
        String other = "m-" + UUID.randomUUID();
        seedMatch(other);
        Fan fan = join(0L);
        simulator.bowlNow(other, 3);
        simulator.bowlNow(match, 1);
        assertThat(fan.nextSeqs(1)).containsExactly(1L);
        assertThat(fan.received.poll(1500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void aBallWithoutAnySignalStillArrives() throws Exception {
        simulator.bowlNow(match, 1);
        Fan fan = join(1L);
        // Written behind the application's back, as when another instance bowled and Redis lost the message.
        jdbc.update("""
                INSERT INTO balls (match_id, innings_number, seq, source_event_id, over_number, ball_number, delivery_type,
                    striker_id, non_striker_id, bowler_id, score_runs, score_wickets, score_legal_balls)
                SELECT match_id, innings_number, 2, gen_random_uuid(), 1, 2, 'LEGAL', striker_id, non_striker_id, bowler_id,
                    0, 0, 2 FROM balls WHERE match_id = ?""", match);
        assertThat(fan.nextSeqs(1)).containsExactly(2L);
    }

    @Test
    void newBallIsAnnouncedOnRedis() throws Exception {
        var heard = new LinkedBlockingQueue<String>();
        var connection = redis.getConnectionFactory().getConnection();
        Thread listener = Thread.startVirtualThread(() -> connection.subscribe(
                (message, pattern) -> heard.add(new String(message.getBody())), ("krikbuzz:ball:" + match).getBytes()));
        Thread.sleep(300);
        simulator.bowlNow(match, 1);
        assertThat(heard.poll(5, TimeUnit.SECONDS)).isEqualTo("1");
        listener.interrupt();
    }

    @Test
    void sinceFromTheFutureDoesNotHideRealBalls() throws Exception {
        simulator.bowlNow(match, 2);
        Fan fan = join(999_999L);
        simulator.bowlNow(match, 1);
        assertThat(fan.nextSeqs(1)).containsExactly(3L);
    }

    @Test
    void badHandshakesAreRefusedWithAnHttpStatus() {
        assertRefused("", 400);
        assertRefused("?matchId=" + match + "&since=-1", 400);
        assertRefused("?matchId=" + match + "&since=abc", 400);
        assertRefused("?matchId=nope", 404);
    }

    private void assertRefused(String query, int status) {
        assertThatThrownBy(() -> dial(new Fan(), query).join()).isInstanceOf(CompletionException.class)
                .cause().isInstanceOfSatisfying(WebSocketHandshakeException.class,
                        e -> assertThat(e.getResponse().statusCode()).isEqualTo(status));
    }

    @Test
    void fansThatDisconnectAreForgotten() throws Exception {
        Fan fan = join(null);
        assertThat(connections()).isGreaterThanOrEqualTo(1);
        fan.socket.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        double before = connections();
        while (connections() >= before && connections() > 0 && System.nanoTime() < deadline) Thread.sleep(50);
        assertThat(connections()).isLessThan(Math.max(before, 1));
    }

    @Autowired io.micrometer.core.instrument.MeterRegistry metrics;

    private double connections() {
        return metrics.get("krikbuzz.ws.connections").gauge().value();
    }
}
