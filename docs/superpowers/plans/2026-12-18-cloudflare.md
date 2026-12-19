# Cloudflare Variant Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Pairlist runs unchanged for users on two platforms – self-hosted Node/Docker and a Cloudflare Worker with one SQLite Durable Object, deployable with a "Deploy to Cloudflare" button – and every future change is checked on both.

**Architecture:** All behaviour of the server moves into one platform-free core, `createApp(db, config)` in `server/app.js`, which speaks Web `Request`/`Response` and a small synchronous `Db` interface. Two thin adapters sit around it: `server/index.js` (Node: CLI, HTTP, files, timers, signals) and `cloudflare/worker.js` (Worker: static assets, admin endpoint; Durable Object: database, alarms). One contract test suite runs against both adapters in CI, and a guard test keeps platform code out of the core.

**Tech Stack:** Node 24 (`node:sqlite`, `node:test`), Cloudflare Workers with `nodejs_compat`, SQLite-backed Durable Objects, Workers Static Assets, Wrangler 4 (devDependency, run with pnpm), WebCrypto for Web Push.

**Effort:** about 5–7 working days: core extraction (Tasks 1–3) 2–3 days, Cloudflare adapter and contract tests (Tasks 4–5) 2–3 days, docs and the deployed check (Task 6) 1 day. Task 6 Step 4 depends on the open decision below.

**Open decision (user, before Task 6 Step 4):** the deploy button needs a public repository. Either make `matthacksteiner/pairlist` public, or publish a public mirror. Tasks 1–6 Step 3 do not depend on it.

**Spec:** No separate spec. The design decisions are in "Design" below; the evidence is the spike of 18.12.2026 (throwaway Worker, deleted afterwards), summarised in "Spike results".

## Spike results (18.12.2026, local `wrangler dev` and production on a Workers Free account)

- The real migrations from `server/service.js` and `server/voice.js`, triggers, `pragma_table_info(?)`, `ALTER TABLE … ADD/DROP COLUMN` and `ON DELETE CASCADE` work in a Durable Object. `PRAGMA foreign_keys` is 1 by default.
- `db.exec("BEGIN IMMEDIATE")` is rejected ("use state.storage.transactionSync()"); `transactionSync(fn)` rolls back on a throw. `PRAGMA journal_mode=WAL` fails with `SQLITE_AUTH`.
- BLOBs come back as `ArrayBuffer`, not `Uint8Array`/`Buffer`. A 5 MB BLOB fits in one row in production.
- `node:crypto` `scrypt` with `logN=17` works: 340 ms CPU in the Durable Object, 523 ms CPU in a plain Worker, both accepted on the Free plan (not guaranteed by Cloudflare).
- `server/todoist.js` (fflate, csv-parse), `server/recurrence.js` (Temporal polyfill) and WebCrypto ECDH/ECDSA/HKDF/AES-GCM run unchanged. A long-poll held in the Durable Object wakes when another request notifies it. `ctx.storage.setAlarm()` fires.
- Not tested: the Deploy to Cloudflare button (the repo is private), client-disconnect detection via `request.signal` in a Durable Object.

## Design

