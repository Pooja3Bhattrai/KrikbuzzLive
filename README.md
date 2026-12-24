# Krikbuzz Live

A real-time cricket match centre: live scores, over predictions, fan chat and grounded AI answers.

**Status: Phase 4 of 8.** Accounts and roles work, and the `demo` match plays itself: a ball about every 2.5 seconds,
scored, stored, and pushed live over WebSocket with gap-free reconnects. Fans can predict
overs and climb a live leaderboard. There is no UI yet. See the roadmap in [ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Run it (Linux, without Docker)

You need the PostgreSQL server binaries (`apt install postgresql`), `redis-server`, `openssl`, and JDK 21 in `.tools/jdk` or `JAVA_HOME`.

    ./dev.sh setup      # writes .env with random secrets; never commit it
    ./dev.sh run        # starts a private PostgreSQL (5433) and Redis (6380), then the API on port 8080
    ./dev.sh test       # unit and integration tests
    ./dev.sh stop       # stops that private PostgreSQL and Redis

- Health: http://localhost:8080/api/health
- Live score: http://localhost:8080/api/matches/demo
- Live balls: `ws://localhost:8080/ws?matchId=demo&since=0`
- API explorer: http://localhost:8080/swagger-ui.html
- The admin's email and password are in your `.env`.

If `TEST_DB_URL` and `TEST_REDIS_PORT` are not set, integration tests try to start both with Testcontainers instead, which needs
Docker. That path has not been run yet.

## Documentation

[Architecture](docs/ARCHITECTURE.md) · [Database](docs/DATABASE_DESIGN.md) · [API](docs/API_DOCUMENTATION.md) ·
[WebSocket](docs/WEBSOCKET_FLOW.md) · [Learning guide](docs/LEARNING_GUIDE.md) · [Troubleshooting](docs/TROUBLESHOOTING.md)
