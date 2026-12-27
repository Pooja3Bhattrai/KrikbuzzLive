# Krikbuzz Live

A real-time cricket match centre: live scores, over predictions, fan chat and grounded AI answers.

**Live link:** https://web-production-48ecc772.up.railway.app

Built for a full-stack assessment. The `demo` match never stops: a ball about every 2.5 seconds, scored, stored and pushed to every fan.

## Feature status

| Feature | Status |
|---|---|
| Live scoreboard, ball-by-ball feed and scorecard over WebSocket, with gap-free reconnect | Working, tested |
| Accounts with JWT and roles (FAN, ADMIN); failed logins are limited | Working, tested |
| Over predictions with a race-free lock, and a live leaderboard | Working, tested |
| Fan chat: live, stored, 5 messages per 10 s, moderated (422 when blocked) | Working, tested |
| A line of commentary for every ball, written in the background | Working, tested |
| Ask the Match: answers whose numbers come only from SQL | Working, tested |
| Innings statistics, and a summary with three highlights after each innings | Working, tested |
| Several API servers, joined by Redis Pub/Sub | Working, tested with two |
| Bonus: installable app whose last scorecard opens offline | Working, tested |
| Bonus: Ask the Match by voice, answered aloud (where the browser supports it) | Working, tested with a simulated microphone |
| AI through Gemini, Groq or OpenRouter | Commentary and moderation checked on the live site with Gemini, rewording of answers on a local copy. Groq and OpenRouter tested against a stand-in server only |
| Docker | Both images are built and run by Railway. The Compose file is **not yet run**: the development machine has no Docker |
| Deployment | Live on Railway (Singapore): website, API, PostgreSQL, Redis |

Without an AI key everything still works: commentary, moderation and answers use rules instead. See [AI architecture](docs/AI_ARCHITECTURE.md).

## Stack

Java 21, Spring Boot 3.5 (Web, Security, Data JPA, WebSocket, Validation), PostgreSQL with Flyway, Redis, React 19, TypeScript, Vite and
Tailwind CSS 4. Tests: JUnit 5, Testcontainers (optional), Vitest and Playwright.

## Run it with Docker

    ./dev.sh setup                  # writes .env with random secrets; never commit it
    docker compose up --build       # website on http://localhost:8000
    docker compose down             # stop; add -v to delete the data too

## Run it without Docker (Linux)

You need the PostgreSQL server binaries (`apt install postgresql`), `redis-server`, `openssl`, JDK 21 in `.tools/jdk` or `JAVA_HOME`,
and Node.js 22.12 or newer. The browser tests also need Google Chrome.

    ./dev.sh setup      # writes .env with random secrets; never commit it
    ./dev.sh run        # starts a private PostgreSQL (5433) and Redis (6380), then the API on port 8080
    ./dev.sh web        # in a second terminal: the website on http://localhost:5173
    ./dev.sh stop       # stops that private PostgreSQL and Redis

- Website: http://localhost:5173
- API explorer: http://localhost:8080/swagger-ui.html
- Live balls: `ws://localhost:8080/ws?matchId=demo&since=0`

## Test logins

| Role | Email | Password |
|---|---|---|
| Fan | `fan@krikbuzz.example` | `watch-cricket-live` |
| Admin | Sent privately with the submission | |

The admin sees a "Bowl a ball" button on the match page. Fans do not, and the server refuses them with 403.

The fan's password is public on purpose: it is an ordinary account without special rights. The server creates it when `DEMO_FAN_EMAIL` and
`DEMO_FAN_PASSWORD` are set, so for a local copy put both values in `.env`. You can also sign up. An admin password in a public repository
would let anyone control the match, so it is not here; on a local copy `./dev.sh setup` writes a random one into your own `.env`.

## Environment variables

