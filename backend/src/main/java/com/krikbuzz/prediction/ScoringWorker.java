package com.krikbuzz.prediction;

import com.krikbuzz.match.OverCompleted;
import com.krikbuzz.prediction.PredictionScorer.ScoredOver;
import com.krikbuzz.prediction.PredictionViews.LeaderboardMessage;
import com.krikbuzz.realtime.Announcements;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.VirtualThreadTaskExecutor;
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
    private final VirtualThreadTaskExecutor executor = new VirtualThreadTaskExecutor("prediction-scorer-");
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

    @Scheduled(fixedDelay = 1000)
    void scoreAll() {
        try {
            Optional<ScoredOver> scored = scorer.scoreNext();
            while (scored.isPresent()) {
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
