# Local Mode (Android without Server and Account) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Android app runs completely on the device, without a server and without an account, with every feature that does not need a second person or device; data is backed up and exportable; voice input works with the user's own speech service key.

**Architecture:** A Kotlin port of the server actions (`localCall`) answers the same JSON as `POST /api`, backed by a local SQLite file in the server's schema. `Repo` routes the reserved origin `local:` to `localCall` instead of HTTP, so the offline queue, preview, snapshots and the whole UI stay unchanged. Shared JSON test cases run against the real Node server and against `localCall`, so both sides stay in step.

**Tech Stack:** Kotlin 2.4 / Compose (existing), `android.database.sqlite` in the app, `org.xerial:sqlite-jdbc` for JVM host tests only, kotlinx-serialization/datetime, ktor (existing), Node 24 `node:test` for the server side of the shared cases.

**Spec:** `docs/superpowers/specs/2026-12-18-standalone-design.md`

**Scope:** Spec order steps 1–3 (local backend, backup/export, voice with own key). Step 4, transferring local data to a server, gets its own plan once the Cloudflare core (`server/app.js`, Task 2 of `docs/superpowers/plans/2026-12-18-cloudflare.md` on `matthacksteiner/cloudflare`) is on `main`. Until then "Connect to a server" in local mode switches to server mode and leaves the local data on the device, reachable again by choosing "Use on this device" – the same way the app already keeps one session per server.

## Global Constraints

- Rules of `AGENTS.md` apply: no reference to other products outside the Todoist import; sizes from the shared grid (`Tokens.kt`, `test/scale.test.js`); docs updated in the same task as the code they describe; docs in English.
- `minSdk` 26, `targetSdk` 36. No Room, no KSP. No new runtime dependency in the app APK; `sqlite-jdbc` is a test dependency only.
- The JS server code is the source of truth. Ported Kotlin keeps the JS order and names, with a header comment `// Port of server/<file>.js. The JS is the source of truth.` like `Repeat.kt`.
- Local mode has no account: no name, password, e-mail or invitation is asked for, ever.
- Local mode never offers sharing, members, assignment, invitations, recovery codes, Live or web push.
- The speech service key never enters the SQLite file, the Android backup, the export file or any request other than to the configured speech service.
- Server behaviour for existing users is unchanged; `pnpm run check` and `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug` (from `mobile/`) pass after every task.
- Commit messages: plain sentence in the repo's style, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- The app is killed after `localCall` committed a write but before `Repo` saved the snapshot. On restart the queue sends the same `op` again; the write must not happen twice. Pinned by `a repeated op returns the first reply` (Task 3).
- A new phone restored from the Android backup has the local database but no settings. "Use on this device" must show the restored tasks, not an empty inbox. Pinned by `starting local keeps an existing database` (Task 9).
- An export from a newer app version (higher schema) is imported. The import must refuse with a clear message and keep the current data. Pinned by `a newer export is refused and nothing changes` (Task 11).
- An attachment of more than 5 MiB, or a database that outgrows the Android backup. The upload is refused exactly like on the server; the settings show the backup hint above 25 MB. Pinned by the `upload` cases (Task 6) and `backup hint above the limit` (Task 11).
- Someone types `local:` (or another non-https value) as a server address. It must be refused, so no one reaches local mode through the server dialog. Pinned by `local origin is not a server address` (Task 9).

---

### Task 1: Shared test cases and the server runner

**Files:**
- Create: `mobile/shared/src/commonTest/resources/cases/README.md`, `mobile/shared/src/commonTest/resources/cases/tasks.json`, `test/cases.test.js`
- Modify: `docs/architecture.md` (Tests section)

