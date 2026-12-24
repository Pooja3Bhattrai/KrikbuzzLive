package com.krikbuzz.realtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Sends a message to everyone watching a match, on every server. Best effort: unlike balls, these are not replayed,
 * so use them only for things a client can also read over REST.
 */
@Component
public class Announcements {
    static final String CHANNEL_PREFIX = "krikbuzz:notice:";
    private static final Logger log = LoggerFactory.getLogger(Announcements.class);

    private final MatchFeeds feeds;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public Announcements(MatchFeeds feeds, StringRedisTemplate redis, ObjectMapper json) {
        this.feeds = feeds;
        this.redis = redis;
        this.json = json;
    }

    /** @param message serialized to JSON; must have a "type" field that clients recognise */
    public void send(String matchId, Object message) {
        String text;
        try {
            text = json.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize announcement", e);
        }
        try {
            // Our own fans also get it back through Redis, so that nobody gets it twice.
            Long servers = redis.convertAndSend(CHANNEL_PREFIX + matchId, text);
            if (servers != null && servers > 0) {
                return;
            }
        } catch (DataAccessException e) {
            log.warn("Redis unavailable; only this server's fans get the announcement: {}", e.getMessage());
        }
        feeds.announce(matchId, text);
    }

    void received(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        feeds.announce(channel.substring(CHANNEL_PREFIX.length()), new String(message.getBody(), StandardCharsets.UTF_8));
    }
}
