# Interview preparation

Try each question aloud first, then open the answer. Say what is untested if you are asked: an honest limit is a strong answer.

## Reading order for one day

Open each file and follow the call yourself. The times are a suggestion.

| # | Time | Topic | Files, in this order | You should be able to explain |
|---|---|---|---|---|
| 1 | 30 min | Whole system | `ARCHITECTURE.md`, `application.yml` | The path of one ball from the simulator to the screen |
| 2 | 30 min | Tables | `V2__match_engine.sql`, `V3`, `V6`, `V7` | Why each unique constraint exists |
| 3 | 45 min | Scoring | `Delivery`, `Score`, `Crease`, `ScoringTest` | Why a wide does not count as a ball |
| 4 | 45 min | Storing a ball | `BallIngestionService.ingest`, `MatchRepository.lockById` | Why `seq` has no holes |
| 5 | 20 min | Simulator | `SimulatorScheduler`, `SimulatorService.bowlIfDue`, `SchedulingConfig` | Why two servers do not bowl twice |
| 6 | 60 min | WebSocket | `MatchHandshake`, `MatchSocketHandler`, `FanConnection`, `MatchFeed`, `BallSignals` | Why a reconnect loses nothing |
| 7 | 45 min | Predictions | `OverLock`, `PredictionService.submit`, `PredictionScorer`, `ScoringWorker` | Two requests in the same millisecond |
| 8 | 45 min | Login | `SecurityConfig`, `AuthService`, `TokenService` | The life of a token |
| 9 | 30 min | Rate limits | `rate-limit.lua`, `RateLimiter`, `LoginGuard` | Why the script must be atomic |
| 10 | 30 min | Chat | `ChatService.post`, `ChatModerator`, `WordFilter` | Why `post` has no transaction |
| 11 | 60 min | AI | `AiClient`, `CommentaryService`, `CommentaryStore`, `LineCheck`, `AskService`, `Grounding` | Why it cannot invent a number |
| 12 | 30 min | Website | `useMatch.ts`, `feed.ts`, `cricket.ts` (`advance`) | What happens when a message is missing |
| 13 | 30 min | Errors, running it | `GlobalExceptionHandler`, `docker-compose.yml`, both Dockerfiles | What a fan sees when PostgreSQL is down |
| 14 | 45 min | Proof and limits | `TEST_REPORT.md`, `SCALABILITY.md`, `DEBUGGING_LOG.md` | Three real bugs, and what breaks at 100,000 |

## Three questions the brief announces

Prepare these first. Each has an answer further down.

1. How does a fan who reconnects get the balls they missed?
2. How do you stop the AI from inventing statistics?
3. What breaks first with 100,000 fans?

## A walkthrough for the 20-minute interview

Fifteen minutes of your own, so that five are left for questions.

1. (1 min) What it is, and the one hard promise: no fan misses a ball.
2. (2 min) Show the site. Turn the network off and on, and watch the missed balls arrive.
3. (3 min) `BallIngestionService.ingest`: one transaction, one lock, the sequence.
4. (3 min) `FanConnection.run`: one cursor instead of replay and live.
5. (2 min) `OverLock`: predictions against the first ball.
6. (2 min) `AskService`: SQL decides, the model rewords, `Grounding` checks.
7. (1 min) One bug from the log: the ball that came 17.7 s late.
8. (1 min) Limits: what is untested, and what you would do next.

## Questions

### Why Spring Boot?

<details><summary>Answer</summary>

**Short:** Security, transactions, validation, WebSocket and health checks come ready and fit together, so the code is mostly about cricket.

**Deeper:** Ingestion needs a transaction that covers four tables, which is one `@Transactional`. Virtual threads (Java 21) allow one simple blocking
loop per fan. The cost is start-up time, memory, and behaviour hidden behind annotations.

**In the code:** `BallIngestionService`, `SecurityConfig`. **Follow-up:** What does `@Transactional` do when a method calls another in the same class?
(Nothing: the call does not go through the proxy.) **Avoid:** "Because it is popular."
</details>

### Why PostgreSQL?

<details><summary>Answer</summary>

**Short:** A ball, the score and the end of an over must change together or not at all, and constraints must hold even when our code is wrong.

