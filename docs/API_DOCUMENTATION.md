# API

This lists what is implemented now. The live version is at `/swagger-ui.html`, and the raw OpenAPI at `/v3/api-docs`.

| Method and path | Access | Success |
|---|---|---|
| `GET /api/health` | Public | 200 `{"status":"ok"}` |
| `GET /actuator/health/readiness` | Public | 200 `UP`, or 503 when the database is down |
| `POST /api/auth/signup` | Public | 201 `{token, user}` |
| `POST /api/auth/login` | Public | 200 `{token, user}`; 401 wrong email or password; 429 too many failures |
| `GET /api/matches` | Public | 200 array of matches, each with its current innings |
| `GET /api/matches/{id}` | Public | 200 `{match, batting, bowling}` for the current innings |
| `GET /api/matches/{id}/snapshot?balls=` | Public | 200 `{match, batting, bowling, balls}`, all from the same moment |
| `GET /api/matches/{id}/balls?since=&limit=` | Public | 200 `{balls, hasMore}` |
| `POST /api/matches/{id}/simulate?balls=` | ADMIN | 200 `{balls, hasMore}`: the balls just bowled |
| `POST /api/matches/{id}/predictions` | Signed in | 201 the saved prediction |
| `GET /api/matches/{id}/predictions?limit=` | Signed in | 200 `{nextOver, predictions}` for the caller |
| `GET /api/matches/{id}/leaderboard?page=&size=` | Public | 200 `{leaderboard, page, size, total, you}` |
| `POST /api/matches/{id}/chat` | Signed in | 201 the message; 422 blocked by moderation; 429 after 5 in 10 s |
| `GET /api/matches/{id}/chat?before=&limit=` | Public | 200 `{messages, hasMore}` |
| `POST /api/matches/{id}/ask` | Public | 200 `{"answer":"..."}`; 429 after 30 in a minute from one address |
| `GET /api/matches/{id}/summary` | Public | 200 `{summary}`: the innings that finished last, or null |
| `GET /ws?matchId=&since=` | Public | WebSocket upgrade; see [WEBSOCKET_FLOW.md](WEBSOCKET_FLOW.md) |
| `GET /actuator/metrics/krikbuzz.ws.connections` | ADMIN | 200 open connections on that server |
| `GET /api/me` | Signed in | 200 `{id, email, name, role}` |

Send the token as `Authorization: Bearer <token>`. It is valid for 2 hours.

Signup needs `email`, `password` (8 to 72 characters, at most 72 bytes) and `name` (up to 60). A `role` field is ignored.

After too many wrong passwords, login answers 429 with a `Retry-After` header in seconds, even if the next password is right.
Only failures count: 5 in 5 minutes for an account from one address, and 50 in 15 minutes for an account or for an address.
The answer is the same whether or not the account exists.

## Snapshot

Use it to open a match page: show it, then connect to `/ws` with `since` set to `match.lastSeq`. The last entry of `balls` is that same
ball. Do not combine `/api/matches/{id}` with `/balls` for this, because a ball can be bowled between the two requests.
`balls` is 1 to 500 (default 200).

## Balls

- `since=100` returns balls 101 onwards, oldest first. `since=0` starts at the first ball ever. Without `since` you get the
  most recent balls.
- `limit` is 1 to 500 (default 500). If `hasMore` is true, ask again with `since` set to the last `seq` you received.
- `over` and `ball` count from 1. A wide or no-ball has the same `ball` number as the delivery that follows it.
- `score` is the innings score right after that ball. `score.overs` is cricket notation: `4.2` is 4 overs and 2 balls.
- `innings` keeps increasing while the demo loops: innings 3 is the first innings of game 2.
- `commentary` is null at first and filled in later: within about 20 s with AI, about 1 s without. `commentaryStatus` is `PENDING`,
  `GENERATED` (AI) or `FALLBACK` (rules).

`simulate` needs no body and bowls 1 ball unless `balls` (1 to 300) is given.

## Predictions

    POST /api/matches/demo/predictions   {"innings":1,"over":5,"bucket":"6-10"}

- `bucket` is `0-5`, `6-10` or `11+`: all runs in the over, extras included.
- One per fan per over, for the current or the next innings. It cannot be changed or deleted.
- An over closes at its first delivery, even a wide. After that, the answer is 409.
- Points: 10 for the right bucket, 3 for the one next to it, otherwise 0. If an innings ends during an over, that over is scored
  with the runs it had.
- `status` is `OPEN`, `LOCKED`, `SCORED`, or `VOID` when the innings ended before the over was bowled.
- `nextOver` is the first over that can still be predicted.

## Leaderboard

`page` counts from 0 and `size` is 1 to 100. Fans with equal points share a rank, and the next rank is skipped: 1, 2, 2, 4. `you` is
the caller's own row when a token is sent.

## Chat

    POST /api/matches/demo/chat   {"text":"What a fantastic six!"}

- 1 to 300 characters. The answer and the live message carry `id`, `name`, `text` and `timestamp`, never the email.
- 5 messages in any 10 seconds per fan, counted by all servers together. Blocked messages count too.
- History is oldest first. `before` is a message id and `limit` is 1 to 100 (default 50).

## Ask the Match

    POST /api/matches/demo/ask   {"question":"Who is the top scorer?"}   ->   {"answer":"Ranveer Singh is the top scorer with ..."}

Up to 200 characters. It covers the score, run rate, overs, target, wickets, last wicket, extras, top scorer, best bowler, most sixes and
fours, one player's figures, a numbered over, the last over, the last ball, and who is batting or bowling. It uses the current innings unless
the question says "first innings", "second innings", "previous innings" or "this game". Anything else gets "That information is not available".

## Errors

Errors use RFC 9457 problem JSON. Validation errors add an `errors` object keyed by field.

    {"type":"about:blank","title":"Conflict","status":409,"detail":"That email is already registered","instance":"/api/auth/signup"}

| Status | Meaning |
|---|---|
| 400 | Invalid input |
| 401 | No valid token, or incorrect email or password |
| 403 | Signed in, but not allowed |
| 404 | No such match |
| 409 | Email already registered, over closed or already predicted, or the match is not simulated or not live |
| 422 | Chat message blocked by moderation |
| 429 | Too many attempts; wait for the `Retry-After` seconds |
| 503 | Database unavailable; retry after the `Retry-After` seconds |
