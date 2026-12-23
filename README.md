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

Last local run: `mvn test` 31/31 green; `ws-load-test.mjs` against the built jar on PostgreSQL: 50/50 clients received every ball, worst fan-out spread 3 ms, reconnect replay correct.

## Feature status

| ID | Feature | Status |
| --- | --- | --- |
| M1 | Auth + roles (BCrypt, JWT, server-side `fan`/`admin`) | Done, tested |
| M2 | Sequenced balls, unique `(match_id, seq)`, correct scorecard | Done, tested |
| M3 | WebSocket fan-out, reconnect replay before live | Done, tested (50-client script) |
| M4 | Predictions: lock, one per over, 10/3 scoring, leaderboard | Done, tested |
| M5 | Chat: realtime, 5/10 s limit (429), moderation (422) | Done, tested |
| M6a | Async per-ball AI commentary, number-guarded, fallback | Done, tested (fake LLM + fallback). Real-provider run pending |
| M6b | Ask the match, grounded, refuses unknowns | Done, tested (deterministic path). LLM fallback path not yet run against a real key |
| M7 | Responsive, accessible React UI with loading/empty/error states | Done; browser-checked in headless Chrome (see note below) |
| G1 | Redis Pub/Sub across instances | Done, verified: two instances + Redis, 50 clients on the instance with no simulator got every ball (worst spread 3 ms), reconnect replay correct |
| G2 | Innings summary with 3 highlights | Done, tested |
| Bonus: PWA | Installable app (manifest + icons), service worker, **offline scorecard** (last scorecard cached on the device, shown with an offline banner, live resumes on reconnect) | Done; verified in headless Chrome on a production build |
| Bonus: Push | **Real Web Push for wickets** (VAPID, encrypted aes128gcm, works with the tab closed) | Done; verified end to end: browser subscribes, wicket on the server, FCM accepts, service worker shows the notification |
| Bonus: Voice | Voice Ask (Web Speech API) | Written, untested |

**Note on the frontend:** `npm install` and `npm run build` succeed (Vite, 40 modules). It was driven in headless Chrome (incognito, 390px mobile then 1280px desktop) against a fresh Postgres: live status, scoreboard updating, feed + commentary, UI signup, prediction, chat over WebSocket, abuse blocked (422), Ask answer and refusal all worked. Also checked on the production build: service worker, manifest, icons, offline reload, chat cooldown countdown, toast placement. Not covered: voice Ask, screen-reader testing, iOS Safari (push there needs the app added to the Home Screen). `frontend/.npmrc` pins the public npm registry for this project only.

## AI Usage Log

**Tool / model:** Claude Code (Anthropic), model **Claude Sonnet 5.5**, used throughout the build.

**How I used it:** I did not accept the first output. I worked in small, specific prompts, ran everything, read the
results, and kept asking for corrections and more accurate behaviour. Most of my effort went into prompting precisely
(exact API contract, exact failure cases) and reviewing what came back.

| Area | What I asked for | What I kept / changed and why |
| --- | --- | --- |
| Backend | Spring Boot + JWT + Flyway, ball engine, WebSocket hub with replay | Required per-ball transactions, post-commit publishing and DB-backed replay so a reconnect never misses a ball |
| Realtime | Redis Pub/Sub fan-out (G1) | Verified with two instances and the 50-client script, not just trusting the code |
| AI guardrails | Grounded commentary, Ask with no invented numbers, moderation | Added a number guard, deterministic fallbacks and a circuit breaker; later made timeouts trip for 5 s instead of 30 s and rejected truncated replies |
| Frontend | Mobile-first React UI, one-page layout, toasts, chat cooldown | Rejected several layouts (toasts covering tabs, wasted side space, focus jumping in the sign-in form) and had them fixed |
| Bonus | PWA with offline scorecard, real Web Push for wickets | Found that push needs AES128GCM encryption for Chrome (FCM) and fixed it, then tested end to end |
| Deploy | Dockerfile, Railway config | Debugged the database URL and the LLM variable names and model with the logs |
| Tests | JUnit, Mockito, contract tests, Node load test | Required tests for locking, rate limit, moderation order and replay |

**Where I stayed sceptical:** model names and defaults (a retired Gemini model silently fell back to templates), and
LLM wording, which can colour a ball with details the data does not contain. The number guard blocks invented
numbers; it does not catch every wording problem.

## 5-day commit plan

Make real commits as each slice works (small, with tests alongside), not one dump at the end.

| Day | Commits |
| --- | --- |
| 1 | `chore: scaffold Spring Boot, Flyway schema, .gitignore, .env.example` · `feat(auth): signup/login, BCrypt, JWT filter, roles, seeding` · `test: auth + role contract tests` |
| 2 | `feat(engine): ball model, innings state, scoreboard maths` · `feat(sim): ball generator + demo match scheduler` · `feat(api): matches, balls?since, scorecard` · `test: scoreboard unit + balls contract tests` |
| 3 | `feat(ws): native WebSocket hub with replay-then-live and gap fill` · `feat(predictions): locking, scoring, leaderboard` · `test: WS replay + prediction contract tests` · `test: scripts/ws-load-test.mjs` |
| 4 | `feat(ai): LLM client with fallback + circuit breaker` · `feat(ai): async commentary, moderation, Ask with number guard, innings summary` · `feat(chat): rate limit + 422/429` · `test: AI guardrail unit tests` |
| 5 | `feat(web): React UI (scoreboard, feed, predict, chat, ask)` · `feat(web): a11y, reconnect, states` · `feat(redis): Pub/Sub bus (G1)` · `chore: Dockerfile, compose` · `docs: README, ARCHITECTURE` |
