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
| First build seems stuck | It is downloading dependencies. It took 10 minutes here; later runs took about 20 seconds. |
