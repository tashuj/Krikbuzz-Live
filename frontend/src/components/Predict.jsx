import React, { useCallback, useEffect, useState } from 'react';
import { api } from '../api.js';
import { inn } from '../util.js';

const BUCKETS = [
  { id: '0-5', title: '0–5 runs', hint: 'A quiet over', icon: '🧊' },
  { id: '6-10', title: '6–10 runs', hint: 'A solid over', icon: '⚖️' },
  { id: '11+', title: '11+ runs', hint: 'Fireworks', icon: '🔥' },
];

/** Which over can be predicted next? Always the one after the last delivery (or over 0 of the next innings). */
function nextOver(card, balls) {
  const last = balls[balls.length - 1];
  if (!last) return { innings: 1, over: 0 };
  const limit = card?.oversLimit ?? 5;
  if (last.inningsEnd || last.over + 1 >= limit) return { innings: last.innings + 1, over: 0 };
  return { innings: last.innings, over: last.over + 1 };
}

export default function Predict({ matchId, auth, card, balls, board, onSignIn, toast }) {
  const [mine, setMine] = useState([]);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);
  const next = nextOver(card, balls);
  const done = mine.find((p) => p.innings === next.innings && p.over === next.over);
  const total = mine.reduce((s, p) => s + (p.points || 0), 0);

  const load = useCallback(() => {
    if (auth) api(`/api/matches/${matchId}/predictions/me`, { token: auth.token }).then(setMine).catch(() => {});
  }, [auth, matchId]);
  useEffect(load, [load, board, balls.length]);

  if (!auth) return (
    <section className="card"><h2>🎯 Predict the next over</h2>
      <div className="empty"><p>Guess how many runs the next over will bring. <b>10 points</b> for the right bucket, <b>3</b> for a neighbouring one.</p>
        <button onClick={onSignIn}>Sign in to predict</button></div></section>
  );

  const submit = async (bucket) => {
    setBusy(true); setErr(null);
    try {
      await api(`/api/matches/${matchId}/predictions`, { method: 'POST', token: auth.token, body: { ...next, bucket } });
      toast('info', `Locked in ${bucket} for over ${next.over + 1}. Good luck!`);
      load();
    } catch (e) {
      setErr(e.code === 'over_locked' ? 'Too late, that over just started. The next one will open in a moment.' : e.code === 'already_predicted' ? 'You already predicted this over.' : e.message);
      load();
    } finally { setBusy(false); }
  };

  return (
    <section className="card" aria-label="Predictions">
      <div className="split"><h2>🎯 Predict the next over</h2><span className="score-pill" title="Your total points">{total} pts</span></div>
      <p className="muted">Innings {inn(next.innings)} · Over {next.over + 1}. Picks lock when the over starts.</p>
      <div className="buckets" role="group" aria-label="Runs bucket">
        {BUCKETS.map((b) => (
          <button key={b.id} className={`bucket ${done?.bucket === b.id ? 'picked' : ''}`} disabled={busy || !!done} aria-pressed={done?.bucket === b.id} onClick={() => submit(b.id)}>
            <span aria-hidden="true" className="ic">{b.icon}</span><b>{b.title}</b><small>{b.hint}</small>
          </button>
        ))}
      </div>
      {done && <p className="ok" role="status">✔ Your pick for this over: {done.bucket}. Waiting for it to finish…</p>}
      {err && <p role="alert" className="err">{err}</p>}
      <h3>Your history</h3>
      {mine.length === 0 ? <p className="state">No predictions yet. Pick a bucket above to get started.</p> : (
        <ul className="history">
          {mine.slice(0, 8).map((p) => (
            <li key={p.id}>
              <span>Inn {inn(p.innings)} · Over {p.over + 1}</span><b>{p.bucket}</b>
              <span className={`res ${p.points === 10 ? 'win' : p.points === 3 ? 'near' : p.points === 0 ? 'miss' : ''}`}>
                {p.points == null ? 'pending' : p.points === 10 ? '+10 exact' : p.points === 3 ? '+3 close' : 'missed'}
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
