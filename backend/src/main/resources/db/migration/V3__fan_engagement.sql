CREATE TABLE predictions (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id        UUID        NOT NULL REFERENCES users (id),
    match_id       VARCHAR(64) NOT NULL REFERENCES matches (id),
    -- No FK to innings: a fan may predict over 1 of an innings that has not started yet.
    innings_number INTEGER     NOT NULL,
    over_number    INTEGER     NOT NULL,
    bucket         VARCHAR(5)  NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- One prediction per fan per over. user_id is last so the same index also serves
    -- "all predictions for this over", which is the query that scores a finished over.
    CONSTRAINT uq_predictions_fan_over UNIQUE (match_id, innings_number, over_number, user_id),
    CONSTRAINT ck_predictions_bucket CHECK (bucket IN ('0-5', '6-10', '11+')),
    CONSTRAINT ck_predictions_over CHECK (innings_number >= 1 AND over_number >= 1)
);
CREATE INDEX ix_predictions_user ON predictions (user_id, match_id);

CREATE TABLE prediction_results (
    prediction_id BIGINT PRIMARY KEY REFERENCES predictions (id),  -- scored at most once
    actual_runs   INTEGER     NOT NULL,
    points        SMALLINT    NOT NULL,
    scored_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_prediction_results_points CHECK (points IN (0, 3, 10)),
    CONSTRAINT ck_prediction_results_runs CHECK (actual_runs >= 0)
);

CREATE TABLE chat_messages (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    match_id     VARCHAR(64)  NOT NULL REFERENCES matches (id),
    user_id      UUID         NOT NULL REFERENCES users (id),
    text         VARCHAR(500) NOT NULL,
    moderated_by VARCHAR(40)  NOT NULL,                  -- which moderator approved it
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_chat_text CHECK (length(btrim(text)) > 0)
);
CREATE INDEX ix_chat_match_recent ON chat_messages (match_id, id DESC);
