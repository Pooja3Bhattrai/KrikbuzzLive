CREATE TABLE matches (
    id                VARCHAR(64)  PRIMARY KEY,          -- readable, e.g. 'demo'
    title             VARCHAR(120) NOT NULL,
    venue             VARCHAR(120) NOT NULL,
    team_a            VARCHAR(60)  NOT NULL,
    team_b            VARCHAR(60)  NOT NULL,
    overs_per_innings SMALLINT     NOT NULL,
    status            VARCHAR(12)  NOT NULL,
    simulated         BOOLEAN      NOT NULL,             -- keeps demo data distinguishable from real data
    current_innings   INTEGER      NOT NULL DEFAULT 1,
    -- Sequence allocator. Incremented while holding this row's lock, so commit order equals seq order.
    last_seq          BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_matches_status CHECK (status IN ('UPCOMING', 'LIVE', 'COMPLETED')),
    CONSTRAINT ck_matches_overs CHECK (overs_per_innings BETWEEN 1 AND 50),
    CONSTRAINT ck_matches_last_seq CHECK (last_seq >= 0),
    CONSTRAINT ck_matches_teams CHECK (team_a <> team_b)
);

CREATE TABLE players (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    match_id      VARCHAR(64) NOT NULL REFERENCES matches (id),
    team          VARCHAR(60) NOT NULL,
    name          VARCHAR(80) NOT NULL,
    batting_order SMALLINT    NOT NULL,
    bowler        BOOLEAN     NOT NULL,
    CONSTRAINT uq_players_order UNIQUE (match_id, team, batting_order),
    CONSTRAINT uq_players_match_id UNIQUE (match_id, id),     -- target of the composite FKs in balls
    CONSTRAINT ck_players_order CHECK (batting_order BETWEEN 1 AND 11)
);

-- Running totals per innings. Derived from balls, and updated in the same transaction as each ball insert.
CREATE TABLE innings (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    match_id       VARCHAR(64) NOT NULL REFERENCES matches (id),
    innings_number INTEGER     NOT NULL,                 -- keeps increasing when the demo match loops
    batting_team   VARCHAR(60) NOT NULL,
    bowling_team   VARCHAR(60) NOT NULL,
    runs           INTEGER     NOT NULL DEFAULT 0,
    wickets        SMALLINT    NOT NULL DEFAULT 0,
    legal_balls    INTEGER     NOT NULL DEFAULT 0,
    extras         INTEGER     NOT NULL DEFAULT 0,
    target         INTEGER,
    status         VARCHAR(12) NOT NULL,
    started_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at       TIMESTAMPTZ,
    CONSTRAINT uq_innings_number UNIQUE (match_id, innings_number),
    CONSTRAINT ck_innings_number CHECK (innings_number >= 1),
    CONSTRAINT ck_innings_totals CHECK (runs >= 0 AND extras >= 0 AND extras <= runs AND legal_balls >= 0),
    CONSTRAINT ck_innings_wickets CHECK (wickets BETWEEN 0 AND 10),
    CONSTRAINT ck_innings_status CHECK (status IN ('LIVE', 'COMPLETED')),
    CONSTRAINT ck_innings_ended CHECK ((status = 'COMPLETED') = (ended_at IS NOT NULL))
);

