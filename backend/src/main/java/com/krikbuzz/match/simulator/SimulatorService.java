package com.krikbuzz.match.simulator;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.BallIngestionService;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import java.security.SecureRandom;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SimulatorService {
    private final MatchRepository matches;
    private final BallIngestionService ingestion;
    private final JdbcClient jdbc;
    private final SimulatorProperties properties;
    private final DeliveryGenerator generator = new DeliveryGenerator(new SecureRandom()); // thread-safe source

    public SimulatorService(MatchRepository matches, BallIngestionService ingestion, JdbcClient jdbc,
                            SimulatorProperties properties) {
        this.matches = matches;
        this.ingestion = ingestion;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /**
     * Bowls one ball if the interval has passed. Every backend instance calls this all the time, and the database
     * decides who bowls, so there is no leader to elect and no leader whose crash would stop the match.
     *
     * <p>Locking and checking are two statements on purpose. Under READ COMMITTED each statement gets a fresh
     * snapshot, so the check sees a ball that another instance committed just before we got the lock. The database
     * clock is used because clocks of different servers disagree.
     */
    @Transactional
    public boolean bowlIfDue(String matchId) {
        if (matches.tryLockById(matchId).isEmpty()) {
            return false; // another instance is writing this match right now
        }
        boolean tooSoon = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM balls b JOIN matches m ON m.id = b.match_id AND m.last_seq = b.seq
                        WHERE m.id = :id AND b.created_at > clock_timestamp() - make_interval(secs => :seconds))""")
                .param("id", matchId)
                .param("seconds", properties.interval().toMillis() / 1000.0)
                .query(Boolean.class).single();
        if (tooSoon) {
            return false;
        }
        bowl(matchId);
        return true;
    }

    /** Bowls immediately, for the admin endpoint. Each ball commits separately, like a live one. Returns the first seq. */
    public long bowlNow(String matchId, int count) {
        Match match = matches.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));
        if (!match.isSimulated()) {
            throw new ApiException(HttpStatus.CONFLICT, "Only simulated matches can be simulated");
        }
        long first = bowl(matchId);
        for (int i = 1; i < count; i++) {
            bowl(matchId);
        }
        return first;
    }

    private long bowl(String matchId) {
        return ingestion.ingest(matchId, UUID.randomUUID(), generator.next());
    }
}
