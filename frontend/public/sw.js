/* Krikbuzz service worker: offline app shell + offline scorecard + Web Push for wickets. */
const SHELL = 'krik-shell-v1';
const DATA = 'krik-data-v1';

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(SHELL).then((c) => c.addAll(['/', '/manifest.webmanifest', '/icons/icon-192.png', '/favicon.svg'])).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => ![SHELL, DATA].includes(k)).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

/** Network first, remember the answer, fall back to the last one when offline. */
async function networkFirst(req, cacheName) {
  const cache = await caches.open(cacheName);
  try {
    const res = await fetch(req);
    if (res.ok) cache.put(req, res.clone());
    return res;
  } catch (err) {
    const hit = await cache.match(req, { ignoreSearch: false });
    if (hit) return hit;
    if (req.mode === 'navigate') { const shell = await caches.open(SHELL).then((c) => c.match('/')); if (shell) return shell; }
    throw err;
  }
}

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (!['http:', 'https:'].includes(url.protocol)) return;
  // Scorecard, balls, leaderboard, chat history, summaries: usable offline from the last successful response.
  if (url.pathname.startsWith('/api/matches')) return e.respondWith(networkFirst(req, DATA));
  if (url.pathname.startsWith('/api/') || url.pathname === '/ws') return;      // auth, push, ask: never cached
  if (url.origin === self.location.origin) return e.respondWith(networkFirst(req, SHELL));
});

/* ---- Web Push ---- */
self.addEventListener('push', (e) => {
  let data = { title: 'Krikbuzz Live', body: 'Something happened in the match', tag: 'krik', url: '/' };
  try { data = { ...data, ...e.data.json() }; } catch { /* keep defaults */ }
  e.waitUntil((async () => {
    // If the app is open and visible, its own toast already told the fan, so don't double up.
    const wins = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    if (wins.some((c) => c.visibilityState === 'visible')) return;
    await self.registration.showNotification(data.title, {
      body: data.body, tag: data.tag, icon: '/icons/icon-192.png', badge: '/icons/icon-192.png',
      data: { url: data.url }, vibrate: [120, 60, 120], renotify: true,
    });
  })());
});

self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  const target = e.notification.data?.url || '/';
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((wins) => {
    const w = wins.find((c) => 'focus' in c);
    return w ? w.focus() : self.clients.openWindow(target);
  }));
});
