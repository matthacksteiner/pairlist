# Architecture

A short map of the code for people who want to change it. How to set up a development environment and run the tests is in [CONTRIBUTING.md](../CONTRIBUTING.md).

## Files

- `server/app.js`: the shared server core. It takes a synchronous database adapter and handles schema migrations, accounts, sessions, rate limits, web push and cleanup. All app traffic goes through one endpoint, `POST /api`, with the operation named in the JSON body (`action`).
- `server/index.js`: the Node adapter. It opens SQLite through `server/db.js`, adapts Node HTTP requests to Web requests, serves static files with gzip and ETags, compresses large JSON answers, calls `tick` every ten seconds, handles shutdown and runs the operator commands (`invite`, `recover`).
- `cloudflare/worker.js` and `cloudflare/route.js`: the Worker entry point and router. They serve static assets using the shared route table and headers and forward other requests to one Durable Object, using Cloudflare's client IP for rate limits.
- `cloudflare/pair.js`: the `Pair` Durable Object. It runs the shared app with a SQLite storage adapter (`cloudflare/db.js`) and handles operator requests through `cloudflare/admin.js`. After each request or alarm, it schedules one alarm with `nextWake`, which selects the next unsent reminder or the hourly cleanup, whichever is earlier. The alarm calls `tick` and schedules the next wake.
- `server/files.js`: the static route table, cache rules, security headers and JSON 404 response.
- `server/service.js`: comments, attachments, ordering, task details, the widget data and the long-poll registry.
- `server/db.js`: the SQLite adapter of the Node server.
- `server/push.js`: web push (VAPID keys and message encryption).
- `server/recurrence.js`: calculates the next occurrence of a repeating task.
- `server/todoist.js`: parses and imports Todoist backups.
- `server/updates.js`: looks for newer release notes, see [New versions in the web app](#new-versions-in-the-web-app).
- `server/voice.js`: voice input. Keeps the speech service settings, sends a recording to the configured OpenAI-compatible service and turns its answer into quick-input lines, which the clients parse like typed text.
- `public/`: the web app as plain ES modules, with no build step and no framework. `app.js` is the main view, `input.js` the quick-input parser, `offline.js` the offline queue, `sw.js` the service worker (shell cache and push), `push.js` the browser push registration, `voice.js` recording and reviewing voice input, `language.js` the interface language. `extras.js` holds calendar, filters, activity, themes and comments, `when.js` and `repeat.js` the date and repetition picker, `menu.js` the task menu, `keys.js` the keyboard shortcuts, `todoist.js` the import dialog, `starter.js` the first tasks of a new account and `theme.js` applies the saved theme. The hash of the address names the view (`#today`, `#project-3`, none for the inbox); `go()` in `app.js` adds each view to the browser history and `openLink()` follows the address, also for links to a task (`#task-12`). `motion.js` runs the view transitions and names only the task rows near the screen, and only while they move.
- `public/lang/`: one file per interface language besides English. Each maps the English text in the code to its own, see [Translations](#translations).
- `types/`: type declarations for the checks with TypeScript. `data.d.ts` describes the data the server sends and the offline queue stores, `browser.d.ts` and `worker.d.ts` the globals of the web app and the service worker. `tsconfig.json`, `tsconfig.worker.json` and `tsconfig.cloudflare.json` configure the check; nothing is compiled. The types of the Workers runtime are generated from `wrangler.jsonc` into `.wrangler/types.d.ts` by `pnpm run types`.
- `ops/`: backup service (`backup.mjs`), deploy and recovery scripts, the nginx example and the Compose overrides.
- `mobile/`: the Android app. `shared/` holds the code shared with tests (including the Kotlin port of the quick-input parser), `androidApp/` the Compose app. See [android.md](android.md).
- The [local backend](../mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/) ports the server's task actions to SQLite on Android. It stores comments and attachments alongside their tasks and reads attachments in chunks so a 5 MiB file fits through Android's SQLite cursor. It also supplies paged activity reports, widget and alarm queries, and a theme stored in the local database. The shared JSON cases check its API replies against the server's behaviour.

## Cards of shared links

`Preview.kt` in the Android app reads the page behind a shared link and `Share.kt` puts the result into the new task. The card is JSON in the column `card`, like a reminder place in `place`. An app or browser that does not know the field leaves it out when it saves, and the server keeps the card. `cards` in `state` says that the server stores cards. Without it the app leaves the link in the text, so it does not get lost.

## Updates of the Android app

`shared/Update.kt` decides whether a release fits the device and has news, from its `update.json`. `Updates.kt` in the app fetches that file while the app is open and keeps the last one in the settings, downloads the APK into a `PackageInstaller` session and checks it before Android installs it. `ui/Update.kt` shows the line above the list, the sheet and **What’s new**. The release notes are an asset of the app, so it knows which entries its own version has. The server names its protocol in `state`; a release that needs a higher one is not offered. How the file is made is in [android.md](android.md#publishing-a-release).

## New versions in the web app

`public/release-notes.json` is the version: its newest `id` stands for everything before it. The server imports the file and names that `id` as `release` in `state`. `RELEASE` in `public/updates.js` is the same number for the web app, so a tab with a lower one runs older files than the server; a test keeps both equal. `public/updates.js` also decides which line shows above the list and whether the sidebar has the hint for the server; what a browser has shown or hidden is in its local storage.

The action `updates`, only for the first account, compares the file with the one on `main` at `UPDATE_URL`. The server keeps the answer in the table `published` and asks again after a day, or an hour after a failure. The browser cannot ask itself, because the Content Security Policy allows only the own server. The commands in the dialog are part of the installed web app and match the README and [operations.md](operations.md#update-a-cloudflare-deployment); a test compares them.

## Translations

The web app is written in English, and `L("Add task")` shows a text in the language of the app. `public/language.js` lists the languages and loads the file of the one in use from `public/lang/`. A missing translation shows in English.

- Values go into the text with placeholders: `L("Added to “{project}”", { project })`. Keep whole sentences together, so a language can put the words in its own order.
- Counts use `plural(n, "{n} subtask", "{n} subtasks")`. The language file gives each plural form of its language under the English plural: `{ one: "…", few: "…", other: "…" }`.
- When the same English words need two translations, the key names the meaning first: `L("repeat|Never")`. The part before `|` does not show.
- Ordinals come from `ordinal(n)` with the forms under `"{n}th"`. A day of the month alone asks for `"date|{n}th"`, because French, Spanish and Italian write it as a plain number: "le 15", but "le 3e jeudi".
- To add a language, copy `public/lang/de.js`, translate the values, and add the code to `languages` in `language.js`, to the static files in `server/files.js`, and to the shell and the notification texts in `public/sw.js`. `test/language.test.js` checks that each language has every text with the same placeholders.
- The Android app keeps its texts in `mobile/androidApp/src/main/res/values*/strings.xml`. A language there needs a `values-<code>/strings.xml` with every name of `values/strings.xml`, an entry in `res/xml/locales_config.xml` and in `languages` in `ui/Strings.kt`. Ordinals use `ui_ordinal_*` and `ui_monthday_*`, picked by `ordinalForm` in `ui/Strings.kt`; a new language with ordinal forms other than `other` adds its rule there.
- The quick input in the title always reads English, plus German (with a German or English interface) or the French, Spanish, Italian or Dutch of the interface, see `readIn` and `words` in `public/input.js`. A new language needs its words there to be read, and its name and inbox name in `LANGUAGES` and `INBOX` in `server/voice.js`.

## Data and sync

Data, including attachments, lives in SQLite. Node uses `pair.db` in WAL mode. Cloudflare uses the storage of the `Pair` Durable Object. The server extends its schema by itself on start. The `state` action sends everything the app shows in one answer; its shape is `State` in `types/data.d.ts`.

Clients stay current with long polling: a waiting `wait` request is answered after a change or after 25 seconds, so there are no WebSockets. Browsers keep a local snapshot and a write queue, so tasks can be changed offline and are replayed on reconnect (see [offline.md](offline.md)).

On Android, `Repo` routes the internal `local:` origin to `pairlist-local.db` on the device. Local actions use the same snapshot and write queue, and writes reach SQLite immediately. If the app is interrupted before it saves the reply, it retries with the same operation ID. Opening the local database prunes activity older than 180 days and operation receipts older than 90 days. Widgets and reminders read the same state as the app. Long polling and Live belong to server sessions.

The only runtime dependencies are `@js-temporal/polyfill`, `csv-parse` and `fflate`. Web Push is built on WebCrypto in `server/push.js`.

## Tests

`pnpm run check` includes the Node tests. Some tests read files in `mobile/`, so run them from a complete checkout. The HTTP contract suite in `test/contract.test.js` runs against Node as part of this check, and against local `wrangler dev` with `pnpm run test:cloudflare`. Local `wrangler dev` does not forward client disconnects to the Durable Object, so the Cloudflare run skips `aborted waits free their slot`. That case needs a deployed Worker.

`bash ops/smoke.sh` rehearses backup and restore with Docker. The Android tests are described in [android.md](android.md#build-and-test).

**Shared test cases.** The Node server and Android host test runners use the same JSON cases in [`mobile/shared/src/commonTest/resources/cases/`](../mobile/shared/src/commonTest/resources/cases/README.md). When a server change affects user-visible behaviour, add or update a shared case so both runners check the expected result.
