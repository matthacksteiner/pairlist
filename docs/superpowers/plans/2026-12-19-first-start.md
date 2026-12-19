# First Start Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** New web accounts start with a few starter tasks that explain the basics; a fresh Android install shows swipeable intro pages after the mode choice.

**Architecture:** Web: a pure module `public/starter.js` decides and builds the starter tasks; `public/app.js` sets a marker on registration and seeds after the next state load through `api("save")`, which goes through the offline queue. Android: a new DataStore key `introDone`, set once at startup for existing installs, gates a new full-screen `Intro` composable in `PairApp`.

**Tech Stack:** Plain JS modules (no build), node:test; Kotlin, Jetpack Compose (foundation `HorizontalPager`), DataStore, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-19-first-start-design.md`

## Global Constraints

- No server change: no new column, action or migration. `test/contract.test.js` stays untouched.
- Name features on their own terms; never mention another product (`AGENTS.md`, "Naming and wording").
- Sizes from the grid in `AGENTS.md`: text 12/16, 14/20, 16/24, 18/24, 26/30, 36/44; spacing 2–24 in steps of 2, then 32, 40; icons 12, 14, 16, 20, 24 or 28; touch targets ≥ 44px/48dp; radii from the tokens. On Android use `Tokens.*`, never a new number.
- Every new UI string in English plus `de`, `es`, `fr`, `it`, `nl` (web: `public/lang/*.js`, English is the key; Android: `res/values*/strings.xml`).
- JS is type checked with JSDoc (`pnpm run types`); no `@ts-ignore`, no `any`.
- Tabs in Kotlin and JS per repo style (JS is formatted by Prettier: run `pnpm exec prettier --write` on touched files).
- Done means: `pnpm run check`, `pnpm run test:cloudflare`, and `cd mobile && ./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug` pass.

## Review Focus

1. **The translated quick-input example must parse in its own language.** A German user reading `morgen 8 Uhr Milch kaufen p1` and typing it must get tomorrow 08:00 and priority 1. Test in Task 1 parses each language's example with `parseTask`.
2. **Registration followed by a failed refresh or reload** must still seed once, and never twice. Covered by `takeStarter` tests in Task 1 (marker removed on every call).
3. **Someone signing in to an existing account in a browser that still holds a stale marker for another name** gets nothing. Task 1 test.
4. **Updating Android from a version without `introDone`** shows no intro, for server and local installs. Task 3 test of `introDefault`.
5. **Local mode never shows the sharing page**, and server mode without a speech service never shows the voice page. Task 4 test of `introPages`.

---

### Task 1: Web starter module

**Files:**
- Create: `public/starter.js`
- Create: `test/starter.test.js`
- Modify: `public/lang/de.js`, `es.js`, `fr.js`, `it.js`, `nl.js` (new keys)
- Modify: `public/sw.js:153-180` (add `"/starter.js",` to the cached list)
- Modify: `server/files.js` (add `"/starter.js": ["public/starter.js", "text/javascript"],` next to `/voice.js`)

**Interfaces:**
- Produces:
  - `export const STARTER = "pairlist-starter"` (the localStorage key)
  - `export function takeStarter(storage: Storage, name: string, taskCount: number, pending: number): boolean` — reads `storage.getItem(STARTER)`, always removes it when present, returns true only when it equals `name`, `taskCount === 0` and `pending === 0`.
  - `export function starterTasks(L: (s: string) => string, o: { voice: boolean, first: boolean, push: boolean }): Array<{ title: string, notes: string }>` — in this order, inbox tasks:
    1. `L("Complete a task by clicking its circle")`, notes `L("Starter tasks do not come back once you complete or delete them.")`, due `""`
    2. `L("Type a whole task in one line")`, notes `L("Try “tomorrow 8am Buy milk p1”: the date and time set when it is due, p1 makes it urgent and the rest is the title. Add # and the name of a project to file it there.")`, due `""`
    3. only if `voice`: `L("Speak several tasks at once")`, notes `L("Hold the plus button on your phone or click the microphone, say everything, check the list and add it all.")`
    4. only if `first`: `L("Invite someone and share a project")`, notes `L("Open your account and choose Invite partner. Once they have registered, share a project with their username.")`
    5. only if `push`: `L("Turn on reminders")`, notes `L("Open your account and choose Enable reminders, so due tasks reach this browser.")`, due `""`
    All five have due `""` and priority 4: unpositioned inbox tasks sort by due date, then priority, then newest first (`public/app.js:763`, `server/service.js:86`), so a due date would move the reminders task to the top. (Sol plan S2; deviates from the spec's "Due today".)
  - Every text is a literal inside `L("…")` so `test/language.test.js` finds it.

- [ ] **Step 1: Write the failing tests in `test/starter.test.js`**

```js
import { L, setLanguage } from "../public/language.js";
import { parseTask, setInputLanguage } from "../public/input.js";
import { STARTER, takeStarter, starterTasks } from "../public/starter.js";

