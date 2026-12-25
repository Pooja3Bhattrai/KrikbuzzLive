# WebSocket flow

    ws://localhost:8080/ws?matchId=demo&since=123

Public, like the REST reads. `since` is the last `seq` the client already has. Without it, only new balls are sent.

| Message | Meaning |
|---|---|
| `{"type":"ball","seq":124,"data":{...}}` | One ball. `data` is the same object as in `GET /api/matches/{id}/balls`. |
| `{"type":"heartbeat","seq":124}` | Sent after 10 s without a ball. Silence for longer than that means the link is dead. |
| `{"type":"leaderboard","innings":1,"over":5,"runs":8,"leaderboard":[...]}` | An over was scored. Has the top 10, and the runs from which a client can work out its own points. |

Ball messages are replayed after a reconnect. Other messages are not: they go through Redis Pub/Sub at most once, and a
client that was away reads the leaderboard over REST.

A missing match gets HTTP 404 and bad parameters get 400, both before the connection is upgraded.

## From ball to browser

```mermaid
sequenceDiagram
    participant I as Ingestion (server A)
    participant P as PostgreSQL
    participant R as Redis
    participant FA as Feed (server A)
    participant FB as Feed (server B)
    participant C as Fans
    I->>P: commit ball 124
    I->>FA: signal
    I->>R: publish "look at match demo"
    R->>FB: signal
    FA->>P: balls after 123?
    FB->>P: balls after 123?
    FA->>C: ball 124
    FB->>C: ball 124
```

- `MatchFeed`: one per match per server. Its thread reads new balls once and keeps the latest 256 as ready-made JSON.
- `FanConnection`: one virtual thread per fan, with a cursor (the last seq sent). It repeats: send everything after the
  cursor, then wait.
- `BallSignals`: sends and receives the "look now" signals.

## Why reconnecting loses nothing

The usual approach has two modes, replay and live, and balls get lost or swapped at the switch. Here there is **one mode**.
A fan reconnecting with `since=100` is a fan whose cursor is 100. The same loop sends 101, 102, 103, 104 and then waits.

The guarantee rests on four facts:

1. Sequence numbers have no holes and commit in order (the match row lock), so "after 100" is well defined.
2. Balls are stored before anyone is told about them.
3. Only one thread writes to a connection, and its cursor only moves forward.
4. The check for new balls and the start of waiting happen under one lock, so a ball cannot slip in between unnoticed.

Recent balls come from memory. Anyone more than 256 balls behind reads pages from PostgreSQL until they catch up.

The server never sends a seq twice on one connection. Clients must still ignore any `seq` that is not greater than their
last one, because a client can lose its connection after receiving a ball but before saving its position.

## Failures

| Failure | What happens |
|---|---|
| Redis message lost, or Redis down | Each feed also polls every second, so balls arrive up to about 1 s late |
| Redis down at startup | The server starts anyway and keeps trying in the background |
| PostgreSQL down | No new balls. Connections stay open and continue when it returns |
| Fan far behind while PostgreSQL is down | Closed with 1013; the fan reconnects with `since` |
| Server killed | Fans reconnect to another server with `since` |
| Server stopped normally | Fans are told with close code 1012 |
| Fan disappears silently | A ping every 20 s; no pong for 50 s closes the connection |
| Fan reads too slowly | Falls behind on its own, without a growing queue. If one send blocks for 10 s, it is disconnected |

## Other messages

Only balls have a `seq` and are replayed. The rest is best effort, and each can be read again over REST.

| `type` | When | If one is lost |
|---|---|---|
| `leaderboard` | An over was scored | `GET /leaderboard` |
| `chat` | A message was approved | The page loads the chat again on every new connection |
| `commentary` | Lines for some balls are ready: `data` is `[{seq, text}]` | The page asks for balls that have waited too long |
| `summary` | An innings has ended | `GET /summary` |
| `heartbeat` | Nothing else was sent for 10 s | Nothing to do |

## Pub/Sub, Streams or Kafka?

| | Stored? | Missed while offline | Fits when |
|---|---|---|---|
| Redis Pub/Sub | No | Lost | The message is only a hint and the data lives elsewhere (our case) |
| Redis Streams | Yes, until trimmed | Can be re-read | Work queues of moderate size |
| Kafka | Yes, on disk, partitioned | Can be re-read by offset | High volume with many independent consumers |

We already have a durable, ordered log: the `balls` table. A second one would have to be kept consistent with it.

## Measured results

2026-12-23, on one 14-core laptop running the servers, PostgreSQL, Redis and the clients. Latency is from the ball's database
timestamp to the client, for live balls. This says nothing about real networks or larger numbers of fans.

| Scenario | Clients | Gaps | Duplicates | p50 | p99 |
|---|---|---|---|---|---|
| 2 servers, 176 random disconnects | 200 | 0 | 0 | 39 ms | 110 ms |
| 2 servers, Redis stopped, 42 disconnects | 100 | 0 | 0 | 28 ms | 983 ms |
| 2 servers, one killed with `kill -9` | 100 | 0 | 0 | 25 ms | 40 ms |
| 2 servers, one restarted normally | 100 | 0 | 0 | 27 ms | 91 ms |
| 1 server plus 30 clients that never read | 100 | 0 | 0 | 23 ms | 89 ms |

Repeat it with the app running: `node loadtest/ws-load.mjs --clients 50 --seconds 30 --drop 0.02` (Node 22 or newer).
