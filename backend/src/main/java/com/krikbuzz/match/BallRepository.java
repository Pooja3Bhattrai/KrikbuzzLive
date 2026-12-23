package com.krikbuzz.match;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BallRepository extends JpaRepository<Ball, Long> {
    Optional<Ball> findBySourceEventId(UUID sourceEventId);
}
