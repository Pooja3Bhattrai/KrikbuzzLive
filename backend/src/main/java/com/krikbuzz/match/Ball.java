package com.krikbuzz.match;

import com.krikbuzz.match.scoring.Delivery;
import com.krikbuzz.match.scoring.DeliveryType;
import com.krikbuzz.match.scoring.Dismissal;
import com.krikbuzz.match.scoring.Score;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Write side of a delivery: inserted once and never updated. Reads go through {@link MatchReader}. */
@Entity
@Immutable
@Table(name = "balls")
public class Ball {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String matchId;
    private int inningsNumber;
    private long seq;
    private UUID sourceEventId;
    private int overNumber;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int ballNumber;
    @Enumerated(EnumType.STRING) private DeliveryType deliveryType;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int batterRuns;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int wideRuns;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int noBallRuns;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int byeRuns;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int legByeRuns;
    private Long strikerId;
    private Long nonStrikerId;
    private Long bowlerId;
    @Enumerated(EnumType.STRING) @Column(name = "dismissal_type") private Dismissal dismissal;
    private Long dismissedPlayerId;
    private int scoreRuns;
    @JdbcTypeCode(SqlTypes.SMALLINT) private int scoreWickets;
    private int scoreLegalBalls;

    protected Ball() { } // required by JPA

    Ball(Innings innings, String matchId, long seq, UUID sourceEventId, Delivery d, Score before, Score after, Long bowlerId) {
        this.matchId = matchId;
        this.inningsNumber = innings.getInningsNumber();
        this.seq = seq;
        this.sourceEventId = sourceEventId;
        this.overNumber = before.nextOver();
        this.ballNumber = before.nextBall();
        this.deliveryType = d.type();
        this.batterRuns = d.batterRuns();
        this.wideRuns = d.wideRuns();
        this.noBallRuns = d.noBallRuns();
        this.byeRuns = d.byeRuns();
        this.legByeRuns = d.legByeRuns();
        this.strikerId = innings.getStrikerId();
        this.nonStrikerId = innings.getNonStrikerId();
        this.bowlerId = bowlerId;
        this.dismissal = d.dismissal();
        this.dismissedPlayerId = d.dismissal() == null ? null : d.nonStrikerOut() ? nonStrikerId : strikerId;
        this.scoreRuns = after.runs();
        this.scoreWickets = after.wickets();
        this.scoreLegalBalls = after.legalBalls();
    }

    public long getSeq() { return seq; }
}
