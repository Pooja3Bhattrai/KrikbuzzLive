# Architecture

## The system

```mermaid
flowchart LR
    fan["Fan's browser<br/>React, service worker"]
    nginx["nginx<br/>website files, proxy"]
    subgraph api["Spring Boot, one or more copies"]
        rest["REST + security"]
        ws["WebSocket feed"]
        sim["Simulator"]
        jobs["Background jobs:<br/>prediction scoring, commentary, summary"]
    end
    pg[("PostgreSQL<br/>source of truth")]
    redis[("Redis<br/>signals, rate limits")]
    ai["AI provider<br/>Gemini, Groq or OpenRouter"]

    fan -->|"HTTPS and WSS"| nginx
    nginx -->|"/api"| rest
    nginx -->|"/ws"| ws
    rest --> pg
    rest --> redis
    sim -->|"one transaction per ball"| pg
    sim -->|"after commit: seq only"| redis
    redis -->|"new ball"| ws
    ws -->|"reads balls after seq"| pg
    jobs --> pg
    jobs -.->|"optional, with fallback"| ai
    rest -.->|"moderation, rewording"| ai
```

## Shape: a modular monolith

One Spring Boot application, split into packages by feature. Each feature owns its controller, service and tables.

| Package | Responsibility | Status |
|---|---|---|
| `common` | Error format, health, shared configuration | Built |
| `user` | Accounts and profile | Built |
| `auth` | Signup, login, tokens, access rules, first admin | Built |
| `ratelimit` | Sliding-window limits shared through Redis; used by login, chat, questions and the AI budget | Built |
| `match` | Matches, ball ingestion, reads | Built |
| `match.scoring` | Cricket rules as pure Java: no Spring, database or clock | Built |
| `match.simulator` | Generates balls for simulated matches | Built |
| `realtime` | WebSocket connections, replay, Redis signals | Built |
| `prediction` | Predictions, scoring, leaderboard | Built |
| `frontend/` | React website: home, match centre, statistics, predictions, leaderboard, chat, questions, accounts | Built |
| `chat` | Fan chat and its moderation policy | Built |
| `ai` | Provider interface, client with timeout, retry and circuit breaker, fact check | Built |
| `commentary` | One line per ball, written in the background | Built |
| `ask` | Ask the Match: rules, SQL, optional rewording | Built |
| `summary` | A summary after each innings | Built |

**Why not microservices?** Storing a ball, updating the score and locking an over must succeed or fail together.
In one process that is one database transaction. Across services it needs sagas and has windows of inconsistency.
We scale by running several copies of the monolith. The first pieces worth extracting would be the WebSocket gateway
(limited by connections) and the AI workers (limited by a slow external API), because they scale differently.

## Ball to screen

    Simulator (every instance asks 5 times a second; the database lets one bowl every 2.5 s)
      -> transaction: lock match row -> seq = last_seq + 1 -> insert ball -> update innings -> commit
      -> after commit: signal this instance's feed, and the other instances through Redis
      -> each instance reads the new ball from PostgreSQL once -> every connection sends it
      -> later: the commentary worker takes PENDING balls -> AI or rules -> store -> broadcast

- **Signal after commit.** Signalling earlier could show fans a ball that then rolls back.
- **Sequence under a row lock.** Commit order equals sequence order, and there are no holes.
- **Redis carries hints, not balls.** PostgreSQL is the source of truth, so losing a Redis message only costs time.
- **AI is outside the path.** A slow provider delays commentary, never the score.

Reconnection, failures and measurements are in [WEBSOCKET_FLOW.md](docs/WEBSOCKET_FLOW.md).

## Data model

```mermaid
erDiagram
    users ||--o{ predictions : makes
    users ||--o{ chat_messages : writes
    users ||--o{ leaderboard : "appears on"
    matches ||--o{ players : fields
    matches ||--o{ innings : has
    matches ||--o{ match_events : logs
    matches ||--o{ predictions : receives
    matches ||--o{ chat_messages : hosts
    matches ||--o{ leaderboard : ranks
    innings ||--o{ balls : contains
    innings ||--o{ over_results : finishes
    players ||--o{ balls : "bats, bowls, is out"
    balls ||--o| ai_commentaries : "described by"
    predictions ||--o| prediction_results : "scored as"
```

- `balls` is the permanent record. `(match_id, seq)` is unique, and each ball also stores the score after it.
- `innings` and `leaderboard` hold running totals for fast reads. Both can be rebuilt from `balls` and `prediction_results`.
- The rules that must hold when two requests race are database constraints: one prediction per fan and over, one account per email.

Every table, constraint and index is explained in [DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md).

## Trade-offs

The bigger the audience, the more these matter: [SCALABILITY.md](docs/SCALABILITY.md) says what breaks first at 100,000 fans.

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
| Commentary asks AI about up to 12 balls at once, only while somebody watches, within a daily budget | There are 34,000 balls a day; free plans allow about 100 requests | Most balls get a rule-based line, and AI lines come up to 10 s later |
| Balls are claimed with a lease column, not a lock held during the AI call | No open transaction while waiting; a crashed server's balls become free by themselves | One extra update per batch |
| All AI text is checked against the facts, and our own sentence is used if anything differs | A model cannot be relied on to follow instructions | Some good sentences are refused |
| `/ask` is public, limited per address | The contract asks for no sign-in, and the data is public | Fans who share an address share the limit |
| If AI cannot moderate, a stricter word filter decides and is recorded as the moderator | Chat keeps working and nothing is approved silently | Rules miss insults that need understanding; `CHAT_WHEN_AI_IS_AWAY=reject` is the strict alternative |
| Statistics are calculated in the browser from the balls it already has | Always live, without another request | Only the current innings |
| The last scorecard is saved by the page, and the service worker never stores API answers | Offline, a fan sees the last score clearly marked "Not live" with its time | The site must have been opened once before; the score is as old as the last save |
| Voice questions use the browser's own speech recognition | No audio passes through our server, and no extra key | Not every browser has it, and then the button is hidden; Chrome sends the audio to Google |
| Demo innings numbers never reset | Sequence and prediction keys stay unique while the match loops | The UI must turn innings 7 into "game 4, first innings" |

## Main risks

1. Losing balls between replay and live. **Solved:** see `FanConnection`.
2. Two backend instances both running the simulator. **Solved:** see `SimulatorService.bowlIfDue`.
3. A prediction arriving in the same instant that its over starts. **Solved:** see `OverLock`.
4. Slow WebSocket clients filling server memory. **Solved:** there is no per-client queue, and blocked sends time out.
5. An LLM inventing statistics. **Solved:** see [AI_ARCHITECTURE.md](docs/AI_ARCHITECTURE.md).

## Still open

- No limit on signups or on WebSocket connections per address.
- Docker Compose has not been run. Tests are started by hand; GitHub only runs the check of the live site.
- Spring Boot 3.5 no longer gets free updates.
