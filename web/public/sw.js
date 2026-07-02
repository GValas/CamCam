// Service Worker : network-first pour l'app (HTML, bundles, glue ORT — noms non hashés ou
// point d'entrée : une rebuild doit être visible au chargement suivant), cache-first pour
// l'immuable (/assets/ hashés par Vite, /models/). On exclut le gros modèle Gemma du cache SW
// (il peut être servi par range requests, mal gérées par la Cache API) : le cache HTTP du
// navigateur s'en charge. Offline : tout retombe sur le cache.
const CACHE = 'camcam-v2'

self.addEventListener('install', () => self.skipWaiting())

self.addEventListener('activate', (e) =>
  e.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  ),
)

self.addEventListener('fetch', (e) => {
  const req = e.request
  if (req.method !== 'GET') return
  const url = new URL(req.url)
  if (url.origin !== location.origin) return
  if (url.pathname.startsWith('/models/gemma')) return // trop gros / range requests

  const immutable = url.pathname.startsWith('/assets/') || url.pathname.startsWith('/models/')
  e.respondWith(immutable ? cacheFirst(e, req) : networkFirst(e, req))
})

async function cacheFirst(e, req) {
  const cache = await caches.open(CACHE)
  const cached = await cache.match(req)
  if (cached) return cached
  const res = await fetch(req)
  putInCache(e, cache, req, res)
  return res
}

async function networkFirst(e, req) {
  const cache = await caches.open(CACHE)
  try {
    const res = await fetch(req)
    putInCache(e, cache, req, res)
    return res
  } catch (err) {
    const cached = await cache.match(req)
    if (cached) return cached
    throw err
  }
}

function putInCache(e, cache, req, res) {
  if (res.ok && res.type === 'basic') {
    // waitUntil : l'écriture survit à la réponse (sinon elle peut être annulée).
    e.waitUntil(cache.put(req, res.clone()))
  }
}
