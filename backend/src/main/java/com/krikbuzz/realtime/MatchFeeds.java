package com.krikbuzz.realtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.match.MatchViews.BallView;
import com.krikbuzz.realtime.MatchFeed.Frame;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Component;

/** This instance's feeds, one per match that somebody has watched. */
@Component
public class MatchFeeds {
    private static final int PAGE = 500;

    /** Wire format required by the API contract. */
    private record BallMessage(String type, long seq, BallView data) { }

    private final ConcurrentHashMap<String, MatchFeed> feeds = new ConcurrentHashMap<>();
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final MatchReader reader;
    private final ObjectMapper json;
    private final RealtimeProperties properties;

    public MatchFeeds(MatchReader reader, ObjectMapper json, RealtimeProperties properties) {
        this.reader = reader;
        this.json = json;
        this.properties = properties;
    }

    /** Call only for a match that exists; otherwise made-up ids would create feeds without limit. */
    MatchFeed open(String matchId) {
        return feeds.computeIfAbsent(matchId, id -> {
            MatchFeed feed = new MatchFeed(id, new DatabaseSource(id), properties.pollInterval());
            threads.execute(feed);
            return feed;
        });
    }

    void signal(String matchId) {
        MatchFeed feed = feeds.get(matchId);
        if (feed != null) { // nobody is watching this match here
            feed.signal();
        }
    }

    void announce(String matchId, String json) {
        MatchFeed feed = feeds.get(matchId);
        if (feed != null) {
            feed.announce(json);
        }
    }

    @PreDestroy
    void stop() {
        threads.shutdownNow();
    }

    private class DatabaseSource implements MatchFeed.Source {
        private final String matchId;

        DatabaseSource(String matchId) {
            this.matchId = matchId;
        }

        @Override
        public List<Frame> after(long seq) {
            return frames(reader.balls(matchId, seq, PAGE).balls());
        }

        @Override
        public List<Frame> latest(int count) {
            return frames(reader.balls(matchId, null, count).balls());
        }

        private List<Frame> frames(List<BallView> balls) {
            return balls.stream().map(this::frame).toList();
        }

        private Frame frame(BallView ball) {
            try {
                return new Frame(ball.seq(), json.writeValueAsString(new BallMessage("ball", ball.seq(), ball)));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Cannot serialize ball " + ball.seq(), e);
            }
        }
    }
}
