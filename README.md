# Krikbuzz Live

A real-time cricket match centre: live scores, over predictions, fan chat and grounded AI answers.

**Status: Phases 1–4 of 8, plus the website.** Accounts and roles work, and the `demo` match plays itself: a ball about every 2.5 seconds,
scored, stored, and pushed live over WebSocket with gap-free reconnects. Fans can predict
overs and climb a live leaderboard. Chat and the AI features
are not built yet. See the roadmap in [ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Run it (Linux, without Docker)

You need the PostgreSQL server binaries (`apt install postgresql`), `redis-server`, `openssl`, and JDK 21 in `.tools/jdk` or `JAVA_HOME`,
and Node.js 22.12 or newer. The browser tests also need Google Chrome.

    ./dev.sh setup      # writes .env with random secrets; never commit it
    ./dev.sh run        # starts a private PostgreSQL (5433) and Redis (6380), then the API on port 8080
    ./dev.sh web        # in a second terminal: the website on http://localhost:5173
    ./dev.sh test       # unit and integration tests
    ./dev.sh e2e        # browser tests against a separate, temporary copy of the app
    ./dev.sh stop       # stops that private PostgreSQL and Redis

- Website: http://localhost:5173
- Health: http://localhost:8080/api/health
- Live score: http://localhost:8080/api/matches/demo
- Live balls: `ws://localhost:8080/ws?matchId=demo&since=0`
- API explorer: http://localhost:8080/swagger-ui.html
- The admin's email and password are in your `.env`.

If `TEST_DB_URL` and `TEST_REDIS_PORT` are not set, integration tests try to start both with Testcontainers instead, which needs
Docker. That path has not been run yet.

## Documentation

[Architecture](docs/ARCHITECTURE.md) · [Database](docs/DATABASE_DESIGN.md) · [API](docs/API_DOCUMENTATION.md) ·
[WebSocket](docs/WEBSOCKET_FLOW.md) · [Learning guide](docs/LEARNING_GUIDE.md) · [Troubleshooting](docs/TROUBLESHOOTING.md) ·
[Debugging log](docs/DEBUGGING_LOG.md)
