package com.krikbuzz.realtime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.krikbuzz.realtime.MatchFeed.Frame;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Timeout(10)
class FanConnectionTest {
    private static final RealtimeProperties FAST = new RealtimeProperties(Duration.ofMillis(20), Duration.ofMillis(200),
            Duration.ofMillis(30), Duration.ofSeconds(1), Duration.ofSeconds(1), List.of());

    private final WebSocketSession session = mock(WebSocketSession.class);
    private final MatchFeed.Source source = mock(MatchFeed.Source.class);

    @BeforeEach
    void openSession() throws Exception {
        var open = new AtomicBoolean(true);
        when(session.isOpen()).thenAnswer(i -> open.get());
        doAnswer(i -> {
            open.set(false);
            return null;
        }).when(session).close(any());
    }

    private void run(long since) {
        new FanConnection(session, new MatchFeed("m", source, Duration.ofSeconds(1)), since, FAST).run();
    }

    @Test
    void aFanWhoStopsAnsweringPingsIsDisconnected() throws Exception {
        when(source.after(7)).thenReturn(List.of());
        run(7);
        verify(session, atLeastOnce()).sendMessage(isA(PingMessage.class));
        verify(session, atLeastOnce()).sendMessage(argThat(m -> m instanceof TextMessage t
                && t.getPayload().equals("{\"type\":\"heartbeat\",\"seq\":7}")));
        verify(session).close(CloseStatus.SESSION_NOT_RELIABLE);
    }

    @Test
    void aDatabaseFailureClosesTheConnectionSoTheFanCanResumeElsewhere() throws Exception {
        when(source.after(0)).thenReturn(List.of(new Frame(1, "one")));
        when(source.after(1)).thenThrow(new RuntimeException("database down"));
        run(0);
        verify(session).sendMessage(new TextMessage("one"));
        verify(session).close(CloseStatus.SERVICE_OVERLOAD);
    }
}
