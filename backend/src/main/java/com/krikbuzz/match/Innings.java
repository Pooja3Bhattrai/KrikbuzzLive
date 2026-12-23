package com.krikbuzz.match;

import com.krikbuzz.match.scoring.Score;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Running totals plus the two batters at the crease. Updated in the same transaction as every ball insert. */
@Entity
@Table(name = "innings")
public class Innings {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String matchId;
    private int inningsNumber;
    private String battingTeam;
    private String bowlingTeam;
    private int runs;
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int wickets;
    private int legalBalls;
    private int extras;
    private Integer target;
    private String status = "LIVE";
    private Instant startedAt;
    private Instant endedAt;
    private Long strikerId;
    private Long nonStrikerId;

    protected Innings() { } // required by JPA

    Innings(String matchId, int inningsNumber, String battingTeam, String bowlingTeam, Integer target,
            Long strikerId, Long nonStrikerId, Instant startedAt) {
        this.matchId = matchId;
        this.inningsNumber = inningsNumber;
        this.battingTeam = battingTeam;
        this.bowlingTeam = bowlingTeam;
        this.target = target;
        this.strikerId = strikerId;
        this.nonStrikerId = nonStrikerId;
        this.startedAt = startedAt;
    }

    Score score() { return new Score(runs, wickets, legalBalls, extras); }

    void record(Score score, Long strikerId, Long nonStrikerId) {
        this.runs = score.runs();
        this.wickets = score.wickets();
        this.legalBalls = score.legalBalls();
        this.extras = score.extras();
        this.strikerId = strikerId;
        this.nonStrikerId = nonStrikerId;
    }

    void complete(Instant at) {
        this.status = "COMPLETED";
        this.endedAt = at;
    }

    int getInningsNumber() { return inningsNumber; }
    String getBattingTeam() { return battingTeam; }
    String getBowlingTeam() { return bowlingTeam; }
    int getRuns() { return runs; }
    Integer getTarget() { return target; }
    Long getStrikerId() { return strikerId; }
    Long getNonStrikerId() { return nonStrikerId; }
}
