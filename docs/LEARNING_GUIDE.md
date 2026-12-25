# Learning guide

## Phase 1: authentication

**Authentication** asks "who are you?" (failure: 401). **Authorization** asks "may you do this?" (failure: 403).

### Read the code in this order

1. `SignupRequest`: what a client may send. There is no `role` field.
2. `AuthController` to `AuthService.signup` to `createUser`: the write path.
3. `V1__users.sql`: the rule that survives a race.
4. `TokenService.issue`: what goes in a token.
5. `SecurityConfig`: how every later request is checked.
6. `GlobalExceptionHandler`: how failures become responses.

### Signup, step by step

1. `@Valid` checks the body. A failure becomes a 400 before our code runs.
2. The email is trimmed and lowercased, so `Fan@X.com` and `fan@x.com` are one account.
3. BCrypt hashes the password with a random salt. It is slow on purpose: about 0.1 s is nothing for one login and ruinous
   for someone trying billions of guesses against a stolen table.
4. `saveAndFlush` runs the INSERT immediately. A duplicate violates `uq_users_email` and becomes a 409.
5. A token is signed and returned.

### An authenticated request, step by step

1. `BearerTokenAuthenticationFilter` takes the token from the `Authorization` header.
2. `JwtDecoder` recomputes the HMAC signature with our secret, then checks expiry and issuer.
3. The `roles` claim becomes the authority `ROLE_ADMIN` or `ROLE_FAN` in the `SecurityContext`, for this request only.
4. `AuthorizationFilter` compares it with the rules in `SecurityConfig`.
5. Only then does the request reach a controller.

A JWT is **signed, not encrypted**. Anyone can read it, so nothing secret goes in it. Editing it breaks the signature;
`TokenServiceTest.rejectsTokenWhoseRoleWasEdited` does exactly that.

### Known limits

- A token cannot be revoked before it expires, so logout only deletes it on the client. The usual fix is short access tokens
  plus revocable refresh tokens.
- A changed role takes effect at the next login.
- Signup reveals whether an email is registered. Hiding that needs email verification.
- Failed logins are limited in `LoginGuard`; the story is in [DEBUGGING_LOG.md](DEBUGGING_LOG.md).

### Rebuild it yourself

Without looking, write `createUser` and `login` from an empty class, then compare. The two things most people miss are the
duplicate-email race and the password check for unknown emails.

## Phase 2: the match engine

### Five words that sound alike

| Term | Meaning | Example |
|---|---|---|
| Ball event | Anything the bowler delivers. One row in `balls`. | A wide is one |
| Legal delivery | A ball event that counts towards the over. Not a wide or no-ball. | Six make an over |
| Sequence number | The event's position in the whole match. Always +1, never reused. | Used for replay |
| Over | Six legal deliveries, however many events that takes. | An over with two wides has 8 events |
| Match state | The result of applying every event so far: score, batters, innings. | 38/1 after 4.1 overs |

Over and ball cannot identify an event, because a wide and the ball after it are both "4.2". That is why `seq` exists.

### Read the code in this order

1. `Delivery`: what can happen on a ball. The constructor refuses impossible ones.
2. `Score.plus` and `Crease.after`: the rules, as pure functions. Read them beside `ScoringTest`.
3. `BallIngestionService.ingest`: the lock and the transaction. This is the most important method in the phase.
4. `SimulatorService.bowlIfDue`: how several servers bowl only one ball.
5. `MatchReader.balls`: the replay query.

### Why the scoreboard can be trusted

- One method writes balls, and it writes the score in the same transaction.
- The rules are pure functions, tested without a database.
- The database refuses impossible balls even if the code has a bug.
- `MatchEngineIT` recomputes every total from 900 raw balls.

To see the lock matter, remove `@Lock` from `MatchRepository.lockById` and run the tests. Three race tests fail.

### Why `bowlIfDue` uses two statements

A single "lock the row if the last ball is old enough" query reads its snapshot first and then gets the lock. In between,
another server may have bowled, and the snapshot does not show it. Locking first and asking second gives the question a
fresh snapshot. This relies on READ COMMITTED, the PostgreSQL default.

### Cost

`ingest` does constant work per ball: a few indexed lookups and two lists of 11 players. Replay costs one index search plus the
number of balls returned, however long the match is.

### Simplifications

- No free hit after a no-ball, and no penalty runs.
- After a run out, the new batter takes the place of the one who is out; the exact end is not modelled.
- Batters come in by batting order, and five bowlers take turns.

### Rebuild it yourself

Write `Score.plus`, `nextBall` and `overs` from an empty record. Then write down, without looking, the five steps of
`ingest` in order, and say what breaks if you swap the first two.

## Phase 3: real time

### Why not just ask every second?

With 100,000 fans, polling once a second is 100,000 requests a second, and almost all of them answer "nothing new". A
WebSocket starts as one HTTP request with `Upgrade: websocket`; the server answers `101 Switching Protocols`, and the same TCP
connection then carries messages both ways until someone closes it.

