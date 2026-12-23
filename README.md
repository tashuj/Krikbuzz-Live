# Krikbuzz Live

A real-time cricket match centre: live scoreboard, ball-by-ball feed with AI commentary, over predictions with a
live leaderboard, moderated fan chat, and "Ask the match". An always-live simulated match (`demo`) loops forever.

**Live demo:** https://krikbuzz-live-production-ad93a8eb.up.railway.app (seeded logins: `admin@krikbuzz.live` / `Admin@123`, `fan@krikbuzz.live` / `Fan@12345`)

**Stack:** Java 21 · Spring Boot 3.5 (Spring Security + stateless JWT, Spring Data JPA, Flyway) · native WebSocket
(`TextWebSocketHandler`, no STOMP/SockJS) · PostgreSQL · optional Redis Pub/Sub · React + Vite · JUnit 5.

> Design details, data model, concurrency notes and the "what breaks at 100,000 fans" answer: [ARCHITECTURE.md](ARCHITECTURE.md).

## Run it locally

Prerequisites: Java 21, Maven 3.9+, Node 22+, PostgreSQL 14+ (or Docker).

```bash
# 1. database (either)
scripts/dev-db.sh start                    # no Docker needed: throwaway Postgres on :5432 (or: docker compose up -d db)
# or: createdb krikbuzz  (and set DATABASE_URL / DB_USER / DB_PASSWORD)

# 2. backend (Flyway creates the schema, seeds users + the demo match, simulator starts)
cd backend && mvn spring-boot:run            # http://localhost:8080

# 3. frontend dev server with API/WebSocket proxy
cd frontend && npm install && npm run dev    # http://localhost:5173
```

One-container build (UI baked into the jar, deployable to Render/Railway): `docker build -t krikbuzz . && docker run -p 8080:8080 -e DATABASE_URL=jdbc:postgresql://host:5432/krikbuzz -e DB_USER=... -e DB_PASSWORD=... krikbuzz`.
On Render/Railway a `postgres://user:pass@host/db` `DATABASE_URL` is converted automatically. CORS allows any origin by default
(`CORS_ORIGINS`), so incognito windows and other hosts work.

### `.env.example`
Copy to `.env` (git-ignored). Everything has a local default; the ones that matter:

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection |
| `JWT_SECRET` | HS256 signing key, **set 32+ random chars in prod** |
| `ADMIN_EMAIL/PASSWORD`, `FAN_EMAIL/PASSWORD` | seeded accounts (below) |
| `LLM_API_KEY`, `LLM_PROVIDER`, `LLM_MODEL` | one key for `gemini` / `groq` / `openrouter`. **Empty = deterministic local fallbacks** |
| `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT` | optional Web Push identity; if empty, keys are generated once and stored in the DB |
| `REDIS_URL` | set to enable Redis Pub/Sub fan-out (G1); empty = in-memory |
| `SIMULATOR_ENABLED`, `SIM_INTERVAL_MS`, `SIM_OVERS` | demo match speed (default one ball / 2.5 s, 5-over innings) |
| `CORS_ORIGINS` | `*` by default |

### Seeded test logins
| Role | Email | Password |
| --- | --- | --- |
| admin | `admin@krikbuzz.live` | `Admin@123` |
| fan | `fan@krikbuzz.live` | `Fan@12345` |

Public signup always creates a `fan`. Roles live in the signed JWT and are enforced server-side
(`POST /api/matches/:id/simulate` returns 401 without a token and 403 for a fan).

## API contract

| Route | Notes |
| --- | --- |
| `GET /api/health` | `{"status":"ok"}` |
| `POST /api/auth/signup`, `/login` | `{token, user:{id,email,name,role}}`; 201 / 200, 409 duplicate email, 401 bad login, 400 invalid |
| `GET /api/matches`, `/api/matches/:id` | scorecard computed from stored balls (runs, wickets, overs = legal balls, run rate) |
| `GET /api/matches/:id/balls?since=<seq>` | `{"balls":[...]}` every ball with `seq > since`, ascending |
| `WS /ws?matchId=<id>&since=<seq>` | replays `seq > since` in order, then live. Frames: `ball`, `commentary`, `chat`, `leaderboard`, `summary` |
| `POST /api/matches/:id/predictions` | `{innings, over, bucket}`; 201, 409 `over_locked` / `already_predicted`, 400 invalid |
| `GET /api/matches/:id/leaderboard` | array of `{rank,userId,name,points,predictions,correct}` |
| `POST /api/matches/:id/chat` | `{text}`; 201, 422 blocked by moderation, 429 over 5 msgs / 10 s (with `Retry-After`) |
| `POST /api/matches/:id/ask` | `{question}` -> `{answer}` |
| `POST /api/matches/:id/simulate` | admin only. Body optional: `{"action":"ball"\|"start"\|"pause"}`, default bowls one ball now |
| extras | `GET /api/matches/:id/chat`, `/summaries`, `/predictions/me` |
| Web Push | `GET /api/push/key` (VAPID public key), `POST /api/push/subscribe {matchId, endpoint, keys}`, `POST /api/push/unsubscribe {endpoint}`. Endpoints are restricted to real browser push services (SSRF guard) |

