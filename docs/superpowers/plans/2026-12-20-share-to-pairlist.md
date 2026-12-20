# Share Text and Links to Pairlist Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Pairlist appears in Android's share sheet for text and links and opens the prefilled new-task sheet over the sharing app.

**Architecture:** A pure function turns `EXTRA_SUBJECT`/`EXTRA_TEXT` into a title and notes. A new translucent activity `ShareTask` (built like `ScheduleTask`) loads `Repo`, gets its own `PairModel` and shows the existing `Editor` for a new Inbox task inside a full-window `Dialog`, with the exact-title box ticked. The editor closes itself after the save, which finishes the activity.

**Tech Stack:** Kotlin, Jetpack Compose, Android manifest intent filters, JUnit unit tests.

**Spec:** `docs/superpowers/specs/2026-12-20-share-to-pairlist-design.md`

## Global Constraints

- Tabs for indentation in Kotlin and XML, as in the surrounding files.
- No mention of any other product outside the import code (CLAUDE.md naming rule), in code, comments, strings, docs and commit messages.
- Title limit 300 characters, notes limit 4000 characters (both backends).
- Only `ACTION_SEND` with `text/plain`. No other MIME types, no `SEND_MULTIPLE`.
- New UI strings go into every `values*/strings.xml` locale (en, de, es, fr, it, nl).
- Docs change in the same change: `docs/user-guide.md` Android feature line.
- Done when `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug` (in `mobile/`) passes, and `pnpm run check` and `pnpm run test:cloudflare` still pass.

## Review Focus

- Shared text with only a URL and no subject: title is the URL, notes empty (test in Task 1).
- Subject equal to text (some apps send both the same): notes stay empty (test in Task 1).
- Text with leading blank lines or Windows line endings: title is the first non-blank line, `\r` does not end up in title or notes (test in Task 1).
- Subject over 300 characters: title cut to 300, full subject on top of notes (test in Task 1).
- Signed in but no cached snapshot and offline: toast, no crash (manual check in Task 3).

---

### Task 1: Split shared content into title and notes

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/Share.kt`
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/ShareTest.kt`

**Interfaces:**
- Produces: `data class Shared(val title: String, val notes: String)` and `fun shared(subject: String?, text: String?): Shared?` in `Share.kt` (package `app.pairlist`). Returns `null` when both are blank after trimming.

- [ ] **Step 1: Write the failing tests** in `ShareTest.kt`:
  - `subjectBecomesTitleAndTextTheNotes`: `shared("Page", "https://x.y/a")` == `Shared("Page", "https://x.y/a")`.
  - `sameSubjectAndTextKeepNotesEmpty`: `shared("Hi", "Hi")` == `Shared("Hi", "")`.
  - `singleLineTextIsTheTitle`: `shared(null, "  https://x.y/a  ")` == `Shared("https://x.y/a", "")`.
  - `firstNonBlankLineIsTheTitle`: `shared("", "\r\n\nBuy milk\r\nand eggs\r\n  bread ")` == `Shared("Buy milk", "and eggs\n  bread")`.
  - `titleWhitespaceCollapses`: `shared("a \t  b", null)!!.title` == `"a b"`.
  - `longTitleIsCutAndKeptInNotes`: with `val long = "w".repeat(350)`, `shared(long, "rest")` == `Shared(long.take(300), long + "\n\nrest")`; and `shared(null, long)` == `Shared(long.take(300), long)`.
  - `notesAreCappedAt4000`: `shared("t", "n".repeat(5000))!!.notes.length` == `4000`.
  - `nothingUsableIsNull`: `shared(null, null)`, `shared(" ", "\n ")` are `null`.

- [ ] **Step 2: Run** `cd mobile && ./gradlew :androidApp:testDebugUnitTest --tests app.pairlist.ShareTest` — expect compile failure (`shared` not defined).

- [ ] **Step 3: Implement `shared`** per the spec's split rules: normalise `\r\n`/`\r` to `\n`, trim both inputs; choose the raw title (subject, else first non-blank line of text) and the rest as notes; collapse title whitespace; if the collapsed title is over 300, title = first 300 chars and notes = uncut title + `"\n\n"` + rest (just the uncut title when rest is empty); cap notes at 4000.

- [ ] **Step 4: Run** the same command — expect all `ShareTest` tests PASS.

- [ ] **Step 5: Commit** `Split shared text into a task title and notes`.

### Task 2: Let a new task open with the exact title ticked

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Editor.kt:215,221`
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/PairModel.kt:320-323`

**Interfaces:**
- Produces: `Editor(model, state, task, initial, onClose, onOpen, message, exact: Boolean = false)`. `literal` starts as `task != null || exact`. All existing callers stay unchanged.

