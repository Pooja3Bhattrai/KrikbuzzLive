# API

This lists what is implemented now. The live version is at `/swagger-ui.html`, and the raw OpenAPI at `/v3/api-docs`.

| Method and path | Access | Success |
|---|---|---|
| `GET /api/health` | Public | 200 `{"status":"ok"}` |
| `GET /actuator/health/readiness` | Public | 200 `UP`, or 503 when the database is down |
| `POST /api/auth/signup` | Public | 201 `{token, user}` |
| `POST /api/auth/login` | Public | 200 `{token, user}` |
| `GET /api/matches` | Public | 200 array of matches, each with its current innings |
| `GET /api/matches/{id}` | Public | 200 `{match, batting, bowling}` for the current innings |
| `GET /api/matches/{id}/balls?since=&limit=` | Public | 200 `{balls, hasMore}` |
| `POST /api/matches/{id}/simulate?balls=` | ADMIN | 200 `{balls, hasMore}`: the balls just bowled |
| `GET /ws?matchId=&since=` | Public | WebSocket upgrade; see [WEBSOCKET_FLOW.md](WEBSOCKET_FLOW.md) |
| `GET /actuator/metrics/krikbuzz.ws.connections` | ADMIN | 200 open connections on that server |
| `GET /api/me` | Signed in | 200 `{id, email, name, role}` |

Send the token as `Authorization: Bearer <token>`. It is valid for 2 hours.

Signup needs `email`, `password` (8 to 72 characters, at most 72 bytes) and `name` (up to 60). A `role` field is ignored.

## Balls

- `since=100` returns balls 101 onwards, oldest first. `since=0` starts at the first ball ever. Without `since` you get the
  most recent balls.
- `limit` is 1 to 500 (default 500). If `hasMore` is true, ask again with `since` set to the last `seq` you received.
- `over` and `ball` count from 1. A wide or no-ball has the same `ball` number as the delivery that follows it.
- `score` is the innings score right after that ball. `score.overs` is cricket notation: `4.2` is 4 overs and 2 balls.
- `innings` keeps increasing while the demo loops: innings 3 is the first innings of game 2.
- `commentary` is null until Phase 6.

`simulate` needs no body and bowls 1 ball unless `balls` (1 to 300) is given.

## Errors

Errors use RFC 9457 problem JSON. Validation errors add an `errors` object keyed by field.

    {"type":"about:blank","title":"Conflict","status":409,"detail":"That email is already registered","instance":"/api/auth/signup"}

| Status | Meaning |
|---|---|
| 400 | Invalid input |
| 401 | No valid token, or incorrect email or password |
| 403 | Signed in, but not allowed |
| 404 | No such match |
| 409 | Email already registered, or the match is not simulated or not live |
| 503 | Database unavailable; retry after the `Retry-After` seconds |
