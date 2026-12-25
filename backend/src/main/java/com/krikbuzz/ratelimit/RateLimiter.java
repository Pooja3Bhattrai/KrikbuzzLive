package com.krikbuzz.ratelimit;

import com.krikbuzz.common.RateLimitedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limits how often something may happen, counted together by all servers in Redis. Uses a sliding window: "5 in 10 seconds"
 * holds for every 10 seconds, while a counter that resets every 10 seconds would allow 10 around a reset.
 */
@Component
public class RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final String PREFIX = "krikbuzz:limit:";
    private static final RedisScript<Long> TAKE = RedisScript.of(new ClassPathResource("rate-limit.lua"), Long.class);
    private static final int LOCAL_KEYS = 10_000;

    private final StringRedisTemplate redis;
    private final LocalCounters local = new LocalCounters(LOCAL_KEYS);
    private final AtomicBoolean redisDown = new AtomicBoolean();

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** One counted attempt. Give it back if it turns out that it should not count. */
    public final class Permit {
        private final String id;
        private final List<Counter> counters;
        private final boolean shared;

        private Permit(String id, List<Counter> counters, boolean shared) {
            this.id = id;
            this.counters = counters;
            this.shared = shared;
        }

        public void giveBack() {
            if (!shared) {
                local.giveBack(id, counters);
                return;
            }
            try {
                counters.forEach(c -> redis.opsForZSet().remove(PREFIX + c.key(), id));
            } catch (DataAccessException e) {
                log.debug("Attempt stays counted until it expires: {}", e.getMessage());
            }
        }
    }

    /**
     * Counts one attempt in every counter, or refuses it and counts nothing.
     *
     * @throws RateLimitedException if any counter is full
     */
    public Permit take(Counter... wanted) {
        List<Counter> counters = List.of(wanted);
        String id = UUID.randomUUID().toString();
        boolean shared = true;
        long wait;
        try {
            wait = takeInRedis(id, counters);
            if (redisDown.compareAndSet(true, false)) {
                log.info("Rate limits are shared through Redis again");
            }
        } catch (DataAccessException e) {
            if (redisDown.compareAndSet(false, true)) { // once per outage
                log.error("Redis unavailable; every server now counts rate limits alone", e);
            }
            shared = false;
            wait = local.take(id, counters, TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
        }
        if (wait > 0) {
            throw new RateLimitedException(Duration.ofMillis(wait));
        }
        return new Permit(id, counters, shared);
    }

    private long takeInRedis(String id, List<Counter> counters) {
        List<String> args = new ArrayList<>(List.of(id));
        for (Counter c : counters) {
            args.add(Integer.toString(c.limit().max()));
            args.add(Long.toString(c.limit().window().toMillis()));
        }
        return redis.execute(TAKE, counters.stream().map(c -> PREFIX + c.key()).toList(), args.toArray());
    }
}
