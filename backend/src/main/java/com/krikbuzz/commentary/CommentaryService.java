package com.krikbuzz.commentary;

import com.krikbuzz.ai.AiClient;
import com.krikbuzz.common.RateLimitedException;
import com.krikbuzz.commentary.CommentaryStore.Line;
import com.krikbuzz.ratelimit.Counter;
import com.krikbuzz.ratelimit.RateLimiter;
import com.krikbuzz.realtime.Announcements;
import com.krikbuzz.realtime.MatchSocketHandler;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Gives every ball one line. Works from the PENDING balls in the database, never from the ball's own transaction, so
 * nothing that happens here can delay a ball.
 *
 * <p>Free AI plans allow far fewer requests than there are balls. So AI writes several lines per request, only while
 * somebody is watching, and within a budget. All other balls get a rule-based line.
 */
@Service
public class CommentaryService {
    record LiveLine(long seq, String text) { }

    /** WebSocket message. */
    record CommentaryMessage(String type, List<LiveLine> data) { }

    private static final int FALLBACK_BATCH = 200;
    private static final Duration LEASE_MARGIN = Duration.ofSeconds(5);
    private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d{1,3})\\s*[:.)]\\s*(.+?)\\s*$", Pattern.MULTILINE);
    private static final String INSTRUCTIONS = """
            You write live cricket commentary. Each input line describes one ball. For each, write one lively sentence of at
            most 15 words. Answer with the same line numbers, one line per ball, like "1: Six! That is a massive hit."
            Use only what the input line says: runs added, extras, wicket. Do not mention players, shots, fielders, places,
            the crowd, earlier balls, totals or the state of the match. Use no number that is not in that line.""";

    private final CommentaryStore store;
    private final AiClient ai;
    private final RateLimiter limiter;
    private final Announcements announcements;
    private final MatchSocketHandler sockets;
    private final CommentaryProperties properties;
    private final MeterRegistry metrics;

    CommentaryService(CommentaryStore store, AiClient ai, RateLimiter limiter, Announcements announcements,
                      MatchSocketHandler sockets, CommentaryProperties properties, MeterRegistry metrics) {
        this.store = store;
        this.ai = ai;
        this.limiter = limiter;
        this.announcements = announcements;
        this.sockets = sockets;
        this.properties = properties;
        this.metrics = metrics;
    }

    /** One AI request for the newest balls, if one is allowed now. */
    void writeWithAi() {
        writeWithAi(sockets.watchedMatches());
    }

    void writeWithAi(Set<String> watched) {
        if (watched.isEmpty() || !ai.available()) {
            return;
        }
        RateLimiter.Permit permit;
        try {
            permit = limiter.take(new Counter("ai:commentary:pace", properties.aiPace()),
                    new Counter("ai:commentary:day", properties.aiDaily()));
        } catch (RateLimitedException e) {
            return; // out of budget for now
        }
        List<BallFacts> balls = store.claimFresh(watched, properties.aiWindow(),
                properties.aiTimeout().plus(LEASE_MARGIN), properties.batch());
        if (balls.isEmpty()) {
            permit.giveBack();
            return;
        }
        Map<Integer, String> answers = ask(balls);
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < balls.size(); i++) {
            BallFacts ball = balls.get(i);
            String text = answers.get(i + 1);
            boolean good = text != null && LineCheck.isTrue(text, ball);
            if (text != null) {
                metrics.counter("krikbuzz.commentary.checked", "result", good ? "accepted" : "rejected").increment();
            }
            lines.add(good ? new Line(ball, text, ai.providerName()) : fallback(ball));
        }
        publish(lines);
    }

    private Map<Integer, String> ask(List<BallFacts> balls) {
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < balls.size(); i++) {
            input.append(balls.get(i).forModel(i + 1)).append('\n');
        }
        Map<Integer, String> answers = new HashMap<>();
        ai.complete("commentary", INSTRUCTIONS, input.toString(), properties.aiTimeout())
                .ifPresent(reply -> NUMBERED.matcher(reply.text()).results()
                        .forEach(m -> answers.putIfAbsent(Integer.parseInt(m.group(1)), m.group(2))));
        return answers;
    }

    /**
     * Rule-based lines for every ball that AI will not write. With AI, that is once a ball leaves the AI window; without,
     * at once.
     */
    void writeFallbacks() {
        Duration wait = ai.available() ? properties.aiWindow() : Duration.ZERO;
        List<BallFacts> balls;
        do {
            balls = store.overdue(wait, FALLBACK_BATCH);
            if (!balls.isEmpty()) {
                publish(balls.stream().map(CommentaryService::fallback).toList());
            }
        } while (balls.size() == FALLBACK_BATCH && !Thread.currentThread().isInterrupted());
    }

    private static Line fallback(BallFacts ball) {
        return new Line(ball, LineWriter.write(ball), CommentaryStore.FALLBACK);
    }

    private void publish(List<Line> lines) {
        Set<Long> stored = new HashSet<>(store.save(lines));
        lines.stream().filter(l -> stored.contains(l.ball().id()) && l.ball().recent())
                .collect(Collectors.groupingBy(l -> l.ball().matchId(),
                        Collectors.mapping(l -> new LiveLine(l.ball().seq(), l.text()), Collectors.toList())))
                .forEach((match, live) -> announcements.send(match, new CommentaryMessage("commentary", live)));
    }
}
