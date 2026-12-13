# Code Review — Pairlist

Reviewed: 2026-12-13 · entire working tree (no commits exist yet, so this is a review of the files, not of diffs)

Scope: `server.js`, `recurrence.js`, `public/*` (app, input parser, styles, i18n, service worker), `android/src/main/java/app/pairlist/*`, `Dockerfile`, `compose.yaml`, tests.

> **Update 2026-12-13, later:** the findings below were fixed and re-checked. See [Second pass](#second-pass-2026-12-13-after-the-fixes) for status per finding, and the latest [Third pass](#third-pass-2026-12-13).

**Verdict:** unusually careful code for its size. The security fundamentals that are easy to get wrong — SQL parameterisation, input re-validation, access checks, output escaping, CSRF, password hashing, optimistic concurrency — are all done deliberately and correctly. The problems are concentrated in three places: availability of the login path, lifecycle/cleanup of rows and keys that only ever grow, and a few UI-state and parser traps that will annoy real users. Nothing here looks like a data-loss or auth-bypass bug.

---

## What is done well

- **Every query is parameterised.** The only string-concatenated SQL is `ALTER TABLE ... ADD COLUMN` (`server.js:42`), and the column names come from a hardcoded map. No injection surface.
- **Authorization is checked at the object, not just the session.** `project()` (`server.js:163`) scopes by owner/partner on every action, and `assigned` is restricted to `[0, me, partner, owner]` (`server.js:333`). Parent chains are walked with a cycle check (`server.js:381-390`).
- **Server never trusts the client.** Title, notes, priority, due format, alarm range, repeat enum, interval bounds, section/label lengths and timezone validity are all re-checked in `save` (`server.js:334-375`). The client checks the same things only for fast feedback.
- **CSRF is closed twice:** custom `X-Pairlist` header (`server.js:483`) plus `SameSite=Strict` (`server.js:145`).
- **Login resists user enumeration** by timing: `scryptSync(b.password, user?.salt || "dummy", 64)` always runs before the compare (`server.js:128`), and `timingSafeEqual` is length-safe because both sides are 64 bytes.
- **Optimistic concurrency** via `v` with a human-readable 409 (`server.js:296-300`), bumped on every write and cascaded to subtasks (`server.js:446-451`). Nice.
- **Static serving cannot escape:** `Object.hasOwn(files, req.url)` with a literal map (`server.js:475`). No user-controlled paths, no `path.join(public, url)`.
- **Escaping in the SPA is consistent**: `esc()` on every interpolated state value (`app.js:21`), error text via `textContent` (`app.js:44`), and a strict CSP with no inline handlers (`server.js:470-473`).
- **`api()` is fully synchronous**, which makes the version check and the subsequent write atomic with respect to other requests. The multi-statement recurring toggle is additionally wrapped in `BEGIN IMMEDIATE` (`server.js:310-326`) — correct.
- **Recurrence is the strongest part of the codebase.** `Temporal` + a stored IANA zone (`recurrence.js`), anchored to the original day so 31 January never becomes 28 February forever (`server.js:364-367`), and the alarm is shifted by *calendar days in the task's zone* so a 07:00 reminder stays 07:00 across DST (`recurrence.js:61-63`). The tests actually cover both DST boundaries.
- **Android treats the WebView as untrusted-by-default**: HTTPS-only server picker with a strict regex (`Main.java:31`), cleartext confined to `127.0.0.1` (`network.xml`), `shouldOverrideUrlLoading` pinned to the configured origin, file/content access off, cookie flushed on pause.
- **Alarms are cancelled before being re-added** (`Reminder.java:17`), so a deleted or rescheduled task cannot fire a stale notification, and `sync("[]")` is called on logout and on server change.

---

## High

### H1. The login rate limit is global, so anyone can lock both users out

`server.js:92-98`

```js
let attempts = 0;
setInterval(() => (attempts = 0), 60000).unref();
...
check(++attempts <= 30, "Try again in a minute", 429);
```

The counter is a single module-level variable shared by every request from every IP and every username. Thirty requests to `/api` with `action: "login"` — successful ones included — stop *all* authentication for the rest of the minute, for both people. A mistyping user plus one script can keep the instance unusable indefinitely, and it also means a legitimate login can fail after a partner re-authenticated a few times.

It also throttles in the wrong dimension: the thing an attacker guesses against is an *account*, not the instance. Three failed attempts per account plus a per-IP token bucket are both needed, and a successful login should reset the account counter rather than consume the budget.

```js
const fails = new Map();                  // name -> {n, until}
const byIp  = new Map();                  // ip   -> {n, until}
```

Add a cleanup sweep for expired entries (the same pass that prunes sessions, see M3).

### H2. `scryptSync` blocks the single event loop for the whole server

`server.js:123,128`

Measured on this machine: **~20 ms per call** at the default `N = 2^14` (`node -e 'scryptSync(...)'`, 10 iterations). Because `api()` never yields, a login blocks the 8-second state poll of the *other* client, all static serving, and the reminder loop. That is currently bounded by H1's 30/minute, but fixing H1 by raising or splitting the limit increases this exposure — and the cost has to go up anyway, since OWASP-recommended `N = 2^17, r = 8, p = 1` costs roughly 8× more (~160 ms here).

Use the async `crypto.scrypt` with explicit cost parameters, and await it *before* the session insert. That requires turning `api()` into an async function — which is worth doing anyway for the availability reasons below — and then the version-check/write atomicity that currently comes for free from synchronicity has to be protected explicitly. Cheapest correct approach: keep the mutating handlers synchronous and isolate only the hashing into an `async function hashPassword()` called at the top of the `login`/`register` branch, with the version check and update still in one synchronous block.

```js
const scrypt = promisify(crypto.scrypt);
const derived = await scrypt(password, salt, 64, { N: 2 ** 17, r: 8, p: 1 });
```

Also store the parameters alongside the hash (`pw` is currently `salt` + 64 bytes with no record of the cost), otherwise raising them later requires everyone to re-register. A `pw TEXT` column holding `scrypt$17$8$1$<salt>$<hash>` costs nothing now and saves a migration later.

### H3. Missing transport and content-type hardening; `Secure` is opt-in

`server.js:145-146, 469-473`

The session cookie lives for **90 days** and is only `Secure` when `SECURE` is set in the environment (`server.js:146`). `compose.yaml`/`Dockerfile` set it, but nothing enforces it — and the README's own advice ("publish the app on 127.0.0.1:3847 behind your existing HTTPS proxy", `README.md:8`) is exactly the scenario where someone forgets it. A 90-day cookie sent over plaintext once is a full account takeover.

The response headers are also thin: no `Strict-Transport-Security`, no `X-Content-Type-Options: nosniff`, no `Referrer-Policy`. The CSP is good and `frame-ancestors 'none'` covers clickjacking, but `nosniff` matters here because the error path can answer with an untyped body (see M4).

```js
res.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
res.setHeader("X-Content-Type-Options", "nosniff");
res.setHeader("Referrer-Policy", "no-referrer");
```

For the cookie, default to secure and make the local case explicit:

```js
const secure = process.env.INSECURE !== "1"; // local dev sets INSECURE=1
```

---

## Medium

### M1. `node:sqlite` is an experimental API in shipped code

`server.js:2`, and visible as `ExperimentalWarning: SQLite is an experimental feature and might change at any time` on every test run and every container start. The API (`DatabaseSync`, `prepare().run/get/all`) has already changed shape between Node 22 and 24. For a two-user self-hosted app the risk is not catastrophic — rebuilds happen — but a silent behaviour change on a Node upgrade touches the only copy of someone's tasks.

Either pin Node exactly (`node:24.14-alpine`, not `node:24-alpine`) and add `"engines": { "node": ">=24 <25" }` to `package.json`, or move to `better-sqlite3` (same synchronous API, stable, and it brings `busy_timeout` and `foreign_keys` defaults you can configure). At minimum, silence the warning deliberately rather than accidentally.

### M2. No `busy_timeout`, and the documented workflow runs a second writer

`server.js:14`, `README.md:44`, `README.md:13`

`new DatabaseSync(dir + "/pair.db")` opens without a busy timeout, and the README tells users to run `node server.js invite` (a **write**) while the server is running. WAL allows concurrent readers with one writer, but two writers contending on the same lock with a timeout of 0 will fail with `SQLITE_BUSY` rather than waiting. I probed this: five concurrent `invite` runs against a live server all succeeded, because the write is a single fast `INSERT` and the window is tiny — so this is a latent failure, not a demonstrated one. It will surface as a rare `SQLITE_BUSY` on invite, and later on any action under load.

```js
const db = new DatabaseSync(path, { timeout: 5000 });
db.exec("PRAGMA busy_timeout=5000; PRAGMA foreign_keys=ON;");
```

`foreign_keys=ON` is worth adding with real `FOREIGN KEY ... ON DELETE CASCADE` on `notices.task`, which fixes M3 for free.

### M3. Rows that only ever grow

- `notices` has no `FOREIGN KEY`, and `delete` (`server.js:302-307`) never deletes its notices. Every deleted task leaves an orphan row. It is invisible (all reads join `tasks`), but it accumulates forever and the `task UNIQUE` constraint means the row id is consumed permanently.
- `sessions` are only deleted on logout (`server.js:204`). Sessions expire after 90 days and are filtered on read, but the row stays.
- `invites` are deleted on use but never on expiry (`server.js:68`).
- `devices` rows survive as long as the session does; `sendPush` joins sessions, so expired devices are filtered but never reclaimed (`server.js:51-54`).

None of this hurts correctness today. All of it hurts the "back up the volume and keep it for years" story in the README. One sweep in the existing 10-second interval (or a 1-hour one) covers all four:

```js
run("DELETE FROM sessions WHERE expires<?", now);
run("DELETE FROM devices WHERE s NOT IN (SELECT key FROM sessions)");
run("DELETE FROM invites WHERE expires<?", now);
run("DELETE FROM notices WHERE task NOT IN (SELECT id FROM tasks)");
```

The last statement is the "poor man's" version of the missing foreign key and needs to run outside the reminder loop's hot path.

### M4. Unknown paths answer `400` with a JSON body and no `Content-Type`

`server.js:480-484, 496-499`

A request for `/favicon.ico` (which browsers ask for by default — there is no `favicon` link and no icon route) throws `check(...)` and lands in the catch block: status 400, body `{"error":"Invalid request"}`, and `res.setHeader("Content-Type", "application/json")` never ran, so the response arrives untyped. Without `nosniff` (H3) a browser may sniff it. It also makes debugging confusing: "not found" reads as "bad request".

Add a real 404 branch before `check()`, and set the JSON content type at the top of the handler. While there: add a one-line route for `/favicon.ico` or a `<link rel="icon">`, otherwise every page load logs a noisy 400.

### M5. A `#tag` inside a title blocks saving, and a `/` at a word start invents a section

`public/input.js:34-65`, `public/app.js:558-560`

`marker("#", projects)` takes the first whitespace-delimited `#` and treats the following word as a project name. `"Fix #123 login redirect"` therefore produces `unknown: "123"`, and the save handler throws `"Unknown project #123"` — the user cannot save a perfectly normal title unless they first tick "Use exact title" (`app.js:535`), which they have no reason to discover. The same applies to `"Bestellen bei Müller/Schmidt"` (whitespace before the slash only, so this specific one is safe) but not to `"/etc backup prüfen"`, which quietly becomes section `etc`.

Suggested rule: an unknown `#word` is *literal text*, not an error — only a marker that resolves to an existing project is consumed. Keep the error for the case where the user deliberately picked a project in the preview (the chip is visible), and otherwise leave the token in the title. That also removes the parser's ability to swallow a title.

```js
const hash = marker("#", projects);
if (hash) {
  project = hash.match = projects.find(...); // in marker()
  if (!project) text = text.slice(0, hash.pos) + "#" + hash.name + text.slice(...);
}
```

At minimum, restrict the marker to the *last* token of the input, which is how people actually type the syntax shown in the placeholder.

### M6. The assignee selection silently resets when the project changes

`public/app.js:609-615, 647-650`

`members()` rebuilds the `assigned` `<select>` with `t.assigned` as the selected value — the original task's value, not the user's current choice. Changing the project dropdown therefore re-renders the picker and drops "assign to Petra" back to "Both". Since changing the project is exactly when you reassign, this is the most likely place a user will notice.

```js
const current = f.assigned.value;      // read before rebuilding
f.assigned.innerHTML = ...;
f.assigned.value = current || t.assigned;
```

Guard against the value no longer existing (leaving a shared project) by falling back to `0`.

### M7. Rewriting the reminder re-anchors it to the editing device's timezone

`public/app.js:526-527, 571-573, 594`

The stored `alarm` is absolute epoch ms; the input is local wall time. Opening a task on a device in another zone shows that zone's wall time, and saving writes a new absolute instant — a 07:00 Vienna reminder becomes 07:00 wherever you were when you edited it. The code half-notices this: `zone` is preserved only when the alarm text is unchanged (`app.js:594`), but the instant still moves.

For a two-person household the zones are usually identical, so this is not urgent — but it is worth showing the reminder in the task's own `zone` (`Intl.DateTimeFormat` with `timeZone: t.zone`) rather than the device's, which makes both the display and the round-trip correct.

### M8. Rotation discards unsaved form input on Android

`android/src/main/AndroidManifest.xml`, `Main.java:14-19`

There is no `android:configChanges` and no `onSaveInstanceState`, so a rotation recreates the `Activity`, which re-runs `onCreate` → `open()` → `web.loadUrl(server + "/")`. Any half-typed task is lost, and the WebView reloads from scratch (losing scroll position and the open `<dialog>`).

Either declare `android:configChanges="orientation|screenSize|keyboardHidden"` so the WebView survives, or restore state via `onSaveInstanceState`. The first is one line and matches how the rest of the app is built.

### M9. Notification dedupe keys grow forever in `SharedPreferences`

`Reminder.java:21-27`

`prefs.edit().putBoolean("notice:" + server + ":" + id, true)` is written per seen notice and never removed. SharedPreferences is rewritten in full on each `apply()`, so this file grows with every assignment the partner ever made — and rewriting an ever-larger XML blob on the main thread is exactly the wrong place to spend time in a `BroadcastReceiver`.

Store a single high-water mark instead (`notice:<server>` = highest seen id), since notice ids are monotonically increasing (`AUTOINCREMENT`, read in `DESC` order at `server.js:170`).

### M10. The test suite has a fixed port and no server output

`server.test.js:10-19`

Port `39872` is hardcoded, so two test runs in parallel (or a leftover server) fail with a confusing `ECONNREFUSED` — and `stdio: "ignore"` throws away the reason. The startup probe (`server.test.js:25-28`) also does not fail: if the server never comes up, the test continues and fails much later at an unrelated assertion.

Use port `0` and read the bound port from the child's stdout, or ask the OS for a free port via `net`. Capture stderr and include it in the assertion message. The assertions also hardcode task ids (`2`, `3`, `5`, `6`), which makes every future test change a small refactor.

### M11. No CI, no linter, no formatter, no `LICENSE`

`package.json`, repository root

`pnpm test` is the whole quality gate and nothing runs it automatically. For a project with a security-sensitive auth path, a GitHub Actions job that runs `node --test` on the two supported Node versions and fails on `npm audit` findings is cheap insurance. `LICENSE` is absent while the README describes distribution ("install the included debug APK"), which is ambiguous for anyone who receives it.

---

## Low

- **Double escaping in `aria-label`** — `public/app.js:28-29` vs `:108-118`. `nav()` passes `esc(label)` into `btn()`, which escapes again for the aria-label (`&amp;amp;`) and also strips anything that looks like a tag. Screen readers get mangled names for projects called "Müller & Sohn". Pass the raw label to `btn()` and let it do the single escape.
- **`/icons.js` is 512 KB, uncached, on every load** — `server.js:463-466, 469`. All of `no-store` applies to the icon bundle, so every navigation re-downloads half a megabyte for ~20 icons. Serve a pruned bundle, or at least give it `max-age=31536000` with a version query (the content is immutable).
- **Full state polled every 8 s** — `public/app.js:393-398`. `state` returns every task, project and section and is diffed with `JSON.stringify`. Correct and simple, and fine for two users; it just means the app scales to a household, not a team, which is the stated design.
- **`refresh(true)` on `visibilitychange` discards scroll position** — `app.js:399-401` calls `render()`, which replaces `innerHTML` wholesale.
- **`last` is mislabelled in English** — `app.js:410` (`"Last weekday of month"`). The behaviour is "last same weekday", and the select is renamed at runtime (`app.js:751`), but the string is still wrong wherever it shows up.
- **`basis` select has the aria-label of the repeat select** — `app.js:547` labels a control "Repeat" that selects "From due date / From completion".
- **Language change reloads the page** — `app.js:14` loses unsaved dialog input. Rendering on change would be a small patch.
- **No `theme-color`, no manifest, no icon** — `public/index.html`. The service worker exists, so this is already a PWA in spirit; a manifest is three lines.
- **`sw.js` has no `pushsubscriptionchange` handler** — `public/sw.js`. When the browser rotates a subscription the user silently stops getting reminders with no error anywhere.
- **Error text from the server for `RangeError`/`TypeError`** — e.g. an invalid `zone` (`server.js:361`) or `new Date(b.due)` on `2026-13-01` (`server.js:363`) throws an error without `.status` and surfaces as `"Request failed"`. Fine for security (no internal detail leaks), poor for diagnosis.
- **`modal.close()` called unconditionally** — `app.js:324` after every delete/toggle. Harmless (`close()` on a closed dialog is a no-op) but pointless when the click came from a row.
- **`read` deletes notices by `id <=`** — `server.js:174`. That is the intended "mark all read" and is scoped to `u`, but a client sending `-1` or a non-integer produces an unhelpful 400. Validate the type for consistency with the rest of the API.
- **`process.exit()` after `invite`** — `server.js:71-73`. `db.close()` would guarantee a WAL checkpoint; as written, a later reader can find `-wal`/`-shm` files, which the README does mention backing up (`README.md:32`) — good.
- **CSS uses `px` throughout** (`public/style.css`), including `font: 15px` on `:root`. Not this codebase's fault, but it does not match the house convention (`rem`), and the `letter-spacing: -11px` trick in `.brand b` (`public/style.css:79`) will break on any font metric change.
- **`style.css` uses `dialog:has(#preview)`** — elegant, but it means the modal styling depends on an element id existing inside; fine as long as it stays a single dialog.
- **`Dockerfile` builds with the full lockfile each time** — no layer caching for `pnpm install` beyond `package.json`/lockfile (that part is fine), but `--prod` with pnpm also resolves `packageManagerDependencies` through corepack on every build. A `RUN corepack prepare pnpm@12.29.0 --activate` layer would make builds offline-capable.
- **`compose.yaml` gives only `app` a restart policy** (`compose.yaml:4`). Compose restarts everything on daemon restart unless the container was stopped manually, so this is mostly cosmetic — but asymmetric.
- **No healthcheck** in `compose.yaml`; `caddy reverse-proxy` will happily proxy to a dead app.
- **No structured logging** anywhere. The only output is `console.log(invite())` and Node's experimental warning. A self-hosted app that fails to send a push has no trail at all.

---

## Verification performed

- `pnpm test` — 4/4 passing (`features.test.js` ×3, `server.test.js` ×1, 356 ms). Node v24.14.0, pnpm 12.29.0.
- `scryptSync` cost measured at ~20 ms/call at default parameters (10 calls, this machine) — basis for H2.
- Five concurrent `node server.js invite` runs against a live server on a shared `DATA` directory — all exited 0, so M2 is latent rather than reproducible by that route.
- Confirmed `lucide@1.91.0` and `web-push@4.0.0` installed and their asset paths (`dist/umd/lucide.min.js`) match `server.js:463`.
- Confirmed `.gitignore` covers `data/`, `android/build/`, `*.apk`, `.env`, `*.zip`, so the untracked working tree contains no build artefacts that would land in git.

## Suggested order of work

> Superseded by the second pass below; kept as the reasoning trail. 1–4 and 6 are done, 5 partly (Android done, `LICENSE` missing), 7 partly.

1. **H1 + H2 together** — move password derivation to async `scrypt` with explicit parameters and replace the global counter with per-account + per-IP buckets. This is the only pair that can take the instance fully offline.
2. **H3** — headers and a secure-by-default cookie. Ten lines, no behavioural risk.
3. **M3 + M2** — add the cleanup sweep and `busy_timeout`/`foreign_keys`. Prevents years of quiet growth.
4. **M5 + M6** — the two issues a real user will hit in the first week: a title containing `#` cannot be saved, and reassigning while moving a task resets the picker.
5. **M4, M8, M9** — 404 handling, Android rotation, notice high-water mark.
6. **M10 + M11** — port `0` in tests, a CI job, a `LICENSE`.
7. Everything in Low, opportunistically.

---

# Second pass (2026-12-13, after the fixes)

Re-reviewed the whole tree after the fixes. `server.js` (616 lines), `public/app.js` (777), `public/input.js` (227), `language.js` (139), both test files, the three Android Java files, `Dockerfile`, `compose.yaml`, `package.json`, `.github/workflows/check.yml`, `README.md`.

## What I ran

| Check | Result |
| --- | --- |
| `pnpm run check` (prettier + `node --test`) | Passes. Prettier clean; 5/5 tests green in 1.93 s (was 4 tests, 0.36 s — the extra time is the new `N=2^17` hashing) |
| `crypto.scrypt` at `N=2^17, r=8, p=1, maxmem=192MiB` | 168 ms, 64-byte key, no `maxmem` error |
| Parser probes (`#`) | `Fix #123` keeps its title; `#123 #Mein Haus` resolves the project **and** keeps `Fix #123` |
| Parser probes (`/`) | `buy /milk` in the inbox stays literal ✓, but `buy /milk` **inside a project** still becomes section `milk` (see N1) |
| Node pin `24.24.0` | Exists and is the current latest v24 (registry check) — CI and Docker build are not broken |
| Dual-writer probe (`invite` against a live server) | 5/5 succeed; `busy_timeout=5000` now covers the unlucky case |

## Status per finding

| ID | Status | How it was verified |
| --- | --- | --- |
| H1 global login limit | **Fixed** | `limits` map + `bucket()` (`server.js:103-123`). Per-IP 30/min, per-account 3/min, successful login resets the account counter. Test proves it: 3 failed logins for `ONE`, then `one` gets 429 while `two` still logs in (`server.test.js:106-109`) |
| H2 blocking scrypt | **Fixed** | `promisify(scrypt)` with `N=2^17, r=8, p=1` (`server.js:9,154-160`), global `hashing < 2` cap, legacy hashes upgraded on login and covered by a test (`server.test.js:79-81`) — measured 168 ms, not 20 ms |
| H3 headers / `Secure` cookie | **Fixed** | `secure` derives to true unless `INSECURE=1` on loopback (`server.js:10-12`); nosniff, Referrer-Policy, HSTS added; test asserts all three plus `; Secure` on every cookie |
| M1 experimental `node:sqlite` | **Partly** | Node pinned to `24.24.0` in Docker and CI, `engines` added. The API is still experimental — a deliberate, documented trade-off now |
| M2 `busy_timeout` / second writer | **Fixed** | `PRAGMA busy_timeout=5000` + `foreign_keys=ON` (`server.js:23`), `db.close()` in the CLI path |
| M3 rows that only grow | **Fixed** | `cleanup()` prunes sessions, invites, devices, notices at startup and hourly; a trigger deletes notices with their task; the test seeds one of each and asserts they are gone |
| M4 unknown paths / 404 | **Fixed** | Real 404 with typed JSON; test asserts status, content type and nosniff. Favicon added as an SVG route plus `<link rel="icon">` |
| M5 `#tag` in titles | **Fixed** for `#` | Unknown `#word` is no longer consumed; save no longer blocks. New test covers `Fix #123`, `/etc`, and `#123` next to a valid project |
| M5 `#tag` in titles | **Open** for `/` | See N1 |
| M6 assignee reset | **Fixed** | `members()` reads the current selection before rebuilding (`app.js:613-622`) |
| M7 reminder re-anchored | **Partly** | Unchanged alarm text now keeps the stored instant exactly (`app.js:570-575`) and invalid dates/zones give real messages instead of `Request failed`. Display still uses the device zone |
| M8 Android rotation | **Fixed** | `android:configChanges="orientation\|screenSize\|keyboardHidden\|smallestScreenSize"` |
| M9 prefs growth | **Fixed** | Notices dedupe via one `seenIds` string set instead of one boolean per notice, with a one-time migration that removes the old keys |
| M10 test port | **Fixed** | `PORT=0` + IPC handshake with a 10 s timeout, stderr captured and included in failures |
| M11 CI / lint / license | **Partly** | Workflow runs prettier, tests and a Docker build. `LICENSE` is still missing (N4) |
| Low: aria double escape | **Fixed** | `btn()` escapes once; labels arrive pre-escaped from `nav()`. No raw-label path exists, so no XSS was introduced |
| Low: icon bundle uncached | **Fixed** (caching) | `/icons.1.91.0.js` with `max-age=31536000, immutable`; the 512 KB payload itself remains |
| Low: `read` validation | **Fixed** | `Number.isSafeInteger(b.id) && b.id > 0` |
| Low: raw `RangeError` on save | **Fixed** | Explicit `"Invalid date"` / `"Invalid time zone"`, both translated in `language.js` |
| Low: healthcheck / restart policy | **Fixed** | `healthcheck` added, `restart` on both services |
| Low: no logging | **Partly** | Push failures now log `{event, status}` without endpoint; request logging still absent |
| Low: `last` label, language reload, manifest, `pushsubscriptionchange`, CSS `px`, Docker layer, `modal.close()` | **Open** | Unchanged, all cosmetic |

## New findings from the second pass

### N1. The `/` marker is still a trap inside a project

`public/input.js:59-73`

`#` now requires a real project match, `/` does not: when a project is selected, *any* whitespace-delimited `/word` is consumed as a section.

```
parse("buy /milk", …, selectedProject = 2) → { title: "buy", section: "milk" }
```

Verified against the current parser. In the inbox the same input stays literal, so the behaviour is at least consistent with "sections only exist in projects" — but a task called "buy /milk" or "check /var/log" inside a project still loses its text and silently creates a section. Mirror the `#` rule: only consume `/word` when it matches an existing section, and let the section field handle new ones. The datalist already suggests existing sections while typing.

### N2. The preview warns "Unknown project #123" about something that now saves fine

`public/app.js:707`

Since the save block no longer rejects `parsed.unknown` (`app.js:555-561`), an unknown `#word` is literal text — but the preview still prints the warning chip next to it. A user typing "Fix #123" sees a message implying an error on a task that will save exactly as typed. Either drop the chip for the literal case or turn it into a neutral hint ("#123 bleibt Text"), so the preview never contradicts the outcome. The test still asserts `unknown === "missing"` (`features.test.js:20`), so this is intentional and only the presentation needs adjusting.

### N3. `INSECURE=1` is restricted to loopback

`server.js:10-12`

`secure` is forced true whenever `HOST` is not `127.0.0.1`, so `HOST=0.0.0.0 INSECURE=1` still emits `Secure` cookies and login silently fails to persist over plain HTTP. That is a defensible, documented decision (`README.md:68`), and the right default. It does mean there is no supported way to try the app on a phone over LAN HTTP — worth one sentence in the README so nobody spends an evening on a "login does nothing" bug.

### N4. `LICENSE` is still missing

Everything else about distribution is now in place (CI, pinned Node, README deployment steps), but the file that tells a recipient what they may do with the code is not. One line and a copyright holder.

### N5. Remaining cosmetic items from the first pass

`public/sw.js` is untouched — still no `pushsubscriptionchange` handler and no notification icon, so a browser-rotated subscription fails silently. `repeats.last` still reads "Last weekday of month" in English (`app.js:410`) though it means "last same weekday". The icon bundle is cached now but still 512 KB for ~20 icons. A language switch still reloads the page (`app.js:14`).

### N6. Memory guidance is tight

`README.md:70` recommends ≥512 MiB while `maxmem` is 192 MiB per hash and two hashes may run concurrently: worst case is ~380 MiB of buffers plus Node, SQLite and the WAL cache. It will work, but 1 GiB is the honest number for a VPS, and the `hashing < 2` cap means a third concurrent login gets a 429 during a burst. Neither is a bug; both are worth stating as the limit they are.

### N7. Nits

- Session expiry is computed from the `now` captured before hashing, so it lands ~170 ms in the past (`server.js:127,216`). Harmless on a 90-day session.
- `assert.match(…, /application.json/)` (`server.test.js:56`) uses `.` as a wildcard; `/application\/json/` was intended.
- The rate limiter is a fixed window that starts at the first attempt, not a sliding one — so an attacker gets up to 3 attempts at the end of one window and 3 at the start of the next. For a two-user household this is the right amount of engineering.
- `TRUST_PROXY=1` reads the **last** `X-Forwarded-For` entry (`server.js:587-594`), which is the proxy-appended address. Correct for the single-Caddy topology in `compose.yaml`; it would need revisiting if a second proxy were stacked.

## Second-pass verdict

The fixes are real, not cosmetic: the login path is now bounded in both dimensions and off the event loop, the cookie and headers are secure by default, the database is bounded and self-cleaning, and the test suite grew to cover the invitation race, the rate limit, the legacy hash upgrade and the 404 headers — that is, exactly the behaviours that changed. Formatting is enforced and CI builds the image.

What is left is small: one parser asymmetry (N1), one contradictory chip (N2), a missing `LICENSE`, and documentation nits. Nothing blocks shipping; N1 and N2 are the only two a user could notice, and both are minutes of work.

---

# Third pass (2026-12-13)

The tree moved again after the second pass: the parser was rebuilt to consume only *matching* markers (with regression tests), `public/manifest.webmanifest` + a favicon + `theme-color` landed, the "last matching weekday" label was corrected, and the `pushsubscriptionchange` handler was added. Re-read every source file and ran the suite again.

## What I ran

| Check | Result |
| --- | --- |
| `pnpm test` | 6/6 green in 1.94 s (was 5) — the two new parser cases |
| `parsed.unknown` in `public/app.js` | No occurrence — the "Unknown project #123" preview chip is gone |
| Marker resolver (`public/input.js:45-67`) | `#`/`/` tokens are consumed only when they resolve to an existing project/section |

## Status corrections — previously "Open", now resolved

| Item | Status now | Evidence |
| --- | --- | --- |
| N1 — `/` marker inside a project | **Fixed** | `input.js:59-62` skips non-matching tokens for both symbols; `features.test.js:78-101` proves `buy /milk` and `check /var/log` stay literal while `/Home Office` still resolves |
| N2 — contradictory preview chip | **Fixed** | preview (`app.js:720-735`) renders title/project/section/labels/priority/due/alarm only; `parsed.unknown` is set (`input.js:60`) but never displayed |
| Low — `last` English label | **Fixed** | `app.js:423` now "Last matching weekday of the month"; German at `language.js:93` |
| Low — no manifest/`theme-color`/icon | **Fixed** | `index.html:7-9` + `public/manifest.webmanifest`, served at `server.js:563-567` |
| Low — `sw.js` no `pushsubscriptionchange` handler | **Fixed** (one gap — see T1) | `sw.js:16-45` |

Left open, unchanged: `LICENSE`, CSS `px` (vs the `rem` convention), the 512 KB icon bundle, and the page reload on language switch.

## New findings from the third pass

### T1. The new `pushsubscriptionchange` handler never fires on iOS — the largest web-push audience

`public/sw.js:16-45`

The handler is correct where the event fires (Chrome and Firefox; desktop Safari 16+ implements `PushSubscriptionChangeEvent`), but WebKit on iOS/iPadOS does **not** fire `pushsubscriptionchange` at all (WebKit bug 273063 — "we don't fire PushSubscriptionChangeEvent … the IDL is in the repo but is otherwise unused"). The README targets an Android WebView plus "a supported browser", so iOS web push is in scope — and a rotated or revoked iOS subscription fails silently with no recovery path, i.e. exactly the failure the handler was meant to fix, still present on the platform most likely to hit it.

The app already polls `/api` every 8 s while open (`app.js:406-411`); re-asserting the subscription there (on `visibilitychange`/focus, compare `reg.pushManager.getSubscription()` to the stored endpoint and re-subscribe on mismatch) closes the gap without depending on the event.

### T2. The resubscribe path dies with the session, and its fallback needs the permission it is warning about

`public/sw.js:16-45`, `server.js:227-233, 286-317`

`pushsubscriptionchange` runs in the service worker with no page, so its only credential is the still-valid `pair` cookie; the server's `subscribe` re-checks the session (`check(me, …)`, `server.js:232`) and requires `previous` to belong to that session. Two realistic cases fail cleanly yet leave the user with no reminders and no actionable message:

- rotation commonly happens *long after* the 90-day session expired, or after the device was signed out elsewhere — the `fetch` then returns 401 and the handler falls through;
- the only fallback (the "re-enable" notification, `sw.js:36-43`) itself calls `showNotification`, which needs the notification permission the rotation may have just invalidated.

The server already recovers from a dead endpoint via 410 (`sendPush`, `server.js:71-72`); the missing half is only the *client* learning to re-subscribe. Same fix as T1: re-assert from the page on focus rather than relying solely on the event. Not a security bug — a silent-delivery gap.

### T3 (nit). `Notification.permission` is legal inside a service worker — leave it alone

`public/sw.js:20`

As a guard against a well-intentioned "fix": `Notification.permission` *is* exposed in worker scope (MDN: "available in Web Workers"; OpenPWA: "the getter is exposed in windows and workers"). `self.registration.pushManager.permissionState()` (or `navigator.permissions.query({ name: "notifications" })`) is the more modern spelling, but the present check is not wrong and needs no change.

## Third-pass verdict

The two user-visible parser defects from the second pass are closed, with regression tests, and every open cosmetic item except `LICENSE` and the `rem`/bundle-size nits has landed. What remains are two web-push delivery gaps (T1/T2) sharing one root cause — subscription state is re-asserted only on a user action, never from the polling page that is already running — plus the still-missing `LICENSE`. 6/6 tests pass; nothing here is a data-loss or auth bug.

---

# Fourth pass (2026-12-13, closing the three cosmetic items)

The three items left open above — `LICENSE`, CSS `px`, and the icon-bundle size — are now closed.

- **`LICENSE`** — MIT, copyright Matthias Hacksteiner, added at the repo root.
- **CSS `px` → `rem`** — the only two non-hairline `px` values (the `letter-spacing: -1px` on `.brand` and `h1`) became `-0.05em` / `-0.04em`, matching the correct typographic unit. The remaining `px` occurrences are all `1px`/`2px` hairlines — borders, outline, `outline-offset` and box-shadow insets — which are the standard exception: a `rem` hairline would scale with the root font and render visibly thicker. Left as `px` deliberately.
- **Icon-bundle size** — no change needed. The earlier second-pass note (`512 KB`, `server.js:463-466`) described the un-pruned `lucide.min.js`, but the tree-shaken build (`scripts/build-icons.mjs`) already bundles only the 30 used icons: `public/icons.min.js` is **7 835 bytes (~7.8 KB)**, served cache-immutably as `/icons.1.91.0.js`. The size concern was already resolved by the pruning; only the review note was stale.

One unrelated observation surfaced while re-reading: `public/language.js` still exists and is referenced by `index.html`, but the language switch still reloads the page (first-pass Low) — unchanged, cosmetic.

