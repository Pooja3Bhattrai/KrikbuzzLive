# Database design

PostgreSQL. Flyway applies `backend/src/main/resources/db/migration` in version order at startup, once each, and records
them in `flyway_schema_history`. Never edit an applied migration; add a new one. Every table below is in use.

```mermaid
erDiagram
    users ||--o{ predictions : makes
    users ||--o{ chat_messages : writes
    matches ||--o{ innings : has
    matches ||--o{ players : fields
    matches ||--o{ match_events : logs
    matches ||--o{ predictions : receives
    matches ||--o{ chat_messages : hosts
    innings ||--o{ balls : contains
    players ||--o{ balls : "bats, bowls, is out"
    balls ||--o| ai_commentaries : "described by"
    innings ||--o{ over_results : "finishes"
    matches ||--o{ leaderboard : ranks
    users ||--o{ leaderboard : "appears on"
    predictions ||--o| prediction_results : "scored as"
```

## Why each table exists

| Table | Purpose |
|---|---|
| `users` | Accounts. Email is unique and stored in lower case. |
| `matches` | One row per match. Also hands out sequence numbers (`last_seq`). |
| `players` | Batters and bowlers per match, so "top scorer" is a query and not a guess. |
| `innings` | Running totals, so showing the score does not mean adding up every ball. |
| `balls` | The permanent record of every delivery, and the source of truth. |
| `ai_commentaries` | Separate because it arrives later and may be retried. |
| `match_events` | Things that are not a delivery: here, the summary written after each innings. |
| `predictions` | What a fan guessed. |
| `prediction_results` | What it scored. Separate, so a guess is never modified afterwards. |
| `over_results` | Runs per finished over, and the to-do list for scoring (`scored_at IS NULL`). |
| `leaderboard` | Running totals per fan. Can be rebuilt from `prediction_results`. |
| `chat_messages` | Approved messages only. `moderated_by` says who approved each one: the AI provider or `rules`. |

## Guarantees made by the database

| Rule | Mechanism |
|---|---|
| A ball sequence is unique within its match | `uq_balls_seq (match_id, seq)` |
| A retried ball is not scored twice | `uq_balls_source_event` |
| One account per email, even with simultaneous signups | `uq_users_email` |
| One prediction per fan per over | `uq_predictions_fan_over` |
| A prediction is scored once; a ball has one commentary | Shared primary keys |
| No runs off the bat on a wide; nobody is bowled off a no-ball | `CHECK` constraints on `balls` |
| A player from another match cannot appear | Composite foreign key `(match_id, player_id)` |
| `total_runs` always equals its parts | Generated columns |

Application checks give friendly errors. Constraints are what hold when two requests race.

## One ball, one transaction

`BallIngestionService.ingest` does all of this or none of it:

1. `SELECT ... FROM matches WHERE id = ? FOR NO KEY UPDATE`. Other writers of this match now wait.
2. If `source_event_id` is already stored, return that ball and stop.
3. Insert the ball with `seq = last_seq + 1`.
4. Update the innings totals and the batters at the crease, and `matches.last_seq`. If the over is finished, insert its
   `over_results` row.
5. If the innings is over, close it and open the next one.

A rollback also undoes `last_seq`, so there are no holes. Different matches lock different rows and do not wait for
each other. Readers never wait: PostgreSQL shows them the last committed version (MVCC).

`innings` totals can always be recomputed from `balls`; `MatchEngineIT` bowls 900 balls and checks that they agree.

## Locks

| Lock | Taken by | Purpose |
|---|---|---|
| Match row, `FOR NO KEY UPDATE` | Ingestion | One ball at a time per match |
| Over, advisory, exclusive | Ingestion, for the over being bowled | Closes predictions for that over |
| Over, advisory, shared | Each prediction | Keeps the over from starting until the prediction is saved |
| `over_results` row, `SKIP LOCKED` | Scorer | Each over is scored by one server |

**Why `NO KEY`?** Inserting a prediction makes PostgreSQL take a light lock (`FOR KEY SHARE`) on the match row it refers to.
Plain `FOR UPDATE` conflicts with that, so whenever fans were predicting, the simulator would have skipped its turn.

**Lock order** is always match row, then over. Predictions take the over lock and then only the light match lock, which does not
conflict with ingestion, so there is no cycle and no deadlock.

## Indexes and the queries they serve

| Index | Query |
|---|---|
| `uq_balls_seq` | Replay: `WHERE match_id = ? AND seq > ? ORDER BY seq` |
| `ix_balls_innings_over` | Runs in an over; innings statistics |
| `ix_balls_commentary_pending` (partial) | Balls still waiting for commentary. `balls.commentary_claimed_until` is the lease of the server that is working on one |
| `uq_predictions_fan_over` | Duplicate check, and all predictions for an over (hence `user_id` last) |
| `ix_predictions_user` | A fan's own predictions |
| `ix_leaderboard_rank` | A leaderboard page, already in order |
| `ix_over_results_unscored` (partial) | The next over to score |
| `ix_chat_match_recent` | Latest messages in a room |

Every index makes inserts slower, so there is none without a query that needs it.

## Growth to millions of balls

A demo ball every 3 seconds is about 28,800 rows a day, or 10.5 million a year. Replay stays cheap because it is an index
range scan that touches only the missed rows. When the table outgrows memory, partition `balls` by `match_id` and move
finished matches to cheaper storage. Note that PostgreSQL requires unique constraints on a partitioned table to include the
partition key, so `uq_balls_source_event` would become `(match_id, source_event_id)`, and the primary key would change too.
