# Architecture

Sections marked **(planned)** are design, not code.

## Shape: a modular monolith

One Spring Boot application, split into packages by feature. Each feature owns its controller, service and tables.

| Package | Responsibility | Status |
|---|---|---|
| `common` | Error format, health, shared configuration | Built |
| `user` | Accounts and profile | Built |
| `auth` | Signup, login, tokens, access rules, first admin | Built |
| `ratelimit` | Sliding-window limits shared through Redis; used by login, next by chat | Built |
| `match` | Matches, ball ingestion, reads | Built |
| `match.scoring` | Cricket rules as pure Java: no Spring, database or clock | Built |
| `match.simulator` | Generates balls for simulated matches | Built |
| `realtime` | WebSocket connections, replay, Redis signals | Built |
| `prediction` | Predictions, scoring, leaderboard | Built |
| `frontend/` | React website: home, match centre, predictions, leaderboard, accounts | Built |
| `chat` | Chat, moderation | Phase 5 |
| `ai` | Provider abstraction, commentary, Ask the Match, summaries | Phase 6 |

**Why not microservices?** Storing a ball, updating the score and locking an over must succeed or fail together.
In one process that is one database transaction. Across services it needs sagas and has windows of inconsistency.
We scale by running several copies of the monolith. The first pieces worth extracting would be the WebSocket gateway
(limited by connections) and the AI workers (limited by a slow external API), because they scale differently.

## Ball to screen

    Simulator (every instance asks 5 times a second; the database lets one bowl every 2.5 s)
      -> transaction: lock match row -> seq = last_seq + 1 -> insert ball -> update innings -> commit
      -> after commit: signal this instance's feed, and the other instances through Redis
      -> each instance reads the new ball from PostgreSQL once -> every connection sends it
      -> (planned) commentary worker picks up PENDING balls -> AI or fallback -> store -> broadcast

- **Signal after commit.** Signalling earlier could show fans a ball that then rolls back.
- **Sequence under a row lock.** Commit order equals sequence order, and there are no holes.
- **Redis carries hints, not balls.** PostgreSQL is the source of truth, so losing a Redis message only costs time.
- **AI is outside the path.** A slow provider will delay commentary, never the score.

Reconnection, failures and measurements are in [WEBSOCKET_FLOW.md](WEBSOCKET_FLOW.md).

## Decisions

| Decision | Reason | Cost |
|---|---|---|
| Spring Boot 3.5.16 | The brief asks for 3.x and this is its latest release | Free support for 3.5 ended on 2026-06-30; a real product should plan for 4.x |
| Spring's resource-server module for JWT | Maintained, reviewed verification code instead of a hand-written filter | More framework to understand |
| HS256 (one shared secret) | One application both signs and verifies | With separate services, use RS256/ES256 so that verifiers cannot sign |
| Role stored in the token | No database read per request | A role change takes effect when the token expires (2 h) |
| Every instance runs the simulator; the match row lock and the last ball's time decide who bowls | No leader election, and a crashed instance is covered at once | A few cheap queries per second per instance |
| Writes use JPA, reads use SQL (`MatchReader`) | Entities suit locking and updating; joins and totals suit SQL | Two styles to know |
| Each ball stores the score after it | A client is exact after any single ball, and duplicates are harmless | A few extra bytes per row |
| One cursor per connection instead of "buffer live balls during replay" (the first plan) | No switch between replay and live, and no per-fan buffer | Fans more than 256 balls behind each read from PostgreSQL |
| Predictions use a shared lock per over, not the match row | Fans do not wait for each other, or for balls in other overs | One more lock to understand |
| Predictions are scored after the ball commits, from the `over_results` to-do list | Scoring 200,000 predictions does not delay the next ball | Points appear a moment after the over ends |
| The leaderboard is stored and updated per over, not summed on each request | Reads are frequent and an index serves them | Must change in the same transaction as the results |
| Raw WebSocket, not STOMP | The required URL and message format are plain JSON | We write our own heartbeat and replay |
| One virtual thread per connection | Simple blocking code instead of async callbacks | On Java 21 a virtual thread can pin an OS thread inside `synchronized` |
| React + Vite, not Next.js | A live, logged-in screen gains little from server rendering | Weaker SEO |
| The browser updates the scoreboard from each ball (`advance`) instead of asking the server | One small message per ball, no request per fan per ball | A little arithmetic exists in two languages; a browser test compares the result with the server's |
| The page loads one `/snapshot`, not a scorecard plus a ball list | Every figure is from the same ball, and `match.lastSeq` is its version | One larger response (200 balls) on first load |
| The simulator has its own thread; scoring has one thread and a queue of one | Catching up on predictions cannot delay a ball, and work cannot pile up | A server scores one over at a time; another server can take the next |
| Rate limits use a sliding window in a Redis script | "5 in 10 s" holds for any 10 s, and all servers count together | Stores one entry per attempt, so it suits small limits |
| Failed logins have three limits: account from one address (5 in 5 min), account (50 in 15 min), address (50 in 15 min) | Each closes the gap the others leave; a stranger's guesses do not lock the owner out | An attacker with many addresses can still block one account for up to 15 min |
| If Redis is down, each server limits logins from its own memory | Neither "nobody can log in" nor "no limit at all" | With N servers an attacker gets N times the guesses |
| The login token is kept in `localStorage` | Simple, survives a reload, and needs no CSRF protection | Injected script could read it. React escapes all text and the token lives 2 h; an `HttpOnly` cookie would be safer |
| Demo innings numbers never reset | Sequence and prediction keys stay unique while the match loops | The UI must turn innings 7 into "game 4, first innings" |

## Main risks

1. Losing balls between replay and live. **Solved:** see `FanConnection`.
2. Two backend instances both running the simulator. **Solved:** see `SimulatorService.bowlIfDue`.
3. A prediction arriving in the same instant that its over starts. **Solved:** see `OverLock`.
4. Slow WebSocket clients filling server memory. **Solved:** there is no per-client queue, and blocked sends time out.
5. An LLM inventing statistics; it only ever phrases values that SQL already computed.

## Roadmap

1. Foundation, schema, authentication **(done)**
2. Scoring engine, ingestion, simulator, match and replay endpoints **(done)**
3. WebSocket, reconnect, Redis fan-out across two instances **(done)**
4. Predictions and leaderboard **(done)**
   Website **(done, brought forward from step 7; chat and AI screens come with their backends)**
5. Chat and moderation (the shared rate limiter is **done**)
6. AI commentary, Ask the Match, innings summary
7. Frontend
8. Docker Compose, end-to-end and load tests, scalability report
