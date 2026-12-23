# Architecture

## Overview

```mermaid
flowchart LR
  subgraph Clients
    W[React web client<br/>REST + WebSocket]
    R[Raw WS clients / test scripts]
  end
  subgraph App["Spring Boot instance (1..N)"]
    SEC[Security filter<br/>JWT roles]
    API[REST controllers<br/>auth, matches, predictions, chat, ask]
    ENG[MatchEngine<br/>one tx per ball]
    SIM[MatchSimulator<br/>scheduler, demo match]
    HUB[WsHub<br/>per-match sockets<br/>replay-then-live]
    BUS{{MessageBus}}
    AI[AiJobs on aiExecutor<br/>commentary, summary]
    LLM[LlmClient<br/>Gemini / Groq / OpenRouter<br/>or local fallback]
  end
  PG[(PostgreSQL)]
  RD[(Redis Pub/Sub<br/>optional)]
  W -->|HTTPS| SEC --> API
  W <-->|/ws?matchId&since| HUB
  R <-->|/ws| HUB
  SIM --> ENG
  API --> ENG
  ENG -->|1 commit| PG
  ENG -->|after commit| BUS
  BUS -->|local| HUB
  BUS <-->|REDIS_URL set| RD
  RD <--> HUB
  ENG -.->|async, after publish| AI --> LLM
  AI --> PG
  AI --> BUS
  API --> PG
  HUB -->|replay + gap fill| PG
```

## Data model (PostgreSQL, Flyway `V1__init.sql`)

```mermaid
erDiagram
  USERS ||--o{ PREDICTIONS : makes
  USERS ||--o{ CHAT_MESSAGES : posts
  MATCHES ||--o{ BALLS : has
  MATCHES ||--o{ PREDICTIONS : has
  MATCHES ||--o{ CHAT_MESSAGES : has
  MATCHES ||--o{ INNINGS_SUMMARIES : has
  USERS { bigint id PK  string email UK  string name  string password_hash  string role }
  MATCHES { string id PK  string team_a  string team_b  int overs_limit }
  BALLS { bigint id PK  string match_id FK  bigint seq  int innings  int over_no  int ball_in_over  bool legal  string batter  string bowler  int runs_bat  int extras  string extra_type  bool wicket  int inn_runs  int inn_wickets  int inn_legal  bool innings_end  string commentary }
  PREDICTIONS { bigint id PK  bigint user_id FK  string match_id FK  int innings  int over_no  string bucket  int points }
  CHAT_MESSAGES { bigint id PK  string match_id FK  bigint user_id FK  string text }
  INNINGS_SUMMARIES { bigint id PK  string match_id FK  int innings  string summary  string highlights }
```

Constraints that carry the guarantees:
- `UNIQUE (match_id, seq)` on `balls`: a ball has exactly one position; this is also the replay index.
- `UNIQUE (user_id, match_id, innings, over_no)` on `predictions`: no double predictions, even under a race.
- `UNIQUE (match_id, innings)` on `innings_summaries`: summary generated once.
- `balls` stores an innings snapshot (`inn_runs`, `inn_wickets`, `inn_legal`) so a replayed frame is self-contained, while `GET /api/matches` recomputes totals with SQL aggregates (the test asserts the two agree).

## How a reconnecting fan gets missed balls (walkthrough Q1)

1. The client remembers the highest `seq` it has seen and opens `/ws?matchId=demo&since=<lastSeq>`. (Browser: `useMatch.js`, with exponential backoff and an immediate retry on `online` / tab-visible.)
2. `WsHub.join` **registers the socket first**, in "replaying" mode where live frames are queued per client.
3. It then pages `seq > since` out of Postgres (`ORDER BY seq`, 500 per page) and sends them in order.
4. `finishReplay` drains the queue under the client's lock, skipping any ball with `seq <= lastSeq` (de-dup), then switches to live mode.

Why nothing is lost or duplicated: a ball is published only *after* its transaction commits. Either it was committed before the replay query (the query returns it, the queued copy is dropped as a duplicate) or after (it is published after the socket was registered, so it is queued or sent live). Registering before querying closes the gap. As a second safety net, if a live ball ever arrives with `seq > lastSeq + 1` (e.g. a lost Redis message), the hub fills the hole from the database before sending it; the browser does the same through `GET /balls?since=`.

## Concurrency

- **Ball append** (`MatchEngine.append`): one transaction takes `SELECT ... FOR UPDATE` on the `matches` row, rebuilds the innings state by replaying the stored balls of the current innings, assigns `seq = last + 1`, inserts, and scores the over's predictions if the over ended. There is no in-memory state to drift, so any instance can append (the admin `simulate` endpoint and the scheduler may run on different nodes) and a restart simply resumes.
- **Predictions vs. over start**: `PredictionService.submit` takes a *shared* row lock (`FOR SHARE`) on the same match row. Many fans can predict concurrently, but never interleaved with a ball insert, so "locked when the over starts" is decided against a consistent state. Duplicates are rejected by an explicit check and the unique index.
- **Publish after commit**: nothing reaches a socket that is not durable.
- **Slow clients**: each socket is wrapped in `ConcurrentWebSocketSessionDecorator` (3 s send limit, 512 KB buffer). A client that cannot keep up is dropped and reconnects with `since`, instead of blocking everyone.
- **Never block the feed**: commentary and summaries run on a separate bounded pool (`aiExecutor`, queue 500, rejected work is discarded). The ball frame goes out first; commentary arrives as its own `commentary` frame, keyed by `seq`.

## AI grounding and guardrails (walkthrough Q2)

