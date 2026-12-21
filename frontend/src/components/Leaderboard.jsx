import React from 'react';
import { initials } from '../util.js';

const MEDAL = ['🥇', '🥈', '🥉'];

export default function Leaderboard({ rows, me }) {
  const top = rows.slice(0, 3);
  return (
    <section className="card" aria-label="Leaderboard">
      <h2>🏆 Leaderboard</h2>
      {rows.length === 0 ? (
        <div className="empty"><span aria-hidden="true">🏆</span><p>No scored predictions yet. Predict an over and check back when it finishes.</p></div>
      ) : (
        <>
          <div className="podium">
            {top.map((r, i) => (
              <div key={r.userId} className={`pod p${i + 1} ${r.userId === me ? 'me' : ''}`}>
                <span className="medal" aria-hidden="true">{MEDAL[i]}</span>
                <span className="avatar big" aria-hidden="true">{initials(r.name)}</span>
                <b>{r.name}</b><span>{r.points} pts</span>
              </div>
            ))}
          </div>
          <table>
            <thead><tr><th>#</th><th>Fan</th><th>Points</th><th>Exact</th></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.userId} className={r.userId === me ? 'me' : ''}>
                  <td>{r.rank}</td><td>{r.name}{r.userId === me ? ' (you)' : ''}</td><td>{r.points}</td><td>{r.correct}/{r.predictions}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  );
}
