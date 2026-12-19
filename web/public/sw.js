// Track service worker (adapted from LETEC+ web): the site works offline once visited. Plain JS, no build step.
//  - pages: network first, cached copy when offline
//  - hashed build files (assets/): cache first, they never change
//  - other files of the site (icons, images): network first
//  - Google and Firebase (sign-in, cloud backup): never touched, always live
const SHELL = "track-shell-v1";

self.addEventListener("install", event => {
  event.waitUntil(caches.open(SHELL)
    .then(c => c.addAll(["./", "manifest.webmanifest", "icon-192.png", "img/logo.webp",
      ...["chest", "back", "arms", "legs", "shoulders", "abs"].map(n => `img/${n}.webp`)]))
    .then(() => self.skipWaiting()));
});

self.addEventListener("activate", event => {
  event.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(k => k !== SHELL).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});

async function networkFirst(request, fallback) {
  const cache = await caches.open(SHELL);
  try {
    // "no-cache": ask the server instead of the browser's copy, so a new version shows at the next visit.
    const response = await fetch(request, { cache: "no-cache" });
    if (response.ok) cache.put(fallback ?? request, response.clone());
    return response;
  } catch (error) {
    const cached = await cache.match(fallback ?? request);
    if (cached) return cached;
    throw error;
  }
}

async function cacheFirst(request) {
  const cache = await caches.open(SHELL);
  const cached = await cache.match(request);
  if (cached) return cached;
  const response = await fetch(request);
  if (response.ok) cache.put(request, response.clone());
  return response;
}

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  const scope = new URL(self.registration.scope).pathname;
  const path = url.pathname.startsWith(scope) ? url.pathname.slice(scope.length) : url.pathname;
  if (request.mode === "navigate") event.respondWith(networkFirst(request, "./"));
  else if (path.startsWith("assets/")) event.respondWith(cacheFirst(request));
  else event.respondWith(networkFirst(request));
});

// Rest timer notification: a tap opens Track on the timer.
self.addEventListener("notificationclick", event => {
  event.notification.close();
  event.waitUntil(self.clients.matchAll({ type: "window" }).then(list => {
    const client = list.find(c => "focus" in c);
    if (client) return client.focus();
    return self.clients.openWindow("./#t");
  }));
});
