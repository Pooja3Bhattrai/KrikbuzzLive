// Lets the site open without a network. It keeps the page's own files only; the last scorecard is kept by the page itself
// (lib/saved.ts), and nothing under /api is ever cached here, so nobody is shown an old score as if it were live.
const CACHE = 'krikbuzz-shell-v1';

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    const page = await fetch('/', { cache: 'no-store' });
    // The first visit loads these before this worker exists, so it has to fetch them itself.
    const files = [...(await page.clone().text()).matchAll(/(?:src|href)="(\/[^"]+)"/g)].map((m) => m[1]);
    await cache.put('/', page);
    await cache.addAll(files);
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) if (name !== CACHE) await caches.delete(name);
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (request.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/api/')) return;
  if (request.mode === 'navigate') {
    // Network first, so that a new version of the site is used at once.
    event.respondWith((async () => {
      const cache = await caches.open(CACHE);
      try {
        const page = await fetch(request);
        if (page.ok) event.waitUntil(cache.put('/', page.clone()));
        return page;
      } catch {
        return (await cache.match('/', { ignoreVary: true })) ?? Response.error();
      }
    })());
  } else if (url.pathname.startsWith('/assets/') || /\.(svg|png|webmanifest)$/.test(url.pathname)) {
    event.respondWith((async () => {
      const cache = await caches.open(CACHE);
      // Servers add "Vary" for compression or origin, and then a file saved at install does not match the page's own request.
      const known = await cache.match(request, { ignoreVary: true });
      if (known) return known; // names contain a hash of the content
      const file = await fetch(request);
      if (file.ok) event.waitUntil(cache.put(request, file.clone()));
      return file;
    })());
  }
});
