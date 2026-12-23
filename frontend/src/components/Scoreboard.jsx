import React from 'react';
import { initials, plural, teamColor } from '../util.js';

export default function Scoreboard({ card, balls }) {
  if (!card) return null;
  const cur = card.current;
  if (!cur) return <section className="card hero"><p className="state">The match hasn't started yet. Balls will appear here live.</p></section>;

  const limit = card.oversLimit * 6;
  const legal = cur.legalBalls ?? 0;
  const pct = Math.min(100, Math.round((legal / limit) * 100));
  const chasing = cur.innings % 2 === 0 && card.target && !cur.completed;
  const need = chasing ? card.target - cur.runs : 0;
  const left = limit - legal;
  const rrr = chasing && left > 0 ? (need * 6 / left).toFixed(2) : null;
  const lastBall = [...balls].reverse().find((b) => b.innings === cur.innings);
  const thisOver = lastBall ? balls.filter((b) => b.innings === cur.innings && b.over === lastBall.over) : [];
  const color = teamColor(cur.battingTeam);

  return (
    <section className="card hero" aria-label="Scoreboard" style={{ '--team': color }}>
      <div className="hero-head">
        <span className={`badge ${cur.completed ? '' : 'live'}`}>{card.result ? 'RESULT' : cur.completed ? 'INNINGS BREAK' : '● LIVE'}</span>
        <span className="muted small">{card.title} · Round {card.round}</span>
      </div>

      <div aria-live="polite" aria-atomic="true">
        <div className="team-row">
          <span className="crest" style={{ background: color }} aria-hidden="true">{initials(cur.battingTeam)}</span>
          <div>
            <p className="team">{cur.battingTeam} <span className="muted">batting</span></p>
            <p className="big" aria-label={`${cur.runs} for ${cur.wickets} after ${cur.overs} overs`}>{cur.runs}<span>/{cur.wickets}</span></p>
          </div>
          <dl className="stats">
            <div><dt>Overs</dt><dd>{cur.overs}<small>/{card.oversLimit}</small></dd></div>
            <div><dt>Run rate</dt><dd>{Number(cur.runRate).toFixed(2)}</dd></div>
            {rrr && <div><dt>Req. rate</dt><dd>{rrr}</dd></div>}
          </dl>
        </div>
        <div className="progress" role="progressbar" aria-label="Overs bowled" aria-valuemin="0" aria-valuemax={limit} aria-valuenow={legal}><i style={{ width: `${pct}%` }} /></div>
        {chasing && (
          <p className="chase">{need > 0 ? <><b>{card.teamB}</b> need <b>{plural(need, 'run')}</b> from <b>{plural(left, 'ball')}</b></> : <b>Target reached!</b>}</p>
        )}
        {card.result && <p className="result">🏆 {card.result}</p>}
      </div>

      {card.innings.length > 1 && (
        <p className="muted small prev">{card.innings.filter((i) => i.innings !== cur.innings).map((i) => `${i.battingTeam} ${i.runs}/${i.wickets} (${i.overs} ov)`).join(' · ')}</p>
      )}
      {lastBall && (
        <div className="lastball" aria-label="Last ball">
          <Chip b={lastBall} />
          <p><b>{lastBall.bowler} to {lastBall.batter}</b><span>{lastBall.commentary || '…'}</span></p>
        </div>
      )}
      <div className="over-strip">
        <span className="muted small">This over</span>
        <ol aria-label="Deliveries this over">{thisOver.map((b) => <li key={b.seq}><Chip b={b} /></li>)}</ol>
      </div>
      <OverBars balls={balls} innings={cur.innings} />
    </section>
  );
}

/** Runs per over for the current innings (last 6 overs), coloured by prediction bucket, wicket dots on top. */
function OverBars({ balls, innings }) {
  const map = new Map();
  for (const b of balls) {
    if (b.innings !== innings) continue;
    const o = map.get(b.over) || { over: b.over, runs: 0, wk: 0 };
    o.runs += b.totalRuns; o.wk += b.wicket ? 1 : 0;
    map.set(b.over, o);
  }
  const overs = [...map.values()].sort((a, b) => a.over - b.over).slice(-6);
  if (overs.length === 0) return null;
  const max = Math.max(12, ...overs.map((o) => o.runs));
  return (
    <div className="bars" role="img" aria-label={`Runs per over: ${overs.map((o) => `over ${o.over + 1}, ${o.runs}`).join('; ')}`}>
      <p className="muted small">Runs per over</p>
      <div>
        {overs.map((o) => (
          <span key={o.over} className={`bar ${o.runs >= 11 ? 'hi' : o.runs >= 6 ? 'mid' : 'lo'}`}>
            <em>{o.runs}</em>
            <i style={{ height: `${Math.max(8, (o.runs / max) * 100)}%` }} />
            <u>{'●'.repeat(o.wk)}</u>
            <small>{o.over + 1}</small>
          </span>
        ))}
      </div>
    </div>
  );
}

export function Chip({ b }) {
  const txt = b.wicket ? 'W' : b.extraType === 'wide' ? 'Wd' : b.extraType === 'noball' ? `Nb${b.runs ? '+' + b.runs : ''}` : b.totalRuns === 0 ? '•' : String(b.totalRuns);
  const cls = b.wicket ? 'w' : b.totalRuns >= 6 ? 'six' : b.totalRuns === 4 ? 'four' : b.extraType ? 'x' : '';
  const label = b.wicket ? 'Wicket' : b.extraType ? `${b.extraType}, ${b.totalRuns} runs` : b.totalRuns === 0 ? 'Dot ball' : `${b.totalRuns} runs`;
  return <span className={`chip ${cls}`} aria-label={label}>{txt}</span>;
}
