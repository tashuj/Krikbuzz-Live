#!/usr/bin/env node
// Verifies: N concurrent WebSocket clients all receive every live ball within 1 s, and reconnect replay.
// Usage: node scripts/ws-load-test.mjs [baseUrl=http://localhost:8080] [clients=50] [balls=6]
// Needs Node 22+ (global WebSocket). Optional: ADMIN_EMAIL / ADMIN_PASSWORD to force balls via /simulate
// when the demo match is paused. Exit code 0 = pass, 1 = fail.
const base = (process.argv[2] || 'http://localhost:8080').replace(/\/$/, '');
const N = Number(process.argv[3] || 50);
const BALLS = Number(process.argv[4] || 6);
const wsBase = base.replace(/^http/, 'ws');
const now = () => performance.timeOrigin + performance.now();
let failed = false;
const check = (ok, msg) => { console.log(`${ok ? 'PASS' : 'FAIL'}  ${msg}`); if (!ok) failed = true; };

const get = async (p) => (await fetch(base + p)).json();

function connect(since) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${wsBase}/ws?matchId=demo&since=${since}`);
    const c = { ws, balls: [], recv: new Map(), open: false };
    ws.onopen = () => { c.open = true; resolve(c); };
    ws.onerror = (e) => reject(new Error('ws error'));
    ws.onmessage = (ev) => {
      const f = JSON.parse(ev.data);
      if (f.type === 'ball') { c.balls.push(f.seq); c.recv.set(f.seq, { at: now(), ts: Date.parse(f.ts) }); }
    };
  });
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function main() {
  const health = await get('/api/health');
  check(health.status === 'ok', `health ok at ${base}`);
  const lastSeq = (await get('/api/matches/demo')).lastSeq;
  console.log(`Connecting ${N} clients at seq ${lastSeq} ...`);
  const clients = await Promise.all(Array.from({ length: N }, () => connect(lastSeq)));
  check(clients.every((c) => c.open), `${N} clients connected`);

  let admin = null;
  if (process.env.ADMIN_EMAIL) {
    const r = await fetch(base + '/api/auth/login', { method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ email: process.env.ADMIN_EMAIL, password: process.env.ADMIN_PASSWORD }) });
    admin = (await r.json()).token;
  }
  const deadline = Date.now() + 15000 + BALLS * 4000;
  let forced = 0;
  while (Math.min(...clients.map((c) => c.balls.length)) < BALLS && Date.now() < deadline) {
    if (admin && clients[0].balls.length === forced) {
      await fetch(base + '/api/matches/demo/simulate', { method: 'POST', headers: { authorization: `Bearer ${admin}` } });
      forced++;
    }
    await sleep(250);
  }
  const min = Math.min(...clients.map((c) => c.balls.length));
  check(min >= BALLS, `every client received ${BALLS} live balls (min=${min})`);

  const seqs = clients[0].balls.slice(0, BALLS);
  let worstSpread = 0, worstLatency = 0, ordered = true;
  for (const c of clients) for (let i = 1; i < c.balls.length; i++) if (c.balls[i] <= c.balls[i - 1]) ordered = false;
  for (const s of seqs) {
    const times = clients.map((c) => c.recv.get(s)?.at).filter(Boolean);
    check(times.length === N, `ball ${s} reached ${times.length}/${N} clients`);
    worstSpread = Math.max(worstSpread, Math.max(...times) - Math.min(...times));
    const ts = clients[0].recv.get(s).ts;
    worstLatency = Math.max(worstLatency, Math.max(...times) - ts);
  }
  check(ordered, 'seq strictly increasing for every client');
  check(worstSpread < 1000, `fan-out spread across ${N} clients: worst ${worstSpread.toFixed(0)} ms (< 1000)`);
  console.log(`INFO  worst server-timestamp -> client latency ${worstLatency.toFixed(0)} ms (includes clock skew if remote)`);

  // ---- reconnect replay ----
  const c = clients[0];
  const resumeFrom = c.balls[c.balls.length - 1];
  c.ws.close();
  for (const x of clients.slice(1)) x.ws.close();
  console.log(`Client dropped at seq ${resumeFrom}; waiting for balls it will miss ...`);
  let missedTarget = resumeFrom + 2;
  while ((await get('/api/matches/demo')).lastSeq < missedTarget) {
    if (admin) await fetch(base + '/api/matches/demo/simulate', { method: 'POST', headers: { authorization: `Bearer ${admin}` } });
    await sleep(500);
  }
  const back = await connect(resumeFrom);
  await sleep(1500);
  const rest = await get(`/api/matches/demo/balls?since=${resumeFrom}`);
  const expectedFirst = rest.balls.map((b) => b.seq);
  const got = back.balls.slice(0, expectedFirst.length);
  check(expectedFirst.length >= 2, `missed ${expectedFirst.length} balls while offline`);
  check(JSON.stringify(got) === JSON.stringify(expectedFirst), 'reconnect replayed every missed ball, in order, before live ones');
  check(back.balls[0] === resumeFrom + 1, `first frame after reconnect is seq ${resumeFrom + 1}`);
  check(new Set(back.balls).size === back.balls.length, 'no duplicate seqs after reconnect');
  back.ws.close();
  console.log(failed ? '\nRESULT: FAIL' : '\nRESULT: PASS');
  process.exit(failed ? 1 : 0);
}
main().catch((e) => { console.error('ERROR', e.message); process.exit(1); });
