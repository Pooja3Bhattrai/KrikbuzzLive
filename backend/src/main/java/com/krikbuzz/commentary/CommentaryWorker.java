package com.krikbuzz.commentary;

import com.krikbuzz.common.BackgroundJob;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Two threads: while one waits for the AI provider, the other keeps writing rule-based lines. */
@Component
@ConditionalOnProperty("krikbuzz.commentary.enabled")
class CommentaryWorker {
    private final BackgroundJob ai;
    private final BackgroundJob fallback;

    CommentaryWorker(CommentaryService commentary) {
        ai = new BackgroundJob("commentary-ai", commentary::writeWithAi);
        fallback = new BackgroundJob("commentary-fallback", commentary::writeFallbacks);
    }

    @Scheduled(fixedDelay = 1000)
    void onTimer() {
        ai.trigger();
        fallback.trigger();
    }

    @PreDestroy
    void stop() {
        ai.close();
        fallback.close();
    }
}
