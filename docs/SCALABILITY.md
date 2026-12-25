# Scalability

What was measured, and what is only reasoning. **100,000 fans have not been tested.**

## Measured

On one laptop (Core Ultra 5 125U) that also ran the clients, PostgreSQL and Redis. Details: [TEST_REPORT.md](TEST_REPORT.md).

| Fans | Lost or repeated balls | p50 | p99 | Server CPU | Peak memory | Database |
|---|---|---|---|---|---|---|
| 50 | 0 | 18 ms | 30 ms | 16% of one core | 505 MB | 22 transactions/s |
| 500 | 0 | 45 ms | 116 ms | 44% of one core | 663 MB | 36 transactions/s |

Ten times the fans cost about 1.6 times the database work. The reason: a server reads each ball once, however many fans watch.

An earlier test opened 2,000 connections to one server. Nothing limits that number yet.

## What breaks first (reasoning)

| Fans | First problem | Answer |
|---|---|---|
| 50 | Nothing | One server |
| 1,000 | Nothing expected; close to what was tested | A second server, so that one can fail |
| 10,000 | Open file limits, memory per connection, and everyone reconnecting after a restart | 3 to 5 servers, higher limits, a connection cap; the client already waits a random time before reconnecting |
| 100,000 | Sending: one ball is 100,000 messages of about 700 bytes, some 70 MB, in one burst. Page loads at the start: 100,000 snapshots. Chat | See below |

## 100,000 fans

1. **Connections.** 20 or more servers behind a load balancer that supports WebSocket. No sticky sessions: every server can replay from
   PostgreSQL, so a fan may reconnect anywhere.
2. **Between servers.** Redis Pub/Sub carries one tiny signal per ball per server. 20 servers are easy for it.
3. **Reading.** Cache `/snapshot` for one second in the server or a CDN. Then 100,000 page loads become one query per second per server. Move
   replays to read replicas; a replica that lags only delays a ball.
4. **Writing.** One match writes one ball every few seconds. That is not a problem. Predictions are: up to 100,000 inserts within one over. They
   use a shared lock and do not wait for each other, but would need batching or a queue in front.
5. **Chat.** This grows quadratically: 1,000 messages a second to 100,000 fans is 100 million sends a second. Large rooms must be split, or each fan
   gets a sample.
6. **AI.** Does not grow with fans for commentary. Moderation and questions do. Cache answers per topic until the next ball, and moderate in batches.

## What protects the match

- **Backpressure.** No queue per fan. A slow fan falls behind on a shared list and catches up, or is disconnected after 10 s.
- **Separate threads** for the simulator, scoring, AI commentary and rule-based commentary.
- **Limits** on logins, chat, questions and AI requests, shared through Redis.
- **Graceful degradation.**

| Down | Still works | Lost |
|---|---|---|
| AI | Everything, with rule-based text | Livelier wording, smarter moderation |
| Redis | Balls (up to 1 s late on other servers), predictions, chat on the same server | Live chat between servers, shared limits |
| One server | Everything; its fans reconnect and miss nothing | |
| PostgreSQL | Open pages keep their last state | New balls, logins, all writes |

PostgreSQL is the one part that cannot be missing. A real installation needs a replica with automatic failover.

## Delivery guarantees

Balls: in order and at least once on the wire, exactly once on the screen, because the client ignores a `seq` it has. Everything else: at most once,
and readable again over REST.

## Millions of users

Move the WebSocket servers into their own small service, keep the match engine as it is, publish balls to Kafka, and let each region have its own
consumers, cache and fan-out. Split the `balls` table by match. Not needed now, and it would cost simplicity.
