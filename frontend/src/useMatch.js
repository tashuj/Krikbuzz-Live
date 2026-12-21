import { useCallback, useEffect, useRef, useState } from 'react';
import { api, wsUrl } from './api.js';

const MAX_BALLS = 120;

/**
 * Live match state. Keeps `lastSeq`; on every (re)connect it asks the server for everything after it, so a
 * dropped phone catches up without missing a ball. Balls are de-duplicated by seq, and a seq gap triggers a REST catch-up.
 */
export function useMatch(matchId, onWicket) {
  const [card, setCard] = useState(null);
  const [balls, setBalls] = useState([]);
  const [chat, setChat] = useState([]);
  const [board, setBoard] = useState([]);
  const [summaries, setSummaries] = useState([]);
  const [status, setStatus] = useState('connecting'); // connecting | live | reconnecting
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(true);
  const lastSeq = useRef(0);
  const cardRef = useRef(null);
  const wicketCb = useRef(onWicket);
  wicketCb.current = onWicket;
  cardRef.current = card;

  const addBalls = useCallback((incoming) => {
    setBalls((prev) => {
      const bySeq = new Map(prev.map((b) => [b.seq, b]));
      for (const b of incoming) if (!bySeq.has(b.seq)) bySeq.set(b.seq, b); else bySeq.set(b.seq, { ...bySeq.get(b.seq), ...b, commentary: b.commentary ?? bySeq.get(b.seq).commentary });
      return [...bySeq.values()].sort((a, b) => a.seq - b.seq).slice(-MAX_BALLS);
    });
    for (const b of incoming) lastSeq.current = Math.max(lastSeq.current, b.seq);
  }, []);

  const refreshCard = useCallback(async () => {
    const c = await api(`/api/matches/${matchId}`);
    setCard(c);
    return c;
  }, [matchId]);

  const refreshBoard = useCallback(() => api(`/api/matches/${matchId}/leaderboard`).then(setBoard).catch(() => {}), [matchId]);

  // initial load
  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        setLoading(true);
        const c = await api(`/api/matches/${matchId}`);
        if (cancelled) return;
        setCard(c);
        const since = Math.max(0, c.lastSeq - 40);
        const [b, ch, lb, sm] = await Promise.all([
          api(`/api/matches/${matchId}/balls?since=${since}`),
          api(`/api/matches/${matchId}/chat`),
          api(`/api/matches/${matchId}/leaderboard`),
          api(`/api/matches/${matchId}/summaries`),
        ]);
        if (cancelled) return;
        addBalls(b.balls);
        setChat(ch); setBoard(lb); setSummaries(sm);
        lastSeq.current = c.lastSeq;
        setError(null);
      } catch (e) {
        if (!cancelled) setError(e.message);
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => { cancelled = true; };
  }, [matchId, addBalls]);

  // websocket with backoff
  useEffect(() => {
    if (loading || error) return undefined;
    let ws, timer, attempt = 0, closed = false;

    const catchUp = async () => {
      const r = await api(`/api/matches/${matchId}/balls?since=${lastSeq.current}`);
      addBalls(r.balls);
    };

    const onFrame = (f) => {
      switch (f.type) {
        case 'ball':
          if (f.seq > lastSeq.current + 1 && lastSeq.current > 0) catchUp().catch(() => {});
          addBalls([f]);
          setCard((c) => (c ? patchCard(c, f) : c));
          if (f.inningsEnd || (cardRef.current && f.innings !== cardRef.current.current?.innings)) refreshCard().catch(() => {});
          wicketCb.current?.(f);
          break;
        case 'commentary':
          setBalls((p) => p.map((b) => (b.seq === f.seq ? { ...b, commentary: f.text } : b)));
          break;
        case 'chat':
          setChat((p) => (p.some((m) => m.id === f.id) ? p : [...p, f].slice(-100)));
          break;
        case 'leaderboard':
          setBoard(f.leaderboard);
          break;
        case 'summary':
          setSummaries((p) => [f, ...p.filter((s) => s.innings !== f.innings)].slice(0, 4));
          break;
        default:
      }
    };

    const open = () => {
      setStatus(attempt === 0 ? 'connecting' : 'reconnecting');
      ws = new WebSocket(wsUrl(matchId, lastSeq.current));
      ws.onopen = () => { attempt = 0; setStatus('live'); refreshCard().catch(() => {}); };
      ws.onmessage = (ev) => { try { onFrame(JSON.parse(ev.data)); } catch { /* ignore malformed frame */ } };
      ws.onclose = () => {
        if (closed) return;
        setStatus('reconnecting');
        timer = setTimeout(open, Math.min(10000, 500 * 2 ** attempt++) + Math.random() * 300);
      };
      ws.onerror = () => ws.close();
    };
    const wake = () => { if (document.visibilityState === 'visible' && ws && ws.readyState > 1) { clearTimeout(timer); open(); } };
    open();
    window.addEventListener('online', wake);
    document.addEventListener('visibilitychange', wake);
    return () => {
      closed = true; clearTimeout(timer);
      window.removeEventListener('online', wake);
      document.removeEventListener('visibilitychange', wake);
      ws && ws.close();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [matchId, loading, error]);

  return { card, balls, chat, board, summaries, status, error, loading, refreshBoard, setChat };
}

function patchCard(c, f) {
  const cur = { ...(c.current || {}), innings: f.innings, runs: f.score.runs, wickets: f.score.wickets, overs: f.score.overs, runRate: f.score.runRate, completed: f.inningsEnd };
  return { ...c, lastSeq: f.seq, current: cur, innings: (c.innings || []).map((i) => (i.innings === f.innings ? { ...i, ...cur } : i)) };
}
