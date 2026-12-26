// Garde l'appli dans le téléphone pour l'ouvrir sans réseau.
// Les heures n'y sont pas : elles restent dans la mémoire du navigateur.
const CACHE = 'mes-heures-app-v2';
const FILES = ['index.html', 'manifest.webmanifest', 'icon-180.png', 'icon-192.png', 'icon-512.png'];
const url = f => new URL(f, self.registration.scope).href;

// Une réponse issue d'une redirection est refusée à l'ouverture d'une page : on en refait une propre.
async function keep(cache, f) {
  const r = await fetch(url(f), { cache: 'no-cache' });
  if (!r.ok) throw new Error(f + ' ' + r.status);
  const body = await r.blob();
  if (f === 'index.html' && !(await body.text()).includes('<title>Mes heures</title>')) throw new Error('mauvaise page');
  await cache.put(url(f), new Response(body, { headers: { 'Content-Type': r.headers.get('Content-Type') || body.type } }));
}
self.addEventListener('install', e => e.waitUntil(
  caches.open(CACHE).then(c => Promise.all(FILES.map(f => keep(c, f)))).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(
  caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('mes-heures-app-') && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())));

self.addEventListener('fetch', e => {
  const q = e.request;
  if (q.method !== 'GET') return;
  const f = q.mode === 'navigate' ? 'index.html' : FILES.find(x => url(x) === q.url.split(/[?#]/)[0]);
  if (f) {
    // On ouvre la copie du téléphone tout de suite, et on la met à jour pour la prochaine fois.
    const fresh = caches.open(CACHE).then(c => keep(c, f)).catch(() => {});
    e.waitUntil(fresh);
    e.respondWith(caches.match(url(f)).then(r => r || fetch(q)));
  } else if (/^https:\/\/fonts\.(googleapis|gstatic)\.com\//.test(q.url)) {
    e.respondWith(caches.match(q.url).then(r => r || fetch(q).then(n => {
      const copy = n.clone();
      e.waitUntil(caches.open(CACHE).then(c => c.put(q.url, copy)));
      return n;
    })));
  }
});