CREATE TABLE balls (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    match_id            VARCHAR(64) NOT NULL,
    innings_number      INTEGER     NOT NULL,
    seq                 BIGINT      NOT NULL,
    -- Chosen by the producer. Retrying the same delivery hits the unique constraint instead of scoring twice.
    source_event_id     UUID        NOT NULL,
    over_number         INTEGER     NOT NULL,            -- 1-based: the first over is 1
    ball_number         SMALLINT    NOT NULL,            -- 1-6; a wide or no-ball does not use up the number
    delivery_type       VARCHAR(10) NOT NULL,
    batter_runs         SMALLINT    NOT NULL DEFAULT 0,
    wide_runs           SMALLINT    NOT NULL DEFAULT 0,
    no_ball_runs        SMALLINT    NOT NULL DEFAULT 0,
    bye_runs            SMALLINT    NOT NULL DEFAULT 0,
    leg_bye_runs        SMALLINT    NOT NULL DEFAULT 0,
    -- Generated columns: PostgreSQL computes these, so they can never disagree with their parts.
    extra_runs          SMALLINT    GENERATED ALWAYS AS (wide_runs + no_ball_runs + bye_runs + leg_bye_runs) STORED,
    total_runs          SMALLINT    GENERATED ALWAYS AS (batter_runs + wide_runs + no_ball_runs + bye_runs + leg_bye_runs) STORED,
    legal               BOOLEAN     GENERATED ALWAYS AS (delivery_type = 'LEGAL') STORED,
    striker_id          BIGINT      NOT NULL,
    non_striker_id      BIGINT      NOT NULL,
    bowler_id           BIGINT      NOT NULL,
    dismissal_type      VARCHAR(12),
    dismissed_player_id BIGINT,
    commentary_status   VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_balls_seq UNIQUE (match_id, seq),
    CONSTRAINT uq_balls_source_event UNIQUE (source_event_id),
    CONSTRAINT fk_balls_innings FOREIGN KEY (match_id, innings_number) REFERENCES innings (match_id, innings_number),
    CONSTRAINT fk_balls_striker FOREIGN KEY (match_id, striker_id) REFERENCES players (match_id, id),
    CONSTRAINT fk_balls_non_striker FOREIGN KEY (match_id, non_striker_id) REFERENCES players (match_id, id),
    CONSTRAINT fk_balls_bowler FOREIGN KEY (match_id, bowler_id) REFERENCES players (match_id, id),
    CONSTRAINT fk_balls_dismissed FOREIGN KEY (match_id, dismissed_player_id) REFERENCES players (match_id, id),
    CONSTRAINT ck_balls_position CHECK (seq >= 1 AND over_number >= 1 AND ball_number BETWEEN 1 AND 6),
    CONSTRAINT ck_balls_non_negative CHECK (batter_runs >= 0 AND wide_runs >= 0 AND no_ball_runs >= 0
                                            AND bye_runs >= 0 AND leg_bye_runs >= 0),
    CONSTRAINT ck_balls_delivery_runs CHECK (
           (delivery_type = 'LEGAL'   AND wide_runs = 0 AND no_ball_runs = 0)
        OR (delivery_type = 'WIDE'    AND wide_runs >= 1 AND no_ball_runs = 0
            AND batter_runs = 0 AND bye_runs = 0 AND leg_bye_runs = 0)
        OR (delivery_type = 'NO_BALL' AND no_ball_runs = 1 AND wide_runs = 0)),
    CONSTRAINT ck_balls_dismissal_complete CHECK ((dismissal_type IS NULL) = (dismissed_player_id IS NULL)),
    CONSTRAINT ck_balls_dismissal_allowed CHECK (
           dismissal_type IS NULL
        OR (delivery_type = 'LEGAL'   AND dismissal_type IN ('BOWLED', 'CAUGHT', 'LBW', 'RUN_OUT', 'STUMPED', 'HIT_WICKET'))
        OR (delivery_type = 'WIDE'    AND dismissal_type IN ('RUN_OUT', 'STUMPED', 'HIT_WICKET'))
        OR (delivery_type = 'NO_BALL' AND dismissal_type = 'RUN_OUT')),
    CONSTRAINT ck_balls_commentary_status CHECK (commentary_status IN ('PENDING', 'GENERATED', 'FALLBACK'))
);
-- "Runs in over N" and all per-innings statistics. Replay uses the index behind uq_balls_seq.
CREATE INDEX ix_balls_innings_over ON balls (match_id, innings_number, over_number);
-- Partial index: stays tiny because it only holds balls still waiting for commentary.
CREATE INDEX ix_balls_commentary_pending ON balls (id) WHERE commentary_status = 'PENDING';

CREATE TABLE ai_commentaries (
    ball_id    BIGINT PRIMARY KEY REFERENCES balls (id),  -- PK doubles as "at most one commentary per ball"
    text       VARCHAR(400) NOT NULL,
    source     VARCHAR(40)  NOT NULL,                     -- provider name, or 'fallback'
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Things that happen in a match but are not deliveries: innings start/end, summaries, over completion.
CREATE TABLE match_events (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    match_id       VARCHAR(64) NOT NULL REFERENCES matches (id),
    innings_number INTEGER,
    after_seq      BIGINT      NOT NULL,                  -- the ball this event follows
    event_type     VARCHAR(30) NOT NULL,
    payload        JSONB       NOT NULL DEFAULT '{}',
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_match_events UNIQUE (match_id, after_seq, event_type)
);
