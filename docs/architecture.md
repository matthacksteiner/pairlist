# Architecture

A short map of the code for people who want to change it. How to set up a development environment and run the tests is in [CONTRIBUTING.md](../CONTRIBUTING.md).

## Files

- `server.js`: the HTTP server, the SQLite schema and its migrations, accounts, sessions and rate limits, web push, the static files and the command line (`invite`, `recover`). All app traffic goes through one endpoint, `POST /api`, with the operation named in the JSON body (`action`).
- `service.js`: comments, attachments, ordering, task details, the widget data and the long-poll registry.
- `recurrence.js`: calculates the next occurrence of a repeating task.
- `todoist.js`: parses and imports Todoist backups.
- `voice.js`: voice input. Keeps the speech service settings, sends a recording to the configured OpenAI-compatible service and turns its answer into quick-input lines, which the clients parse like typed text.
- `public/`: the web app as plain ES modules, with no build step and no framework. `app.js` is the main view, `input.js` the quick-input parser, `offline.js` the offline queue, `sw.js` the service worker (shell cache and push), `push.js` the browser push registration, `voice.js` recording and reviewing voice input.
- `types/`: type declarations for the checks with TypeScript. `data.d.ts` describes the data the server sends and the offline queue stores, `browser.d.ts` and `worker.d.ts` the globals of the web app and the service worker. `tsconfig.json` and `tsconfig.worker.json` configure the check; nothing is compiled.
- `ops/`: backup service (`backup.mjs`), deploy and recovery scripts, the nginx example and the Compose overrides.
- `mobile/`: the Android app. `shared/` holds the code shared with tests (including the Kotlin port of the quick-input parser), `androidApp/` the Compose app. See [android.md](android.md).

## Data and sync

Data lives in one SQLite file (`pair.db`, WAL mode), including attachments. The server extends its schema by itself on start. The `state` action sends everything the app shows in one answer; its shape is `State` in `types/data.d.ts`.

Clients stay current with long polling: a waiting `wait` request is answered after a change or after 25 seconds, so there are no WebSockets. Browsers keep a local snapshot and a write queue, so tasks can be changed offline and are replayed on reconnect (see [offline.md](offline.md)).

The only runtime dependencies are `@js-temporal/polyfill`, `csv-parse`, `fflate` and `web-push`.

## Tests

The tests in the repository root (`*.test.js`) run with `node --test` and start the real server with a temporary database. Some of them read files in `mobile/`, so run them from a complete checkout. `bash ops/smoke.sh` rehearses backup and restore with Docker. The Android tests are described in [android.md](android.md#build-and-test).
