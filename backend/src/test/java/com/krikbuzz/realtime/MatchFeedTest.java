package com.krikbuzz.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.realtime.MatchFeed.Frame;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class MatchFeedTest {
    /** Stands in for the balls table. */
    private static class FakeTable implements MatchFeed.Source {
        final AtomicLong lastSeq = new AtomicLong();
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public List<Frame> after(long seq) {
            reads.incrementAndGet();
            return LongStream.rangeClosed(seq + 1, Math.min(seq + 500, lastSeq.get()))
                    .mapToObj(s -> new Frame(s, "ball " + s)).toList();
        }

        @Override
        public List<Frame> latest(int count) {
            return after(Math.max(0, lastSeq.get() - count));
        }
    }

    private final FakeTable table = new FakeTable();
    private final MatchFeed feed = new MatchFeed("m", table, Duration.ofSeconds(1));

    private static List<Long> seqs(List<Frame> frames) {
        return frames.stream().map(Frame::seq).toList();
    }

    @Test
    void aFanWhoIsNearlyUpToDateIsServedFromMemory() {
        table.lastSeq.set(1000);
        feed.refresh();
        int reads = table.reads.get();
        assertThat(seqs(feed.after(997))).containsExactly(998L, 999L, 1000L);
        assertThat(feed.after(1000)).isEmpty();
        assertThat(feed.after(744)).hasSize(MatchFeed.KEPT_IN_MEMORY); // the oldest position still in memory
        assertThat(table.reads.get()).isEqualTo(reads);
    }

    @Test
    void aFanFurtherBehindIsServedFromTheTableWithoutAGap() {
        table.lastSeq.set(1000);
        feed.refresh();
        assertThat(feed.after(743).getFirst().seq()).isEqualTo(744);
        assertThat(feed.after(0).getFirst().seq()).isEqualTo(1);
    }

    @Test
    void oneRefreshPicksUpEveryBallWhoseSignalWasLost() {
        feed.refresh();
        table.lastSeq.set(1);
        feed.refresh();
        table.lastSeq.set(5);
        feed.refresh();
        assertThat(seqs(feed.after(0))).containsExactly(1L, 2L, 3L, 4L, 5L);
    }

    @Test
    void waitingEndsWhenABallArrivesAndDoesNotStartIfOneIsAlreadyThere() throws Exception {
        table.lastSeq.set(1);
        feed.refresh();
        long start = System.nanoTime();
        feed.awaitAfter(0, 0, Duration.ofSeconds(10)); // ball 1 is already there
        var ball2 = Thread.startVirtualThread(() -> {
            table.lastSeq.set(2);
            feed.refresh();
        });
        feed.awaitAfter(1, 0, Duration.ofSeconds(10));
        ball2.join();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void noticesReachWaitingFansOnceAndOldOnesAreDropped() throws Exception {
        var announcer = Thread.startVirtualThread(() -> feed.announce("hello"));
        feed.awaitAfter(0, 0, Duration.ofSeconds(10));
        announcer.join();
        assertThat(feed.noticesAfter(0)).containsExactly(new MatchFeed.Notice(1, "hello"));
        assertThat(feed.noticesAfter(1)).isEmpty();
        for (int i = 0; i < 100; i++) feed.announce("n" + i);
        assertThat(feed.noticesAfter(0)).hasSize(MatchFeed.NOTICES_KEPT);
        assertThat(feed.lastNotice()).isEqualTo(101);
    }
}
