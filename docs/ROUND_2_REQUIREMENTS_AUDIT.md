# Requirements audit

Checked on 2026-12-25 against the official Round 2 brief (21 to 27 December 2026).

**Mandatory items count only if they work on the live link, which is https://web-production-48ecc772.up.railway.app
("Done" below means built and tested locally.)** Check it with `node loadtest/contract.mjs https://web-production-48ecc772.up.railway.app`.

| Item | Points | Local status | Open |
|---|---|---|---|
| M1 Accounts, fan and admin | 10 | Done | |
| M2 Live feed, `seq`, correct scorecard | 12 | Done | |
| M3 Realtime within 1 s, replay after reconnect | 20 | Done: 50 fans, slowest 35 ms | Live, from GitHub's network: 50 fans, nothing lost, slowest 395 ms |
| M4 Predictions and leaderboard | 15 | Done | |
| M5 Chat, 5 per 10 s, moderation with 422 | 10 | Done | Live: Gemini moderates, rules take over if it is away |
| M6 Commentary for every ball, Ask the Match | 18 | Done | Live: Gemini writes lines while somebody watches, within a daily limit; rules write the rest |
| M7 Phone, loading, empty and error states, keyboard | 15, with tests, documents and commits | Done | No screen reader was used |
| G1 Two servers through Redis | | Done | |
| G2 Innings summary, three highlights | | Done | |
| Bonus: PWA with an offline scorecard | 30 for any one | Done | Works on the live link, desktop and phone |
| Bonus: Ask by voice | same 30 | Done | Try it with a real microphone |

| Before submitting | Status |
|---|---|
| Repository public, created after 21 December | Yes, 25 December |
| No secrets in files or history | Searched, none found |
| Live link opens in a private window | Yes, checked in a clean browser on desktop and phone |
| README: setup, `.env.example`, test logins, feature status, AI usage log | Yes |
| ARCHITECTURE.md: diagram, data model, trade-offs | Yes |
| Endpoint names unchanged | Checked by `contract.mjs` |

The rest is the detailed list. **Partly** means that something is still unproven, and the last column says what.

## Endpoints

| Requirement (all mandatory) | Files | Checked by | Status |
|---|---|---|---|
| `GET /api/health` -> `{"status":"ok"}` | `HealthController` | `AuthApiIT` | Done |
| `POST /api/auth/signup`, `POST /api/auth/login` -> `{token, user}` | `AuthController`, `AuthService` | `AuthApiIT` | Done |
| `GET /api/matches` | `MatchController` | `MatchEngineIT` | Done |
| `GET /api/matches/:id/balls?since=` -> `{"balls": []}` | `MatchReader` | `MatchEngineIT` | Done; also returns `hasMore` |
| `/ws?matchId=&since=`, message `{type, seq, data}` | `realtime` | `WebSocketIT` | Done |
| `POST /api/matches/:id/predictions` | `PredictionService` | `PredictionIT` | Done |
| `GET /api/matches/:id/leaderboard` | `LeaderboardService` | `PredictionIT` | Done |
| `POST /api/matches/:id/chat` `{"text"}` | `ChatController`, `ChatService` | `ChatIT` | Done |
| `POST /api/matches/:id/ask` `{"question"}` -> `{"answer"}` | `AskController`, `AskService` | `AskIT` | Done |
| `POST /api/matches/:id/simulate`, ADMIN only | `MatchController`, `SecurityConfig` | `MatchEngineIT` | Done |
| OpenAPI for every endpoint | `@Operation` on each | `/swagger-ui.html` | Done |

## Mandatory behaviour

| Requirement | How | Checked by | Status |
|---|---|---|---|
| Demo match, a ball at least every 3 s, forever | `SimulatorService`, own thread | `SimulatorIsolationIT`; longest gap 2.73 s under load | Done |
| Correct cricket scoring; every ball stored | `match.scoring`, `BallIngestionService` | `ScoringTest`, `MatchEngineIT` | Done |
| Reconnect replays in order, nothing lost | One cursor per fan | `WebSocketIT`, browser test, load test | Done |
| Under 1 s to the fan, 50 clients | | p99 30 ms with 50, 116 ms with 500 | Done |
| Two servers through Redis Pub/Sub | `BallSignals`, `Announcements` | Two-server runs | Done |
| One prediction per fan and over, locked at the first ball, 10/3/0 points | Shared lock, unique constraint | `PredictionIT` | Done |
| Leaderboard with ties and pages | `LeaderboardService` | `PredictionIT` | Done |
| Chat: signed in, per match, live, stored | `ChatService` | `ChatIT`, browser test | Done |
| Chat: 5 messages in 10 s, shared by all servers | `RateLimiter` | `ChatIT`, two-server run | Done |
| Chat: moderation, 422, documented fallback | `ChatModerator` | `ChatIT`, `WordFilterTest` | Partly: no real AI key yet |
| AI provider that can be switched, key from the environment | `ai` | `OpenAiCompatibleProviderTest` | Partly: no real AI key yet |
| Every ball gets one line, never blocks the match | `commentary` | `CommentaryIT` | Done with rules; partly with AI |
| Ask the Match invents nothing | `ask`, `Grounding` | `AskIT` | Done |
| Roles enforced by the server; BCrypt; validation | `SecurityConfig` | `AuthApiIT` | Done |
| PostgreSQL, Flyway, constraints, indexes | `db/migration` V1 to V8 | `SchemaConstraintsIT` | Done |
| Structured logs, health checks | `application.yml` | JSON logs; readiness | Done |
| Pages: home, match, scorecard, commentary, statistics, predictions, leaderboard, chat, ask, login, signup, profile | `frontend/` | 22 browser tests | Done |
| Loading, empty, error, offline and reconnecting states; keyboard; labels | `frontend/` | Browser tests, partly by eye | Done |
| Unit, integration, WebSocket, browser and load tests | | [TEST_REPORT.md](TEST_REPORT.md) | Done |
| Load report with latency, loss, CPU, memory, database | `loadtest/measure.sh` | [TEST_REPORT.md](TEST_REPORT.md) | Done |
| Dockerfiles, Compose, health checks, volume | `docker-compose.yml` | Not run: no Docker here | Partly |
| Testcontainers where practical | `IntegrationTest` | Not run: no Docker here | Partly |
| Documents named in the brief | `docs/` | | Done |

## Optional

| Requirement | Status |
|---|---|
| Innings summary with three highlights, top scorer, best bowling | Done (`SummaryIT`) |
| Live deployment (mandatory in Round 2) | Not done: needs the code on GitHub and the author's decision |
