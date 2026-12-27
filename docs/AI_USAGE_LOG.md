# AI usage log

What the author asked for, what the AI did, and how the result was checked. The short version is in the [README](../README.md#ai-usage-log).

**Tool:** Claude Code, an AI coding assistant by Anthropic. **Author:** Pooja Bhattrai.

## Who did what

| Author | AI |
|---|---|
| Gave the brief, the stack and the rules, and started each phase | Wrote most of the code, tests and documents |
| Decided what is listed below, and approved or refused suggestions | Suggested options and explained the trade-offs |
| Opened the site, tried it and reported what was wrong | Looked for causes, fixed them, added tests |
| Set the keys and variables on the hosting service | Checked the live site with scripts and a browser |
| Since 25 December, made every commit and push | Committed the first phases on 23 and 24 December; later only suggested commands and messages |

## Rules the author set

- No invented cricket numbers: the AI in the app may only reword facts from the database.
- No mock answers for mandatory features.
- No secrets or private data in Git. Repository public, email address private.
- Never trust a role sent by the browser.
- Never call a test passed without running it, or the site deployed without opening it.
- Keep working features; do not rewrite the application.

## Day by day

| Date | The author asked for | The AI did | Checked by |
|---|---|---|---|
| 23 Dec | The project from the brief: schema, login and roles | Tables, JWT login, FAN and ADMIN | Integration tests on a real PostgreSQL |
| 23 Dec | The next phases: scoring, simulator, live feed | Scoring rules, a match that never stops, WebSocket with replay | Unit, integration and load tests |
| 24 Dec | Predictions; then a link to see it running, and a real website | Over lock, points, leaderboard, website | Browser tests; the author opened it |
| 25 Dec | An audit of the whole repository before any change | A list of what was missing or unsafe | The author chose what to fix first |
| 25 Dec | Fix the three main audit findings | Late ball, scorecard totals, unlimited password guesses | A failing test or measurement before each fix |
| 25 Dec | Everything still missing from the official brief | Chat, moderation, commentary, Ask the Match, summary, Docker files, offline scorecard, voice | Tests, and a check of every endpoint |
| 25 Dec | Verify the AI key and deploy | Deployment on Railway, live check from GitHub | 50 fans on the live link, slowest ball 395 ms |
| 26 Dec | New names: teams Dhurandhar and King, players named after Bollywood actors | A migration that renames them | Live site; it also exposed a gap in the fact check |
| 26 Dec | Fix the home page, which showed an error without internet. The author found this and sent screenshots | Saved score on the home page | New browser test; the author checked the live site |
| 27 Dec | Are the two-server feed and the innings summary really done? Then approved a fix for wasted AI calls | Found refused AI calls in the live logs; AI is now asked for a summary only while somebody watches | New integration test; live site |
| 27 Dec | Where can an admin bowl a ball? The author logged in and found no button, then approved adding one | "Bowl a ball" button for admins | New browser test: admin, fan, guest, refusal |

## Decisions made by the author

- The repository is public, and the admin password is sent privately.
- Work on `main`, in small commits.
- Keep the audit and the preparation notes in the repository.

## Where the AI was wrong

| Mistake | Found by | Result |
|---|---|---|
| Simulator and scoring shared one thread, so a ball came 17.7 s late | Audit | Separate threads |
| Scorecard and ball list came from two requests and could disagree | Audit | One snapshot |
| Login had no limit | Audit | Limits shared through Redis |
| The fact check ignored a name at the start of a sentence, and later missed one-word team names | A failing test; the renaming | Better name rule, more tests |
| The offline score was missing on the home page | The author | Fixed, with a browser test |
| Summaries called the AI all night with nobody watching | Live logs | AI only while somebody watches |
| The fact check refused every AI summary, because it took "The" for a name | Checking the live site before submitting | Better name rule and instruction |
| Nobody could bowl a ball from the website, only through the API | The author | Button for admins |

Symptoms, causes, fixes and proof are in the [debugging log](DEBUGGING_LOG.md).

## AI inside the app

A different use: Gemini writes some commentary lines, judges chat messages, and rewords answers and summaries. Every number comes from SQL, and
the app works without AI. See [AI architecture](AI_ARCHITECTURE.md).
