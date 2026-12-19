# Architecture

A short map of the code for people who want to change it. How to set up a development environment and run the tests is in [CONTRIBUTING.md](../CONTRIBUTING.md).

## Files

- `server/index.js`: the HTTP server, the SQLite schema and its migrations, accounts, sessions and rate limits, web push, the static files and the command line (`invite`, `recover`). All app traffic goes through one endpoint, `POST /api`, with the operation named in the JSON body (`action`).
- `server/service.js`: comments, attachments, ordering, task details, the widget data and the long-poll registry.
- `server/recurrence.js`: calculates the next occurrence of a repeating task.
- `server/todoist.js`: parses and imports Todoist backups.
- `server/voice.js`: voice input. Keeps the speech service settings, sends a recording to the configured OpenAI-compatible service and turns its answer into quick-input lines, which the clients parse like typed text.
- `public/`: the web app as plain ES modules, with no build step and no framework. `app.js` is the main view, `input.js` the quick-input parser, `offline.js` the offline queue, `sw.js` the service worker (shell cache and push), `push.js` the browser push registration, `voice.js` recording and reviewing voice input, `language.js` the interface language.
- `public/lang/`: one file per interface language besides English. Each maps the English text in the code to its own, see [Translations](#translations).
- `types/`: type declarations for the checks with TypeScript. `data.d.ts` describes the data the server sends and the offline queue stores, `browser.d.ts` and `worker.d.ts` the globals of the web app and the service worker. `tsconfig.json` and `tsconfig.worker.json` configure the check; nothing is compiled.
- `ops/`: backup service (`backup.mjs`), deploy and recovery scripts, the nginx example and the Compose overrides.
- `mobile/`: the Android app. `shared/` holds the code shared with tests (including the Kotlin port of the quick-input parser), `androidApp/` the Compose app. See [android.md](android.md).
- The [local backend](../mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/) ports the server's task actions to SQLite on Android. It stores comments and attachments alongside their tasks and reads attachments in chunks so a 5 MiB file fits through Android's SQLite cursor. It also supplies paged activity reports, widget and alarm queries, and a theme stored in the local database. The shared JSON cases check its API replies against the server's behaviour.

## Translations

The web app is written in English, and `L("Add task")` shows a text in the language of the app. `public/language.js` lists the languages and loads the file of the one in use from `public/lang/`. A missing translation shows in English.

- Values go into the text with placeholders: `L("Added to “{project}”", { project })`. Keep whole sentences together, so a language can put the words in its own order.
- Counts use `plural(n, "{n} subtask", "{n} subtasks")`. The language file gives each plural form of its language under the English plural: `{ one: "…", few: "…", other: "…" }`.
- When the same English words need two translations, the key names the meaning first: `L("repeat|Never")`. The part before `|` does not show.
- Ordinals come from `ordinal(n)` with the forms under `"{n}th"`. A day of the month alone asks for `"date|{n}th"`, because French, Spanish and Italian write it as a plain number: "le 15", but "le 3e jeudi".
- To add a language, copy `public/lang/de.js`, translate the values, and add the code to `languages` in `language.js`, to the static files in `server/index.js`, and to the shell and the notification texts in `public/sw.js`. `test/language.test.js` checks that each language has every text with the same placeholders.
- The Android app keeps its texts in `mobile/androidApp/src/main/res/values*/strings.xml`. A language there needs a `values-<code>/strings.xml` with every name of `values/strings.xml`, an entry in `res/xml/locales_config.xml` and in `languages` in `ui/Strings.kt`. Ordinals use `ui_ordinal_*` and `ui_monthday_*`, picked by `ordinalForm` in `ui/Strings.kt`; a new language with ordinal forms other than `other` adds its rule there.
- The quick input in the title understands German and English only, whatever the interface language. Examples of its syntax stay in one of those two.

## Data and sync

Data lives in one SQLite file (`pair.db`, WAL mode), including attachments. The server extends its schema by itself on start. The `state` action sends everything the app shows in one answer; its shape is `State` in `types/data.d.ts`.

Clients stay current with long polling: a waiting `wait` request is answered after a change or after 25 seconds, so there are no WebSockets. Browsers keep a local snapshot and a write queue, so tasks can be changed offline and are replayed on reconnect (see [offline.md](offline.md)).

On Android, `Repo` routes the internal `local:` origin to `pairlist-local.db` on the device. Local actions use the same snapshot and write queue, and writes reach SQLite immediately. If the app is interrupted before it saves the reply, it retries with the same operation ID. Opening the local database prunes activity older than 180 days and operation receipts older than 90 days. Widgets and reminders read the same state as the app. Long polling and Live belong to server sessions.

The only runtime dependencies are `@js-temporal/polyfill`, `csv-parse`, `fflate` and `web-push`.

## Tests

The tests in `test/` (`*.test.js`) run with `node --test` and start the real server with a temporary database. Some of them read files in `mobile/`, so run them from a complete checkout. `bash ops/smoke.sh` rehearses backup and restore with Docker. The Android tests are described in [android.md](android.md#build-and-test).

**Shared test cases.** The Node server and Android host test runners use the same JSON cases in [`mobile/shared/src/commonTest/resources/cases/`](../mobile/shared/src/commonTest/resources/cases/README.md). When a server change affects user-visible behaviour, add or update a shared case so both runners check the expected result.
