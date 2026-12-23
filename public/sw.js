// The texts of notifications, in the language of the browser. A service
// worker cannot load the language files of the app, so every language in
// public/lang/ has its few texts here as well.
const texts = {
  en: {
    yesterday: "Yesterday",
    today: "Today",
    tomorrow: "Tomorrow",
    assigned: "{actor} assigned a task in {project}",
    done: "{actor} completed a task in {project}",
    enable: "Please re-enable notifications in Pairlist.",
  },
  de: {
    yesterday: "Gestern",
    today: "Heute",
    tomorrow: "Morgen",
    assigned: "{actor} hat in {project} eine Aufgabe zugewiesen",
    done: "{actor} hat in {project} eine Aufgabe erledigt",
    enable: "Bitte aktiviere Benachrichtigungen in Pairlist erneut.",
  },
  fr: {
    yesterday: "Hier",
    today: "Aujourd’hui",
    tomorrow: "Demain",
    assigned: "{actor} a attribué une tâche dans {project}",
    done: "{actor} a terminé une tâche dans {project}",
    enable: "Veuillez réactiver les notifications dans Pairlist.",
  },
  es: {
    yesterday: "Ayer",
    today: "Hoy",
    tomorrow: "Mañana",
    assigned: "{actor} ha asignado una tarea en {project}",
    done: "{actor} ha completado una tarea en {project}",
    enable: "Vuelve a activar las notificaciones en Pairlist.",
  },
  it: {
    yesterday: "Ieri",
    today: "Oggi",
    tomorrow: "Domani",
    assigned: "{actor} ha assegnato un’attività in {project}",
    done: "{actor} ha completato un’attività in {project}",
    enable: "Riattiva le notifiche in Pairlist.",
  },
  nl: {
    yesterday: "Gisteren",
    today: "Vandaag",
    tomorrow: "Morgen",
    assigned: "{actor} heeft een taak toegewezen in {project}",
    done: "{actor} heeft een taak voltooid in {project}",
    enable: "Schakel meldingen in Pairlist opnieuw in.",
  },
};
const text = () =>
  texts[/** @type {keyof typeof texts} */ (navigator.language.slice(0, 2))] ||
  texts.en;

// When the task is due: "Today 08:21", "Saturday"
// or "24 Dec 18:00". A reminder on the due day is the time it is due.
self.dueText = (due, alarm, now = new Date()) => {
  if (!due) return "";
  const lang = navigator.language;
  const day = new Date(due + "T00:00");
  const at = alarm ? new Date(alarm) : null;
  const days = Math.round(
    (day.getTime() -
      new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()) /
      86400000,
  );
  const format = (date, options) =>
    new Intl.DateTimeFormat(lang, options).format(date);
  const { yesterday, today, tomorrow } = text();
  const near = { "-1": yesterday, 0: today, 1: tomorrow };
  const name =
    near[days] ||
    (days > 1 && days <= 7
      ? format(day, { weekday: "long" })
      : format(day, {
          day: "numeric",
          month: "short",
          ...(day.getFullYear() !== now.getFullYear() && { year: "numeric" }),
        }));
  return at?.toDateString() === day.toDateString()
    ? name + " " + format(at, { hour: "2-digit", minute: "2-digit" })
    : name;
};
self.onpush = (e) => {
  const { title, id, task, actor, project, due, alarm, kind } = e.data.json();
  const [heading, body] = actor
    ? [
        text()[kind === "done" ? "done" : "assigned"].replace(
          /\{(actor|project)\}/g,
          (_, name) => (name === "actor" ? actor : project),
        ),
        title,
      ]
    : [title, self.dueText(due, alarm)];
  e.waitUntil(
    self.registration.showNotification(heading, {
      body,
      icon: "/icon.svg",
      tag: "task-" + id,
      // The next date of a repeating task alerts again, even if the last one is still there.
      renotify: true,
      data: { task },
    }),
  );
};
// Shows the task in the open window, otherwise in a new one.
self.onnotificationclick = (e) => {
  e.notification.close();
  const task = e.notification.data?.task;
  const url = task ? "/#task-" + task : "/";
  e.waitUntil(
    (async () => {
      const [client] = await clients.matchAll({ type: "window" });
      if (!client) return clients.openWindow(url);
      await client.focus();
      if (task) await client.navigate(url);
    })(),
  );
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
          body: text().enable,
          icon: "/icon.svg",
          tag: "pairlist-subscription",
        })
        .catch(() => {});
    })(),
  );
});

// Cache only the public shell. /api and downloads must never enter Cache Storage.
const shellName = "pairlist-shell-v1.15.0";
const shell = new Set([
  "/",
  "/app.js",
  "/input.js",
  "/keys.js",
  "/menu.js",
  "/when.js",
  "/repeat.js",
  "/todoist.js",
  "/voice.js",
  "/starter.js",
  "/language.js",
  "/lang/de.js",
  "/lang/fr.js",
  "/lang/es.js",
  "/lang/it.js",
  "/lang/nl.js",
  "/offline.js",
  "/push.js",
  "/updates.js",
  "/release-notes.json",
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
  "/when.css",
  "/voice.css",
  "/icons.d3607df9.js",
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