**Interfaces:**
- Produces the case format, used by every later task:
  - A case file is a JSON array of cases. A case is `{ "name": string, "zone"?: string (default "Europe/Vienna"), "targets"?: ["server","app"] (default both), "steps": Step[], "state"?: object }`.
  - `Step = { "action": string, "data"?: object, "as"?: string, "status"?: number (default 200), "reply"?: any }`. The runner sends `{ ...data, action }`.
  - Values in `data`, `reply` and `state` may be tokens: `"$me"` (the account's id), `"$<as>.<field>"` (a field of an earlier reply, dotted paths allowed), `"$today"` and `"$today+N"` / `"$today-N"` (date `YYYY-MM-DD` in the case's zone), `"$any"` (any present value).
  - Matching: an expected object matches when each of its keys matches; extra keys are ignored. An expected array matches an array of the same length element by element; `{ "$includes": [...] }` matches when each listed element matches some element, in any order. Errors compare `{ "error": message }` with the server's error body (Kotlin: `ApiError.message`).
  - `state` is matched against the reply of a final `state` action that the runner sends itself.
  - Function cases (a file whose name starts with `fn-`) are a JSON array of `{ "name", "function": string, "args": any[], "result": any }`; `test/cases.test.js` maps `function` to an export of a server module (table in `cases/README.md`).
- Each case runs on a fresh account. The runner registers one admin account with the CLI invite, then per case calls `invite` as the admin and registers a new account (`name` = `c` + case index, random password).
- The server allows 30 sign-ins and registrations per minute and address (`server/index.js:330`) and two password hashes at a time. The runner therefore starts a fresh server per case file, runs the cases of a file one after another, and a case file holds at most 25 cases; split a file before it grows past that.

