import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import { initials, teamColor } from '../util.js';

export default function Chat({ matchId, auth, messages, onSignIn }) {
  const [text, setText] = useState('');
  const [err, setErr] = useState(null);
  const [busy, setBusy] = useState(false);
  const [until, setUntil] = useState(0);   // when the rate-limit cooldown ends (ms epoch)
  const [now, setNow] = useState(Date.now());
  const list = useRef(null);
  useEffect(() => { const l = list.current; if (l) l.scrollTop = l.scrollHeight; }, [messages.length]);

  useEffect(() => {
    if (!until) return undefined;
    const t = setInterval(() => {
      const n = Date.now();
      setNow(n);
      if (n >= until) { setUntil(0); setErr(null); }
    }, 200);
    return () => clearInterval(t);
  }, [until]);
  const left = until ? Math.max(0, Math.ceil((until - now) / 1000)) : 0;

  const send = async (e) => {
    e.preventDefault();
    if (!text.trim()) return;
    setBusy(true); setErr(null);
    try {
      await api(`/api/matches/${matchId}/chat`, { method: 'POST', token: auth.token, body: { text } });
      setText('');
    } catch (ex) {
      if (ex.status === 429) {
        const secs = Number(ex.retryAfter) || 10;
        setNow(Date.now()); setUntil(Date.now() + secs * 1000); setErr(null);
      } else setErr(ex.status === 422 ? 'That message was blocked. Please keep the banter friendly.' : ex.message);
    } finally { setBusy(false); }
  };

  return (
    <section className="card chat-card" aria-label="Fan chat">
      <h2>💬 Fan chat</h2>
      <ul className="chat" ref={list} aria-live="polite" aria-relevant="additions">
        {messages.length === 0 && <li className="empty"><span aria-hidden="true">💬</span><p>No messages yet. Be the first to react!</p></li>}
        {messages.map((m) => (
          <li key={m.id} className={m.userId === auth?.user.id ? 'mine' : ''}>
            <span className="avatar" style={{ background: teamColor(m.user) }} aria-hidden="true">{initials(m.user)}</span>
            <div className="bubble"><b>{m.user}</b><p>{m.text}</p></div>
          </li>
        ))}
      </ul>
      {auth ? (
        <form onSubmit={send} className="composer">
          <label className="sr" htmlFor="chat-text">Message</label>
          <input id="chat-text" value={text} maxLength={500} disabled={left > 0} placeholder={left > 0 ? 'Cooling down…' : 'Say something about that last ball…'} onChange={(e) => setText(e.target.value)} autoComplete="off" />
          <button disabled={busy || left > 0 || !text.trim()}>{left > 0 ? `${left}s` : 'Send'}</button>
        </form>
      ) : <button onClick={onSignIn}>Sign in to join the chat</button>}
      {left > 0 && (
        <div className="cooldown" role="alert">
          <span>Slow down! You can send again in <b>{left}s</b></span>
          <i style={{ width: `${Math.min(100, (left / (Number(10))) * 100)}%` }} />
        </div>
      )}
      {err && <p role="alert" className="err">{err}</p>}
    </section>
  );
}
