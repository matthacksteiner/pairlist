# Contributing to Pairlist

Thank you for helping. Pairlist is a small project for households and small groups who share their tasks, so changes that keep it small are the easiest to accept. For anything larger than a bug fix, open an issue first and describe what you want to change.

## Prerequisites

- Node 24 (`engines` is `>=24 <25`) and pnpm, which `corepack enable` provides.
- Docker with Compose, only for `ops/smoke.sh` and the Docker deployment.
- JDK 21 and Android SDK 36, only for the Android app. See [docs/android.md](docs/android.md).

## Setup

```sh
git clone https://github.com/matthacksteiner/pairlist.git && cd pairlist
corepack enable
pnpm install --frozen-lockfile
pnpm dev
```

`pnpm dev` serves <http://127.0.0.1:3847> over plain HTTP and stores data in `./data`. Run `node server/index.js invite` in a second terminal to get a signup code.

## Checks

Run this before you open a pull request:

```sh
pnpm run check
```

It checks formatting with Prettier, checks the types with TypeScript (`pnpm run types`) and then runs all tests.

## Tests

- The `*.test.js` files in `test/` run with `node --test` (`pnpm test`). Most of them start the real server with a temporary database. Some read Kotlin sources and test resources in `mobile/`, so run them from a complete checkout.
- Android tests run from `mobile/`: `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest`. GitHub Actions runs them when `mobile/` changes.
- `bash ops/smoke.sh` rehearses backup and restore with Docker, using synthetic data and isolated projects. It never starts the proxy. Run it when you change `compose.yaml`, `Dockerfile` or anything in `ops/`.

Add a test with every behaviour change. Write it so that it fails without your change.

## Code style

- Prettier decides formatting. Run `pnpm exec prettier --write` on the files you touched. The configuration is the project's default plus `.prettierignore`.
- Use plain functions. Avoid classes, factories and design patterns. Duplication is fine until a pattern is clearly shared.
- The web app has no build step and no framework. Files in `public/` are plain ES modules served as they are.
- Types are written as JSDoc comments in the JavaScript, and TypeScript only checks them; nothing is compiled. Shared shapes such as `Task`, `Project` and `State` are in `types/data.d.ts`. See the types section in [AGENTS.md](AGENTS.md).
- Do not add dependencies without discussing them in an issue first. The server has three runtime dependencies on purpose.
- The quick-input parser exists twice: `public/input.js` for the web and `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Parse.kt` for Android. Both must give the same results. A new phrase goes into `mobile/shared/src/commonTest/resources/phrases.txt` first, and the tests of both parsers check it. `public/repeat.js` has a Kotlin port in the same way.
- Sizes, spacing and text steps follow one grid on the web and on Android. See the sizes section in [AGENTS.md](AGENTS.md).
- Write user interface texts in `public/` in English with `L("English text")` and add the translation to every file in `public/lang/`. How placeholders and plurals work is in [docs/architecture.md](docs/architecture.md#translations).

## Icons

The web app uses a small set of Lucide icons bundled into `public/icons.min.js`. After you add or remove an icon in the list at the top of `scripts/build-icons.mjs`, regenerate the bundle:

```sh
pnpm exec node scripts/build-icons.mjs
```

The script needs network access, because it runs `esbuild` through `pnpm dlx`. It also rewrites `public/icons-license.txt` and prints the address of the new bundle, which contains a hash of its content. Put that address into `public/index.html`, the shell in `public/sw.js` and `server/files.js`, where the older ones stay; `test/platform.test.js` checks it.

## Pull requests

- Keep each pull request focused on one change, with a short description of what and why.
- `pnpm run check` must pass. CI runs the same checks plus the Docker rehearsal.
- Update the documentation (`README.md` and the files in `docs/`, see `AGENTS.md`) when behaviour, configuration or commands change.
- Do not commit secrets, `.env`, data directories or signing keys.
- Report security problems privately, not in a pull request. See [SECURITY.md](SECURITY.md).

By contributing, you agree that your work is released under the [MIT licence](LICENSE).
