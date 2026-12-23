# Updates and release notes in the web app: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Open tabs offer a reload when the server is newer, everyone can read what is new, and the first account learns about a newer version of the server.

**Architecture:** One notes file, `public/release-notes.json`, is the version of the server and of a tab. The core imports it, names its newest id in `state` and compares it with the file on GitHub in the action `updates`. `public/updates.js` decides which line shows, `public/app.js` draws it.

**Tech Stack:** Plain JavaScript with JSDoc types, `node --test`, Wrangler.

**Spec:** `docs/superpowers/specs/2026-12-23-web-updates-design.md`

## Global Constraints

- Shared behaviour in `server/`, no platform code there; HTTP behaviour in `test/contract.test.js`.
- Sizes in rem from the grid in `AGENTS.md`, tabs only where the files use them (Prettier decides), no inline styles.
- UI texts in all six languages. No reference to other products.
- Done when `pnpm run check` and `pnpm run test:cloudflare` pass.

## Review Focus

- GitHub is slow or down: saving tasks must not wait, and the server must not ask again at once.
- The answer is not what we expect (HTML, wrong types, HTML inside a text): no hint or escaped text.
- The server was updated after the answer was kept: entries it now has must disappear.
- A page from the offline cache, or notes that could not be loaded: no wrong reload hint.
- Another account signs in within the same tab: it must not see the hint for the operator.

### Task 1: Release notes and `updates` on the server

**Files:** create `public/release-notes.json`, `server/updates.js`, `test/updates.test.js`; modify `server/app.js`, `server/index.js`, `server/files.js`, `cloudflare/pair.js`, `wrangler.jsonc`, `types/data.d.ts`, `types/cloudflare.d.ts`, `compose.yaml`, `test/target.js`, `test/contract.test.js`

**Interfaces:** produces `state.release: number`, action `updates` → `{ notes: Note[], cloudflare: boolean }`, `AppConfig.updateUrl?: string`, `AppConfig.cloudflare?: boolean`, `SOURCE` and `setup({ db, run, one }, url)` → `look(now): Promise<Note[]>` in `server/updates.js`, type `Note { id, en, de }`.

- [ ] Tests in `test/updates.test.js` with a local HTTP server: format of the file; missing entries only; once a day after success, once an hour after failure; damaged answers; two calls at once ask once; entries the server has disappear; empty address asks nobody; `SOURCE` equals the value in `wrangler.jsonc`.
- [ ] Contract test: `state.release`, `updates` for the first account from a local address, 403 for another account, `/release-notes.json` is served.
- [ ] Run them, see them fail, implement, see them pass, commit.

### Task 2: Lines, dialogs and the account menu

**Files:** create `public/updates.js`; modify `public/app.js`, `public/extras.css`, `public/sw.js`, `server/files.js`, `public/lang/*.js`; test `test/updates.test.js`

**Interfaces:** `newest(notes): number`, `updateLine({ notes, seen, release, away, published, dismissed }): { kind: "reload" | "news" | "server", notes: Note[] } | null`, `notesHtml(notes, lang): string`, `commands(cloudflare): string`.

- [ ] Unit tests for the order of the lines, dismissing, a first visit, unknown notes, escaping and the language; run, fail, implement, pass.
- [ ] Draw the line under `#sync-status`, dialogs, account buttons; ask `updates` past the offline queue; reset on account change.
- [ ] Try it in a browser against a local server, light and dark, narrow and wide; commit.

### Task 3: Documentation

**Files:** `AGENTS.md`, `README.md`, `docs/user-guide.md`, `docs/configuration.md`, `docs/operations.md`, `docs/architecture.md`, `docs/troubleshooting.md`, `SECURITY.md`, `.env.example`

- [ ] Describe the lines, `UPDATE_URL`, the request to GitHub and when to add an entry; run all checks; commit.