[.env.example](.env.example) explains each one. Required: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`.

| Variable | Default | Meaning |
|---|---|---|
| `AI_PROVIDER`, `AI_API_KEY`, `AI_MODEL` | `gemini`, none, the provider's default | Turns AI on when a key is set |
| `AI_COMMENTARY_PER_DAY` | 60 | Share of the AI quota that commentary may use |
| `CHAT_WHEN_AI_IS_AWAY` | `strict-rules` | `reject` refuses every message that AI cannot judge |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | none | Creates the first admin at startup |
| `DEMO_FAN_EMAIL`, `DEMO_FAN_PASSWORD` | none | Creates the public fan account at startup |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | `localhost`, 6380, none | |
| `WS_ALLOWED_ORIGINS` | `http://localhost:*` | Websites that may open a WebSocket |
| `FORWARD_HEADERS_STRATEGY` | `none` | `native` only behind a reverse proxy |

## Tests

    ./dev.sh test                   # backend: unit and integration tests, on real PostgreSQL and Redis
    cd frontend && npm test         # frontend logic
    ./dev.sh e2e                    # browser tests against a separate, temporary copy of the app
    node loadtest/contract.mjs URL  # any running copy, also the live link: every endpoint, 50 fans, latency, replay
    loadtest/measure.sh 50 60       # 50 fans for 60 s: latency, lost balls, CPU, memory, database work

Results are in the [test report](docs/TEST_REPORT.md).

## AI usage log

This project was built with Claude Code, an AI coding assistant by Anthropic. It wrote most of the code, tests and documentation from the
author's requirements. The author directed the work phase by phase, set the constraints, and has made every commit since 25 December.

| Date | Work | What AI did | What the author decided or checked |
|---|---|---|---|
| 23 Dec | Schema, login, roles | Code, migrations, tests | The brief, the stack |
| 23 Dec | Scoring, simulator, replay API, WebSocket | Code, tests, load test | Started each phase |
| 24 Dec | Predictions, leaderboard, website | Code, browser tests | Asked for a real website and opened it |
| 25 Dec | Audit and three fixes: late ball, wrong scoreboard, unlimited login attempts | Found, reproduced and fixed them | Which stage to do, public repository, private email |
| 25 Dec | Chat, moderation, commentary, Ask the Match, summary, Docker files | Code, tests, documents | Constraints: no invented numbers, no mock answers, no secrets in Git |
| 25 Dec | Offline scorecard, voice, contract check | Code, tests, documents | The official brief |
| 25 Dec | Deployment and live check | Deployment, checks with 50 fans | Set the AI key, started the check, opened the live link |
| 26 Dec | New team and player names; saved score on the home page | Migration, fix, tests | Chose the names; found the home page error without internet |
| 27 Dec | Fewer AI calls; "Bowl a ball" button for admins | Found the refused AI calls in the logs, code, tests | Asked whether the two extra items were done; found that admins had no button; approved both changes |

The [full AI usage log](docs/AI_USAGE_LOG.md) lists the requests, rules, decisions and AI mistakes, and the
[debugging log](docs/DEBUGGING_LOG.md) explains each bug. In the running app, AI writes commentary, judges
chat messages and rewords answers, and it never supplies a number: [AI architecture](docs/AI_ARCHITECTURE.md).

## Documentation

[Architecture](ARCHITECTURE.md) · [Database](docs/DATABASE_DESIGN.md) · [API](docs/API_DOCUMENTATION.md) ·
[WebSocket](docs/WEBSOCKET_FLOW.md) · [AI](docs/AI_ARCHITECTURE.md) · [Scalability](docs/SCALABILITY.md) · [Learning guide](docs/LEARNING_GUIDE.md) · [Troubleshooting](docs/TROUBLESHOOTING.md) ·
[Debugging log](docs/DEBUGGING_LOG.md) · [AI usage log](docs/AI_USAGE_LOG.md) · [Test report](docs/TEST_REPORT.md) ·
[Requirements audit](docs/ROUND_2_REQUIREMENTS_AUDIT.md) · [Interview preparation](docs/INTERVIEW_PREPARATION.md)
