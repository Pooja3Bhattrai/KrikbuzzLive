package com.krikbuzz.match;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InningsRepository extends JpaRepository<Innings, Long> {
    Optional<Innings> findByMatchIdAndInningsNumber(String matchId, int inningsNumber);
}
