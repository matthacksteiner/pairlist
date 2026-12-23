# Agent notes for Pairlist

## Naming and wording: Pairlist is its own product

Pairlist is not a clone of Todoist or any other task manager. Do not name, describe or justify anything by reference to another product.

- Mention Todoist only where it is literally about Todoist: the import from a Todoist export (`server/todoist.js`, `public/todoist.js`, its tests, the `todoist*` actions and tables, and the import section in the README and the UI strings).
- Everywhere else, describe a feature on its own terms. Write "Type a date into the task title and it is set as the due date", not "quick add like in Todoist". This applies to code, comments, function and variable names, commit messages, docs, UI strings and test names.
- Do not copy another product's feature names, wording or look as a reference point ("Todoist-style", "same as in Todoist", "like Things"). If a behaviour was inspired by another app, the inspiration stays out of the repo.
- When you touch existing text that breaks this rule outside the import, reword it.

## Two platforms

Pairlist runs on self-hosted Node and on Cloudflare Workers. Both use the same
HTTP API and server logic.

- Put shared behaviour in `server/app.js` and its platform-free modules. The core uses Web `Request` and `Response` and the synchronous `Db` interface.
- Keep platform code in the adapters, `server/index.js` and `cloudflare/`. On Node, `server/index.js` opens SQLite through `server/db.js`. Adapters handle HTTP transport, static file delivery, timers and operator commands.
- Cover new HTTP behaviour in `test/contract.test.js` so both platforms run the same cases.
- A change is done when `pnpm run check` and `pnpm run test:cloudflare` pass.

## Release notes and the server protocol

- `mobile/androidApp/src/main/assets/release-notes.json` is what users of the Android app read about a new version. When a change is something they will notice, add an entry at the top in the same commit: the next `id`, one short sentence in English and in German, at most 120 characters. Say what they can do now, not what changed in the code.
- `public/release-notes.json` is the same for the web app, with ids of its own. `RELEASE` in `public/updates.js` is its newest `id`; raise it with each entry. An entry there reaches everyone who uses the browser, and the first account of every other server as the reason to update it. A feature that comes to both apps gets an entry in both files.
- Leave out refactoring, internals, small fixes and changes that only concern the other app. An important fix may get an entry. A version without a new entry shows no hint, and that is fine.
- Never change or reuse the `id` of a published entry. Both apps compare them to find out what a version lacks.
- `PROTOCOL` stands in `server/app.js` and in `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Version.kt`. When the app starts to need something new from the server, raise both in the same change. The app then offers that version only to people whose server is new enough. Something the app can do without does not raise it.

## Types: JSDoc, checked by TypeScript

The code stays plain JavaScript with no build step. TypeScript only checks it: `pnpm run types`, which `pnpm run check` and CI run as well. It must pass with no errors.

- Shapes that cross files (task, project, state, the offline queue) live in `types/data.d.ts`. Use them by name in JSDoc, `/** @param {Task} t */`; they need no import. When you add a column, a field to `state` or a field to a queue entry, add it there in the same change.
- Browser globals and the DOM lookups go in `types/browser.d.ts`, the service worker's in `types/worker.d.ts`. `public/sw.js` is checked on its own with `tsconfig.worker.json`, because it has no DOM.
- Annotate where a value enters: function parameters, rows from SQLite, `localStorage`, event targets in listeners on a whole area (`Targeted<MouseEvent>`). Let TypeScript infer the rest.
- Fix an error with a correct type or a cast at that spot, `/** @type {HTMLInputElement} */ (x)`. Do not add `@ts-ignore`, `@ts-nocheck` or `any` just to silence a check; if the type is really unknown, say why in a comment.
- Tests (`test/*.test.js`) are not type checked. Their stand-ins for the DOM do not match its types on purpose.

## Sizes: one grid for web and Android

Web and Android share one set of sizes. `test/scale.test.js` checks the CSS side.

