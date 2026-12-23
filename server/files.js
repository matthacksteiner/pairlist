export const files = {
  "/": ["public/index.html", "text/html"],
  "/todoist.js": ["public/todoist.js", "text/javascript"],
  "/voice.js": ["public/voice.js", "text/javascript"],
  "/starter.js": ["public/starter.js", "text/javascript"],
  "/input.js": ["public/input.js", "text/javascript"],
  "/keys.js": ["public/keys.js", "text/javascript"],
  "/menu.js": ["public/menu.js", "text/javascript"],
  "/when.js": ["public/when.js", "text/javascript"],
  "/repeat.js": ["public/repeat.js", "text/javascript"],
  "/language.js": ["public/language.js", "text/javascript"],
  "/lang/de.js": ["public/lang/de.js", "text/javascript"],
  "/lang/fr.js": ["public/lang/fr.js", "text/javascript"],
  "/lang/es.js": ["public/lang/es.js", "text/javascript"],
  "/lang/it.js": ["public/lang/it.js", "text/javascript"],
  "/lang/nl.js": ["public/lang/nl.js", "text/javascript"],
  "/push.js": ["public/push.js", "text/javascript"],
  "/offline.js": ["public/offline.js", "text/javascript"],
  "/updates.js": ["public/updates.js", "text/javascript"],
  "/extras.js": ["public/extras.js", "text/javascript"],
  "/motion.js": ["public/motion.js", "text/javascript"],
  "/fonts/outfit.5.3.1.woff2": ["public/fonts/outfit.woff2", "font/woff2"],
  "/fonts/geist.1.8.woff2": ["public/fonts/geist.woff2", "font/woff2"],
  "/fonts/overused.0.6.woff2": ["public/fonts/overused.woff2", "font/woff2"],
  "/fonts/haskoy.2.1.woff2": ["public/fonts/haskoy.woff2", "font/woff2"],
  "/fonts/instrument.1.0.woff2": [
    "public/fonts/instrument.woff2",
    "font/woff2",
  ],
  "/fonts/uncut.1.304.woff2": ["public/fonts/uncut.woff2", "font/woff2"],
  "/fonts/inclusive.2.004.woff2": [
    "public/fonts/inclusive.woff2",
    "font/woff2",
  ],
  "/fonts/OFL.txt": ["public/fonts/OFL.txt", "text/plain"],
  "/theme.js": ["public/theme.js", "text/javascript"],
  "/themes.css": ["public/themes.css", "text/css"],
  "/extras.css": ["public/extras.css", "text/css"],
  "/compose.css": ["public/compose.css", "text/css"],
  "/keys.css": ["public/keys.css", "text/css"],
  "/menu.css": ["public/menu.css", "text/css"],
  "/when.css": ["public/when.css", "text/css"],
  "/voice.css": ["public/voice.css", "text/css"],
  "/app.js": ["public/app.js", "text/javascript"],
  "/release-notes.json": ["public/release-notes.json", "application/json"],
  "/manifest.webmanifest": [
    "public/manifest.webmanifest",
    "application/manifest+json",
  ],
  "/icon.svg": ["public/icon.svg", "image/svg+xml"],
  "/style.css": ["public/style.css", "text/css"],
  "/sw.js": ["public/sw.js", "text/javascript"],
  // Browsers keep the icons for a year, so the name follows the content. Pages
  // from before an update still ask for them by an older name.
  "/icons.d3607df9.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.91.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.2.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.3.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.5.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.6.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.7.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.8.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.9.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons-license.txt": ["public/icons-license.txt", "text/plain"],
};

/** @param {string} path */
export function cacheControl(path) {
  if (!Object.hasOwn(files, path)) return "no-store";
  // The browser keeps the other files too, but asks each time if they changed.
  return files[path][1] === "font/woff2" || path.startsWith("/icons.")
    ? "public,max-age=31536000,immutable"
    : "no-cache";
}

/** @param {boolean} secure @returns {Record<string, string>} */
export function baseHeaders(secure) {
  return {
    "Content-Type": "application/json; charset=utf-8",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
    ...(secure ? { "Strict-Transport-Security": "max-age=31536000" } : {}),
    "Cache-Control": "no-store",
    "Content-Security-Policy":
      "default-src 'self'; frame-ancestors 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'self'",
  };
}

/** @param {boolean} secure */
export function notFound(secure) {
  return new Response(JSON.stringify({ error: "Not found" }), {
    status: 404,
    headers: baseHeaders(secure),
  });
}
