package com.krikbuzz.realtime;

import com.krikbuzz.match.BallRecorded;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells every backend instance that a match has a new ball. The message is only "look now": instances read the ball
 * from PostgreSQL. A lost, repeated or late Redis message therefore cannot lose, repeat or reorder a ball.
 */
@Configuration
public class BallSignals {
    private static final Logger log = LoggerFactory.getLogger(BallSignals.class);
    private static final String CHANNEL_PREFIX = "krikbuzz:ball:";
    private static final Duration RETRY_INTERVAL = Duration.ofSeconds(2);

    private final MatchFeeds feeds;
    private final StringRedisTemplate redis;
    private final VirtualThreadTaskExecutor executor = new VirtualThreadTaskExecutor("ball-signal-");
    private final AtomicBoolean failing = new AtomicBoolean();

    public BallSignals(MatchFeeds feeds, StringRedisTemplate redis) {
        this.feeds = feeds;
        this.redis = redis;
    }

    @TransactionalEventListener // after commit: other instances must be able to read the ball
    void onBall(BallRecorded ball) {
        feeds.signal(ball.matchId()); // our own fans do not depend on Redis at all
        executor.execute(() -> publish(ball)); // a slow Redis must not slow down the match
    }

    private void publish(BallRecorded ball) {
        try {
            redis.convertAndSend(CHANNEL_PREFIX + ball.matchId(), Long.toString(ball.seq()));
            if (failing.compareAndSet(true, false)) {
                log.info("Redis recovered");
            }
        } catch (DataAccessException e) {
            if (failing.compareAndSet(false, true)) {
                log.error("Redis unavailable; other instances fall back to polling", e);
            }
        }
    }

    @Bean
    RedisMessageListenerContainer redisListener(RedisConnectionFactory connections, Announcements announcements) {
        var container = new RedisMessageListenerContainer() {
            @Override
            public boolean isAutoStartup() {
                return false; // see startListening
            }
        };
        container.setConnectionFactory(connections);
        container.setTaskExecutor(new VirtualThreadTaskExecutor("ball-listener-"));
        container.addMessageListener((message, pattern) -> {
            String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
            feeds.signal(channel.substring(CHANNEL_PREFIX.length()));
        }, new PatternTopic(CHANNEL_PREFIX + "*"));
        container.addMessageListener(announcements::received, new PatternTopic(Announcements.CHANNEL_PREFIX + "*"));
        return container;
    }

    /**
     * Spring would start the listener during startup and abort the whole application if Redis were down. Instead, keep
     * trying in the background. Once started, the container reconnects by itself.
     */
    @EventListener
    void startListening(ApplicationReadyEvent ready) {
        var listener = ready.getApplicationContext().getBean(RedisMessageListenerContainer.class);
        executor.execute(() -> {
            boolean failed = false;
            while (ready.getApplicationContext().isActive()) {
                try {
                    listener.start();
                    log.info("Listening for ball signals on Redis");
                    return;
                } catch (RuntimeException e) {
                    if (!failed) {
                        log.error("Cannot listen on Redis; polling until it is available", e);
                        failed = true;
                    }
                    listener.stop(); // resets it, so that the next start really tries again
                }
                try {
                    Thread.sleep(RETRY_INTERVAL);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
    }
}