- **One core, two adapters.** `server/app.js` holds everything `server/index.js` does today between "open the database" and "listen": migrations, `api()`, push sending, alarms, cleanup, rate limits, invite and recover codes. It imports only other core modules, npm packages that are pure JavaScript, and `node:crypto` (works under `nodejs_compat`, proven in the spike). Adapters own everything else.
- **Db interface.** `{ exec, run, one, all, transaction }`, all synchronous. `run` returns `{ changes, lastInsertRowid }` as `node:sqlite` does today, because registration, recovery, file removal, project creation and the import read them. Node: `node:sqlite` with `BEGIN IMMEDIATE`/`COMMIT`/`ROLLBACK`. Cloudflare: `ctx.storage.sql` with `transactionSync`. Both adapters return BLOBs as `Uint8Array` (what `node:sqlite` returns today) and accept `Buffer`/`Uint8Array` bind values, so the core never sees a difference.
- **HTTP.** The core handles `POST /api` and unknown paths as `handle(request, ip) → Response`. Static files stay in the adapters, but the table of files, their cache rules and the security headers live in one shared module, `server/files.js`, so both serve the same URLs with the same headers. Cloudflare compresses and sets ETags itself; that is the one accepted difference.
- **Push without `web-push`.** `server/push.js` builds VAPID and `aes128gcm` with WebCrypto and sends with `fetch`. Both platforms use it; `web-push` leaves the runtime dependencies. Existing VAPID keys stay valid (same raw base64url format).
- **Timers.** The core exposes `tick(now)` (due alarms, rate-limit pruning, hourly cleanup) and `nextWake(now)`. Node calls `tick` every 10 s as today. The Durable Object sets one alarm at `nextWake(now)` after every request and every tick, so it does not wake every 10 s.
- **Operator commands.** `invite`, `recover <name>` stay CLI commands on Node. On Cloudflare the Worker answers `POST /admin` with `Authorization: Bearer <ADMIN_TOKEN>` and the body `{"command":"invite"}`, `{"command":"recover","name":"…"}` or `{"command":"restore","at":<ms>}` / `{"command":"restore","bookmark":"…"}` (answers with an `undo` bookmark); without the secret the path is 404. Both call the same core functions `invite()` and `recover(name)`. `restore` uses the Durable Object's point-in-time recovery (30 days) and replaces `ops/backup.mjs` on Cloudflare.
- **Push contact.** `config.contact` as today on Node. On Cloudflare `CONTACT` is optional; when empty, the core uses the origin of the last `/api` request and keeps it in `settings` under `contact`, so alarms after a restart still have it.
- **Repository layout.** `wrangler.jsonc` sits in the repo root, so the deploy button and `wrangler deploy` see `server/` and `public/`. Cloudflare-only code lives in `cloudflare/`.
- **Keeping both alive.** (1) `test/platform.test.js` fails when a core module imports or references anything outside its allowlist. (2) `test/contract.test.js` runs the main user flows over HTTP against `PAIRLIST_TARGET=node` (part of `pnpm test`) and `PAIRLIST_TARGET=cloudflare` (`pnpm run test:cloudflare`, a required CI job). (3) `wrangler deploy --dry-run` in CI catches bundling errors. (4) A "Two platforms" section in `CLAUDE.md` says where new code goes and that a feature is done only when both targets pass.

## Global Constraints

- Plain JavaScript, no build step for the Node server. JSDoc types checked by `pnpm run types`, no `@ts-ignore`, `@ts-nocheck` or `any` (`CLAUDE.md`).
- Shared shapes go in `types/data.d.ts` (`Db`, `App`, `AppConfig`). Cloudflare globals get their own `tsconfig.cloudflare.json` with types from `wrangler types`, added to `pnpm run types`.
- pnpm only; Wrangler is a devDependency at an exact version. No second lockfile.
- No reference to other products outside the Todoist import (`CLAUDE.md`).
- Existing tests in `test/*.test.js` keep passing unchanged except where a task names the change. They remain the Node regression suite.
- Docs in English, updated in the same task as the code they describe (`CLAUDE.md` table). `docs/superpowers/` is not updated later.
- Behaviour the user can see is identical on both platforms. Differences allowed: compression/ETag handled by Cloudflare, `invite`/`recover` via `/admin` instead of the CLI, backups via `restore` instead of `ops/backup.mjs`.
- Prettier formatting as `pnpm run check` enforces it; `cloudflare/` and `wrangler.jsonc` are added to the prettier paths.

## Review Focus

