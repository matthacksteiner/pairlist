# First start: intro pages on Android, starter tasks on the web

## Intent

New people open Pairlist and land in an empty inbox that says "All clear". Nothing tells them that a task title can carry its date, project and priority, that they can speak tasks, that they can invite someone or that reminders need a permission. The first start should show the most important features once, and let people skip it.

- **Android app:** a full-screen flow. First the existing choice between this device and a server, then one page per key feature, swipeable. The mode choice is required; the feature pages can be skipped at any point.
- **Web app** (desktop and phone browsers alike, it is one app): no tour. After an account is created in the browser, the inbox holds a few starter tasks that explain a feature each and can be completed or deleted like any other task.

## Goals

- A new user knows quick input, voice input, sharing (with a server) and reminders after the first minute.
- On Android the user picks a mode first (as today); every feature page after that can be skipped. Skipping never blocks using the app.
- People who already use Pairlist see nothing new after the update.

## Non-goals

- No coach marks, overlays or highlighted controls on top of the real UI.
- No server change: no new column, action or migration.
- No tutorial for operators (deploying, `.env`); that stays in the docs.

## Anti-goals

- The flow must not delay getting to the tasks: no forced waiting, no animation that has to finish.
- Starter tasks must not come back once deleted, and must not appear on an account that already has tasks.
- No feature page for something the user cannot use in their mode (sharing in local mode).

## Approaches considered

1. **Same full-screen pager on web and Android.** Consistent, but a tour on desktop is what people click away; the web inbox is the better place to learn by doing. Rejected by the user for desktop.
2. **Server seeds starter tasks at registration.** Works for every client, but the server would need all UI languages for the texts, and Android sign-ups would get both pages and tasks. Rejected.
3. **Chosen: Android pager after the mode choice, web client creates starter tasks after a web registration.** Each platform teaches in its own way, texts stay with each client's translations, no server or contract change.

## Android

### When it shows

- A new preference `introDone` (DataStore boolean, absent means false), a field on `Settings` read through `Repo.settings` like the other preferences.
- `ServerPicker` writes nothing. The picker also appears after **Change server** on the sign-in screen and during local recovery, so reaching it does not mean a fresh install, and a write from its coroutine could be cancelled when `PairApp` swaps the screen. (Sol S1.)
- **Existing installs:** at startup, in the same place that reads the stored preferences before the first decision (`Repo` init or `PairModel.start`), and only while `introDone` is absent: if a server or local mode is already stored, set it to true (an install from before this change); otherwise set it to false (a fresh install). After that first startup the key always exists, so a restart during setup or during the intro does not count as an existing install. (Sol S1, round 2.)
- `PairApp` shows the intro instead of `Routes` while `inApp && !prefs.introDone`. In server mode this is after `Auth()` (sign-in or registration), so the pages can depend on the account (first account, voice configured). A fresh install that signs in to an account made on the web sees the intro too; the pages are about the app. A fresh install that restores an export also sees it; accepted.
- **Start** on the last page or **Skip** on any page sets `introDone` to true.
- Settings (`Account.kt`) gets **Show introduction**, which sets `introDone` to false.

### Pages

Swipeable `HorizontalPager` (Compose foundation, already a dependency), full screen inside `safeDrawingPadding`. **Skip** top right, page dots and a full-width accent button (**Next**, on the last page **Start**) at the bottom. Back on the first page leaves the intro like Skip.

1. **Type it the way you say it.** The example `tomorrow 8am Buy milk p1` (translated), then the parts it becomes: date and time, priority, title, plus one line that `#` followed by a project name files it there. The example has no `#project`, because a new account has no projects and the parser only matches existing ones (`public/input.js:2068`). (Sol S6.) Static, built from existing chip styles.
2. **Speak several tasks at once.** Hold the plus button, say everything, check the list, add all. Server mode: shown only when `state.voice` is true. Local mode: always shown, with a line that it needs your own speech service and a button that opens Settings' voice section after the intro ends (or plain text pointing to **Browse → Settings** if wiring a deep link is costly; builder's call).
3. **Share with the people it concerns.** Server mode only. Explains private inbox plus shared projects. For the first account (`state.me.id == 1`) a line that invitations are under Settings.
4. **Reminders.** Explains reminders and offers **Enable reminders**, which runs the same permission flow as in `Account.kt`. The page also works without pressing it.

