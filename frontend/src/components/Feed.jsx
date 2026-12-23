import React, { useMemo } from 'react';
import { Chip } from './Scoreboard.jsx';
import { inn } from '../util.js';

export default function Feed({ balls, fill = false }) {
  const groups = useMemo(() => {
    const g = [];
    for (const b of [...balls].reverse()) {
      const key = `${b.innings}-${b.over}`;
      let last = g[g.length - 1];
      if (!last || last.key !== key) { last = { key, innings: b.innings, over: b.over, runs: 0, items: [] }; g.push(last); }
      last.items.push(b);
    }
    for (const x of g) x.runs = x.items.reduce((s, b) => s + b.totalRuns, 0);
    return g;
  }, [balls]);

  if (balls.length === 0) return <section className="card"><h2>Ball by ball</h2><div className="empty"><span aria-hidden="true">🏏</span><p>No balls yet. The first delivery will show up here.</p></div></section>;
  return (
    <section className={`card feed-card ${fill ? 'fill' : ''}`} aria-label="Ball by ball feed">
      <h2>Ball by ball <span className="live-dot" aria-hidden="true" /></h2>
      <div className="feed-scroll">
      {groups.map((g) => (
        <div key={g.key} className="over-group">
          <h3><span>Over {g.over + 1}</span><span className="muted">Innings {inn(g.innings)} · {g.runs} runs</span></h3>
          <ol className="feed">
            {g.items.map((b) => (
              <li key={b.seq} className={b.wicket ? 'wicket' : b.runs === 6 ? 'six' : b.runs === 4 ? 'four' : ''}>
                <span className="over">{b.over}.{b.ball}</span>
                <Chip b={b} />
                <div>
                  <p className="who">{b.bowler} to {b.batter}</p>
                  <p className="comm">{b.commentary || <span className="typing" aria-label="Commentary loading"><i /><i /><i /></span>}</p>
                </div>
              </li>
            ))}
          </ol>
        </div>
      ))}
      </div>
    </section>
  );
}
