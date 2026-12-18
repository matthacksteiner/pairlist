# Architecture

A short map of the code for people who want to change it. How to set up a development environment and run the tests is in [CONTRIBUTING.md](../CONTRIBUTING.md).

## Files

- `server.js`: the HTTP server, the SQLite schema and its migrations, accounts, sessions and rate limits, web push, the static files and the command line (`invite`, `recover`). All app traffic goes through one endpoint, `POST /api`, with the operation named in the JSON body (`action`).
- `service.js`: comments, attachments, ordering, task details, the widget data and the long-poll registry.
- `recurrence.js`: calculates the next occurrence of a repeating task.
- `todoist.js`: parses and imports Todoist backups.
- `public/`: the web app as plain ES modules, with no build step and no framework. `app.js` is the main view, `input.js` the quick-input parser, `offline.js` the offline queue, `sw.js` the service worker (shell cache and push), `push.js` the browser push registration.
- `ops/`: backup service (`backup.mjs`), deploy and recovery scripts, the nginx example and the Compose overrides.
- `mobile/`: the Android app. `shared/` holds the code shared with tests (including the Kotlin port of the quick-input parser), `androidApp/` the Compose app. See [android.md](android.md).

## Data and sync

Data lives in one SQLite file (`pair.db`, WAL mode), including attachments. The server extends its schema by itself on start.

Clients stay current with long polling: a waiting `wait` request is answered after a change or after 25 seconds, so there are no WebSockets. Browsers keep a local snapshot and a write queue, so tasks can be changed offline and are replayed on reconnect (see [offline.md](offline.md)).

The only runtime dependencies are `@js-temporal/polyfill`, `csv-parse`, `fflate` and `web-push`.

## Tests

The tests in the repository root (`*.test.js`) run with `node --test` and start the real server with a temporary database. Some of them read files in `mobile/`, so run them from a complete checkout. `bash ops/smoke.sh` rehearses backup and restore with Docker. The Android tests are described in [android.md](android.md#build-and-test).