- An existing self-hosted database (users with `logN` 14 and 17, old VAPID keys, devices) keeps working after the update: same login, same push subscriptions. Pinned by the legacy-user part of `test/server.test.js` (unchanged) and `existing VAPID keys still sign` in Task 3.
- A transaction that throws halfway leaves no partial rows on either platform. Pinned by `transaction rolls back` in Task 1 and `failed import leaves nothing behind` in Task 5.
- A browser that reloads during a long poll must not lock its user out with 429 after 12 reloads. Pinned by `aborted waits free their slot` in Task 5; on Cloudflare this depends on `request.signal` reaching the Durable Object.
- Spoofed client IPs: on Cloudflare a client must not choose its rate-limit bucket by sending `x-pairlist-ip`. Pinned by `client cannot set its own ip` in Task 4.
- `/admin` with a wrong, empty or missing token answers like an unknown path (404), and is rate limited. Pinned by `admin needs the token` in Task 4.

---

### Task 1: Db interface and transactions on Node

**Files:**
- Create: `server/db.js`
- Modify: `server/index.js:41-75` (open and helpers), every `BEGIN IMMEDIATE` site (`server/index.js` 374, 402, 796, 887, 933; `server/service.js` 186; `server/todoist.js` 270, 344), `types/data.d.ts`
- Test: `test/db.test.js`

**Interfaces:**
- Produces: `openDatabase(file: string): Db` in `server/db.js`. `Db = { exec(sql: string): void; run(q: string, ...a: Input[]): { changes: number; lastInsertRowid: number }; one(q: string, ...a: Input[]): any; all(q: string, ...a: Input[]): any[]; transaction<T>(fn: () => T): T }`. `transaction` runs `BEGIN IMMEDIATE`, `fn`, `COMMIT`, and `ROLLBACK` plus rethrow on error; a nested call runs `fn` inside the outer transaction. `fn` must not be async: `transaction` throws `TypeError("transaction callback returned a promise")` if it returns a thenable, after rolling back.
- `openDatabase` returns `Db & { close(): void }`; only the Node adapter calls `close`.
- The `PRAGMA` setup and the WAL retry loop from `server/index.js:49-62` move into `openDatabase`.

