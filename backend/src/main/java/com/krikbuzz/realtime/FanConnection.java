package com.krikbuzz.realtime;

import com.krikbuzz.realtime.MatchFeed.Frame;
import com.krikbuzz.realtime.MatchFeed.Notice;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * One fan's connection. Its own virtual thread repeats one step: send everything after my cursor, then wait.
 *
 * <p>A reconnecting fan is simply one whose cursor starts further back. There is no separate replay mode and so no
 * switch from replay to live in which a ball could be lost, repeated or sent out of order. A slow fan falls behind
 * without delaying others or using more memory, because the backlog is the shared feed and not a private queue.
 */
class FanConnection implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(FanConnection.class);

    private final WebSocketSession session;
    private final MatchFeed feed;
    private final RealtimeProperties properties;
    private long cursor;
    private long noticeCursor;
    private long lastPing = System.nanoTime();
    private long lastText = System.nanoTime();
    private volatile long lastPong = System.nanoTime(); // written by the container's thread

    /** @param since the last seq the fan already has */
    FanConnection(WebSocketSession session, MatchFeed feed, long since, RealtimeProperties properties) {
        this.session = session;
        this.feed = feed;
        this.cursor = since;
        this.noticeCursor = feed.lastNotice();
        this.properties = properties;
    }

    void pongReceived() {
        lastPong = System.nanoTime();
    }

    /** The only code that sends on this session, so messages cannot overlap or overtake each other. */
    @Override
    public void run() {
        try {
            while (session.isOpen()) {
                List<Frame> frames = feed.after(cursor);
                for (Frame frame : frames) {
                    sendText(frame.json());
                    cursor = frame.seq(); // moves only after a successful send
                }
                List<Notice> notices = feed.noticesAfter(noticeCursor);
                for (Notice notice : notices) {
                    sendText(notice.json());
                    noticeCursor = notice.index();
                }
                if (!keepAlive()) {
                    close(CloseStatus.SESSION_NOT_RELIABLE);
                    return;
                }
                if (frames.isEmpty() && notices.isEmpty()) {
                    feed.awaitAfter(cursor, noticeCursor, properties.heartbeatInterval());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // connection closed or server stopping
        } catch (IOException | IllegalStateException e) {
            log.debug("Fan {} went away: {}", session.getId(), e.toString());
            close(CloseStatus.SESSION_NOT_RELIABLE);
        } catch (RuntimeException e) {
            // Most likely the database is down. The fan reconnects with its last seq and misses nothing.
            log.warn("Closing fan {}: cannot read balls", session.getId(), e);
            close(CloseStatus.SERVICE_OVERLOAD);
        }
    }

    private boolean keepAlive() throws IOException {
        long now = System.nanoTime();
        if (now - lastPong > properties.pongTimeout().toNanos()) {
            return false;
        }
        if (now - lastPing >= properties.pingInterval().toNanos()) {
            session.sendMessage(new PingMessage());
            lastPing = now;
        }
        if (now - lastText >= properties.heartbeatInterval().toNanos()) {
            sendText("{\"type\":\"heartbeat\",\"seq\":" + cursor + "}");
        }
        return true;
    }

    private void sendText(String text) throws IOException {
        session.sendMessage(new TextMessage(text));
        lastText = System.nanoTime();
    }

    void close(CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException | IllegalStateException e) {
            log.debug("Fan {} was already gone: {}", session.getId(), e.toString());
        }
    }
}
