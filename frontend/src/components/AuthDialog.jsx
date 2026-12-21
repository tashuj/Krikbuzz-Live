import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';

export default function AuthDialog({ onClose, onAuth }) {
  const [mode, setMode] = useState('login');
  const [f, setF] = useState({ email: '', password: '', name: '' });
  const [err, setErr] = useState(null);
  const [busy, setBusy] = useState(false);
  const first = useRef(null);
  useEffect(() => {
    first.current?.focus();
    const esc = (e) => e.key === 'Escape' && onClose();
    document.addEventListener('keydown', esc);
    return () => document.removeEventListener('keydown', esc);
  }, [onClose, mode]);

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true); setErr(null);
    try {
      const body = mode === 'login' ? { email: f.email, password: f.password } : f;
      onAuth(await api(`/api/auth/${mode === 'login' ? 'login' : 'signup'}`, { method: 'POST', body }));
    } catch (ex) {
      setErr(ex.status === 401 ? 'Wrong email or password.' : ex.status === 409 ? 'That email is already registered.' : ex.message);
    } finally { setBusy(false); }
  };
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });

  return (
    <div className="overlay" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <form className="dialog card" role="dialog" aria-modal="true" aria-labelledby="auth-title" onSubmit={submit}>
        <p className="logo-big" aria-hidden="true">🏏</p><h2 id="auth-title">{mode === 'login' ? 'Sign in' : 'Create account'}</h2>
        {mode === 'signup' && <><label htmlFor="a-name">Name</label><input id="a-name" ref={first} value={f.name} onChange={set('name')} required maxLength={60} autoComplete="name" /></>}
        <label htmlFor="a-email">Email</label>
        <input id="a-email" ref={mode === 'login' ? first : null} type="email" value={f.email} onChange={set('email')} required autoComplete="email" />
        <label htmlFor="a-pw">Password</label>
        <input id="a-pw" type="password" value={f.password} onChange={set('password')} required minLength={6} autoComplete={mode === 'login' ? 'current-password' : 'new-password'} />
        {err && <p role="alert" className="err">{err}</p>}
        <div className="row">
          <button disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Sign up'}</button>
          <button type="button" className="ghost" onClick={() => { setMode(mode === 'login' ? 'signup' : 'login'); setErr(null); }}>
            {mode === 'login' ? 'New here? Sign up' : 'Have an account? Sign in'}
          </button>
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
        </div>
        <div className="row">
          {mode === 'login' && <button type="button" className="ghost small" onClick={() => setF({ ...f, email: 'fan@krikbuzz.live', password: 'Fan@12345' })}>Fill demo fan login</button>}
        </div>
      </form>
    </div>
  );
}
