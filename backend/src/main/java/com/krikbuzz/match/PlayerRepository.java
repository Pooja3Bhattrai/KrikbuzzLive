package com.krikbuzz.match;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerRepository extends JpaRepository<Player, Long> {
    List<Player> findByMatchIdAndTeamOrderByBattingOrder(String matchId, String team);
}
