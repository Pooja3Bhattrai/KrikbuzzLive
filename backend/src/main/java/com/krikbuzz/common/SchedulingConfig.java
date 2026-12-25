package com.krikbuzz.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Threads for @Scheduled methods. The simulator has one to itself, because a late ball breaks the 3-second promise
 * while any other timer can wait.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
    public static final String SIMULATOR = "simulatorTaskScheduler";

    @Bean(SIMULATOR)
    ThreadPoolTaskScheduler simulatorTaskScheduler() {
        return oneThread("simulator-");
    }

    /**
     * For every other timer. Spring uses the bean with exactly this name when @Scheduled does not choose one. Spring
     * Boot stops providing its own as soon as we define any scheduler, so without this one the other timers would
     * end up on the simulator's thread.
     */
    @Bean
    ThreadPoolTaskScheduler taskScheduler() {
        return oneThread("timer-");
    }

    private static ThreadPoolTaskScheduler oneThread(String name) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1); // fixedDelay plans the next run only after this one ends, so runs cannot pile up
        scheduler.setThreadNamePrefix(name);
        scheduler.setAwaitTerminationSeconds(5); // on shutdown, let the current run finish before the database pool closes
        return scheduler;
    }
}
