package com.krikbuzz.prediction;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.MatchReader;
import com.krikbuzz.prediction.PredictionViews.LeaderboardRow;
import com.krikbuzz.prediction.PredictionViews.LeaderboardView;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeaderboardService {
    private record Entry(String name, int points, int scored, int exact) {
        LeaderboardRow ranked(int rank) {
            return new LeaderboardRow(rank, name, points, scored, exact);
        }
    }

    private final JdbcClient jdbc;
    private final MatchReader matches;

    public LeaderboardService(JdbcClient jdbc, MatchReader matches) {
        this.jdbc = jdbc;
        this.matches = matches;
    }

    /** @param userId the caller, or null if not signed in */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ) // page, total and own row agree
    public LeaderboardView page(String matchId, UUID userId, int page, int size) {
        if (matches.lastSeq(matchId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No such match");
        }
        long total = jdbc.sql("SELECT count(*) FROM leaderboard WHERE match_id = :match").param("match", matchId)
                .query(Long.class).single();
        LeaderboardRow you = userId == null ? null : jdbc.sql("""
                        SELECT u.name, l.points, l.scored, l.exact FROM leaderboard l JOIN users u ON u.id = l.user_id
                        WHERE l.match_id = :match AND l.user_id = :user""")
                .param("match", matchId).param("user", userId).query(Entry.class).optional()
                .map(e -> e.ranked(rankOf(matchId, e.points()))).orElse(null);
        return new LeaderboardView(rows(matchId, (long) page * size, size), page, size, total, you);
    }

    List<LeaderboardRow> top(String matchId, int count) {
        return rows(matchId, 0, count);
    }

    /**
     * Fans with equal points share a rank and the next rank is skipped: 1, 2, 2, 4.
     *
     * <p>Only the first row's rank needs a count. After that, a fan with the same points as the one above has the same
     * rank, and any other fan's rank is their position. Counting for every row made late pages take minutes.
     */
    private List<LeaderboardRow> rows(String matchId, long offset, int count) {
        // The inner query picks the page from the index; only those rows are then joined to users.
        List<Entry> entries = jdbc.sql("""
                        SELECT u.name, l.points, l.scored, l.exact
                        FROM (SELECT * FROM leaderboard WHERE match_id = :match
                              ORDER BY points DESC, user_id LIMIT :count OFFSET :offset) l
                        JOIN users u ON u.id = l.user_id ORDER BY l.points DESC, l.user_id""")
                .param("match", matchId).param("count", count).param("offset", offset)
                .query(Entry.class).list();
        List<LeaderboardRow> rows = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            int rank;
            if (i > 0) {
                LeaderboardRow above = rows.getLast();
                rank = entry.points() == above.points() ? above.rank() : Math.toIntExact(offset + i + 1);
            } else {
                rank = offset == 0 ? 1 : rankOf(matchId, entry.points());
            }
            rows.add(entry.ranked(rank));
        }
        return rows;
    }

    private int rankOf(String matchId, int points) {
        return 1 + jdbc.sql("SELECT count(*) FROM leaderboard WHERE match_id = :match AND points > :points")
                .param("match", matchId).param("points", points).query(Integer.class).single();
    }
}
