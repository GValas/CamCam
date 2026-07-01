// Service Worker minimal : cache-first same-origin → l'app + les modèles/wasm restent
// disponibles offline après le 1ᵉʳ chargement. On exclut le gros modèle Gemma du cache SW
// (il peut être servi par range requests, mal gérées par la Cache API) : le cache HTTP du
// navigateur s'en charge. Le YOLO ONNX (petit) et les .wasm sont mis en cache normalement.
const CACHE = 'camcam-v1'

self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()))

self.addEventListener('fetch', (e) => {
  const req = e.request
  if (req.method !== 'GET') return
  const url = new URL(req.url)
  if (url.origin !== location.origin) return
  if (url.pathname.startsWith('/models/gemma')) return // trop gros / range requests

  e.respondWith(
    caches.open(CACHE).then(async (cache) => {
      const cached = await cache.match(req)
      if (cached) return cached
      try {
        const res = await fetch(req)
        if (res.ok && res.type === 'basic') cache.put(req, res.clone())
        return res
      } catch (err) {
        if (cached) return cached
        throw err
      }
    }),
  )
})
