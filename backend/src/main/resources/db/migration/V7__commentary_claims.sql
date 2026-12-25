-- A lease, not a lock: one server takes a few balls, asks the AI provider without holding a transaction open, and stores
-- the lines. If it crashes, the lease runs out and any server can write the line instead.
ALTER TABLE balls ADD COLUMN commentary_claimed_until TIMESTAMPTZ;
