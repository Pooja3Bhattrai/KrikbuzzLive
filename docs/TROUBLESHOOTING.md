# Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `No .env yet` | Run `./dev.sh setup`. |
| `JWT_SECRET must be at least 32 characters` | The app refuses to start with a weak key. Set one: `openssl rand -hex 32`. |
| 503 from login | PostgreSQL is down. Run `./dev.sh db-start`. The app reconnects by itself, usually within a few seconds: the connection pool waits between retries. |
| PostgreSQL will not start | Read `.tools/postgres.log`. Port 5433 may already be in use. |
| Password authentication failed | `DB_PASSWORD` changed after the database was created. Restore the old value. |
| `Validate failed: Migrations have failed validation` | An applied migration was edited. Undo that and add a new one. |
| 401 with a token that used to work | It expired (2 h), or `JWT_SECRET` changed. Log in again. |
| `ADMIN_EMAIL belongs to a non-admin account` | That address was registered through signup. Use a different one. |
| The demo match has stopped | Look for `Simulator cannot bowl` in the log; the cause follows it. Check that `SIMULATOR_ENABLED` is not `false`. |
| `Schema-validation: missing column` | An entity field and its column name differ. `teamA` maps to `teama`, not `team_a`; add `@Column(name = ...)`. |
| `Redis unavailable; other instances fall back to polling` | Balls still arrive, up to about 1 s late. Run `./dev.sh redis-start`. |
| WebSocket refused with 403 | The page's origin is not in `WS_ALLOWED_ORIGINS`. |
| WebSocket closes with 1013 | The server could not read missed balls from PostgreSQL. Reconnect with `since`. |
| First build seems stuck | It is downloading dependencies. It took 10 minutes here; later runs took about 20 seconds. |
| Nothing opens on http://localhost:5173 | The website is a second program. Run `./dev.sh web` and keep that terminal open. |
| The website says the server is not responding properly | The API is not running. Run `./dev.sh run` in another terminal. |
| `Port 5173 is already in use` | The website is already running. Open it, or stop the other one with Ctrl+C. |
| `./dev.sh e2e` fails to start | Read `.tools/e2e.log`. Ports 8090, 5174 and 6390 must be free. |
| Login answers 429 | Too many wrong passwords. Wait for the time shown. On your own machine you can clear it: `redis-cli -p 6380 --scan --pattern 'krikbuzz:limit:*' \| xargs redis-cli -p 6380 del` |
| Behind a proxy, many fans get 429 at once | They share the proxy's address. Set `FORWARD_HEADERS_STRATEGY=native`, and only when a proxy is really in front. |
| The match page shows an error after an update | The website is newer than the running API. Restart `./dev.sh run`. |
| Commentary is always rule-based | Look for `No AI key` or `AI ... failed` in the log. Lines are also rule-based when nobody has the match open, and after `AI_COMMENTARY_PER_DAY` requests. |
| `AI paused for N s` | The provider failed three times or answered 429. Fallbacks are used, and AI is tried again after the pause. |
| `HTTP 400` or `404` from AI | Usually a wrong `AI_MODEL`, or an `AI_REASONING_EFFORT` that the model does not accept. |
| `AI_MODEL is required for OPENROUTER` | Its free models change often, so there is no safe default. Choose one at openrouter.ai/models. |
| Compose: `run ./dev.sh setup first` | `.env` is missing or incomplete. |
| Compose: WebSocket refused with 403 | Set `WS_ALLOWED_ORIGINS` to the address in your browser, for example `https://example.com`. |