Conventions: `over` is 0-based (over `0` is the first over, ball label `0.3`), and the same number is used in ball
frames and in predictions. A ball frame carries `seq, innings, over, ball, legal, batter, bowler, runs, extras, extraType, totalRuns, wicket, score{runs,wickets,overs,runRate}, commentary`.
Ask is open to anonymous callers (rate limited 20/min per user or IP) because each call can cost an LLM request.

## Deploy (Railway)

1. Push the repo to GitHub. Railway reads `railway.json` and builds the root `Dockerfile` (React UI + Spring Boot in one image; the first build takes several minutes).
2. In Railway: **New Project -> Deploy from GitHub repo**, then **+ New -> Database -> PostgreSQL**.
3. On the app service, **Variables**:

   | Variable | Value |
   | --- | --- |
   | `DATABASE_URL` | `${{Postgres.DATABASE_URL}}` (a `postgresql://` URL is converted to JDBC automatically) |
   | `JWT_SECRET` | 32+ random characters, e.g. `openssl rand -base64 48` |
   | `LLM_PROVIDER`, `LLM_API_KEY` | e.g. `gemini` and your key (optional; fallbacks work without) |
   | `ADMIN_PASSWORD` | recommended: change from the default |

   `PORT` is injected by Railway. Everything else has a default.
4. **Settings -> Networking -> Generate Domain**. Open the URL in an incognito window.
5. Check it: `curl https://<domain>/api/health`, then
   `ADMIN_EMAIL=admin@krikbuzz.live ADMIN_PASSWORD=<yours> node scripts/ws-load-test.mjs https://<domain> 50 6`.

Do not use a host that sleeps when idle: the demo match only advances while the server is awake.

## Tests

```bash
cd backend && mvn test            # 31 tests: unit, Mockito service tests, Web Push and Spring Boot contract tests (H2 in PostgreSQL mode, simulator off)

# 50 concurrent WebSocket clients, every ball within 1 s, plus reconnect replay (needs Node 22+, app running):
node scripts/ws-load-test.mjs http://localhost:8080 50 6
# against a deployed link, forcing balls if the loop is paused:
ADMIN_EMAIL=admin@krikbuzz.live ADMIN_PASSWORD=Admin@123 node scripts/ws-load-test.mjs https://<your-app> 50 6
```
Contract tests cover: auth + roles (401/403), `balls?since`, scorecard = sum of stored balls, prediction lock / duplicate / 10-3-0 scoring
and leaderboard, chat 422 + 429, Ask grounding and refusals, WebSocket replay ordering + live fan-out, innings summary with 3 highlights.
Unit tests cover overs/run-rate arithmetic, bucket scoring, the sliding-window limiter, moderation, and the AI number guard (hallucinated LLM output is discarded).

Last local run: `mvn test` 35/35 green; `ws-load-test.mjs` against the built jar on PostgreSQL: 50/50 clients received every ball, worst fan-out spread 3 ms, reconnect replay correct.

## Feature status

| ID | Feature | Status |
| --- | --- | --- |
| M1 | Auth + roles (BCrypt, JWT, server-side `fan`/`admin`) | Done, tested |
| M2 | Sequenced balls, unique `(match_id, seq)`, correct scorecard | Done, tested |
| M3 | WebSocket fan-out, reconnect replay before live | Done, tested (50-client script) |
| M4 | Predictions: lock, one per over, 10/3 scoring, leaderboard | Done, tested |
| M5 | Chat: realtime, 5/10 s limit (429), moderation (422) | Done, tested |
| M6a | Async per-ball AI commentary, number-guarded, fallback | Done. Every ball gets a line; boundaries and wickets are written by Gemini (live-verified), other balls use the deterministic template to stay within free-tier rate limits |
| M6b | Ask the match, grounded, refuses unknowns | Done, tested (deterministic path). LLM fallback path not yet run against a real key |
| M7 | Responsive, accessible React UI with loading/empty/error states | Done; browser-checked in headless Chrome (see note below) |
| G1 | Redis Pub/Sub across instances | Done, verified: two instances + Redis, 50 clients on the instance with no simulator got every ball (worst spread 3 ms), reconnect replay correct |
| G2 | Innings summary with 3 highlights | Done, tested |
| Bonus: PWA | Installable app (manifest + icons), service worker, **offline scorecard** (last scorecard cached on the device, shown with an offline banner, live resumes on reconnect) | Done; verified in headless Chrome on a production build |
| Bonus: Push | **Real Web Push for wickets** (VAPID, encrypted aes128gcm, works with the tab closed) | Done; verified end to end: browser subscribes, wicket on the server, FCM accepts, service worker shows the notification |
| Bonus: Voice | Voice Ask (Web Speech API) | Written, untested |

