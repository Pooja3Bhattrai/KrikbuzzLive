package com.krikbuzz.common;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Repeated work on a thread of its own, so that slow work never holds up a timer or another job. While it runs, at most
 * one more run is remembered: that one will also find whatever arrived in the meantime.
 */
public final class BackgroundJob implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(BackgroundJob.class);

    private final String name;
    private final Runnable work;
    private final ExecutorService executor;
    private boolean failing; // used only by the job's thread

    public BackgroundJob(String name, Runnable work) {
        this.name = name;
        this.work = work;
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1),
                Thread.ofPlatform().name(name).factory(), new ThreadPoolExecutor.DiscardPolicy());
    }

    /** Returns at once. */
    public void trigger() {
        executor.execute(this::run);
    }

    private void run() {
        try {
            work.run();
            if (failing) {
                log.info("{} recovered", name);
                failing = false;
            }
        } catch (RuntimeException e) {
            if (!failing && !executor.isShutdown()) { // once per outage; the next trigger tries again
                log.error("{} failed; will keep retrying", name, e);
                failing = true;
            }
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
