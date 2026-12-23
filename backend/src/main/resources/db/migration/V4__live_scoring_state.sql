-- Who is batting now. Saved with each ball, so any backend instance can continue the innings after a restart.
ALTER TABLE innings
    ADD COLUMN striker_id     BIGINT NOT NULL,
    ADD COLUMN non_striker_id BIGINT NOT NULL,
    ADD CONSTRAINT fk_innings_striker FOREIGN KEY (match_id, striker_id) REFERENCES players (match_id, id),
    ADD CONSTRAINT fk_innings_non_striker FOREIGN KEY (match_id, non_striker_id) REFERENCES players (match_id, id),
    ADD CONSTRAINT ck_innings_two_batters CHECK (striker_id <> non_striker_id);

-- The score right after each ball. A client that receives ball N can show the exact score without having seen
-- balls 1 to N-1, and applying the same ball twice changes nothing. Balls are never updated, so this cannot go stale.
ALTER TABLE balls
    ADD COLUMN score_runs        INTEGER  NOT NULL,
    ADD COLUMN score_wickets     SMALLINT NOT NULL,
    ADD COLUMN score_legal_balls INTEGER  NOT NULL,
    -- now() is when the transaction began, which can be before it waited for the match lock.
    -- clock_timestamp() is the real time of the insert, so timestamps follow seq order.
    ALTER COLUMN created_at SET DEFAULT clock_timestamp();
