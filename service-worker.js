/* NEXORA PWA service worker.
   Network-first for pages so published updates take priority; cached page is an offline fallback. */
const CACHE_NAME = "growth-engine-pwa-v28";
const APP_SHELL = ["./", "./manifest.webmanifest", "./icon.svg"];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then((cache) => cache.addAll(APP_SHELL))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys
        .filter((key) => key.startsWith("growth-engine-pwa-") && key !== CACHE_NAME)
        .map((key) => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;

  if (request.mode === "navigate") {
    event.respondWith(
      fetch(request)
        .then((response) => {
          if (response && response.ok) {
            const copy = response.clone();
            caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
          }
          return response;
        })
        .catch(async () => {
          const cached = await caches.match(request);
          return cached || caches.match("./") || caches.match("./index.html") ||
            new Response("You are offline. Reconnect to load NEXORA.", {
              status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" }
            });
        })
    );
    return;
  }

  if (request.destination === "image" || url.pathname.endsWith("/manifest.webmanifest") ||
      url.pathname.endsWith("/icon.svg")) {
    event.respondWith(
      caches.match(request).then((cached) => cached || fetch(request).then((response) => {
        if (response && response.ok) {
          const copy = response.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
        }
        return response;
      }))
    );
  }
});

// Allow the user to apply a ready update from the in-app update prompt.
self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "NEXORA_FORCE_ACTIVATE") {
    self.skipWaiting();
  }
});
