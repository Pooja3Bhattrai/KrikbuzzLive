package com.krikbuzz.match;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MatchRepository extends JpaRepository<Match, String> {

    /**
     * Waits for any other writer of this match, then blocks the next one until commit.
     *
     * <p>NO KEY matters. Saving a prediction or chat message takes a light lock on the match row, because of its foreign
     * key. Plain FOR UPDATE (what JPA's PESSIMISTIC_WRITE uses here) conflicts with that lock, so busy fans would hold
     * up the match. FOR NO KEY UPDATE only conflicts with other writers.
     */
    @Query(value = "SELECT * FROM matches WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
    Optional<Match> lockById(String id);

    /** The same lock without waiting: empty at once if another writer has the match. */
    @Query(value = "SELECT * FROM matches WHERE id = :id FOR NO KEY UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<Match> tryLockById(String id);

    @Query("select m.id from Match m where m.simulated = true and m.status = com.krikbuzz.match.MatchStatus.LIVE")
    List<String> findLiveSimulatedIds();
}
