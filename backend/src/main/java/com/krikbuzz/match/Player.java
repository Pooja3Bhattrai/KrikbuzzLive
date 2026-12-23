package com.krikbuzz.match;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "players")
public class Player {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String matchId;
    private String team;
    private String name;
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private int battingOrder;
    private boolean bowler;

    protected Player() { } // required by JPA

    public Long getId() { return id; }
    public int getBattingOrder() { return battingOrder; }
    public boolean isBowler() { return bowler; }
}
