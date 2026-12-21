// VITE_API_URL is empty when the backend serves the UI (Docker) or when using the dev proxy.
const BASE = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '');

export class ApiError extends Error {
  constructor(status, body) {
    super(body?.message || body?.error || `Request failed (${status})`);
    this.status = status;
    this.code = body?.error;
    this.retryAfter = body?.retryAfter;
  }
}

export async function api(path, { method = 'GET', token, body } = {}) {
  let res;
  try {
    res = await fetch(BASE + path, {
      method,
      headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, { message: 'Network error. Check your connection and try again.' });
  }
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    const e = new ApiError(res.status, data);
    e.retryAfter = res.headers.get('Retry-After');
    throw e;
  }
  return data;
}

export function wsUrl(matchId, since) {
  const origin = BASE || window.location.origin;
  return origin.replace(/^http/, 'ws') + `/ws?matchId=${encodeURIComponent(matchId)}&since=${since}`;
}