**Note on the frontend:** `npm install` and `npm run build` succeed (Vite, 40 modules). It was driven in headless Chrome (incognito, 390px mobile then 1280px desktop) against a fresh Postgres: live status, scoreboard updating, feed + commentary, UI signup, prediction, chat over WebSocket, abuse blocked (422), Ask answer and refusal all worked. Also checked on the production build: service worker, manifest, icons, offline reload, chat cooldown countdown, toast placement. Not covered: voice Ask, screen-reader testing, iOS Safari (push there needs the app added to the Home Screen). `frontend/.npmrc` pins the public npm registry for this project only.

## AI Usage Log

**Tool / model:** Claude Code (Anthropic), model **Claude Sonnet 5.5**, used from the first scaffold to the live deploy.

**How I worked with it.** I did not accept first drafts. I gave small, specific prompts (the exact API contract, the
exact failure case, the exact number I expected), ran the result, read it, and sent corrections. Most of my effort
went into prompt precision and into checking that what came back actually worked: against a real database, a real
browser, two server instances and the live URL.

### What I asked for, what I kept, what I pushed back on

| Area | What I asked for | What I kept / changed, and why |
| --- | --- | --- |
| Data and ball engine | Sequenced balls, scoreboard correct to the ball, replay | One transaction per ball with a row lock and the next `seq`; state rebuilt from the ball log, so no in-memory state to drift. Unique index on `(match_id, seq)` |
| Realtime hub | Fan-out under 1 s, reconnect replay with `since=<seq>` | Socket registered first, live frames buffered, DB replay in pages, then drain with dedupe and gap-fill. Events published only after commit |
| Scale-out (G1) | Redis Pub/Sub across 2 instances | Not trusted by reading the code: ran two instances plus Redis and the 50-client script against them |
| Predictions | Lock when the over starts, one per fan per over, 10/3/0 scoring | Shared lock against ball appends and a unique index, so a race cannot double-submit or sneak in after the over starts |
| Chat | 5 messages / 10 s, AI moderation, 422 | Order fixed as rate limit, validation, moderation, store. Moderation fails open when the LLM is down but a local blocklist (with leet-speak normalising) always runs. I asked for a live cooldown countdown instead of a generic "slow down" |
| AI commentary | One grounded line per ball, never blocking the feed | Runs on its own executor. Only boundaries and wickets call the LLM (rate limits); output must pass a number guard (digits and numbers spelled as words), a dismissal check (no "stumped" on a dot ball) and a minimum-length check, otherwise a deterministic template is used |
| Ask the match | Answers from stored data only, refuse what data cannot answer | Intent handlers over aggregates answer first; the LLM is only a fallback and is guarded. Explicit refusal for out-of-scope questions |
| Frontend | Mobile-first, accessible, one-page layout | Rejected layouts that scrolled the page, toasts covering the tabs, wasted side space on wide screens, and a sign-in field that stole focus on every live ball |
| Bonus | PWA with offline scorecard, real Web Push for wickets | Web Push failed on Chrome until I switched to AES128GCM; fixed and verified end to end (a real wicket produced a real notification). Offline reload shows the saved scorecard |
| Deploy | Dockerfile, Railway | Debugged the hosted database URL, and an LLM key saved under the wrong name plus a retired Gemini model, using the logs |
| Tests | JUnit, Mockito, contract tests, load test | 35 backend tests, plus `scripts/ws-load-test.mjs`: 50 clients, 3 ms spread locally and 43 ms worst case on the live URL |

### Problems found while verifying AI output

- A retired default Gemini model made the app silently use templates; found by checking live commentary, not by reading code.
- Gemini once returned a single word as a "commentary line" and once said a batter was stumped on a dot ball. Both led to new guards and tests.
- One timeout used to switch the app to templates for 30 s; transient errors now back off for 5 s, real errors (bad key, retired model) for 30 s.

### Where I stay sceptical

LLM wording can still colour a ball in ways the data does not support. The guards block invented numbers and
contradicting dismissals, not every wording problem. Voice Ask, screen-reader behaviour and iOS push were not tested
on real devices.

## Commit history

Built over 21 to 24 December 2026; commits are real and unedited:

| Date | Commit |
| --- | --- |
| 21 Dec | Initial commit, first backend and UI drafts (`changes`, `changes2`) |
| 23 Dec | PWA, real Web Push for wickets, one-page UI, chat cooldown, Railway config; `.env.example` cleanup |
| 24 Dec | Working Gemini default and resilient LLM breaker, stricter commentary guards, AI usage log |
