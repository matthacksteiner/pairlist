// New versions: which line shows above the list, and what the dialogs say.
// The release notes are the version. Their newest id stands for all of it.

import { esc } from "./extras.js";

/**
 * The version of these files, the newest id in release-notes.json. It stands
 * here because that file is loaded later, maybe from a server updated since.
 */
export const RELEASE = 1;

/** @param {Note[]} notes */
export const newest = (notes) => Math.max(0, ...notes.map((x) => x.id));

/**
 * The line above the list, null when there is nothing to say.
 * @param {object} now
 * @param {number} now.own the version of this page
 * @param {Note[]} now.notes the release notes, empty until they are loaded
 * @param {number} now.seen the newest entry this browser has shown
 * @param {number} now.release the newest entry of the server
 * @param {boolean} now.offline
 * @param {number} now.later the version the reload was put off for
 * @param {Note[]} now.published what the server lacks, only for the first account
 * @param {number} now.dismissed the newest of those that was dismissed
 * @returns {{ kind: "reload" | "news" | "server", notes: Note[] } | null}
 */
export function updateLine(now) {
  const { own, notes, seen, release, offline, later, published, dismissed } =
    now;
  if (release > own && release > later && !offline)
    return { kind: "reload", notes: [] };
  const news = notes.filter((x) => x.id > seen && x.id <= own);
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

// The same steps as in the README and in docs/operations.md. A step that fails
// stops the rest, so nothing is updated without a snapshot.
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
  ).join(" &&\n");

/** @param {boolean} cloudflare */
export const updateGuide = (cloudflare) =>
  "https://github.com/matthacksteiner/pairlist/blob/main/" +
  (cloudflare
    ? "docs/operations.md#update-a-cloudflare-deployment"
    : "README.md#updating");