- [ ] **Step 1: Write `cases/README.md`** describing exactly the format above, the token list, the matching rules, the `fn-` files and their function table (empty for now), and that both runners read the same files.
- [ ] **Step 2: Write `cases/tasks.json`** with these cases: `a task saved in the inbox shows in the state` (save `{title:"Milk", p:0}` → reply `{id:"$any", v:1}`; state `tasks` `[{"title":"Milk","p":0,"done":0}]`), `toggling completes and reopens` (save, toggle with `v:1`, state `done:1`, toggle with `v:2`, state `done:0`), `a stale version is refused` (save, toggle `v:5` → status 409, reply `{error:"Task changed. Reopen it to see the latest version."}`), `deleting a parent needs its subtasks named` (save parent, save child with `parent`, delete parent without `below` → 400 `Move or delete subtasks first`; with `below:[child]` → 200; state `tasks: []`), `a repeated op returns the first reply` (two identical saves with `op:"case-op-0001"` → same `id` twice; state has one task).
- [ ] **Step 3: Write `test/cases.test.js`** with `start()` as in `test/members.test.js`, the token resolver, the matcher and one `test()` per case in every `cases/*.json` whose `targets` include `"server"`, plus one `test()` per entry in `fn-*.json`.
- [ ] **Step 4: Run** `node --test test/cases.test.js`. Expected: PASS (these cases describe today's server). Then break one expected value on purpose and check that the test fails with the case name and a readable diff; restore it.
- [ ] **Step 5: Add a short "Shared test cases" paragraph** under Tests in `docs/architecture.md`: where the files are, that both sides run them, and that a server change with user-visible behaviour adds or updates a case.
- [ ] **Step 6: Run** `pnpm run check`. Expected: PASS. **Commit** `Describe server behaviour in test cases both sides can run`.

### Task 2: Local database

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/Db.kt`, `.../local/Schema.kt`, `mobile/shared/src/androidMain/kotlin/app/pairlist/shared/local/AndroidDb.kt`, `mobile/shared/src/androidHostTest/kotlin/app/pairlist/shared/local/JdbcDb.kt`, `mobile/shared/src/androidHostTest/kotlin/app/pairlist/shared/local/SchemaTest.kt`
- Modify: `mobile/shared/build.gradle.kts` (host test dependency), `mobile/gradle/libs.versions.toml` (`sqlite-jdbc`, exact version)

**Interfaces:**
- Produces in `Db.kt`: `typealias Row = Map<String, Any?>` (values `Long`, `Double`, `String`, `ByteArray` or `null`); `data class Changes(val changes: Int, val lastInsertRowid: Long)`; `interface Db { fun exec(sql: String); fun run(sql: String, vararg args: Any?): Changes; fun one(sql: String, vararg args: Any?): Row?; fun all(sql: String, vararg args: Any?): List<Row>; fun <T> transaction(block: () -> T): T }`. `transaction` rolls back and rethrows on an exception; a nested call joins the outer one. `Boolean`/`Int` arguments are bound as `Long`.
- Produces in `Schema.kt`: `const val localSchema = 1`; `fun migrateLocal(db: Db)` – in one transaction creates every table, index and trigger of `server/index.js:80-148` and `server/service.js:5-26` except `sessions`, `invites`, `devices`, `keys`, `recoveries`; adds the `settings` table of `server/voice.js:150`; inserts the local user `users(id=1, name='', theme='')` if missing; sets `PRAGMA user_version = localSchema`. Running it twice changes nothing. A database with a higher `user_version` throws `ApiError(409, "This data comes from a newer version of Pairlist")`.
- Produces `fun openAndroidDb(context: android.content.Context, name: String = localDatabase): Db` in `AndroidDb.kt` with `const val localDatabase = "pairlist-local.db"` in `Schema.kt`; WAL, `foreign_keys=ON`, then `migrateLocal`.
- Produces `fun jdbcDb(path: String = ":memory:"): Db` in `JdbcDb.kt` (test only), `foreign_keys=ON`, then `migrateLocal`.

- [ ] **Step 1: Write `SchemaTest.kt`**: `migration creates the server tables` (each of `tasks`, `projects`, `sections`, `positions`, `projectPositions`, `projectParents`, `projectFavorites`, `comments`, `attachments`, `history`, `operations`, `notices`, `todoistUndo`, `members`, `settings`, `users` exists; `tasks` has the columns `repeat zone anchor interval fromDone until parent section labels place doneAt past`), `migration runs twice`, `the local user exists` (`one("SELECT id,name FROM users")` = `{id=1, name=""}`), `transaction rolls back` (insert, throw, count 0), `nested transaction joins the outer one`, `blob comes back as bytes`, `a newer database is refused` (`PRAGMA user_version=99`, `migrateLocal` throws 409).
- [ ] **Step 2: Run** `./gradlew :shared:testAndroidHostTest --tests '*SchemaTest*'` from `mobile/`. Expected: FAIL (unresolved `jdbcDb`).
- [ ] **Step 3: Implement** `Db.kt`, `Schema.kt`, `JdbcDb.kt` (JDBC `PreparedStatement`, column names from metadata) and `AndroidDb.kt` (`SQLiteDatabase.rawQuery`/`execSQL`, `beginTransaction`/`setTransactionSuccessful`). Copy the SQL from the server files; keep the comments that explain a column.
- [ ] **Step 4: Run** the same command. Expected: PASS. Then the full Android check from Global Constraints. **Commit** `Add a local database in the server's schema`.

### Task 3: Local backend for tasks, and the Kotlin case runner

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/Local.kt`, `.../local/Tasks.kt`, `mobile/shared/src/androidHostTest/kotlin/app/pairlist/shared/local/CasesTest.kt`
- Modify: `docs/architecture.md` (code map: local backend)

**Interfaces:**
- Consumes: `Db`, `migrateLocal`, `jdbcDb` (Task 2); case format (Task 1).
- Produces in `Local.kt`: `data class LocalEnv(val db: Db, val now: () -> Long)` (Task 12 adds `val voice: VoiceAccess? = null`); `suspend fun localCall(env: LocalEnv, action: String, body: JsonObject): JsonElement` – dispatches by `action`, runs every write in `env.db.transaction`, throws `ApiError(status, message)` with the server's status and message for the same input; unknown and server-only actions (`login register reset logout invite recovery subscribe wait mobile`) throw `ApiError(400, "Request failed")`. `const val localUser = 1L`.
- Produces in `Tasks.kt`: the ports of `save`, `toggle` (without repetition; Task 4 adds it), `delete`, the `op` receipts in `operations`, `record()` into `history` (`server/service.js` `record`), `tasks(u)` and the `state` action. `state` returns `State` JSON with `me = {id:1, name:"", theme}`, `pushEnabled:false`, `notices:[]`, `voice` = whether Task 12's settings are complete (false until then).
- `CasesTest.kt`: same token, matcher and per-case behaviour as `test/cases.test.js`, one dynamic test per case whose `targets` include `"app"`, each on a fresh `jdbcDb()` with `now = System.currentTimeMillis()`; `"$me"` is `1`.

- [ ] **Step 1: Write `CasesTest.kt`**. It reads every `cases/*.json` via `readResource` and fails with the case name and the first mismatch.
- [ ] **Step 2: Run** `./gradlew :shared:testAndroidHostTest --tests '*CasesTest*'`. Expected: FAIL (`localCall` unresolved).
- [ ] **Step 3: Implement** `localCall` and `Tasks.kt` from `server/index.js:920-1100` and the helpers in `server/service.js` they call. Ownership checks reduce to `p == 0 || project exists`; there is one user.
- [ ] **Step 4: Run** the case test. Expected: PASS for all of `tasks.json`, including `a repeated op returns the first reply`.
- [ ] **Step 5: Add cases to `tasks.json`** for what `Tasks.kt` ported beyond the Task 1 cases: section on save (`section` creates a row in `sections` for a project task), labels, priority, notes, place JSON accepted and refused (`server/index.js:243` `checkPlace`), a subtask inheriting the parent's section, toggling a parent takes its open subtasks along (`below`), history entries `create` and `complete` in `state.history`. Run both runners. Expected: PASS on both.
- [ ] **Step 6: Code map** in `docs/architecture.md`: `mobile/shared/.../local/` is the local backend, a port of the server actions, checked by the shared cases. **Commit** `Answer task actions on the device`.

### Task 4: Repetition

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/Recurrence.kt`, `mobile/shared/src/commonTest/resources/cases/fn-recurrence.json`, `mobile/shared/src/commonTest/resources/cases/repeat.json`
- Modify: `.../local/Tasks.kt` (repeating toggle), `cases/README.md` (function table), `test/cases.test.js` (map `nextOccurrence`, `shifted` from `server/recurrence.js`), `CasesTest.kt` (same mapping)

**Interfaces:**
- Produces: `fun nextOccurrence(task: Row, now: Long): Row?` and `fun shifted(due: String, alarm: Long, zone: String, from: String, to: String): Row` with the result keys of the JS functions. Time zones with `kotlinx.datetime.TimeZone`.

- [ ] **Step 1: Write `fn-recurrence.json`** with at least: daily, every 3 days, weekdays (Friday → Monday), weekly, monthly on the 31st into a 30-day month, `last` (last day of month), yearly on 29 February, hourly with alarm, `fromDone` (from the completion day), `until` reached (`null`), anchored across the DST change in `Europe/Vienna` (alarm keeps its wall-clock time), `shifted` across DST. Results come from running the JS once; check each by reading, do not copy a wrong value.
- [ ] **Step 2: Write `repeat.json`**: `completing a repeating task moves it to the next date and leaves a finished copy` (state: the task with the next `due`, `done:0`; a copy with `past:1`, `done:1`), `its open subtasks move with it` (`moved` in the reply), `the last occurrence completes it`.
- [ ] **Step 3: Run** both runners. Expected: server PASS, app FAIL.
- [ ] **Step 4: Implement** `Recurrence.kt` from `server/recurrence.js` and the repeating branch of `toggle` (`server/index.js:985-1031`).
- [ ] **Step 5: Run** both runners. Expected: PASS. **Commit** `Repeat tasks on the device`.

### Task 5: Projects, sections and order

**Files:**
- Create: `.../local/Projects.kt`, `cases/projects.json`
- Modify: `Local.kt` (dispatch)

**Interfaces:**
- Produces the actions `project`, `section`, `moveProject`, `favoriteProject`, `deleteProject`, `order` and `projects()` in `state`, ported from `server/index.js:540-626, 781-915` and `server/service.js:131-170`. Member and partner fields in `project` input are refused with `ApiError(400, "Request failed")`; `members` is always `[]` in the reply.

- [ ] **Step 1: Write `projects.json`**: create, rename, nest up to four levels and refuse a fifth (`Projects can only be nested four levels`), move between parents and positions, favourite and unfavourite, a section created and renamed, deleting a project with tasks refused, deleting an empty project, deleting a parent lifts its children (trigger `project_children_up`), `order` of tasks in a project and in a section.
- [ ] **Step 2: Run** both runners. Expected: server PASS, app FAIL.
- [ ] **Step 3: Implement** `Projects.kt`.
- [ ] **Step 4: Run** both runners. Expected: PASS. **Commit** `Manage projects and order on the device`.

### Task 6: Details, comments and attachments

**Files:**
- Create: `.../local/Details.kt`, `cases/details.json`
- Modify: `Local.kt`

**Interfaces:**
- Produces the actions `details`, `comment`, `removeComment`, `upload`, `download`, `removeFile` from `server/service.js:199-260`, with the server's limits (5 MiB per file, the same name checks).

- [ ] **Step 1: Write `details.json`**: a comment shows in `details` with `author` `""` locally and the account name on the server – write it as `"$any"`; `commentCount` in `state`; upload a small file (base64 as the clients send it), download returns the same bytes; a file over 5 MiB is refused with the server's message; remove comment and file; deleting the task removes both.
- [ ] **Step 2–4:** Run both runners (server PASS, app FAIL), implement `Details.kt`, run both (PASS). **Commit** `Keep comments and files on the device`.

### Task 7: Activity, widget, alarms, notices, theme

**Files:**
- Create: `.../local/Activity.kt`, `cases/activity.json`
- Modify: `Local.kt`

**Interfaces:**
- Produces `activity`, `projectActivity`, `widget`, `alarms`, `read`, `theme` from `server/index.js:627-660, 896-903` and `server/service.js:52-104`. `read` and `notices` are no-ops on the empty notice list.

- [ ] **Step 1: Write `activity.json`**: report filtered by project, kind and date range; `widget` lists today's open tasks in the order of the app; `alarms` lists future alarms only; `theme` stores and comes back in `state.me.theme`; an invalid theme is refused.
- [ ] **Step 2–4:** Run both (server PASS, app FAIL), implement, run both (PASS). **Commit** `Report activity and feed the widget on the device`.

### Task 8: Todoist import

**Files:**
- Create: `.../local/Todoist.kt`, `cases/todoist.json`, `cases/fn-todoist.json`
- Modify: `Local.kt`, `cases/README.md`, both runners (map `parseExport`)

**Interfaces:**
- Produces `fun parseExport(files: JsonArray): JsonObject` and the actions `todoistPreview`, `todoistImport`, `todoistUndo` from `server/todoist.js`. ZIP with `java.util.zip.ZipInputStream` (in `androidMain` behind an `expect fun unzip(bytes: ByteArray): List<Pair<String, ByteArray>>`), CSV with a small parser following `csv-parse` with the options `server/todoist.js` passes. A shared project in the export imports as a private project; the partner is dropped (no members locally).

- [ ] **Step 1: Write `fn-todoist.json`** from the fixtures in `test/todoist.test.js` (project CSV with sections, subtasks, dates, priorities, labels, recurring rule; a backup ZIP as base64; a damaged file → `Invalid Todoist export`).
- [ ] **Step 2: Write `todoist.json`**: preview counts, import creates projects and tasks, a second import of the same export does not duplicate (`todoistKey`), undo removes the batch, a failed import leaves nothing behind. Mark the case that imports a partner `"targets": ["server"]`, and add an app-only case that the same export imports without members.
- [ ] **Step 3–5:** Run both (server PASS, app FAIL), implement, run both (PASS). **Commit** `Import Todoist exports on the device`.

### Task 9: Local mode in `Repo`

**Files:**
- Modify: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Server.kt` (`localOrigin`), `mobile/androidApp/src/main/kotlin/app/pairlist/Repo.kt`, `.../Store.kt` (`Settings.local`), `.../Live.kt`, `.../PairActivity.kt` (routing)
- Test: `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/ServerTest.kt`, `mobile/androidApp/src/test/kotlin/app/pairlist/RepoTest.kt`

**Interfaces:**
- Consumes: `localCall`, `LocalEnv`, `openAndroidDb`.
- Produces: `const val localOrigin = "local:"` in `Server.kt`; `val Settings.local: Boolean` (`server == localOrigin`); `suspend fun Repo.startLocal()` – sets `serverKey` to `localOrigin`, stores the fixed cookie `"local"` under `cookieKey(localOrigin)`, publishes and refreshes. `Repo.init` passes a `Request` that calls `localCall(LocalEnv(openAndroidDb(app), System::currentTimeMillis), action, body)` when `server == localOrigin`, else `Api(...)` as today. `Repo.signOut` throws `ApiError(400, "Request failed")` in local mode. `setLiveService` refuses to start in local mode.

- [ ] **Step 1: Write tests**: `ServerTest` `local origin is not a server address` (`normalizeServer("local:") == null`, also `"local"`, `"file:///x"`). `RepoTest` `local writes go to the local request` (start with a fake `Request` that records the server argument, `startLocal()`, `write("save", …)` → recorded `local:`), `starting local keeps an existing database` (fake local request backed by a pre-filled map: after `startLocal()` the state shows the existing task), `switching to a server and back resumes local` (`changeServer("https://a.example")`, then `startLocal()` → local state again, queue intact).
- [ ] **Step 2: Run** `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 3: Implement** the changes above. `PairActivity` shows the main app when `status.signedIn`, so local mode needs no further routing beyond `startLocal`.
- [ ] **Step 4: Run** the tests. Expected: PASS. **Commit** `Route local mode to the device backend`.

### Task 10: First start and settings in local mode

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/ServerPicker.kt`, `ui/Account.kt`, `ui/ProjectMenu.kt` and `ui/ProjectDialog.kt` (share entries), `res/values*/strings.xml`, `README.md` (pitch, Android section), `docs/user-guide.md` (Android app: local mode), `docs/android.md`, `package.json` (`description`)

**Interfaces:**
- Consumes: `Repo.startLocal()`, `Settings.local`.
- UI rules: `ServerPicker` shows two choices on the welcome screen: `"Use on this device"` (subtitle `"No account. Your tasks stay on this phone."`) calls `startLocal()`; `"Connect to a server"` shows today's address form. In local mode `Account` hides the server address, sign out, invite, recovery code and Live, and shows `"Connect to a server"` (opens `ChangeServerDialog`), `"Export data"` and `"Import data"` (Task 11). Share entries in project menu and dialog are hidden when `settings.local`. Assignment needs no change: it only appears for shared projects. New strings go into `values/strings.xml` and every `values-<code>/strings.xml` (`test/language.test.js`, `StringsTest.kt`).

- [ ] **Step 1: Add the strings** to `values/strings.xml` only and run `./gradlew :androidApp:testDebugUnitTest`. Expected: FAIL in `StringsTest` (missing translations). Then add them to every `values-<code>/strings.xml`.
- [ ] **Step 2: Implement** the UI. Sizes from `Tokens`.
- [ ] **Step 3: Run** the Android check and `node --test test/language.test.js`. Expected: PASS.
- [ ] **Step 4: Try it**: Install `assembleDev` on an emulator: fresh install → "Use on this device" → add a task, a project, a reminder, a repeating task, a comment with a photo; kill the app; reopen → all there, no sign-in. Note the result in the commit body.
- [ ] **Step 5: Docs**: README pitch says the Android app also works on its own, without a server or account; user guide gets a "Using the app without a server" section (what works, what needs a server, that the data stays on the device); `package.json` `description` mentions it. **Commit** `Start the Android app without a server or account`.

### Task 11: Backup and export

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/LocalFile.kt`, `mobile/androidApp/src/main/res/xml/backup_rules.xml`, `mobile/androidApp/src/test/kotlin/app/pairlist/LocalFileTest.kt`
- Modify: `AndroidManifest.xml` (`allowBackup="true"`, `fullBackupContent="@xml/backup_rules"`), `res/xml/data_extraction_rules.xml`, `ui/Account.kt`, strings, `docs/user-guide.md`, `SECURITY.md`

**Interfaces:**
- Produces in `LocalFile.kt`: `fun exportLocal(db: Db, file: File, out: OutputStream)` – checkpoints the WAL (`PRAGMA wal_checkpoint(TRUNCATE)`) while `Repo` holds its mutex and copies the file; `fun importLocal(input: InputStream, dir: File, open: (File) -> Db)` – copies to a temp file, checks it is SQLite with a `tasks` table and `user_version <= localSchema`, runs `migrateLocal` on the copy, then replaces `pairlist-local.db` atomically and makes `Repo` reload; throws `ApiError(409, …)` from `migrateLocal` for a newer file and `ApiError(400, "This is not a Pairlist export")` otherwise. `const val backupLimit = 25L * 1024 * 1024`; `fun needsExportHint(db: File) = db.length() > backupLimit`.
- Backup rules include exactly `database/pairlist-local.db` (both `cloud-backup` and `device-transfer`, and in `backup_rules.xml` for Android 8–11); everything else stays excluded. The speech key file (Task 12) is excluded explicitly.
- Export file name `pairlist-<YYYY-MM-DD>.pairlist`, chosen with `ActivityResultContracts.CreateDocument("application/octet-stream")`; import via `OpenDocument`, after a confirmation that the current local data is replaced.

- [ ] **Step 1: Write `LocalFileTest.kt`** with `sqlite-jdbc` as `testImplementation` in `mobile/androidApp/build.gradle.kts` and a copy of `jdbcDb` (Task 2) in `mobile/androidApp/src/test/kotlin/app/pairlist/JdbcDb.kt`; shared host-test code is not visible to app tests, and a copy is simpler than a test-fixtures module. Tests: `export and import round trip` (tasks and an attachment come back), `a newer export is refused and nothing changes`, `a non-Pairlist file is refused`, `backup hint above the limit`.
- [ ] **Step 2: Run** `./gradlew :androidApp:testDebugUnitTest --tests '*LocalFileTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement** `LocalFile.kt`, the rules, the manifest change and the Account entries with the hint text `"Your data is too large for the automatic backup. Export it now and then."`.
- [ ] **Step 4: Run** the Android check. Expected: PASS. On an emulator: `adb shell bmgr backupnow app.pairlist.dev`, clear data, `adb shell bmgr restore`, "Use on this device" → data back. Note the result in the commit body.
- [ ] **Step 5: Docs**: user guide (backup and export), `SECURITY.md` (local data, Google backup of the local database only, export file contains everything incl. attachments, the key is never included). **Commit** `Back up and export the data of the local mode`.

### Task 12: Voice input with the user's own key

**Files:**
- Create: `.../local/VoiceService.kt`, `cases/fn-voice.json`, `mobile/androidApp/src/main/kotlin/app/pairlist/VoiceKey.kt`, `mobile/androidApp/src/test/kotlin/app/pairlist/VoiceKeyTest.kt`
- Modify: `Local.kt` (`VoiceAccess`, actions `voice`, `voiceSettings`), `Repo.kt` (pass `VoiceAccess`), `cases/README.md`, both runners (map `voicePrompt`, `readReply`, `taskLines`), `res/xml/*rules.xml` (exclude key file), `docs/user-guide.md`, `SECURITY.md`

**Interfaces:**
- Produces in `VoiceService.kt`: ports of `PRESETS`, `voicePrompt`, `readReply`, `taskLines` from `server/voice.js`, and the request flow of `server/voice.js:249-330` (transcription, then chat completion) with ktor.
- Produces in `Local.kt`: `data class VoiceAccess(val readKey: () -> String?, val writeKey: (String?) -> Unit, val http: io.ktor.client.HttpClient)`; `LocalEnv.voice: VoiceAccess?`. `voiceSettings` stores url, transcribe and model in the `settings` table and the key only via `writeKey`; replies never contain the key (same shape as the server's `shown`). `state.voice` is true when url, model and key are set.
- Produces in `VoiceKey.kt`: `fun readVoiceKey(context: Context): String?`, `fun writeVoiceKey(context: Context, key: String?)` – AES/GCM with a key in the Android Keystore (alias `pairlist-voice`), ciphertext in `noBackupFilesDir/voice-key.bin`.

- [ ] **Step 1: Write `fn-voice.json`** from `test/voice.test.js`: prompt for German and English with projects, sections and people (locally people are always empty), `readReply` of a well-formed and a broken reply, `taskLines` mapping projects and sections to `#` and `/`.
- [ ] **Step 2: Write `VoiceKeyTest.kt`** (Robolectric is not used; test the pure parts): `the key never reaches the settings table` (a `voiceSettings` call with a key through `localCall` on `jdbcDb()` leaves no row containing it), `settings replies hide the key`.
- [ ] **Step 3: Run** both runners and the Android tests. Expected: server PASS, app FAIL.
- [ ] **Step 4: Implement** the port, `VoiceKey.kt` and the wiring. The existing `ui/Voice.kt` settings dialog and the recording flow in `PairModel.kt` stay as they are; they call `Repo.online("voiceSettings")` and `Repo.online("voice")`, which now also work locally. In local mode without a key the microphone button is hidden (as today when `state.voice` is false).
- [ ] **Step 5: Run** everything. Expected: PASS. On an emulator with a real key: dictate "Milch kaufen und morgen Mama anrufen" → two tasks in the review. Note the result.
- [ ] **Step 6: Docs**: user guide (voice input in local mode needs a speech service you set up; recordings go to that service), `SECURITY.md` (key stored encrypted on the device, never backed up or exported). **Commit** `Use voice input on the device with your own speech service`.