### Read the code in this order

1. `FanConnection.run`: the whole idea in one loop. Send everything after my cursor, then wait.
2. `MatchFeed.after` and `awaitAfter`: where balls come from, and how to wait without missing one.
3. `BallSignals`: after commit, tell this server directly and the others through Redis.
4. `MatchHandshake` and `MatchSocketHandler`: checking, starting and stopping connections.

### The lost wake-up

"No new ball? Then sleep." If a ball arrives between the check and the sleep, its wake-up call reaches nobody, and the thread
sleeps beside a ball it should send. `awaitAfter` checks while holding the lock that the feed needs in order to wake it, so
nothing can happen in between. Waiting releases the lock.

### Words to know

- **Backpressure:** what happens when a receiver is slower than the sender. Our slow fans fall behind in a shared log. The
  risky alternative is a private queue per fan that grows until memory runs out.
- **At most once / at least once:** Redis Pub/Sub delivers at most once. "Store first, then resend from the last seq" is at
  least once, and ignoring old seqs on the client makes the result effectively exactly once.
- **Virtual thread:** a very cheap Java thread, so one per connection is affordable.

### A bug worth telling

"Redis is optional" was true while running but not at startup: Spring starts the Redis listener during boot and aborts if it
fails. Only stopping Redis and really starting a server showed it. `RedisDownIT` now guards against it.

### Rebuild it yourself

Write `awaitAfter` from memory with `ReentrantLock` and `Condition`. Then explain why it uses `while` and not `if`.

## Phase 4: predictions and the leaderboard

### Three races, three tools

| Race | Tool | Where |
|---|---|---|
| The same fan submits twice at once | Unique constraint | `PredictionService.submit` |
| A prediction arrives as the over starts | Shared and exclusive locks | `OverLock` |
| Two servers score the same over | `FOR UPDATE SKIP LOCKED` | `PredictionScorer.scoreNext` |

### Read the code in this order

1. `Bucket`: the points rule. Small, pure and fully tested.
2. `OverLock`: read its comment twice.
3. `PredictionService.submit`: lock, look, insert. The order is the point.
4. `BallIngestionService.finishOver`: records the finished over in the ball's own transaction.
5. `PredictionScorer`, then `ScoringWorker`: what is done, and when.
6. `LeaderboardService.rows`: ranks without counting every fan.

### Check, then act

"If the over has not started, save the prediction" is two steps, and the first ball can land between them. Checking twice only makes
the gap smaller. The fix is to stop the answer from changing while you act on it: hold a lock from before the check until commit.

A **shared** lock can be held by many at once and an **exclusive** lock by one alone. Think of a museum: many visitors can be inside
together, but the cleaner waits until it is empty and then keeps the door shut.

### The transactional outbox

Scoring happens after the ball is saved, so what if the server dies in between? The to-do row (`over_results`) is saved in the same
transaction as the ball. Either both exist or neither does, and any server can pick up the work later. The in-memory event only
makes it start sooner.

### Two problems worth telling in an interview

1. **The hidden lock.** Saving a prediction lightly locks the match row through its foreign key, and our `FOR UPDATE` conflicted with
   that. The demo would have slowed down only once many fans were predicting. `FOR NO KEY UPDATE` fixed it.
2. **The slow last page.** The first leaderboard query counted the better fans for every row, including the rows that paging
   skipped. It was correct and passed its tests, but with 200,000 fans page 5,000 did not finish within minutes. Now only the first
   row needs a count.

### Rebuild it yourself

Write `submit` from memory. Then move the lock below the check and describe, step by step, a sequence of events that breaks it.

## The website

### Read the code in this order

1. `lib/feed.ts`: the live connection. Plain TypeScript, no React.
2. `lib/cricket.ts`: `advance` turns the old snapshot and one ball into the new snapshot.
3. `lib/useMatch.ts`: joins the two. Load over REST first, then follow over WebSocket.
4. `pages/MatchPage.tsx`: decides where things go. It contains no cricket and no networking.
5. `e2e/site.spec.ts`: a real browser loses its connection and must still show every ball once.

### Snapshot, then stream

The page first asks "what is the match like now?" (one REST request, `/snapshot`), then says "tell me everything after ball 412" (WebSocket with `since=412`).
Balls bowled between the two requests are not lost, because the server replays everything after 412.

### Three ways a connection dies

| What happens | How the browser finds out | What we do |
|---|---|---|
| The server closes it | `onclose` | Reconnect, waiting longer after each failure |
| The device goes offline | The `offline` event | Say so; reconnect at once on `online` |
| Nothing arrives, no error | 25 s of silence, though the server speaks at least every 10 s | Treat it as dead and reconnect |

The waiting time has a random part. Without it, 50,000 fans dropped at the same moment would all return at the same moment.

### Rebuild it yourself

Write `MatchFeed.receive` from memory. Then remove the line that ignores old numbers and predict which test fails.