The pages use the app's tokens, type scale and theme, and an icon per page from the existing drawables at 28dp. No new illustration assets.

### Strings

All new strings in `values/strings.xml` and the five translations (`de`, `es`, `fr`, `it`, `nl`). `StringsTest` must pass.

## Web

### When it happens

- `auth()` in `public/app.js` handles register and setup in one submit handler. After a successful `register` (including the setup form), and before `refresh(true)`, it sets `localStorage["pairlist-starter"]` to the username just registered, trimmed the way the server stores it, so it matches `state.me.name`. A failed refresh or a reload therefore does not lose the seed. (Sol S3.)
- After every state load, if the marker is set: remove it first, then, if it equals `state.me.name` and `state.tasks` is empty (open and completed, all projects) and the offline queue holds no pending add, create the starter tasks through the normal add path, so they go through the offline queue. Removing the marker before the adds means an interruption can lose starter tasks but never duplicate them. (Sol S4.)
- Signing in (not registering) never sets the marker. Existing users see nothing.
- The list of starter tasks comes from a pure function in a new module `public/starter.js`, `starterTasks(L, { voice, first, push })`, so it can be tested without the DOM. The module goes into the service worker's cached file list in `public/sw.js`, so the app still starts offline. (Sol S5.)

### Starter tasks

Created in the user's current language with `L()`, in the inbox, in this order, without due dates except where noted:

1. **Complete a task by clicking its circle.** (Notes: deleted or completed starter tasks do not come back.)
2. **Type a whole task in one line.** Notes give the example `tomorrow 8am Buy milk p1`, what each part sets, and that `#` plus an existing project name files the task there.
3. **Speak several tasks at once.** Only when `state.voice` is true. Notes: hold the plus button on a phone or click the microphone.
4. **Invite someone and share a project.** Only for the first account (`state.me.id === 1`), since only it can invite. Notes say where the invitation button is.
5. **Turn on reminders.** No due date (see the plan: a due date would sort it first). Notes say where to enable them. Only when the browser meets the same requirements as **Enable reminders** (`window.PushManager`, `window.Notification` and a service worker, see `public/app.js:174`), since reminders are per device. (Sol S7.)

One parent task with the others as subtasks is not used: flat tasks are easier to complete one by one.

### Strings

New keys in `public/lang/de.js`, `es.js`, `fr.js`, `it.js`, `nl.js` (English is the key). The existing language tests must pass.

## Docs

- `docs/user-guide.md`: in **Android app**, describe the intro after the first choice and **Show introduction** in Settings; add a short note that a new web account starts with a few tasks that explain the basics.
- `README.md`: no change unless the quick start mentions what you see first (builder checks).

## Tests

- Web: a unit test for `starterTasks` (which tasks appear for voice on/off, first account or not, push or not; every title and note has a translation in each `public/lang/*.js`).
- Web: a unit test for the seeding decision (marker for this account + no tasks → seed; marker for another name, or tasks present → no seed; marker always removed), against a pure function in `public/starter.js`.
- Android: a JVM test for the startup rule (absent key + stored server → done; absent key + no server → not done) and a JVM test for which pages show for local/server, voice on/off and first account, against a pure function `introPages(local, voice, firstAccount)`.
- `pnpm run check`, `pnpm run test:cloudflare` and the Android unit tests pass.

## Left to the builder

- Exact copy of titles and notes, in all six languages, following the naming rule (describe features on their own terms).
- Page layout details within the size grid in `AGENTS.md`.
- Whether the voice page links into Settings or names the path.