- [ ] **Step 1: Add the parameter** and use it as the initial `literal` value.
- [ ] **Step 1b: Guard the voice file.** Every `PairModel` uses the same `cacheDir/voice.m4a`. `onCleared` returns early when `voice` is empty, so closing the share sheet's model cannot delete a recording the main app's model is making.
- [ ] **Step 2: Run** `cd mobile && ./gradlew :androidApp:testDebugUnitTest --tests app.pairlist.EditorTest` — expect PASS (no behaviour change for existing callers).
- [ ] **Step 3: Commit** together with Task 3 (the parameter has no caller before it).

### Task 3: Share target activity

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/Share.kt` (add `class ShareTask : AppCompatActivity()`)
- Modify: `mobile/androidApp/src/main/AndroidManifest.xml` (activity next to `.ScheduleTask`)
- Modify: `mobile/androidApp/src/main/res/values*/strings.xml` (new `share_open_first`)
- Modify: `docs/user-guide.md` (Android feature line, near line 30)
- Modify: `README.md:81` (Android feature line)

**Interfaces:**
- Consumes: `shared(subject, text)` from Task 1, `Editor(..., exact = true)` from Task 2, `newTaskFor(View.Inbox, today)` from `Launch.kt`.

- [ ] **Step 1: Manifest.** `<activity android:name=".ShareTask" android:exported="true" android:excludeFromRecents="true" android:taskAffinity="" android:label="@string/app_name" android:theme="@style/Theme.Pairlist.Sheet">` with an intent filter: action `android.intent.action.SEND`, category `android.intent.category.DEFAULT`, data `mimeType="text/plain"`.

- [ ] **Step 2: Strings.** `share_open_first`: en "Open Pairlist first, then share again.", de "Öffne zuerst Pairlist und teile dann erneut.", es "Abre primero Pairlist y vuelve a compartir.", fr "Ouvrez d'abord Pairlist, puis partagez à nouveau.", it "Apri prima Pairlist, poi condividi di nuovo.", nl "Open eerst Pairlist en deel daarna opnieuw."

- [ ] **Step 3: Activity.** In `onCreate`: appearance and night mode as `ScheduleTask`; `enableEdgeToEdge()`; finish at once unless `intent.action == Intent.ACTION_SEND` and `intent.type`, without parameters such as a charset, is exactly `text/plain` (an explicit intent bypasses the filter); `val content = shared(intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()) ?: return finish()` (CharSequence, because some apps send styled text). Then in `lifecycleScope`, inside one `try` that rethrows `CancellationException`: `Repo.init`; if `Repo.state.value == null && Repo.status.value.signedIn`, `Repo.refresh()`. On any other exception, or if the state is still `null`, toast `share_open_first` and `finish()`. Otherwise `setContent` with `PairTheme(settings.appearance, settings.theme)`, a `Dialog(::finish, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false))` (same properties as the `add` route in `PairActivity`), and inside it `Editor(model, state.copy(voice = false), null, draft, ::finish, {}, message, exact = true)` (no microphone in the share sheet, so two models never record to the shared `voice.m4a`), where `model` is `by viewModels<PairModel>()`, `state` is `Repo.state` collected (finish if it turns `null`), `draft = remember { newTaskFor(View.Inbox, model.today).copy(title = content.title, notes = content.notes) }`, and `message` shows a `Toast`. On a recreated activity (`savedInstanceState != null`) reuse the same intent; `rememberSaveable` in `Editor` keeps edits.

- [ ] **Step 4: Docs.** In `docs/user-guide.md`, add to the Android part: "Share a link or text from another app and choose **Pairlist**: the new-task sheet opens over that app with the text filled in. A page title becomes the task name and the link its description. The task goes to the Inbox unless you pick another project before saving." In `README.md:81`, extend the Android line to: "An Android app with home-screen widgets, built from this repository. Share a link or text from any app to add it as a task."

- [ ] **Step 5: Run** `cd mobile && ./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug` — expect BUILD SUCCESSFUL. Then `pnpm run check` in the repo root — expect PASS.

- [ ] **Step 6: Manual check** on a device or emulator (`./gradlew :androidApp:installDev`), as listed in the spec: share from Chrome and from a plain-text app, cold and warm; sheet over the sharing app; one-tap save lands in the Inbox with the title unchanged even when it contains a date word, `#` or `@`; change project and date before saving; cancel adds nothing; back in the sharing app afterwards and no extra Pairlist entry in recents; save while offline (airplane mode, account with cached data) and check that exactly one task arrives after reconnecting; signed-in without snapshot while offline shows the toast. If no device is available, say so in the report.

- [ ] **Step 7: Commit** `Add tasks by sharing text and links to Pairlist` (Tasks 2 and 3 together).