| Feature | Guardrail |
| --- | --- |
| Commentary | Prompt contains only that ball's fields. Output must be one line, and **every number in it must appear in the input** (`NumberGuard`), otherwise a template built from the ball record is used. No key, timeout, 429 or bad JSON also lands on the template. A 30 s circuit breaker stops us hammering a rate-limited provider. |
| Ask the match | 1) Out-of-scope words (predictions, weather, careers, odds) are refused up front. 2) Intent handlers answer **from SQL/entity aggregates**; the text is built from stored numbers, the LLM is not involved. 3) Only questions no handler understands go to the LLM, which receives a facts sheet generated from the DB, must answer `UNKNOWN` if it cannot, and has its output rejected if it contains a number not in the sheet. 4) Anything else gets an explicit refusal. |
| Moderation | Always-on local rules (profanity, Hindi abuse, threats, leetspeak and obfuscation normalised) block with HTTP 422 with no LLM needed. If an LLM is available it is a second opinion; LLM failure fails open to the local verdict. |
| Summaries | The 3 highlights are computed from balls; the LLM may only rephrase the paragraph, under the same number guard. |

Limits to be upfront about: the number guard catches invented figures, not wrong prose (e.g. attributing a real number to the wrong player); the keyword intent router can mis-route unusual phrasing, in which case it refuses or answers a neighbouring question; local moderation is a blocklist and will miss creative abuse when no LLM key is set.

## PWA and Web Push

- **Offline scorecard:** `public/sw.js` serves the app shell and every `GET /api/matches/**` response network-first and falls back to the last good copy. On top of that, `useMatch` keeps the latest scorecard and last 40 balls in `localStorage`, so even a cold start offline shows a scorecard with an "offline" banner. On reconnect the WebSocket replays from the saved `lastSeq` and everything refreshes.
- **Wicket push:** the browser subscribes with the server's VAPID public key (`/api/push/key`, keys generated once and kept in the `settings` table so all instances agree). After a wicket ball is committed and broadcast, `PushJobs` (own thread pool) encrypts one RFC 8291 `aes128gcm` message per subscription (web-push library) and sends it with a VAPID JWT. 404/410 answers delete the dead subscription. The service worker skips the OS notification if an app window is visible, because the in-page toast already told the fan.
- **Security:** the server POSTs to subscriber-supplied URLs, so `/api/push/subscribe` only accepts https endpoints on known push-service hosts (FCM, Mozilla, Apple, Windows). Without that, the endpoint would be an SSRF vector.
- **Limits:** one subscription is per browser (not per user); iOS requires the app to be added to the Home Screen; delivery is best effort (the push service may delay or drop).

## Looping demo match

`MatchSimulator` bowls one ball per `SIM_INTERVAL_MS` (2.5 s default; spec requires at most 3 s). Innings *n* odd = team A bats, even = team B chases the first-innings total + 1. After an innings ends there is a short break, then the next innings starts, and a new "round" begins after the chase. Seq and innings numbers keep increasing forever (so reconnect replay stays valid); the scorecard and Ask only look at the current round.

## Scaling out (G1)

With `REDIS_URL` set, `RedisBus` replaces `LocalBus`: every instance publishes to `krikbuzz:match:<id>` and every instance delivers what it receives (including its own) to local sockets. Postgres stays the source of truth for replay. Run the simulator on one instance only (`SIMULATOR_ENABLED=false` elsewhere). The chat rate limiter is per instance (documented trade-off; would move to Redis counters).

## Trade-offs

- Native WebSocket + a hand-rolled hub instead of STOMP: raw clients connect directly and the replay protocol is explicit, at the cost of writing the room registry ourselves.
- Per-ball DB replay of the current innings instead of cached state: ~60 rows per ball, trivial at one ball per 2.5 s, and it makes multi-instance safe.
- Over numbers are 0-based and shared between balls and predictions.
- Data grows without bound for the looping demo (~35k balls/day). A retention job would be needed in a real deployment.
- JWT is stateless, so there is no revocation before expiry; 24 h TTL.

## What breaks first at 100,000 fans (walkthrough Q3)

In rough order:

1. **Fan-out on the publishing thread.** `WsHub.deliver` loops over sockets synchronously. At 100k sockets per match that is far too slow for a 1 s budget and one slow socket can stall the loop. Fix: shard sockets across instances (each owns ~5-10k connections), hand sends to per-instance worker pools or async writes with bounded per-client queues, and batch/compress frames.
2. **Single node connection limits**: file descriptors, Tomcat threads, heap per socket. Tune the OS limits, move to a non-blocking server (Netty/Undertow), or put a dedicated gateway tier in front. Needs an L4/L7 load balancer that supports WebSockets and sticky-free reconnect.
3. **Thundering herd on reconnect / initial load**: a network blip reconnects everyone at once and each runs a DB replay and REST calls. Fix: serve `GET /balls` and the scorecard from a short-TTL cache or CDN keyed by `lastSeq`, cache the tail of recent balls in Redis, add reconnect jitter (already in the client) and per-client replay limits.
4. **Postgres**: the single `matches` row lock serialises ball writes and predictions (fine at one write per 2.5 s, but 100k fans submitting predictions during an over boundary will queue on the shared lock). Fix: predictions through a queue/Redis write-behind, with the lock decision made from a cached "current over" value.
5. **Redis Pub/Sub** is at-most-once and every instance receives every frame; fine for tens of instances, then move to sharded channels or Redis Streams (which also gives replay).
6. **Leaderboard**: the aggregate query runs on every over end; maintain it in a Redis sorted set instead.
7. **LLM**: one commentary call per ball is fine (1 per 2.5 s regardless of fans), but Ask scales with fans: the 20/min limit, circuit breaker and deterministic-first design are the protection, plus caching answers per `(match, lastSeq, question)`.
8. **Chat**: per-instance limiter and a DB insert per message; needs Redis counters, batching, and fan-out sampling for very busy rooms.