**Deeper:** We use unique constraints, composite foreign keys, generated columns, partial indexes, advisory locks and `SKIP LOCKED`.

**In the code:** the migrations, `OverLock`, `CommentaryStore`. **Follow-up:** When would you add a replica? **Avoid:** "NoSQL does not scale" or "SQL does not scale".
</details>

### Why Redis, and what happens when it goes down?

<details><summary>Answer</summary>

**Short:** It carries "look now" signals between servers and shared rate limits. No data lives only there, so losing it costs time, not balls.

**Deeper:** Each feed also asks PostgreSQL every second, so balls arrive at most about a second late. Rate limits fall back to each server's memory: with
N servers an attacker gets N times the attempts. Chat reaches only fans on the same server until Redis is back; the page loads the rest later.

**In the code:** `BallSignals`, `Announcements`, `RateLimiter`, `RedisDownIT`. **Follow-up:** Why not Redis Streams? **Avoid:** "Redis stores the score."
</details>

### Why WebSocket and not polling?

<details><summary>Answer</summary>

**Short:** The server speaks when something happens. With polling every second, 10,000 fans make 10,000 requests a second and mostly hear "nothing new".

**Deeper:** Server-Sent Events would also fit, because fans only listen. The brief asks for WebSocket. The price is open connections, heartbeats and a
reconnect that we wrote ourselves. **In the code:** `FanConnection.keepAlive`, `feed.ts`. **Avoid:** "WebSocket guarantees delivery." It does not.
</details>

### How does reconnecting work without losing a ball?

<details><summary>Answer</summary>

**Short:** Each fan has a cursor. Reconnecting with `since=100` only sets it to 100. The same loop then sends 101, 102, ... and goes on live.

**Deeper:** The usual bug is a gap between "replay finished" and "live started". We have no such switch. It needs: no holes in the sequence, storing before
telling, one writer per connection, and checking and waiting under one lock.

**In the code:** `FanConnection.run`, `MatchFeed.after`, `MatchFeed.awaitAfter`. **Follow-up:** What if ball 105 comes during the replay? **Avoid:** "We
query the old balls and then subscribe."
</details>

### How are sequence numbers kept without holes? Why not a database SEQUENCE?

<details><summary>Answer</summary>

**Short:** `matches.last_seq` is increased while the match row is locked, in the ball's own transaction. A rollback takes the number back.

**Deeper:** A SEQUENCE gives numbers outside the transaction: a rollback leaves a hole, and 102 can be committed before 101. A fan who then reads "after 100"
would get 102 and never see 101. **In the code:** `Match.nextSeq`, `MatchRepository.lockById`. **Follow-up:** Does the lock limit the throughput? (Yes, to one
ball at a time per match, which is what cricket does.)
</details>

### Two requests predict the same over at the same moment

<details><summary>Answer</summary>

**Short:** The unique constraint decides. One insert wins and the other gets 409.

**Deeper:** Checking first and inserting afterwards fails, because both checks can say "free". `ON CONFLICT DO NOTHING RETURNING id` returns nothing for the
loser. It also holds with two servers, where a Java lock would not. **In the code:** `PredictionService.submit`. **Avoid:** "`synchronized`."
</details>

### A prediction arrives as the over starts

<details><summary>Answer</summary>

**Short:** Fans take a shared lock for that over, and the ball takes the same lock alone. One of them is first, and the other sees the result.

**Deeper:** Lock, then look, then insert. Looking before locking would leave a moment in which the over can start. A lock per over lets fans predict over 6
while over 5 is bowled. **In the code:** `OverLock`. **Follow-up:** Why is the lock an advisory lock? (There is no row yet for an over that has not begun.)
</details>

### How does commentary work without slowing the match?

<details><summary>Answer</summary>

**Short:** The ball is committed as PENDING. A separate thread later takes several balls, asks the model once, checks each line, and stores them.

**Deeper:** Balls are claimed with a lease, so no transaction is open during the call and a crash heals itself. The primary key on `ball_id` allows one line. If AI
is away or out of budget, another thread writes rule-based lines.

