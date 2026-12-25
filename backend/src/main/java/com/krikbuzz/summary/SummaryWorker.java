package com.krikbuzz.summary;

import com.krikbuzz.common.BackgroundJob;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty("krikbuzz.summaries.enabled")
class SummaryWorker {
    private final BackgroundJob job;

    SummaryWorker(SummaryService summaries) {
        job = new BackgroundJob("innings-summary", summaries::writeMissing);
    }

    @Scheduled(fixedDelay = 3000)
    void onTimer() { job.trigger(); }

    @PreDestroy
    void stop() { job.close(); }
}
