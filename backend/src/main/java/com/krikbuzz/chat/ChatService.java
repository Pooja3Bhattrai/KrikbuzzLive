package com.krikbuzz.chat;

import com.krikbuzz.chat.ChatViews.ChatMessageView;
import com.krikbuzz.chat.ChatViews.ChatPosted;
import com.krikbuzz.chat.ChatViews.ChatView;
import com.krikbuzz.chat.Moderator.Verdict;
import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.ratelimit.Counter;
import com.krikbuzz.ratelimit.RateLimiter;
import com.krikbuzz.realtime.Announcements;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class ChatService {
    private static final RowMapper<ChatMessageView> MESSAGE = (rs, n) -> new ChatMessageView(rs.getLong("id"),
            rs.getString("name"), rs.getString("text"), rs.getTimestamp("created_at").toInstant());

    private final JdbcClient jdbc;
    private final MatchReader matches;
    private final RateLimiter limiter;
    private final Moderator moderator;
    private final Announcements announcements;
    private final ChatProperties properties;
    private final MeterRegistry metrics;

    ChatService(JdbcClient jdbc, MatchReader matches, RateLimiter limiter, Moderator moderator,
                Announcements announcements, ChatProperties properties, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.matches = matches;
        this.limiter = limiter;
        this.moderator = moderator;
        this.announcements = announcements;
        this.properties = properties;
        this.metrics = metrics;
    }

    /**
     * Cheap checks first, the slow one last. Not @Transactional on purpose: moderation can take seconds, and an open
     * transaction would keep one of the few database connections busy meanwhile, which could delay the match itself.
     */
    public ChatMessageView post(String matchId, UUID userId, String text) {
        requireMatch(matchId);
        // Blocked messages count too. Otherwise somebody could try variations on the moderator without limit.
        limiter.take(new Counter("chat:" + userId, properties.limit()));
        String clean = text.strip();
        Verdict verdict = moderator.check(clean);
        metrics.counter("krikbuzz.chat.moderated", "by", verdict.decidedBy(),
                "result", verdict.allowed() ? "allowed" : "blocked").increment();
        if (!verdict.allowed()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "This message was blocked. Please keep the chat friendly.");
        }
        ChatMessageView saved = jdbc.sql("""
                        WITH m AS (INSERT INTO chat_messages (match_id, user_id, text, moderated_by, created_at)
                                   SELECT :match, id, :text, :by, clock_timestamp() FROM users WHERE id = :user RETURNING *)
                        SELECT m.id, u.name, m.text, m.created_at FROM m JOIN users u ON u.id = m.user_id""")
                .param("match", matchId).param("user", userId).param("text", clean).param("by", verdict.decidedBy())
                .query(MESSAGE).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "This account no longer exists"));
        announcements.send(matchId, new ChatPosted("chat", saved)); // after it is stored, so a reload shows it too
        return saved;
    }

    /** @param before only messages older than this id, or null for the newest */
    public ChatView history(String matchId, Long before, int limit) {
        requireMatch(matchId);
        List<ChatMessageView> newestFirst = jdbc.sql("""
                        SELECT m.id, u.name, m.text, m.created_at FROM chat_messages m JOIN users u ON u.id = m.user_id
                        WHERE m.match_id = :match AND m.id < :before ORDER BY m.id DESC LIMIT :limit""")
                .param("match", matchId).param("before", before == null ? Long.MAX_VALUE : before)
                .param("limit", limit + 1).query(MESSAGE).list();
        boolean hasMore = newestFirst.size() > limit;
        return new ChatView((hasMore ? newestFirst.subList(0, limit) : newestFirst).reversed(), hasMore);
    }

    private void requireMatch(String matchId) {
        matches.lastSeq(matchId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));
    }
}
