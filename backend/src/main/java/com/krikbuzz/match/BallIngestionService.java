package com.krikbuzz.match;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.match.scoring.Crease;
import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.Score;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The only code that writes a ball. Every producer, simulated or real, goes through here. */
@Service
public class BallIngestionService {
    private final MatchRepository matches;
    private final InningsRepository inningsRepository;
    private final PlayerRepository players;
    private final BallRepository balls;
    private final OverLock overLock;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public BallIngestionService(MatchRepository matches, InningsRepository inningsRepository, PlayerRepository players,
                                BallRepository balls, OverLock overLock, JdbcClient jdbc, Clock clock,
                                ApplicationEventPublisher events) {
        this.matches = matches;
        this.inningsRepository = inningsRepository;
        this.players = players;
        this.balls = balls;
        this.overLock = overLock;
        this.jdbc = jdbc;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Stores the ball and moves the score, crease and innings forward, all in one transaction.
     *
     * @param sourceEventId chosen by the producer; sending the same one again returns the original ball's sequence
     * @return the ball's sequence number
     */
    @Transactional
    public long ingest(String matchId, UUID sourceEventId, Delivery delivery) {
        // Held until commit. Balls of one match are written one at a time, so 102 can never become visible before 101.
        Match match = matches.lockById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such match"));

        // Checked after taking the lock, so two copies of one event cannot both get past it.
        var duplicate = balls.findBySourceEventId(sourceEventId);
        if (duplicate.isPresent()) {
            return duplicate.get().getSeq();
        }
        if (match.getStatus() != MatchStatus.LIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "This match is not live");
        }

        Innings innings = inningsRepository.findByMatchIdAndInningsNumber(matchId, match.getCurrentInnings()).orElseThrow();
        List<Player> batting = players.findByMatchIdAndTeamOrderByBattingOrder(matchId, innings.getBattingTeam());
        List<Player> bowling = players.findByMatchIdAndTeamOrderByBattingOrder(matchId, innings.getBowlingTeam());

        Score before = innings.score();
        overLock.lockForBowling(matchId, innings.getInningsNumber(), before.nextOver()); // predictions close here
        Score after = before.plus(delivery);
        Crease crease = new Crease(orderOf(batting, innings.getStrikerId()), orderOf(batting, innings.getNonStrikerId()))
                .after(delivery, after);

        Ball ball = balls.save(new Ball(innings, matchId, match.nextSeq(), sourceEventId, delivery, before, after,
                bowlerFor(bowling, before.nextOver())));
        innings.record(after, idOf(batting, crease.striker()), idOf(batting, crease.nonStriker()));

        boolean inningsOver = after.inningsOver(match.getOversPerInnings(), innings.getTarget());
        boolean sixthBall = delivery.legal() && after.legalBalls() % Score.BALLS_PER_OVER == 0;
        if (sixthBall || inningsOver) { // an innings can end in the middle of an over
            finishOver(matchId, innings.getInningsNumber(), before.nextOver());
        }
        if (inningsOver) {
            finishInnings(match, innings, bowling);
        }
        events.publishEvent(new BallRecorded(matchId, ball.getSeq())); // listeners run only after commit
        return ball.getSeq(); // match and innings are managed entities: Hibernate writes their changes at commit
    }

    private void finishOver(String matchId, int innings, int over) {
        jdbc.sql("""
                        INSERT INTO over_results (match_id, innings_number, over_number, runs)
                        SELECT match_id, innings_number, over_number, sum(total_runs) FROM balls
                        WHERE match_id = :match AND innings_number = :innings AND over_number = :over
                        GROUP BY match_id, innings_number, over_number""")
                .param("match", matchId).param("innings", innings).param("over", over).update();
        events.publishEvent(new OverCompleted(matchId, innings, over));
    }

    /**
     * Innings numbers never restart. Odd innings set a target and even innings chase it, so in a looping simulated
     * match, innings 3 is the first innings of game 2. Keys such as (match, innings, over) therefore stay unique.
     */
    private void finishInnings(Match match, Innings innings, List<Player> nextBatting) {
        innings.complete(clock.instant());
        boolean firstOfGame = innings.getInningsNumber() % 2 == 1;
        if (!firstOfGame && !match.isSimulated()) {
            match.complete();
            return;
        }
        match.startNextInnings();
        inningsRepository.save(new Innings(match.getId(), match.getCurrentInnings(),
                innings.getBowlingTeam(), innings.getBattingTeam(), firstOfGame ? innings.getRuns() + 1 : null,
                idOf(nextBatting, Crease.OPENERS.striker()), idOf(nextBatting, Crease.OPENERS.nonStriker()),
                clock.instant()));
    }

    /** Bowlers take turns, so nobody bowls two overs in a row. */
    private static Long bowlerFor(List<Player> team, int over) {
        List<Player> bowlers = team.stream().filter(Player::isBowler).toList();
        return bowlers.get((over - 1) % bowlers.size()).getId();
    }

    private static int orderOf(List<Player> team, Long id) {
        return team.stream().filter(p -> p.getId().equals(id)).findFirst().orElseThrow().getBattingOrder();
    }

    private static Long idOf(List<Player> team, int battingOrder) {
        return team.get(battingOrder - 1).getId();
    }
}
