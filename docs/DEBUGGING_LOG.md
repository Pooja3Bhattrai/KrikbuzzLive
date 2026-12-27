# Debugging log

Real bugs found in this project: what we saw, how we found the cause, the fix, and the proof. Newest first.

## 2026-12-27: the live AI stopped answering overnight

**Symptom.** From 5:41 AM the logs showed `AI summary failed: HTTP 429`, again and again. Fans saw only the rule-based texts.

**Cause.** The demo match runs day and night, and every finished innings (about every 5 minutes) asked the AI for a summary, even with nobody
watching. Together with commentary, this most likely used up the free daily quota. We inferred that from the logs, not from the provider's dashboard.

**Fix.** `SummaryService` asks the AI only for matches that somebody is watching, as commentary already did. The summary and its three
highlights are still stored for every innings.

**Proof.** `asksTheAiOnlyWhenSomebodyIsWatching` in `SummaryIT`: no AI request without viewers, one with a viewer.

## 2026-12-26: offline, the home page forgot the score

**Symptom.** Refreshing the home page without a network showed "Cannot reach the server", although the last scorecard was saved.

**Cause.** Only the match page read the saved scorecard, and only the match page saved one. The browser test covered only that page.

**Fix.** The home page now shows the saved scores with "Not live" and the time they were saved. While online it also saves the scorecard, at
most every 30 s, so a fan who never opened a match has one too.

**Proof.** A new browser test, on desktop and phone: open only the home page, go offline, reload, open the scorecard, go online again.

## 2026-12-26: a one-word team name could be swapped

**Symptom.** Found while renaming the teams to "Dhurandhar" and "King": the AI fact check accepted "Dhurandhar need 45 runs" as a rewording of
"King need 45 runs".

**Cause.** At the start of a sentence, a word counts as a name when a second capitalised word or a known verb follows. "Himalayan Hawks" had
the second word; "King need" had neither.

**Fix.** `Grounding` now also knows the verbs that follow a team, such as "need", "won", "lost" and "finished".

**Proof.** Six new cases in `GroundingTest` failed before the fix and pass now.

## 2026-12-25: a name at the start of a sentence was not seen as a name

**Symptom.** A unit test for the AI fact check failed: a correct rewording was refused.

**Cause.** `Grounding` ignored the first word of a sentence, because every sentence starts with a capital. So "Arin Vale leads" counted
one name and "It is Arin Vale" counted two. Worse, "Kohli and Arin Vale lead" would have passed.

**Fix.** The first word counts as a name when what follows shows it: another capitalised word, or a verb such as "leads".

**Proof.** `GroundingTest` now also contains an invented player at the start of the sentence.

## 2026-12-25: on a phone, the chat would open at its oldest message

**Symptom.** Noticed while fixing a failing browser test. On a phone the chat fills while its tab is hidden.

**Cause.** A hidden element has no height, so "scroll to the end" did nothing.

**Fix and proof.** `ChatPanel` scrolls again when the list gets its size (`ResizeObserver`). The browser test checks the scroll position with
more messages than fit.

## 2026-12-25: a login test failed only on a busy computer

**Symptom.** `LoginLimitIT` accepted 30 guesses instead of 12, once.

**Cause.** The test used a 3 s window, but its 60 password checks took 9 s because the computer was busy. Old attempts had expired. The code
was right and the test depended on speed.

**Fix.** 60 s windows for the two limits whose expiry is not part of a test.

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

## 2026-12-25: the offline page stayed blank

**Symptom.** With the network off, the match page opened but showed nothing. The service worker had saved the script and still said it had not.

**Cause.** The web server sent `Vary: Origin`. The service worker saved the script with a request without `Origin`, but the browser loads a
module script with one. The cache compares the headers named in `Vary`, so it found no match.

**How it was found.** The browser test failed, and its network trace showed the request for the script reaching the (missing) network.

**Fix.** `cache.match(request, { ignoreVary: true })`. This is safe because each file name contains a hash of its content.

**Proof.** `the scorecard opens without a network, and says that it is not live` failed before and passes now, on desktop and phone.
