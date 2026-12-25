package com.krikbuzz.ratelimit;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The same rules as rate-limit.lua, in this server's memory, for while Redis is down. Weaker, because every server counts
 * alone, but far better than no limit.
 */
class LocalCounters {
    private record Attempt(String id, long at) { }

    private final int maxKeys;
    /** Forgets the key unused for longest when full, so an attacker inventing keys cannot fill the memory. */
    private final Map<String, Deque<Attempt>> attempts = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Deque<Attempt>> eldest) {
            return size() > maxKeys;
        }
    };

    LocalCounters(int maxKeys) {
        this.maxKeys = maxKeys;
    }

    /** @return 0 when allowed, otherwise how many ms to wait */
    synchronized long take(String id, List<Counter> counters, long now) {
        long wait = 0;
        for (Counter c : counters) {
            long window = c.limit().window().toMillis();
            Deque<Attempt> known = attempts.computeIfAbsent(c.key(), k -> new ArrayDeque<>());
            while (!known.isEmpty() && known.peekFirst().at() <= now - window) known.removeFirst();
            if (known.size() >= c.limit().max()) {
                wait = Math.max(wait, known.peekFirst().at() + window - now);
            }
        }
        if (wait == 0) {
            counters.forEach(c -> attempts.computeIfAbsent(c.key(), k -> new ArrayDeque<>()).addLast(new Attempt(id, now)));
        }
        return wait;
    }

    synchronized void giveBack(String id, List<Counter> counters) {
        for (Counter c : counters) {
            Deque<Attempt> known = attempts.get(c.key());
            if (known != null) known.removeIf(a -> a.id().equals(id));
        }
    }

    synchronized int size() { return attempts.size(); }
}
