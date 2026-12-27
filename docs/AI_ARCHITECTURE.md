# AI architecture

One rule explains the whole design: **the model may phrase and classify, but it is never the source of a fact.**

## Layers

    chat            commentary        ask                 summary          what we want
        \               |              |                    /
                        AiClient                                           time limit, one retry, circuit breaker, metrics
                            |
                        AiProvider                                         interface
                            |
                 OpenAiCompatibleProvider                                  Gemini, Groq or OpenRouter, by configuration

Gemini, Groq and OpenRouter all accept the same "chat completions" format, so one implementation serves them. Switching is
`AI_PROVIDER`, `AI_API_KEY` and perhaps `AI_MODEL`. A provider with another format needs one new class that implements `AiProvider`.

`AiClient.complete` returns `Optional`. Empty means "use your fallback", so no caller can forget that AI may be missing.

## When the provider fails

| Problem | What happens |
|---|---|
| No key | No calls. Every feature uses its fallback at once |
| Connection dropped or HTTP 5xx | One more try, if the time limit allows it |
| Too slow | No second try: the time is used up |
| HTTP 429 | Calls stop for as long as `Retry-After` says, or a minute |
| Three failures in a row | Calls stop for 30 s, so fans do not wait for timeouts during an outage |
| Nonsense in the answer | The feature's own check refuses it and uses the fallback |

## Commentary

    ball committed (status PENDING)                      the match goes on; nothing below can delay it
      -> every second, a worker thread claims up to 12 fresh balls (lease of 14 s, FOR UPDATE SKIP LOCKED)
      -> one AI request for all of them, without an open transaction
      -> LineCheck compares each line with its ball
      -> INSERT ... ON CONFLICT DO NOTHING, status GENERATED or FALLBACK, in one statement
      -> WebSocket message {type: "commentary"}

- **Why several balls per request?** A ball every 2.5 s is 34,000 a day. On the day this was written, Groq's free plan allowed about 100
  requests a day and OpenRouter's 50. So there is at most one request per 10 s and 60 per day, only while somebody watches.
- **Every ball gets a line.** A second thread writes rule-based lines for balls older than 20 s, or at once when AI is not available.
- **Never two lines.** The lease avoids double work, and the primary key on `ball_id` guarantees the result even if a lease runs out.
- **No names.** The model gets runs, extras and the kind of wicket, but no names. The page shows the names from the ball itself.
- **LineCheck** refuses lines with a number, boundary, wicket, name, shot or fielding position that the ball record does not contain. It is a
  word list, so it is strict rather than perfect: unusual inventions could still pass, but never a wrong score, which is shown from the ball.

## Ask the Match

    question
      1. rules find the topic          "top scorer", "over 5", a player's name
         only if they cannot: the model picks one from a fixed list, or NONE
      2. our SQL builds a complete, correct sentence
      3. the model may reword that sentence
      4. Grounding: same numbers, names and sensitive words, in the same order? If not, use the sentence from step 2

**Why it cannot invent a statistic.** In step 1 the model can only return a word from our list. In step 3 it starts from the finished answer,
and step 4 compares the result. The worst it can do is choose the wrong topic, and then the answer still says what it is about.

**Prompt injection.** The fan's text reaches the model only in step 1, where the only useful output is a topic name. Step 3 never sees it. A
test makes the model "obey" an attack completely, and the answer is still right.

**Not available.** The future, opinions, other matches and players who are not in this match are recognised before any AI is asked.

## Chat moderation

    1. word filter          known abuse, with simple disguises such as "1d10t" -> 422, AI is not asked
    2. AI                   ALLOW or BLOCK; if the provider's own safety filter refuses the text -> 422
    3. no clear answer      strict-rules (default): links and contact details -> 422, the rest is approved by "rules"
                            reject: everything -> 422

`chat_messages.moderated_by` records who approved each message, so nothing is approved silently. The time limit is 4 s and no database
connection is held meanwhile. A test keeps 12 moderations waiting, more than there are database connections, and a ball is still bowled at once.

An attacker may talk the model into ALLOW. The word filter runs first and cannot be talked to, but a polite-sounding insult could pass that way.

## Innings summary

SQL collects the total, top scorer, best bowling and three highlights. The model may reword the paragraph under the same `Grounding` check. It
is stored once per innings in `match_events`.

The model is asked only while somebody is watching the match; otherwise the SQL text is stored as it is. The demo match never stops, so
asking after every innings used up the free daily quota at night. The cost: a fan who arrives on an empty site sees the plain text until the next
innings ends. Each server knows only its own viewers, so with several servers one without viewers may store the plain text first.

## Watching it

`GET /actuator/metrics/krikbuzz.ai.calls` (admin) counts calls by purpose and outcome. `krikbuzz.commentary.checked` counts accepted and refused
lines, and `krikbuzz.chat.moderated` counts decisions by moderator.

## What is proven

The automatic tests use a scripted model and a local HTTP server, so they never depend on a provider. Commentary and moderation were also checked
with Gemini on the live site, and rewording on a local copy: see [Test report](TEST_REPORT.md#real-ai). These were short checks, so how often
real lines are refused over a longer time is still unknown.
