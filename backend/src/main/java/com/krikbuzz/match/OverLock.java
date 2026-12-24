package com.krikbuzz.match;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Settles the race between "the over starts" and "a fan predicts that over".
 *
 * <p>Any number of fans can hold an over open together, but bowling in it needs the lock alone. PostgreSQL queues these
 * locks fairly, so a stream of predictions cannot keep the bowler waiting. Overs use different keys, so predicting
 * over 6 never touches a ball in over 5. Both locks last until the transaction ends.
 */
@Component
public class OverLock {
    private final JdbcClient jdbc;

    public OverLock(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Waits for predictions already being saved, then keeps new ones out until this ball is committed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForBowling(String matchId, int innings, int over) {
        lock("pg_advisory_xact_lock", matchId, innings, over);
    }

    /** Waits for a ball already being saved in this over, then holds the next one back until this transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForPredicting(String matchId, int innings, int over) {
        lock("pg_advisory_xact_lock_shared", matchId, innings, over);
    }

    private void lock(String function, String matchId, int innings, int over) {
        jdbc.sql("SELECT " + function + "(hashtextextended(:key, 0))")
                .param("key", "over:" + matchId + ":" + innings + ":" + over)
                .query(row -> { });
    }
}