- `1rem` is 16px. Lengths are whole steps of 2px, `0.125rem` on the web and even `Tokens.sN` in `Tokens.kt`. The only exceptions are hairlines (`0.0625rem`, `Tokens.s1`) and the ring of the check circle: `0.09375rem`, with priority 2 `0.1875rem` and with priority 1 `0.3125rem` (`Tokens.ring`, `ringMedium`, `ringHigh`).
- Padding, margins and gaps take 2 to 24px in steps of 2, then 32 and 40.
- Text comes in these steps, each with its line height: 12/16, 14/20, 16/24, 18/24, 26/30 and 36/44. 11px is for badges only. Form fields should be 16px, so phones do not zoom into them.
- A task title is 16/24 at weight 450. Its circle is 20px with a ring of 1.5px (3px with priority 2, 5px with priority 1), sits on the first line and keeps 8px to the title. A one-line row is 40px high, 44px on touch screens and 48dp on Android, and subtasks move in by 26px per level.
- Headings: the page title is 36/44 at weight 700, day and section headings are 18/24 at weight 600. The title in the quick-add sheet is 18/24 at weight 600 as well and grows to 26/30 when the sheet is pulled up on Android, its description and the values of the fields are 16/24.
- Radii come from `--radius-s/m/l/xl` (8, 10, 14, 16px) and `Tokens.controlRadius`, `surfaceRadius` and `sheetRadius` (10, 14, 16dp). Controls take 10, surfaces 14, sheets and dialogs 16. Use the variable or token, not a new number.
- Icons are 12, 14, 16, 20, 24 or 28px.
- Touch targets are at least 44px: `--tap` and `2.75rem` on coarse pointers, `Tokens.fieldHeight` and `navItemHeight` on Android. Grow the hit area with padding or negative margins, not by making the icon bigger. The icons of the quick-add row are 24px, in a target 44px wide on the web and 48dp on Android.
- The fields of a task are written the way they are typed, `#Home`, `p2`, `@phone`, `!08:00`, `+Anna`, and marked like the words recognized in the title. A field with a sign gets no icon next to it, except while it is empty in the quick-add row on phones. The priority shows as `p1` to `p4` and as the ring of the check circle. Where it is chosen, its icon is three bars, filled by priority: three for `p1`, none for `p4`.
- The subtask indent is 26px in three places that must agree: `--indent` on `[data-depth]` in `style.css`, the `1.625` factor in `public/extras.js` and `Tokens.indent`.
- A size that exists on both sides has the same value on both. When you change one, change its twin in the same commit.
- When you add a size, pick it from these steps rather than tuning a value by eye. Keep `test/scale.test.js` passing; if a new step is really needed, add it to the test and to this list together.

## Keep the README and docs current

The README is the front door for people who want to run Pairlist on their own server. Keep it short and inviting: what Pairlist is, what it can do, a quick start that works, updating, backups and a table of the documents in `docs/`. Details go into `docs/`, not into the README.

Where things live:

| Topic | File |
| --- | --- |
| Pitch, feature highlights, quick start, local try-out, updating, backups | `README.md` |
| Every feature and how to use it, browser and Android | `docs/user-guide.md` |
| Environment variables, `.env`, deployment options, server commands | `docs/configuration.md` |
| Deploy scripts, nginx, automatic deploys, backup policy, recovery | `docs/operations.md` |
| Errors and fixes | `docs/troubleshooting.md` |
| Building, signing and testing the Android app | `docs/android.md` |
| Code map, data and sync | `docs/architecture.md` |
| Offline queue internals | `docs/offline.md` |
| Security model | `SECURITY.md` |

Rules:

- Update the docs in the same change as the code. This applies to anything a user or operator notices: a feature, a UI label, a command, an environment variable, a default, a limit, a port, a required version, a Compose service or a migration that blocks going back.
- When a feature changes who can do what (sharing, members, invitations, assignment), check the pitch in `README.md`, the sharing section in `docs/user-guide.md`, the security model in `SECURITY.md` and the `description` in `package.json`.
- Check facts against the code, not against older docs: commands against `package.json`, `compose.yaml`, `Dockerfile` and `server/index.js`, settings against `.env.example`, UI labels against `public/lang/` and `mobile/androidApp/src/main/res/values/strings.xml`.
- Run the quick start commands in the README mentally against the current files after changing `compose.yaml`, `Dockerfile`, `.env.example` or the `invite`/`recover` commands. A quick start that fails is the worst documentation bug.
- Do not put numbers into the docs that change with every build (version codes, commit counts). Describe where they come from instead.
- Write the docs in English. Link between them with relative paths; files in `docs/` link to the root as `../README.md`. When you rename a heading, search for links to its anchor.
- `docs/superpowers/` holds design notes and plans while a feature is being built. They are not user documentation. Delete them once the feature has shipped; Git keeps the history.
