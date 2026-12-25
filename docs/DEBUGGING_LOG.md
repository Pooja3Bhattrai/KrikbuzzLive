# Debugging log

Real bugs found in this project: what we saw, how we found the cause, the fix, and the proof. Newest first.

## 2026-12-25: 600 wrong passwords, none refused

**Symptom.** The audit sent 600 wrong passwords for one account in 9 seconds. All 600 were checked.

**Cause.** Login had no limit at all. BCrypt makes each guess slower, but nothing made guessing stop.

**Fix.** `LoginGuard` takes a place in three Redis counters before the password is checked, and gives it back unless the password
was wrong. `rate-limit.lua` checks and counts in one step that nothing can interrupt.

**Mistakes this design avoids**

- *Counting after the check.* 40 simultaneous guesses would all see "0 failures so far" and all pass.
- *Clearing the counters after a success.* An attacker could log in to their own account now and then to clear their address.
- *Counting only per account.* Anyone could lock a fan out by typing five wrong passwords for them.
- *Trusting `X-Forwarded-For`.* The client writes that header, so each request could claim a new address.

**Proof.** The same attack, split over two servers: 5 checked, 595 refused with 429. 100 new accounts from one address: stopped
at 50 failures in total. 100 correct logins: all accepted. Tests: `LoginLimitIT` (9 of 10 failed before the fix), `RateLimiterIT`,
`LocalCountersTest`, `RedisDownIT`.

## 2026-12-25: the batting figures did not add up to the score

**Symptom.** The page showed 55 runs, but batting plus extras added up to 53. It stayed wrong until the next innings.

**Cause.** The page asked for the scorecard and the ball list in two requests at the same time. If the scorecard was from ball 10
and the list from ball 13, the live feed started at 14, and balls 11 to 13 never reached the figures. The headline looked right
because every ball carries the total score, which is why the bug was easy to miss.

**How it was reproduced.** By making one request slow in a browser test. Normally the window is a few milliseconds, so waiting for
the bug to appear by itself would have taken a long time.

**Fix.** `GET /api/matches/{id}/snapshot` reads everything in one `REPEATABLE READ` transaction. In the browser, `advance` moves
score, figures and ball list together, and asks for a new snapshot if a ball is missing instead of guessing.

**Proof.** The browser test failed before (score 12, figures 4) and passes now, also through the end of an innings. The backend test
`snapshotsTakenDuringPlayAlwaysAgreeWithThemselves` fails if the transaction is removed.

## 2026-12-25: a ball came 17.7 seconds late

**Symptom.** With 400,000 predictions waiting to be scored, one ball came 17.7 s after the previous one. The limit is 3 s.

**Cause.** All `@Scheduled` methods shared one Spring thread. A thread dump taken during the delay showed `ScoringWorker.scoreAll` on
`scheduling-1`, the thread that should have been bowling. Normal scoring runs elsewhere, so this only happened when the timer
found the work first, for example after a crash.

**Fix.** The simulator has its own scheduler thread (`SchedulingConfig`). Scoring has its own single thread with a queue of one, and
the timer only hands work to it.

**Proof.** Longest wait between balls: 2.73 s with 400,000 predictions and 2.71 s with 1,200,000. Stopping the server in the middle
of scoring left nothing half-written, and all 400,000 were scored after the restart. `SimulatorIsolationIT` got 0 balls in 6 s before
the fix.
