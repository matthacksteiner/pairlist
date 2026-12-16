self.onpush = (e) => {
  const { title, id } = e.data.json();
  e.waitUntil(
    self.registration.showNotification("Pairlist", {
      body: title,
      icon: "/icon.svg",
      tag: "task-" + id,
    }),
  );
};
self.onnotificationclick = (e) => {
  e.notification.close();
  e.waitUntil(clients.openWindow("/"));
};

self.addEventListener("pushsubscriptionchange", (event) => {
  event.waitUntil(
    (async () => {
      const old = event.oldSubscription;
      if (!old || Notification.permission !== "granted") return;
      try {
        const sub =
          event.newSubscription ||
          (await self.registration.pushManager.subscribe(old.options));
        const response = await fetch("/api", {
          method: "POST",
          headers: { "X-Pairlist": "1" },
          body: JSON.stringify({
            action: "subscribe",
            previous: old.endpoint,
            sub,
          }),
        });
        if (response.ok) return;
      } catch {}
      if (Notification.permission !== "granted") return;
      await self.registration
        .showNotification("Pairlist", {
          body: navigator.language.startsWith("de")
            ? "Bitte aktiviere Benachrichtigungen in Pairlist erneut."
            : "Please re-enable notifications in Pairlist.",
          icon: "/icon.svg",
          tag: "pairlist-subscription",
        })
        .catch(() => {});
    })(),
  );
});

// Cache only the public shell. /api and downloads must never enter Cache Storage.
const shellName = "pairlist-shell-v1.10.0";
const shell = new Set([
  "/",
  "/app.js",
  "/input.js",
  "/keys.js",
  "/menu.js",
  "/todoist.js",
  "/language.js",
  "/offline.js",
  "/push.js",
  "/extras.js",
  "/motion.js",
  "/fonts/outfit.5.3.1.woff2",
  "/fonts/geist.1.8.woff2",
  "/fonts/overused.0.6.woff2",
  "/fonts/haskoy.2.1.woff2",
  "/fonts/instrument.1.0.woff2",
  "/fonts/uncut.1.304.woff2",
  "/fonts/inclusive.2.004.woff2",
  "/theme.js",
  "/themes.css",
  "/style.css",
  "/extras.css",
  "/compose.css",
  "/keys.css",
  "/menu.css",
  "/icons.1.7.0.js",
  "/manifest.webmanifest",
  "/icon.svg",
]);

self.addEventListener("install", (event) => {
  event.waitUntil(
    (async () => {
      const cache = await caches.open(shellName);
      await cache.addAll(
        [...shell].map(
          (path) =>
            new Request(new URL(path, self.location.origin), {
              cache: "reload",
            }),
        ),
      );
      await self.skipWaiting();
    })(),
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    (async () => {
      for (const name of await caches.keys()) {
        if (name.startsWith("pairlist-shell-") && name !== shellName)
          await caches.delete(name);
      }
      await clients.claim();
    })(),
  );
});

self.addEventListener("fetch", (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (
    request.method !== "GET" ||
    url.origin !== self.location.origin ||
    url.search ||
    !shell.has(url.pathname)
  )
    return;
  event.respondWith(
    (async () => {
      const cache = await caches.open(shellName);
      try {
        const response = await fetch(request);
        if (response.ok && !response.redirected)
          await cache.put(request, response.clone()).catch(() => {});
        if (response.status < 500) return response;
        return (await cache.match(request)) || response;
      } catch (error) {
        const saved = await cache.match(request);
        if (!saved) throw error;
        return saved;
      }
    })(),
  );
});