- [ ] **Step 1: Write `test/db.test.js`**: `transaction rolls back` (insert, throw, row count 0, error rethrown), `nested transaction joins the outer one`, `async callback is refused` (returns promise → throws, nothing written), `blob comes back as Uint8Array` (`one(...).data instanceof Uint8Array`), `run reports changes and ids` (`changes` 1 for an insert, 0 for an update that matches nothing, `lastInsertRowid` equals the new row's id).
- [ ] **Step 2: Run** `node --test test/db.test.js`. Expected: FAIL, module not found.
- [ ] **Step 3: Implement `server/db.js`** and switch `server/index.js` to `openDatabase(dir + "/pair.db")`. Replace each `db.exec("BEGIN IMMEDIATE") … COMMIT … ROLLBACK` block with `db.transaction(() => { … })`; pass `transaction` into `setup()` and `todoist()` the way `run`/`one`/`all` are passed today. The migration block `server/index.js:79-175` becomes one `transaction` call.
- [ ] **Step 4: Run** `pnpm test && pnpm run types`. Expected: all PASS.
- [ ] **Step 5: Commit** `Run database transactions through one helper`.

### Task 2: Platform-free core and thin Node entry

**Files:**
- Create: `server/app.js`, `server/files.js`, `test/platform.test.js`
- Modify: `server/index.js` (becomes the Node adapter), `types/data.d.ts`, `docs/architecture.md`
- Test: `test/platform.test.js`, the whole existing suite

**Interfaces:**
- Consumes: `Db` from Task 1.
- Produces:
  - `createApp(db: Db, config: AppConfig): Promise<App>` in `server/app.js`. `AppConfig = { secure: boolean; contact: string }`. Proxy handling (`TRUST_PROXY`, `x-forwarded-for`) stays in the Node adapter; `handle` applies `network(ip)` itself, so an IPv6 client is counted per /64 on both platforms. `cost` stays a constant 17 inside the core.
  - `App = { handle(request: Request, ip: string): Promise<Response>; tick(now: number): Promise<void>; nextWake(now: number): number; invite(): string; recover(name: string): string; allow(key: string, max: number): boolean; release(): void }`. `allow` counts one hit in the existing per-minute `bucket(key)` and says whether it is still within `max`. `handle` covers `/api` and returns the JSON 404 for any other path; headers as `server/index.js:1274-1284` sets them today. `tick` does what the `alarms` interval, the `limits` pruning and the hourly `cleanup()` do today, each at its own period, and resolves when the pushes it started have settled. `nextWake` returns the earlier of the next unsent task `alarm` and the next hourly cleanup. Expired rate-limit entries are also pruned at the start of `handle`, so no wake-up is needed for them.
  - `network(ip: string): string` exported from `server/app.js`, behaviour of `server/index.js:296-315` unchanged.
  - `server/files.js`: `files` (the table now at `server/index.js:1206-1265`), `cacheControl(path: string): string`, `baseHeaders(secure: boolean): Record<string, string>`, `notFound(secure: boolean): Response` (the JSON 404 the core sends today).
  - `createApp` runs `cleanup()` once after the migrations, as `server/index.js:286` does at startup today (`test/security.test.js` checks that expired import receipts are gone before startup completes).
  - `api()` gets `{ ip, signal, cookies }` instead of `res`: it pushes `Set-Cookie` values onto `cookies` (`server/index.js:459`, `662`) and passes `signal` to `service.wait(u, cursor, signal)`, which listens for `abort` instead of `res.once("close")`.
  - Body reading moves into `handle` with the rules of `server/index.js:1314-1350` unchanged: the signed-in-session check for `x-attachment: 1` before reading, UTF-8 decoding that is safe across chunk boundaries (`TextDecoder` with `stream: true`), the strict limits `< 32000` and `< 7010000`, and after parsing the action check that only `upload`, `voice`, `todoistPreview` and `todoistImport` may have a body of 32000 or more.
- Node adapter `server/index.js` keeps: env parsing and `fail()`, CLI `invite`/`recover` (now `app.invite()`/`app.recover(name)`), `createServer` with static files via `server/files.js`, gzip and ETag, conversion of `IncomingMessage` to `Request` (with an `AbortController` aborted on `res` `close`), `TRUST_PROXY` and `x-forwarded-for` handling (`network()` moves into the core and loses its `node:net` import: an address with `:` is IPv6), `setInterval(() => app.tick(Date.now()), 10000)`, SIGTERM/SIGINT exactly as `server/index.js:1375-1397` (`app.release()`, `server.close`, then `db.close()`, idle connections, the 5 s cutoff), and the fail-fast check of `CONTACT` (an `https:` URL or a `mailto:` address, same message as `server/index.js:237`), done with `validSubject` from Task 3's `server/push.js` – until Task 3 lands, the existing `push.setVapidDetails` call stays in the adapter.

- [ ] **Step 1: Write `test/platform.test.js` and `test/network.test.js`**. `core modules stay platform-free` starts at `server/app.js` and `server/files.js`, follows every relative import recursively, and asserts for each reached file: it is not `server/index.js`, `server/db.js` or under `cloudflare/`; every module specifier – in `import … from`, `export … from`, side-effect `import "…"` and `import(…)` – is relative, an npm package from `dependencies`, or `node:crypto`/`node:buffer`/`node:util` (`promisify` for scrypt; all three proven under `nodejs_compat`); no match for `/\bprocess\.|\bsetInterval\(|\brequire\(|node:(fs|http|net|os|child_process|sqlite|zlib)/`. `adapters stay thin`: `server/index.js` contains no `SELECT|INSERT|UPDATE|DELETE` string. `test/network.test.js`: `one /64 shares a bucket` (`network("2001:db8:1:2::5") === network("2001:db8:1:2:ffff::1")`, IPv4 and `::ffff:1.2.3.4` as today).
- [ ] **Step 2: Run** `node --test test/platform.test.js`. Expected: FAIL (`server/app.js` missing).
- [ ] **Step 3: Move the code.** Wrap the core part of `server/index.js` in `createApp`; keep logic and SQL unchanged. Keep `server/index.js` as the adapter described above.
- [ ] **Step 4: Run** `pnpm run check`. Expected: PASS, including every existing test that spawns `node server/index.js`.
- [ ] **Step 5: Update `docs/architecture.md`** code map: core, Node adapter, (Cloudflare adapter follows in Task 4).
- [ ] **Step 6: Commit** `Move the server logic into a platform-free core`.

### Task 3: Web Push with WebCrypto

**Files:**
- Create: `server/push.js`, `test/webpush.test.js`
- Modify: `server/app.js` (key generation, `sendPush`), `package.json` (`web-push` from `dependencies` to `devDependencies`, add `http_ece` as devDependency at an exact version), `docs/configuration.md` if it names the library
- Test: `test/webpush.test.js`

**Interfaces:**
- Produces in `server/push.js`:
  - `validSubject(s: string): boolean`: true for an `https:` URL or a `mailto:` address. The Node adapter fails on an invalid `CONTACT`; on Cloudflare an invalid `CONTACT` is ignored in favour of the request origin.
  - `generateKeys(): Promise<{ publicKey: string; privateKey: string }>`: base64url, 65-byte uncompressed public point and 32-byte private scalar, the format `web-push` stored in `keys`.
  - `sendPush(sub: { endpoint: string; keys: { p256dh: string; auth: string } }, payload: string, vapid: { publicKey: string; privateKey: string; subject: string }, options: { ttl: number; timeout: number }): Promise<{ status: number }>`: RFC 8291 `aes128gcm` body, RFC 8292 VAPID header `vapid t=<jwt>, k=<publicKey>`, `TTL: 3600`, `AbortSignal.timeout(10000)`. Rejects with an error carrying `statusCode` on a non-2xx answer, as the callers at `server/index.js:192-197` expect.
- Key generation moves out of the migration transaction: after migrations, `if (!one("SELECT * FROM keys"))` await `generateKeys()` and `INSERT … WHERE NOT EXISTS`.

- [ ] **Step 1: Write `test/webpush.test.js`**: `payload decrypts with the subscriber key` (subscriber keys from `createECDH("prime256v1")`, intercept `fetch`, decrypt the body with `http_ece.decrypt` → original payload), `vapid header verifies` (split the JWT, verify ES256 with `crypto.verify` and the public key, check `aud` = endpoint origin, `sub` = subject, `exp` within 24 h), `existing VAPID keys still sign` (keys from `webpush.generateVAPIDKeys()` work with `sendPush`), `404 and 410 reject with statusCode`.
- [ ] **Step 2: Run** `node --test test/webpush.test.js`. Expected: FAIL, module not found.
- [ ] **Step 3: Implement `server/push.js`** with `crypto.subtle` only (ECDH P-256, HKDF SHA-256, AES-GCM, ECDSA P-256 via JWK import from the raw keys) and `fetch`; switch `server/app.js` to it.
- [ ] **Step 4: Run** `pnpm run check`. Expected: PASS; `test/platform.test.js` accepts `server/push.js`.
- [ ] **Step 5: Commit** `Send Web Push with WebCrypto`.

### Task 4: Cloudflare adapter

**Files:**
- Create: `cloudflare/worker.js` (entry: re-exports `Pair`, default export `{ fetch: route }`), `cloudflare/pair.js` (the Durable Object class, the only module importing `cloudflare:workers`), `cloudflare/route.js`, `cloudflare/admin.js`, `cloudflare/db.js`, `wrangler.jsonc`, `tsconfig.cloudflare.json`, `types/cloudflare.d.ts` (output of `wrangler types`, committed), `test/cloudflare.test.js`
- Modify: `package.json` (devDependency `wrangler` exact version; scripts `cf:dev`: `wrangler dev`, `test:cloudflare`: `PAIRLIST_TARGET=cloudflare node --test test/contract.test.js`; `types` also runs `tsc -p tsconfig.cloudflare.json`; prettier paths), `.gitignore` (`.wrangler/`, `.dev.vars*`)
- Test: `test/cloudflare.test.js` (unit, with stand-ins for `ctx.storage`)

**Interfaces:**
- Consumes: `createApp`, `App`, `files`, `cacheControl`, `baseHeaders`.
- Produces:
  - `wrangler.jsonc`: `name` `pairlist`, `main` `cloudflare/worker.js`, `compatibility_date` `2026-12-01` (pinned), `compatibility_flags` `["nodejs_compat", "enable_request_signal"]`, `assets` `{ directory: "public", binding: "ASSETS", run_worker_first: true, html_handling: "none" }` (otherwise the asset layer redirects `/index.html` to `/`), Durable Object binding `PAIR` → class `Pair`, migration `new_sqlite_classes: ["Pair"]`, `secrets.required: ["ADMIN_TOKEN"]`, optional var `CONTACT` empty.
  - `cloudDb(sql: SqlStorage, storage: DurableObjectStorage): Db` in `cloudflare/db.js`: `run/one/all` via `sql.exec(q, ...a)` (`one` = `toArray()[0]`), `run` executes the statement and then reads `SELECT changes() c, last_insert_rowid() id` for its result, BLOB results → `new Uint8Array(arrayBuffer)`, `Buffer`/`Uint8Array` args → `ArrayBuffer` slice, `transaction` → `storage.transactionSync`, nested call runs inline, async callback refused like Task 1.
  - `route(request: Request, env: Env): Promise<Response>` in `cloudflare/route.js`: `GET` path in `files` → `env.ASSETS.fetch(new URL(file without "public", request.url))` with `cacheControl` and `baseHeaders(true)`; everything else, `/admin` included → copy of the request (same body and `signal`) with `x-pairlist-ip` set from `CF-Connecting-IP` (any incoming value removed) → `env.PAIR.get(env.PAIR.idFromName("pairlist")).fetch(…)`. The single Durable Object sees every request, so rate limits hold across Worker isolates.
  - `class Pair extends DurableObject` in `cloudflare/pair.js`: `fetch` sends `POST /admin` to `admin(...)`, the rest to the core; constructor runs `ctx.blockConcurrencyWhile(async () => { this.app = await createApp(cloudDb(...), { secure: true, contact: env.CONTACT || "" }) })`; `fetch` → `app.handle(request, ip)` then `schedule()`; `alarm()` → `await app.tick(Date.now())` then `schedule()`; `schedule()` sets the alarm to `app.nextWake(Date.now())` when it differs from `getAlarm()`; `restore(at: number | string): Promise<{ undo: string }>`: a number is a time and goes through `getBookmarkForTime`, a string is a bookmark; `onNextSessionRestoreBookmark(bookmark)` returns the `undo` bookmark; the admin response is sent with `{ undo }` first, then `ctx.abort()` runs one second later so the restored state loads on the next request.
  - `admin(request: Request, ip: string, token: string | undefined, app: App, restore: (target: number | string) => Promise<{ undo: string }>): Promise<Response>` in `cloudflare/admin.js`: `app.allow("admin:" + network(ip), 10)` first (429 when exceeded); token compared with `timingSafeEqual` on SHA-256 digests; missing secret, missing or wrong token → `notFound(true)`; commands `invite`, `recover`, `restore` (`at` in ms or `bookmark`) as in Design.
  - Core change: empty `config.contact` → origin of the last `/api` request, kept in `settings` key `contact`.

- [ ] **Step 1: Write `test/cloudflare.test.js`**: `cloudDb returns Uint8Array, reports changes and refuses async transactions` (stand-in `sql.exec` returning a cursor with `toArray`), `client cannot set its own ip` (`route` with a fake `PAIR` stub: forwarded `x-pairlist-ip` equals `CF-Connecting-IP` even when the client sent another), `admin needs the token` (`admin` with a stand-in `App`: no secret, empty, wrong, right → 404, 404, 404, 200 with `code`; the 11th call in a minute → 429), `static paths map to assets` (`route` with a fake `ASSETS`: `/` → `/index.html`, a versioned font URL from `files` → its file, `/icons-license.txt` → `/icons-license.txt`, `/style.css.map` (not in `files`) → forwarded to `PAIR`, never to `ASSETS`).
- [ ] **Step 2: Run** `node --test test/cloudflare.test.js`. Expected: FAIL, module not found. The test imports only `route.js`, `admin.js` and `db.js`, never `pair.js`.
- [ ] **Step 3: Implement** the files above. Add `cloudflare/*.js` except `cloudflare/db.js` to the `adapters stay thin` check in `test/platform.test.js` (no SQL strings); `cloudflare/db.js` needs its `SELECT changes(), last_insert_rowid()`.
- [ ] **Step 4: Run** `pnpm run check && pnpm exec wrangler deploy --dry-run --outdir /tmp/pairlist-cf`. Expected: PASS and a bundle without errors.
- [ ] **Step 5: Run** `pnpm run cf:dev` with `ADMIN_TOKEN=test` in the environment, open the app in Chrome for Testing, create an invite with `curl -X POST -H "Authorization: Bearer test" -d '{"command":"invite"}' localhost:8787/admin`, register, add a task, reload. Expected: the task is still there; `curl -i` on `/`, `/icons-license.txt` and a versioned font answers 200 directly (no redirect) with the headers of `baseHeaders` and `cacheControl`. Also open the app in two tabs, close one during a `wait` and check in the dev log that its waiter is released (`request.signal` aborts) – if it is not, stop and report before Task 5.
- [ ] **Step 6: Commit** `Run Pairlist on a Cloudflare Worker with a Durable Object`.

### Task 5: Contract tests on both targets and CI

**Files:**
- Create: `test/target.js`, `test/contract.test.js`
- Modify: `.github/workflows/check.yml` (new job `cloudflare`: install, `pnpm run test:cloudflare`, `pnpm exec wrangler deploy --dry-run --outdir dist-cf`; required for the deploy job like the Node checks), `CLAUDE.md` (section "Two platforms")
- Test: `test/contract.test.js`

**Interfaces:**
- Produces: `start(): Promise<{ url: string; invite(): Promise<string>; recover(name: string): Promise<string>; stop(): Promise<void> }>` in `test/target.js`. `PAIRLIST_TARGET` `node` (default): spawn `server/index.js` with a temp `DATA`, `PORT=0`, IPC port message, `invite`/`recover` via the CLI. `cloudflare`: spawn `node_modules/.bin/wrangler dev --port <free port> --persist-to <temp dir>` with `ADMIN_TOKEN` in its environment, wait for `Ready on`, `invite`/`recover` via `/admin`. `stop` kills the process and removes the temp dir.

- [ ] **Step 1: Write `test/contract.test.js`** using only HTTP, one `start()` per file, the client helper shape of `test/server.test.js:85-100`:
  - `app shell and headers`: `/` is HTML with status 200, `/app.js` equals `public/app.js`, `/icons-license.txt` and a versioned font from `files` are 200, `nosniff`, CSP and HSTS present, `/missing` is a JSON 404.
  - `register, login and session cookie`: invite → `register` → `Set-Cookie` with `HttpOnly`, `SameSite=Strict`, `Secure`; `login` with a wrong password fails; `state` with the cookie returns the user.
  - `tasks and conflicts`: `save`, `toggle`, `state` round trip; saving with an old `v` gives the conflict status the Node suite expects today.
  - `long poll wakes`: `wait` with the current cursor returns after a `save` by a second session of a project member, well under 25 s.
  - `aborted waits free their slot`: start 12 `wait` requests with the current cursor and check that a 13th answers 429 (so the 12 are held); abort the 12 through the public URL; start 12 new `wait` requests, check that none answers within 1 s and that a 13th answers 429 again (all 12 slots were freed); a `save` then answers all 12, well under 25 s.
  - `attachments up to 5 MB`: `upload` of 5 MB, `download` returns the same bytes; 5 MB + 1 byte is refused.
  - `failed import leaves nothing behind`: a `todoistImport` that fails validation halfway leaves the project list unchanged.
  - `import and undo`: a valid `todoistImport` creates its projects and tasks, `todoistUndo` with the returned batch removes them.
  - `body limits` (limits count UTF-16 code units of the decoded body, as today): a normal action with a body of 31999 units is accepted, 32000 is refused; a body of 16000 `ä` (32000 bytes, 16000 units) passes the size check; with a session and `x-attachment: 1` a body of 7010000 units is refused; `x-attachment: 1` without a session is held to the 32000 limit.
  - `recovery code resets the password`: `recover(name)` → `reset` → `login` with the new password.
- [ ] **Step 2: Run** `node --test test/contract.test.js` and `pnpm run test:cloudflare`. Expected: PASS on both. A failure only on Cloudflare is a bug in the adapter or the core, not a reason to skip the test for that target.
- [ ] **Step 3: Add the CI job** and the `CLAUDE.md` section: core vs adapter rules, "a change is done when `pnpm run check` and `pnpm run test:cloudflare` pass", new HTTP behaviour gets a contract test, platform code only in `server/index.js` and `cloudflare/`.
- [ ] **Step 4: Run** `pnpm run check && pnpm run test:cloudflare`. Expected: PASS.
- [ ] **Step 5: Commit** `Test both platforms with one contract suite`.

### Task 6: Docs and the deploy button

**Files:**
- Create: `.dev.vars.example` with `ADMIN_TOKEN=` (the template the deploy button and `wrangler dev` read for the secret prompt)
- Modify: `README.md` (second way to run, with the button added only after Step 4 passed: `[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=<public repository from the open decision>)`, short quick start for both), `docs/configuration.md` (Cloudflare: `ADMIN_TOKEN`, `CONTACT`, Free vs Paid plan, custom domain, voice input needs a provider reachable from the internet – a provider on the local network works only on Node), `docs/operations.md` (Cloudflare: first invite and recovery via `/admin` with `curl`, `restore` and its undo bookmark – after a restore, wait until `/admin` answers again (the object restarts on the next request), then check the data in the app before using `undo` –, updating a copy made by the button by pulling from this repo), `docs/troubleshooting.md` (error 1102 when the Free plan's CPU limit bites during login, new workers.dev subdomain without TLS for a few minutes), `SECURITY.md` (Cloudflare as the host of the data, admin token), `package.json` `description`, `docs/architecture.md` (Cloudflare adapter, Durable Object, alarms)
- Test: none automated beyond `pnpm run check`; the button is checked by hand.

- [ ] **Step 1: Write the docs** above; every command checked against `package.json`, `wrangler.jsonc` and the `/admin` handler.
- [ ] **Step 2: Run** `pnpm run check`. Expected: PASS.
- [ ] **Step 3: Commit** `Document running Pairlist on Cloudflare`.
- [ ] **Step 4 (needs the user): Deployed check.** Needs the open decision above. With a Cloudflare account that has no Pairlist yet: click the button pointing at the public repository chosen in the open decision; it must ask for `ADMIN_TOKEN`, build and deploy. Then on the deployed URL: an invite via `/admin` lets the first account register; a reminder push and an assignment push arrive on a phone; a Todoist import and its undo work; data survives a second deploy; closing a tab during a long poll frees its slot (12 reloads in a row do not end in 429); `restore` to a minute ago brings back a deleted task, and `restore` with the returned `undo` bookmark reverses it. Only when all pass, add the button to `README.md` and commit. If the button does not ask for the secret, stop and report – the first deploy would fail on `secrets.required`.

## Follow-ups (not in this plan)

- Automatic updates for copies made by the button (scheduled workflow in the copy that merges this repo's `main`).
- A first-run screen that replaces the `/admin` invite for the first account.
- WebSocket hibernation instead of long polling, if the Durable Object's duration on the Free plan becomes a limit.
