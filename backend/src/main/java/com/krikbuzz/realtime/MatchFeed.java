package com.krikbuzz.realtime;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One match's balls, as this backend instance knows them: an ordered log that connections read at their own pace.
 *
 * <p>One thread copies new balls from PostgreSQL into memory. It runs when signalled and also every poll interval,
 * so a lost signal delays a ball but never loses it. Each ball is read and turned into JSON once per instance,
 * however many fans are watching.
 */
class MatchFeed implements Runnable {
    /** A ball ready to send. */
    record Frame(long seq, String json) { }

    /** A message that is only useful now, such as a new leaderboard. Its index counts from 1 on this server. */
    record Notice(long index, String json) { }

    /** Loads frames in seq order. */
    interface Source {
        List<Frame> after(long seq);

        List<Frame> latest(int count);
    }

    static final int KEPT_IN_MEMORY = 256;
    static final int NOTICES_KEPT = 64;
    private static final Logger log = LoggerFactory.getLogger(MatchFeed.class);

    private final String matchId;
    private final Source source;
    private final Duration pollInterval;
    private final Semaphore signal = new Semaphore(0);
    // Not synchronized: on Java 21 a virtual thread waiting inside synchronized also blocks the OS thread under it.
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition grown = lock.newCondition();
    /** The newest balls, with consecutive seq numbers. Replaced and never modified, so readers need no lock. */
    private volatile List<Frame> recent = List.of();

    /** The newest notices. Unlike balls they are not stored, so a fan who falls far behind misses the oldest. */
    private volatile List<Notice> notices = List.of();

    MatchFeed(String matchId, Source source, Duration pollInterval) {
        this.matchId = matchId;
        this.source = source;
        this.pollInterval = pollInterval;
    }

    /** Says that there may be new balls. Cheap, and harmless if there are none. */
    void signal() {
        signal.release();
    }

    @Override
    public void run() {
        boolean failing = false;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                refresh();
                if (failing) {
                    log.info("Feed for match {} recovered", matchId);
                    failing = false;
                }
            } catch (RuntimeException e) {
                if (!failing) {
                    log.error("Feed for match {} cannot read balls; will keep retrying", matchId, e);
                    failing = true;
                }
            }
            try {
                signal.tryAcquire(pollInterval.toMillis(), TimeUnit.MILLISECONDS);
                signal.drainPermits(); // many signals, one read
            } catch (InterruptedException e) {
                return; // shutting down
            }
        }
    }

    /** Called only by the feed's own thread, and by tests. */
    void refresh() {
        List<Frame> known = recent;
        List<Frame> fresh = known.isEmpty() ? source.latest(KEPT_IN_MEMORY) : source.after(known.getLast().seq());
        if (fresh.isEmpty()) {
            return;
        }
        List<Frame> all = Stream.concat(known.stream(), fresh.stream()).toList();
        recent = List.copyOf(all.subList(Math.max(0, all.size() - KEPT_IN_MEMORY), all.size()));
        wakeFans();
    }

    private void wakeFans() {
        lock.lock();
        try {
            grown.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Passes a message to every fan connected to this server. */
    void announce(String json) {
        lock.lock(); // several threads may announce at once
        try {
            List<Notice> all = new ArrayList<>(notices);
            all.add(new Notice(lastNotice() + 1, json));
            notices = List.copyOf(all.subList(Math.max(0, all.size() - NOTICES_KEPT), all.size()));
            grown.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Where a new fan starts: they get later notices, not old ones. */
    long lastNotice() {
        List<Notice> known = notices;
        return known.isEmpty() ? 0 : known.getLast().index();
    }

    List<Notice> noticesAfter(long index) {
        return notices.stream().filter(n -> n.index() > index).toList();
    }

    /**
     * The next balls after a position, oldest first. Comes from memory for anyone nearly up to date and from
     * PostgreSQL for anyone further behind. May return only the first part; call again from the last seq received.
     */
    List<Frame> after(long seq) {
        List<Frame> known = recent;
        if (known.isEmpty() || seq < known.getFirst().seq() - 1) {
            return source.after(seq);
        }
        long index = seq - known.getFirst().seq() + 1; // valid because seq numbers have no holes
        return index >= known.size() ? List.of() : known.subList((int) index, known.size());
    }

    /** Waits until there is a ball after {@code seq} or a notice after {@code notice}, or the time is up. */
    void awaitAfter(long seq, long notice, Duration timeout) throws InterruptedException {
        long nanos = timeout.toNanos();
        lock.lock();
        try {
            // Checked while holding the lock, so news that arrives just before the wait still wakes us.
            while (nanos > 0 && lastNotice() <= notice && (recent.isEmpty() || recent.getLast().seq() <= seq)) {
                nanos = grown.awaitNanos(nanos);
            }
        } finally {
            lock.unlock();
        }
    }
}
