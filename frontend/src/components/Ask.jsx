import React, { useRef, useState, useEffect } from 'react';
import { api } from '../api.js';

const SUGGESTIONS = ['Who is the top scorer?', 'What is the score?', 'Who has the most wickets?', 'How many sixes?', 'What is the run rate?'];
const SR = window.SpeechRecognition || window.webkitSpeechRecognition;

export default function Ask({ matchId, auth }) {
  const [q, setQ] = useState('');
  const [log, setLog] = useState([]);
  const [busy, setBusy] = useState(false);
  const [listening, setListening] = useState(false);
  const end = useRef(null);
  useEffect(() => { end.current?.scrollIntoView({ block: 'nearest' }); }, [log.length, busy]);

  const ask = async (question) => {
    if (!question.trim()) return;
    setBusy(true);
    setLog((l) => [...l, { who: 'me', text: question }]);
    setQ('');
    try {
      const r = await api(`/api/matches/${matchId}/ask`, { method: 'POST', token: auth?.token, body: { question } });
      setLog((l) => [...l, { who: 'ai', text: r.answer }]);
    } catch (e) {
      setLog((l) => [...l, { who: 'ai', text: e.status === 429 ? 'Too many questions, wait a moment.' : e.message, err: true }]);
    } finally { setBusy(false); }
  };

  const voice = () => {
    const rec = new SR();
    rec.lang = 'en-IN';
    rec.onstart = () => setListening(true);
    rec.onend = () => setListening(false);
    rec.onresult = (e) => ask(e.results[0][0].transcript);
    rec.start();
  };

  return (
    <section className="card chat-card" aria-label="Ask the match">
      <h2>✨ Ask the match</h2>
      <p className="muted small">Answers come only from recorded balls. If the data can't answer, it will say so instead of guessing.</p>
      <ul className="qa" aria-live="polite">
        {log.length === 0 && <li className="empty"><span aria-hidden="true">✨</span><p>Ask anything about this match, or tap a suggestion.</p></li>}
        {log.map((x, i) => <li key={i} className={x.who}><div className={`bubble ${x.err ? 'bad' : ''}`}>{x.text}</div></li>)}
        {busy && <li className="ai"><div className="bubble"><span className="typing"><i /><i /><i /></span></div></li>}
        <li ref={end} aria-hidden="true" />
      </ul>
      <div className="chips">{SUGGESTIONS.map((s) => <button key={s} className="ghost" onClick={() => ask(s)} disabled={busy}>{s}</button>)}</div>
      <form onSubmit={(e) => { e.preventDefault(); ask(q); }} className="composer">
        <label className="sr" htmlFor="ask-q">Question</label>
        <input id="ask-q" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Who is the top scorer?" maxLength={300} />
        {SR && <button type="button" className="ghost icon" onClick={voice} aria-label="Ask by voice" aria-pressed={listening}>{listening ? '…' : '🎤'}</button>}
        <button disabled={busy || !q.trim()}>Ask</button>
      </form>
    </section>
  );
}
