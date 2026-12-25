package com.krikbuzz.prediction;

import com.krikbuzz.match.OverCompleted;
import com.krikbuzz.prediction.PredictionScorer.ScoredOver;
import com.krikbuzz.prediction.PredictionViews.LeaderboardMessage;
import com.krikbuzz.realtime.Announcements;
import jakarta.annotation.PreDestroy;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs the scorer outside the ball's transaction, so a million predictions cannot delay the next ball. The event makes it
 * fast; the timer makes it certain, because it also finds overs whose server crashed before scoring them.
 */
@Component
@ConditionalOnProperty("krikbuzz.predictions.auto-score")
public class ScoringWorker {
    private static final Logger log = LoggerFactory.getLogger(ScoringWorker.class);
    private static final int TOP = 10;

    private final PredictionScorer scorer;
    private final LeaderboardService leaderboard;
    private final Announcements announcements;
    /**
     * One thread, so scoring uses at most one database connection per server. The queue holds one more run and drops
     * the rest: a run scores every waiting over, so the queued one will also cover whatever was dropped.
     */
    private final ExecutorService executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1),
            Thread.ofPlatform().name("prediction-scorer").factory(), new ThreadPoolExecutor.DiscardPolicy());
    private final AtomicBoolean failing = new AtomicBoolean();

    public ScoringWorker(PredictionScorer scorer, LeaderboardService leaderboard, Announcements announcements) {
        this.scorer = scorer;
        this.leaderboard = leaderboard;
        this.announcements = announcements;
    }

    @TransactionalEventListener
    void onOverCompleted(OverCompleted over) {
        executor.execute(this::scoreAll);
    }

    /** Only hands the work over. The timer's thread must stay free for other timers. */
    @Scheduled(fixedDelay = 1000)
    void onTimer() {
        executor.execute(this::scoreAll);
    }

    /** An over that is half scored at shutdown rolls back, and any server scores it later. */
    @PreDestroy
    void stop() throws InterruptedException {
        executor.shutdownNow(); // interrupts, which ends the loop in scoreAll
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            log.warn("Stopping in the middle of scoring an over; it will be scored again after a restart");
        }
    }

    private void scoreAll() {
        try {
            Optional<ScoredOver> scored = scorer.scoreNext();
            while (scored.isPresent() && !Thread.currentThread().isInterrupted()) {
                ScoredOver over = scored.get();
                announcements.send(over.matchId(), new LeaderboardMessage("leaderboard", over.innings(), over.over(),
                        over.runs(), leaderboard.top(over.matchId(), TOP)));
                scored = scorer.scoreNext();
            }
            if (failing.compareAndSet(true, false)) {
                log.info("Prediction scoring recovered");
            }
        } catch (RuntimeException e) {
            if (failing.compareAndSet(false, true)) { // once per outage; the timer keeps trying
                log.error("Cannot score predictions; will keep retrying", e);
            }
        }
    }
}
