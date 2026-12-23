// New versions: which line shows above the list, and what the dialogs say.
// The release notes are the version. Their newest id stands for all of it.

import { esc } from "./extras.js";

/** @param {Note[]} notes */
export const newest = (notes) => Math.max(0, ...notes.map((x) => x.id));

/**
 * The line above the list, null when there is nothing to say.
 * @param {object} now
 * @param {Note[]} now.notes what this page was loaded with, empty if unknown
 * @param {number} now.seen the newest entry this browser has shown
 * @param {number} now.release the newest entry of the server
 * @param {boolean} now.offline
 * @param {number} now.later the version the reload was put off for
 * @param {Note[]} now.published what the server lacks, only for the first account
 * @param {number} now.dismissed the newest of those that was dismissed
 * @returns {{ kind: "reload" | "news" | "server", notes: Note[] } | null}
 */
export function updateLine(now) {
  const { notes, seen, release, offline, later, published, dismissed } = now;
  if (notes.length && release > newest(notes) && release > later && !offline)
    return { kind: "reload", notes: [] };
  const news = notes.filter((x) => x.id > seen);
  if (news.length) return { kind: "news", notes: news };
  const missing = lacking(published, release);
  if (newest(missing) > dismissed) return { kind: "server", notes: missing };
  return null;
}

// The server may have been updated since it was asked.
/** @param {Note[]} published @param {number} release */
export const lacking = (published, release) =>
  published.filter((x) => x.id > release);

// The notes exist in German and English. The other languages read English.
/** @param {Note[]} notes @param {string} lang */
export function notesHtml(notes, lang) {
  const own = lang === "de" ? "de" : "en";
  return `<ul class="news" lang="${own}">${notes
    .map((x) => `<li>${esc(x[own])}</li>`)
    .join("")}</ul>`;
}

// The same steps as in the README and in docs/operations.md.
/** @param {boolean} cloudflare */
export const updateCommands = (cloudflare) =>
  (cloudflare
    ? [
        "git pull",
        "pnpm install --frozen-lockfile",
        "pnpm exec wrangler deploy",
      ]
    : [
        "docker compose exec -T backup node ops/backup.mjs once",
        "git pull",
        "docker compose up -d --build",
      ]
  ).join("\n");

/** @param {boolean} cloudflare */
export const updateGuide = (cloudflare) =>
  "https://github.com/matthacksteiner/pairlist/blob/main/" +
  (cloudflare
    ? "docs/operations.md#update-a-cloudflare-deployment"
    : "README.md#updating");