const memory = (v) => { let s = v; return { getItem: () => s ?? null, removeItem() { s = null; }, get value() { return s; } }; };

test("seeds once for the account just registered", () => {
  const s = memory("ana");
  assert.equal(takeStarter(s, "ana", 0, 0), true);
  assert.equal(s.value, null);
  assert.equal(takeStarter(s, "ana", 0, 0), false);
});
test("a marker for another name or a filled account seeds nothing but is removed", () => {
  for (const args of [["bob", 0, 0], ["ana", 3, 0], ["ana", 0, 2]]) {
    const s = memory("ana");
    assert.equal(takeStarter(s, ...args), false);
    assert.equal(s.value, null);
  }
});
test("no marker, nothing", () => assert.equal(takeStarter(memory(null), "ana", 0, 0), false));
test("which starter tasks appear", () => {
  const titles = (o) => starterTasks(L, o).map((t) => t.title);
  assert.equal(titles({ voice: false, first: false, push: false }).length, 2);
  assert.equal(titles({ voice: true, first: true, push: true }).length, 5);
  assert.equal(titles({ voice: false, first: true, push: false })[2], "Invite someone and share a project");
});
test("the example in each language parses to tomorrow 8:00 with priority 1", () => { /* for each language code in languages: setLanguage + setInputLanguage, take the quoted example out of task 2's notes (text between “ and ” or the language's quotes), parseTask(example, [], new Date("2026-12-19T10:00")) → due "2026-12-20", time 08:00, priority 1 */ });
```

The last test pins Review Focus 1: write its body so it extracts the quoted example from each translation and asserts `due`, the 08:00 time and `priority === 1` as `parseTask` returns them (see `test/input.test.js:17` for the shape).

- [ ] **Step 2: Run** `node --test test/starter.test.js` — Expected: FAIL, module not found.
- [ ] **Step 3: Implement `public/starter.js`** with the interfaces above, JSDoc-typed.
- [ ] **Step 4: Add the eleven new keys to all five `public/lang/*.js`**, with the example in each translation written so that language's quick input parses it (date word, 8:00 in local form, `p1`). Add `/starter.js` to `public/sw.js` and `server/files.js`.
- [ ] **Step 5: Run** `node --test test/starter.test.js test/language.test.js` — Expected: PASS.
- [ ] **Step 6: Commit** `git add public/starter.js test/starter.test.js public/lang public/sw.js server/files.js && git commit -m "Build the starter tasks for a new web account"`

### Task 2: Seed starter tasks after a web registration

**Files:**
- Modify: `public/app.js` — `auth()` submit handler (~line 346) and `refresh()` (~line 1078)
- Modify: `docs/user-guide.md` — section "Accounts and invitations"

**Interfaces:**
- Consumes: `STARTER`, `takeStarter`, `starterTasks` from Task 1; `offlineStatus()` from `public/offline.js`; `canRecord()` from `public/voice.js` (already imported).

- [ ] **Step 1: In the `auth()` submit handler**, build `const fields = Object.fromEntries(new FormData(e.target))` once, send it with `api(…)`, and when `register` is true and the request succeeded, call `localStorage.setItem(STARTER, String(fields.name).trim())` before `refresh(true)`. Do not read the form again after the request. Login never sets it. (Sol plan S3.)
- [ ] **Step 2: In `refresh()`**, right after `state = next`, call `seedStarter()` without awaiting it in the render path: `async function seedStarter()` runs `takeStarter(localStorage, state.me.name, state.tasks.length, offlineStatus().pending)`, and if true saves the `starterTasks(L, { voice: !!state.voice && canRecord(), first: state.me.id === 1, push: !!(window.PushManager && window.Notification && "serviceWorker" in navigator) })` entries in reverse order (the inbox lists the newest first, so the first entry ends on top) with `api("save", { title, notes, p: 0, parent: 0, section: "", due: "", alarm: 0, priority: 4, assigned: 0, labels: "", repeat: "", interval: 1, fromDone: 0, until: "", zone })` (same fields as `public/voice.js:221`), then `refresh()`. Errors are swallowed after the first failed save (the marker is already gone; losing starter tasks is acceptable, duplicating them is not).
- [ ] **Step 3: Verify by hand** on Node with a throwaway database: start `INSECURE=1 DATA=<tmpdir> node server/index.js` (check the data-directory variable in `docs/configuration.md`), create a code with `node server/index.js invite` against the same directory, register in Chrome for Testing with that code. Expected: the starter tasks in the inbox in the chosen language and in the listed order; reload, no duplicates; sign out and in, no new tasks. The setup-password form uses the same submit handler and is covered by the unit tests. (Sol plan S6.)
- [ ] **Step 4: Docs**: in `docs/user-guide.md` "Accounts and invitations", one sentence: a new account created in the browser starts with a few tasks in the inbox that explain the basics; complete or delete them when done.
- [ ] **Step 5: Run** `pnpm run check && pnpm run test:cloudflare` — Expected: PASS.
- [ ] **Step 6: Commit** `git commit -am "Start a new web account with starter tasks"`

### Task 3: Android `introDone` preference

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/Store.kt` (key, `Settings.introDone`, `settings()`)
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/Repo.kt` (`init`, setter)
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/IntroTest.kt`

**Interfaces:**
- Produces:
  - `internal val introDoneKey = booleanPreferencesKey("introDone")`
  - `Settings.introDone: Boolean = false`; `settings()` reads `this[introDoneKey] ?: false`. After the startup rule below the key always exists.
  - `internal fun introDefault(server: String): Boolean = server.isNotEmpty()` — the value written once when the key is absent.
  - `suspend fun Repo.setIntroDone(value: Boolean)` via the existing `setting { }` helper.

- [ ] **Step 1: Write `IntroTest.introDefault`**: `assertTrue(introDefault("https://tasks.example.org"))`, `assertTrue(introDefault(localOrigin))`, `assertFalse(introDefault(""))`.
- [ ] **Step 2: Run** `cd mobile && ./gradlew :androidApp:testDebugUnitTest --tests app.pairlist.IntroTest` — Expected: FAIL, unresolved reference.
- [ ] **Step 3: Implement**: in `Repo.init`, after `migrateFromWebView(app)` and before `restore(…)`, `app.preferences.edit { if (it[introDoneKey] == null) it[introDoneKey] = introDefault(it[serverKey].orEmpty()) }`. Add the key, field, `settings()` entry and `setIntroDone`.
- [ ] **Step 4: Run** the test — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -am "Remember on Android whether the introduction was shown"`

### Task 4: Android intro pages

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Intro.kt`
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/PairActivity.kt:132-135` (show `Intro` before `Routes`)
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Account.kt` (a **Show introduction** row)
- Modify: `mobile/androidApp/src/main/res/values{,-de,-es,-fr,-it,-nl}/strings.xml`
- Modify: `docs/user-guide.md` — section "Android app"
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/IntroTest.kt`

**Interfaces:**
- Consumes: `Settings.introDone`, `Repo.setIntroDone` (Task 3); `EnableReminders(row: Boolean)` from `ui/Account.kt`; `AccentButton` from `ui/ServerPicker.kt`.
- Produces:
  - `enum class IntroPage { Type, Speak, Share, Remind }`
  - `fun introPages(local: Boolean, voice: Boolean): List<IntroPage>` — `Type`; `Speak` if `local || voice`; `Share` if `!local`; `Remind`.
  - `@Composable fun Intro(state: State, local: Boolean, onDone: () -> Unit)`

- [ ] **Step 1: Write `IntroTest.pages`**: `introPages(local = true, voice = false) == listOf(Type, Speak, Remind)`; `introPages(false, false) == listOf(Type, Share, Remind)`; `introPages(false, true) == listOf(Type, Speak, Share, Remind)`. And `IntroTest.examples`: for each of `""`, `"de"`, `"es"`, `"fr"`, `"it"`, `"nl"`, read `ui_intro_type_example` from `src/main/res/values{,-xx}/strings.xml` (same XML reading as `StringsTest`), run `app.pairlist.shared.parseTask(example, emptyList(), LocalDateTime(2026, 12, 19, 10, 0), emptyList(), 0, lang)` and assert due `2026-12-20`, time 08:00 and priority 1 (Review Focus 1, Android side).
- [ ] **Step 2: Run** the test — Expected: FAIL.
- [ ] **Step 3: Implement `introPages` and `Intro`** in `ui/Intro.kt`: `HorizontalPager` over `introPages(local, state.voice)`, inside `safeDrawingPadding`, content width `Tokens.maxFormWidth`. Top right a `TextButton` **Skip** (`R.string.ui_skip`). The `Type` page shows `ui_intro_type_example` in a field-like box, and below it the result of the shared `parseTask` on that string (with `LocalConfiguration` language and the current time): the title, then chips for date and time and for priority in the style of the editor's chips (`ui/Chips.kt`). (Sol plan S5.) Each page: icon at 28dp (`ic_pencil`, `ic_mic`, `ic_users`, `ic_bell`) tinted `Tokens.accent`, title in `headlineMedium`, body in `bodyLarge`. Bottom: page dots (8dp circles, `Tokens.accent` / `Tokens.muted`, 8dp gap) and `AccentButton` **Next** / on the last page **Start**. `BackHandler` on page 0 calls `onDone`, on later pages goes back one page. `Remind` page shows `EnableReminders()` below its body. `Share` page adds `ui_intro_share_invite` when `state.me.id == 1L`. `Speak` page in local mode adds `ui_intro_speak_local`.
- [ ] **Step 4: Strings** (English; translate the five others):
  - `ui_skip` Skip · `ui_next` Next · `ui_start` Start · `ui_show_introduction` Show introduction
  - `ui_intro_type_title` Type it the way you say it · `ui_intro_type_example` tomorrow 8am Buy milk p1 · `ui_intro_type_body` Date, time and priority come out of the title. Add # and the name of a project to file it there.
  - `ui_intro_speak_title` Speak several tasks at once · `ui_intro_speak_body` Hold the plus button and say everything. Check the list, then add it all with one tap. · `ui_intro_speak_local` Voice input uses your own speech service. Add its key under Browse → Settings → Voice input.
  - `ui_intro_share_title` Share with the people it concerns · `ui_intro_share_body` Your inbox is yours alone. Share a project, and everyone in it sees its tasks and can take them on. · `ui_intro_share_invite` Invite someone under Browse → Settings → Invite partner.
  - `ui_intro_remind_title` Never miss a due task · `ui_intro_remind_body` Give a task a time and Pairlist reminds you, even when the app is closed.
  Check the Settings labels against the real ones in `ui/Account.kt` and use the existing string resources' wording.
- [ ] **Step 5: Wire it**: in `PairApp`, the `else ->` branch shows `Intro(data, prefs.local) { scope.launch { Repo.setIntroDone(true) } }` while `!prefs.introDone`, otherwise `Routes`. In `Account`, a row **Show introduction** (`Act` with `R.drawable.ic_gallery_vertical`) that calls `Repo.setIntroDone(false)` and `onClose()`.
- [ ] **Step 6: Docs**: in `docs/user-guide.md` "Android app", after the first-start sentence: after choosing, a short introduction shows the main features; swipe through or tap **Skip**; reopen it under **Browse → Settings → Show introduction**.
- [ ] **Step 7: Run** `cd mobile && ./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug` — Expected: PASS. Then `./gradlew :androidApp:assembleDev` builds.
- [ ] **Step 8: Smoke test on a device**: `./gradlew :androidApp:installDev` on an emulator, or on the connected phone only after asking the user. Check: fresh local setup shows Type, Speak, Remind; Skip, Back on page 1, swipe, Start; restart during the intro brings it back; **Show introduction** reopens it; **Enable reminders** asks for the notification permission on Android 13 or later while it is not granted yet; elsewhere it opens the alarm settings or is hidden when reminders already work. (Sol plan S8, N1.)
- [ ] **Step 9: Commit** `git commit -am "Introduce the main features on the first start of the Android app"`
