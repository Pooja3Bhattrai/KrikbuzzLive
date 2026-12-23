package com.krikbuzz.match;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface MatchRepository extends JpaRepository<Match, String> {

    /** SELECT ... FOR UPDATE: waits for any other writer of this match, then blocks the next one until commit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id = :id")
    Optional<Match> lockById(String id);

    /** FOR UPDATE SKIP LOCKED (that is what -2 means): empty at once if another writer has the match. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select m from Match m where m.id = :id")
    Optional<Match> tryLockById(String id);

    @Query("select m.id from Match m where m.simulated = true and m.status = com.krikbuzz.match.MatchStatus.LIVE")
    List<String> findLiveSimulatedIds();
}