**In the code:** `CommentaryService`, `CommentaryStore.claimFresh`. **Follow-up:** Why `SKIP LOCKED`? **Avoid:** "`@Async` makes it safe": the work would be lost in a crash.
</details>

### How do you prevent hallucinations?

<details><summary>Answer</summary>

**Short:** The model never supplies a fact. SQL builds the full answer, the model may reword it, and code compares the facts before we use it.

**Deeper:** The comparison needs the same numbers and names in the same order, so swapped players are noticed too. The model does not see the fan's text when it
rewords. **In the code:** `AskService`, `MatchFacts`, `Grounding`. **Follow-up:** What can still go wrong? (The wrong topic; the answer then says what it is about.)
**Avoid:** "We tell it in the prompt not to."
</details>

### What if the AI provider is down, or slow?

<details><summary>Answer</summary>

**Short:** Every call has a time limit and a fallback. After three failures we stop calling for 30 seconds.

**Deeper:** That is a circuit breaker. Without it, each chat message in an outage would wait 4 seconds. A 429 pauses for as long as the provider says. In chat a stricter
word filter decides and is recorded as the moderator. **In the code:** `AiClient`, `ChatModerator`. **Follow-up:** Why retry only dropped connections and 5xx?
</details>

### What if PostgreSQL is down?

<details><summary>Answer</summary>

**Short:** No new balls and no writes. Requests get 503 with `Retry-After`, open pages stay connected, and all goes on when it returns.

**Deeper:** It is our single point of failure. Production needs a replica with failover. **In the code:** `GlobalExceptionHandler.isDatabaseUnavailable`,
`MatchFeed.run`. **Avoid:** "Redis would take over."
</details>

### What happens with 100,000 fans?

<details><summary>Answer</summary>

**Short:** Sending breaks first, not the database. We tested 500 fans under load, so the rest is reasoning.

**Deeper:** One ball is 100,000 messages. Spread the fans over 20 or more servers. The database hardly notices, because each server reads a ball once. Page loads need a
short cache, and busy chat needs splitting. **In the code:** `MatchFeed`, `SCALABILITY.md`. **Follow-up:** Why no sticky sessions? **Avoid:** "It scales, we use Redis."
</details>

### How would you redesign it for millions?

<details><summary>Answer</summary>

**Short:** Keep the match engine. Move the connections into their own service, publish balls to Kafka, and serve each region from its own cache.

**Deeper:** Connections and match logic grow differently, so that is the natural cut. The rest should stay together, because it shares transactions.
**Avoid:** Starting with 15 microservices.
</details>

### Why does a correct login give back only its own attempt and not clear the counter?

<details><summary>Answer</summary>

**Short:** Otherwise an attacker would log in to their own account now and then, and clear the counter of their address.

**In the code:** `LoginGuard.attempt`. **Follow-up:** Why count before checking the password? (40 simultaneous guesses would all see zero failures.)
</details>

### Java, Spring and SQL, quickly

<details><summary>Answers</summary>

- **Virtual thread?** A thread managed by Java. Waiting costs almost nothing, so one per fan is fine. On Java 21, waiting inside `synchronized` blocks a real thread, so
  `MatchFeed` uses `ReentrantLock`.
- **`volatile` in `MatchFeed.recent`?** Readers see the newest list without a lock. It works because the list is replaced and never changed.
- **Authentication or authorization?** Who you are (401), what you may do (403).
- **Why is CSRF protection off?** It protects cookies that a browser sends by itself. We send the token in a header.
- **REPEATABLE READ in `snapshot`?** Several queries see one moment, so batting adds up to the score.
- **Partial index?** Contains only some rows, such as PENDING balls, and so stays tiny.
- **Why is the leaderboard stored?** It is read far more often than it changes. The price: it must change in the same transaction as the results.
- **Why `open-in-view: false`?** A database connection is not held while the JSON is written.
</details>

## Practice

1. Add the topic "how many dot balls" to Ask the Match, with a test. Files: `Topic`, `Question`, `MatchFacts`, `QuestionTest`.
2. Change the chat limit to 3 messages in 10 seconds. Which test fails, and why?
3. Stop Redis (`./dev.sh redis-stop`) while the site is open. Say what you expect before you look.
