package com.krikbuzz.match;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A match, and the allocator of its ball sequence. Change it only while holding its row lock.
 * Descriptive columns such as the title are not mapped; {@link MatchReader} reads them.
 */
@Entity
@Table(name = "matches")
public class Match {
    @Id
    private String id;
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int oversPerInnings;
    @Enumerated(EnumType.STRING)
    private MatchStatus status;
    private boolean simulated;
    private int currentInnings;
    private long lastSeq;

    protected Match() { } // required by JPA

    long nextSeq() { return ++lastSeq; }

    void startNextInnings() { currentInnings++; }

    void complete() { status = MatchStatus.COMPLETED; }

    public String getId() { return id; }
    public int getOversPerInnings() { return oversPerInnings; }
    public MatchStatus getStatus() { return status; }
    public boolean isSimulated() { return simulated; }
    public int getCurrentInnings() { return currentInnings; }
    public long getLastSeq() { return lastSeq; }
}
