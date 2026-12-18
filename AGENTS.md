# Agent notes for Pairlist

## Naming and wording: Pairlist is its own product

Pairlist is not a clone of Todoist or any other task manager. Do not name, describe or justify anything by reference to another product.

- Mention Todoist only where it is literally about Todoist: the import from a Todoist export (`todoist.js`, `public/todoist.js`, its tests, the `todoist*` actions and tables, and the import section in the README and the UI strings).
- Everywhere else, describe a feature on its own terms. Write "Type a date into the task title and it is set as the due date", not "quick add like in Todoist". This applies to code, comments, function and variable names, commit messages, docs, UI strings and test names.
- Do not copy another product's feature names, wording or look as a reference point ("Todoist-style", "same as in Todoist", "like Things"). If a behaviour was inspired by another app, the inspiration stays out of the repo.
- When you touch existing text that breaks this rule outside the import, reword it.

## Types: JSDoc, checked by TypeScript

The code stays plain JavaScript with no build step. TypeScript only checks it: `pnpm run types`, which `pnpm run check` and CI run as well. It must pass with no errors.

- Shapes that cross files (task, project, state, the offline queue) live in `types/data.d.ts`. Use them by name in JSDoc, `/** @param {Task} t */`; they need no import. When you add a column, a field to `state` or a field to a queue entry, add it there in the same change.
- Browser globals and the DOM lookups go in `types/browser.d.ts`, the service worker's in `types/worker.d.ts`. `public/sw.js` is checked on its own with `tsconfig.worker.json`, because it has no DOM.
- Annotate where a value enters: function parameters, rows from SQLite, `localStorage`, event targets in listeners on a whole area (`Targeted<MouseEvent>`). Let TypeScript infer the rest.
- Fix an error with a correct type or a cast at that spot, `/** @type {HTMLInputElement} */ (x)`. Do not add `@ts-ignore`, `@ts-nocheck` or `any` just to silence a check; if the type is really unknown, say why in a comment.
- Tests (`*.test.js`) are not type checked. Their stand-ins for the DOM do not match its types on purpose.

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
- Check facts against the code, not against older docs: commands against `package.json`, `compose.yaml`, `Dockerfile` and `server.js`, settings against `.env.example`, UI labels against `public/language.js` and `mobile/androidApp/src/main/res/values/strings.xml`.
- Run the quick start commands in the README mentally against the current files after changing `compose.yaml`, `Dockerfile`, `.env.example` or the `invite`/`recover` commands. A quick start that fails is the worst documentation bug.
- Do not put numbers into the docs that change with every build (version codes, commit counts). Describe where they come from instead.
- Write the docs in English. Link between them with relative paths; files in `docs/` link to the root as `../README.md`. When you rename a heading, search for links to its anchor.
- `docs/superpowers/` holds design notes and plans. They record decisions at the time and are not user documentation; do not update them to match later changes.
