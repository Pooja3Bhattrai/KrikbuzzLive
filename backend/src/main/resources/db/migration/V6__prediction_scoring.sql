-- One row per finished over, inserted in the same transaction as the over's last ball. It is also the to-do list for
-- scoring predictions: scored_at stays NULL until that is done, so a crash in between loses nothing.
CREATE TABLE over_results (
    match_id       VARCHAR(64) NOT NULL,
    innings_number INTEGER     NOT NULL,
    over_number    INTEGER     NOT NULL,
    runs           INTEGER     NOT NULL,
    completed_at   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    scored_at      TIMESTAMPTZ,
    PRIMARY KEY (match_id, innings_number, over_number),
    FOREIGN KEY (match_id, innings_number) REFERENCES innings (match_id, innings_number),
    CONSTRAINT ck_over_results CHECK (over_number >= 1 AND runs >= 0)
);
CREATE INDEX ix_over_results_unscored ON over_results (completed_at) WHERE scored_at IS NULL;

-- Running totals, updated in the same transaction that writes prediction_results. Can be rebuilt from that table.
CREATE TABLE leaderboard (
    match_id VARCHAR(64) NOT NULL REFERENCES matches (id),
    user_id  UUID        NOT NULL REFERENCES users (id),
    points   INTEGER     NOT NULL,
    scored   INTEGER     NOT NULL,          -- predictions scored
    exact    INTEGER     NOT NULL,          -- predictions in the correct bucket
    PRIMARY KEY (match_id, user_id),
    CONSTRAINT ck_leaderboard CHECK (points >= 0 AND exact >= 0 AND scored >= exact)
);
-- Pages are read straight from this index. user_id makes the order of tied fans stable between pages.
CREATE INDEX ix_leaderboard_rank ON leaderboard (match_id, points DESC, user_id);

-- The real time of the insert, not the start of a transaction that may have waited for the over lock.
ALTER TABLE predictions ALTER COLUMN created_at SET DEFAULT clock_timestamp();
