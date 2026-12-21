import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useMatch } from './useMatch.js';
import Scoreboard from './components/Scoreboard.jsx';
import Feed from './components/Feed.jsx';
import Predict from './components/Predict.jsx';
import Leaderboard from './components/Leaderboard.jsx';
import Chat from './components/Chat.jsx';
import Ask from './components/Ask.jsx';
import AuthDialog from './components/AuthDialog.jsx';
import Toasts from './components/Toasts.jsx';
import { initials, inn } from './util.js';

const MATCH_ID = 'demo';
const TABS = [
  { id: 'feed', label: 'Feed', icon: '📺' },
  { id: 'predict', label: 'Predict', icon: '🎯' },
  { id: 'board', label: 'Board', icon: '🏆' },
  { id: 'chat', label: 'Chat', icon: '💬' },
  { id: 'ask', label: 'Ask AI', icon: '✨' },
];

function useMedia(q) {
  const [m, setM] = useState(() => window.matchMedia(q).matches);
  useEffect(() => {
    const mq = window.matchMedia(q);
    const h = () => setM(mq.matches);
    mq.addEventListener('change', h);
    return () => mq.removeEventListener('change', h);
  }, [q]);
  return m;
}

export default function App() {
  const [auth, setAuth] = useState(() => JSON.parse(localStorage.getItem('krik-auth') || 'null'));
  const [showAuth, setShowAuth] = useState(false);
  const [notify, setNotify] = useState(false);
  const [toasts, setToasts] = useState([]);
  const [hideIntro, setHideIntro] = useState(() => localStorage.getItem('krik-intro') === '1');
  const wide = useMedia('(min-width: 960px)');
  const [tab, setTab] = useState('feed');
  const toastId = useRef(0);

  const toast = useCallback((kind, text) => {
    const id = ++toastId.current;
    setToasts((t) => [...t.slice(-2), { id, kind, text }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 3200);
  }, []);

  const onBall = useCallback((b) => {
    if (b.wicket) {
      toast('wicket', `WICKET! ${b.batter} is out (${b.wicketKind}). ${b.score.runs}/${b.score.wickets}`);
      if (notify && 'Notification' in window && Notification.permission === 'granted')
        new Notification('WICKET!', { body: `${b.batter} is out (${b.wicketKind}). ${b.score.runs}/${b.score.wickets}` });
    } else if (b.runs === 6) toast('six', `SIX! ${b.batter} clears the rope`);
    else if (b.runs === 4) toast('four', `FOUR! ${b.batter} finds the boundary`);
  }, [notify, toast]);

  const m = useMatch(MATCH_ID, onBall);

  const save = (a) => { setAuth(a); a ? localStorage.setItem('krik-auth', JSON.stringify(a)) : localStorage.removeItem('krik-auth'); };
  const toggleNotify = async () => {
    if (notify) return setNotify(false);
    if (!('Notification' in window)) return toast('info', 'This browser does not support notifications.');
    const p = Notification.permission === 'granted' ? 'granted' : await Notification.requestPermission();
    setNotify(p === 'granted');
    toast('info', p === 'granted' ? 'Wicket alerts on while this page is open.' : 'Notifications are blocked in your browser settings.');
  };

  const tabs = wide ? TABS.filter((t) => t.id !== 'feed') : TABS;
  const active = tabs.some((t) => t.id === tab) ? tab : tabs[0].id;
  const onKey = (e) => {
    const i = tabs.findIndex((t) => t.id === active);
    const next = e.key === 'ArrowRight' ? i + 1 : e.key === 'ArrowLeft' ? i - 1 : null;
    if (next === null) return;
    const t = tabs[(next + tabs.length) % tabs.length];
    setTab(t.id);
    document.getElementById(`tab-${t.id}`)?.focus();
  };
  const signIn = () => setShowAuth(true);

  const extras = (
    <>
      {!auth && !hideIntro && (
                <section className="intro card" aria-label="How it works">
                  <button className="close ghost icon" aria-label="Dismiss" onClick={() => { setHideIntro(true); localStorage.setItem('krik-intro', '1'); }}>✕</button>
                  <h2>Welcome to the live match centre</h2>
                  <ol>
                    <li><b>Watch</b> every ball arrive in real time, with AI commentary.</li>
                    <li><b>Predict</b> the runs in the next over to earn points.</li>
                    <li><b>Chat</b> with fans and <b>ask the match</b> anything about the score.</li>
                  </ol>
                  <button onClick={signIn}>Sign in to play</button>
                </section>
              )}
              {m.summaries.slice(0, 1).map((s) => (
                <section key={s.innings} className="card summary" aria-label={`Innings ${inn(s.innings)} summary`}>
                  <h2>✨ Innings {inn(s.innings)} summary</h2>
                  <p>{s.summary}</p>
                  <ul>{s.highlights.map((h, i) => <li key={i}>{h}</li>)}</ul>
                </section>
              ))}
    </>
  );

  return (
    <>
      <a className="skip" href="#main">Skip to match</a>
      <header className="top">
        <h1 className="brand"><span className="logo" aria-hidden="true">🏏</span><span className="word">Krik<span>buzz</span></span> <em>Live</em></h1>
        <div className="top-right">
          <span className={`pill ${m.status}`} role="status">
            <i aria-hidden="true" /> {m.status === 'live' ? 'Live' : m.status === 'connecting' ? 'Connecting…' : 'Reconnecting…'}
          </span>
          <button className="icon ghost" aria-pressed={notify} onClick={toggleNotify} aria-label="Wicket alerts" title="Notify me when a wicket falls (while this page is open)">
            <span aria-hidden="true">{notify ? '🔔' : '🔕'}</span>
          </button>
          {auth ? (
            <button className="ghost user" onClick={() => save(null)} title="Sign out">
              <span className="avatar" aria-hidden="true">{initials(auth.user.name)}</span>
              <span className="hide-sm">{auth.user.name}</span> <small>Sign out</small>
            </button>
          ) : (
            <button onClick={signIn}>Sign in</button>
          )}
        </div>
      </header>

      <main id="main" className="layout">
        {m.loading && (
          <div className="skeleton" role="status" aria-label="Loading match">
            <div className="sk hero-sk" /><div className="sk" /><div className="sk" />
          </div>
        )}
        {m.error && (
          <div className="state error card" role="alert">
            <p><b>We couldn't load the match.</b></p><p className="muted">{m.error}</p>
            <button onClick={() => window.location.reload()}>Try again</button>
          </div>
        )}
        {!m.loading && !m.error && (
          <>
            <div className="col-main">
              <Scoreboard card={m.card} balls={m.balls} />
              {wide && extras}
            </div>
            {wide && <div className="col-feed"><Feed balls={m.balls} /></div>}
            <div className="col-side">
              <div className="tabs" role="tablist" aria-label="Match sections" onKeyDown={onKey}>
                {tabs.map((t) => (
                  <button key={t.id} id={`tab-${t.id}`} role="tab" aria-selected={active === t.id} aria-controls={`panel-${t.id}`}
                    tabIndex={active === t.id ? 0 : -1} onClick={() => setTab(t.id)}>
                    <span aria-hidden="true">{t.icon}</span><span>{t.label}</span>
                  </button>
                ))}
              </div>
              <div id={`panel-${active}`} role="tabpanel" aria-labelledby={`tab-${active}`} className="panel">
                {active === 'feed' && <>{extras}<Feed balls={m.balls} /></>}
                {active === 'predict' && <Predict matchId={MATCH_ID} auth={auth} card={m.card} balls={m.balls} board={m.board} onSignIn={signIn} toast={toast} />}
                {active === 'board' && <Leaderboard rows={m.board} me={auth?.user.id} />}
                {active === 'chat' && <Chat matchId={MATCH_ID} auth={auth} messages={m.chat} onSignIn={signIn} />}
                {active === 'ask' && <Ask matchId={MATCH_ID} auth={auth} />}
              </div>
            </div>
          </>
        )}
      </main>
      <Toasts items={toasts} />
      {showAuth && <AuthDialog onClose={() => setShowAuth(false)} onAuth={(a) => { save(a); setShowAuth(false); toast('info', `Welcome, ${a.user.name}!`); }} />}
    </>
  );
}
