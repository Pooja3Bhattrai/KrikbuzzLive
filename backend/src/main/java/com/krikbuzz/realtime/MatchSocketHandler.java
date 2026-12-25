package com.krikbuzz.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

/** Connection lifecycle: starts a FanConnection when a socket opens and stops it when the socket closes. */
@Component
public class MatchSocketHandler extends AbstractWebSocketHandler {
    private record Running(String matchId, FanConnection connection, Future<?> task) { }

    private static final int MAX_INBOUND_BYTES = 1024; // fans only listen
    /** Tomcat's setting for how long one blocking send may take. */
    private static final String TOMCAT_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";

    private final ConcurrentHashMap<String, Running> connections = new ConcurrentHashMap<>();
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final MatchFeeds feeds;
    private final RealtimeProperties properties;

    public MatchSocketHandler(MatchFeeds feeds, RealtimeProperties properties, MeterRegistry metrics) {
        this.feeds = feeds;
        this.properties = properties;
        metrics.gaugeMapSize("krikbuzz.ws.connections", Tags.empty(), connections);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(MAX_INBOUND_BYTES);
        session.setBinaryMessageSizeLimit(MAX_INBOUND_BYTES);
        if (session instanceof StandardWebSocketSession standard) {
            standard.getNativeSession().getUserProperties().put(TOMCAT_SEND_TIMEOUT, properties.sendTimeout().toMillis());
        }
        String matchId = (String) session.getAttributes().get(MatchHandshake.MATCH_ID);
        long since = (Long) session.getAttributes().get(MatchHandshake.SINCE);
        var connection = new FanConnection(session, feeds.open(matchId), since, properties);
        // compute() makes "start and register" one step, so a very early close still finds the entry.
        connections.compute(session.getId(), (id, none) -> new Running(matchId, connection, threads.submit(connection)));
    }

    @Override
    protected void handlePongMessage(WebSocketSession session, PongMessage message) {
        Running running = connections.get(session.getId());
        if (running != null) {
            running.connection().pongReceived();
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Running running = connections.remove(session.getId());
        if (running != null) {
            running.task().cancel(true); // wakes the thread if it is waiting for a ball
        }
    }

    /** Matches that somebody connected to this server is watching. */
    public Set<String> watchedMatches() {
        return connections.values().stream().map(Running::matchId).collect(Collectors.toSet());
    }

    /** Tells fans to reconnect, which takes them to another instance, instead of letting them time out. */
    @EventListener(ContextClosedEvent.class)
    void stop() {
        connections.values().forEach(c -> c.connection().close(CloseStatus.SERVICE_RESTARTED));
        threads.shutdownNow();
    }
}
