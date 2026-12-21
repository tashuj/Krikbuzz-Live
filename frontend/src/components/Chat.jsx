import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import { initials, teamColor } from '../util.js';

export default function Chat({ matchId, auth, messages, onSignIn }) {
  const [text, setText] = useState('');
  const [err, setErr] = useState(null);
  const [busy, setBusy] = useState(false);
  const list = useRef(null);
  useEffect(() => { const l = list.current; if (l) l.scrollTop = l.scrollHeight; }, [messages.length]);

  const send = async (e) => {
    e.preventDefault();
    if (!text.trim()) return;
    setBusy(true); setErr(null);
    try {
      await api(`/api/matches/${matchId}/chat`, { method: 'POST', token: auth.token, body: { text } });
      setText('');
    } catch (ex) {
      setErr(ex.status === 422 ? 'That message was blocked. Please keep the banter friendly.' : ex.status === 429 ? `Slow down! You can send again in ${ex.retryAfter || 10}s.` : ex.message);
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
          <input id="chat-text" value={text} maxLength={500} placeholder="Say something about that last ball…" onChange={(e) => setText(e.target.value)} autoComplete="off" />
          <button disabled={busy || !text.trim()}>Send</button>
        </form>
      ) : <button onClick={onSignIn}>Sign in to join the chat</button>}
      {err && <p role="alert" className="err">{err}</p>}
    </section>
  );
}
