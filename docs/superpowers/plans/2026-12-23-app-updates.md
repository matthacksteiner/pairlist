# App Updates and Release Notes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Android app tells its users quietly about a new release, shows what is new and installs it when they ask for it.

**Architecture:** All decisions are pure functions in `shared/Update.kt`. `Updates.kt` in the app fetches `update.json`, downloads into a `PackageInstaller` session and reports a step as a `StateFlow`. `ui/Update.kt` holds the hint, the sheet and the notes. The release script builds `update.json` from the signed APK and the notes file.

**Tech Stack:** Kotlin, Compose, Ktor (OkHttp), DataStore, `PackageInstaller`; Node server; bash with `jq` and `aapt2`.

**Spec:** `docs/superpowers/specs/2026-12-23-app-updates-design.md`

## Global Constraints

- minSdk 26, targetSdk 36. No new dependency.
- Tabs in Kotlin, JSON notes file included. English names in code, no other product named.
- Update address: `https://github.com/matthacksteiner/pairlist/releases/latest/download/update.json`.
- Only the package `app.pairlist.release` looks for updates.
- Next check 24 hours after a success, one hour after a failure. Failures show no message.
- Notes: at most 120 characters, `id` unique and falling, `en` and `de` filled. German for `de`, English for every other language.
- `PROTOCOL` is 1 in the app and in the server. A missing value counts as 1.
- Every new string in all six `values*` files. Sizes only from `Tokens`.

## Review Focus

- `update.json` with unknown fields, missing fields or HTML instead of JSON: no hint, no crash (Task 2).
- The phone's clock was ahead and is set back: checks do not stop for months (Task 2).
- Someone dismisses the notes, then installs by hand an older build with fewer notes: a later release still shows its hint (Task 2).
- A checksum or size that does not match: nothing is committed to the installer (Task 3).
- A second status from an earlier, abandoned session arrives during a new attempt: it is ignored (Task 3).

---

### Task 1: The server reports its protocol

**Files:**
- Modify: `server/app.js` (the `state` action), `types/data.d.ts` (`State`), `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Model.kt` (`State`)
- Test: `test/contract.test.js`, `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/ModelTest.kt`

**Interfaces:**
- Produces: `state.protocol: number` from the server, `State.protocol: Int = 1` in Kotlin.

- [ ] **Step 1: Failing tests.** Contract: `test("state names the protocol of the server", …)` with `assert.equal((await owner("state")).protocol, 1)`. Kotlin: the recorded `state.json` without the field gives `assertEquals(1, state.protocol)`; `{"me":{"id":1,"name":"a"},"protocol":2}` gives 2.
- [ ] **Step 2: Run** `node --test test/contract.test.js`. Expected: FAIL, `undefined !== 1`.
- [ ] **Step 3: Implement** a constant `PROTOCOL = 1` in `server/app.js`, `protocol: PROTOCOL` in the answer, the field in both types.
- [ ] **Step 4: Run** `node --test test/contract.test.js` and `pnpm run test:cloudflare`. Expected: PASS.
- [ ] **Step 5: Commit** "Report the protocol of the server".

### Task 2: Release notes and the decisions about an update

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Update.kt`, `mobile/androidApp/src/main/assets/release-notes.json`
- Test: `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/UpdateTest.kt`, `mobile/androidApp/src/test/kotlin/app/pairlist/ReleaseNotesTest.kt`

**Interfaces:**
- Consumes: `State.protocol` (Task 1), `json` from `Model.kt`.
- Produces:
  - `@Serializable data class Note(val id: Int, val en: String, val de: String)` with `fun text(language: String): String`
  - `@Serializable data class Update(val build: Long, val name: String = "", val apk: String, val size: Long, val sha256: String, val certificate: String, val minSdk: Int, val protocol: Int = 1, val notes: List<Note> = emptyList())`
  - `data class Installed(val build: Long, val certificate: String, val sdk: Int, val notes: List<Note>)`
  - `fun parseNotes(text: String): List<Note>` (empty when unreadable), `fun parseUpdate(text: String): Update?`
  - `fun Update.fits(installed: Installed): Boolean`: newer build, same certificate (case ignored), `minSdk` not above the device
  - `fun Update.missing(installed: Installed): List<Note>`
  - `fun Update.hints(installed: Installed, seen: Int): Boolean`
  - `fun Update.needsServer(state: State, local: Boolean): Boolean`
  - `fun checkDue(now: Long, next: Long): Boolean`: `now >= next`, or `next` more than a day ahead
  - `const val checkAgain = 24 * 60 * 60_000L`, `const val checkRetry = 60 * 60_000L`

- [ ] **Step 1: Failing tests** in `UpdateTest`: `aNewerBuildWithNewNotesHints`, `noHintWithoutNewNotes`, `sameOrOlderBuildDoesNotFit`, `foreignCertificateDoesNotFit`, `tooNewAndroidDoesNotFit`, `severalSkippedVersionsListAllMissingNotes`, `dismissedNotesStayAwayUntilANewerEntry`, `dismissedNotesDoNotHideALaterEntryAfterADowngrade`, `olderServerIsNotEnough` (protocol 2 against state 1; false in local mode), `unreadableFilesMeanNoUpdate` (HTML, `{}`, `[]`, unknown field accepted), `checksAreDue` (before, at, after, and with `next` two days ahead), `germanOnlyForGerman`. In `ReleaseNotesTest`: ids unique and falling, both texts filled and at most 120 characters, not empty.
- [ ] **Step 2: Run** `./gradlew :shared:testAndroidHostTest` in `mobile/`. Expected: compile errors for the missing names.
- [ ] **Step 3: Implement.** Notes file starts with id 1: "The app tells you about new versions and installs them when you ask" / "Die App meldet neue Versionen und installiert sie auf Wunsch".
- [ ] **Step 4: Run** `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** "Decide when a release is worth a hint".

### Task 3: Look for a release and install it

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/Updates.kt`
- Modify: `Store.kt` (keys and `Settings`), `Repo.kt` (setters), `PairActivity.kt` (check while started), `AndroidManifest.xml` (two permissions, receiver), `mobile/androidApp/build.gradle.kts` (`update_url`)
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/UpdatesTest.kt`

**Interfaces:**
- Consumes: everything from Task 2.
- Produces:
  - `Settings.updates: Boolean = true`, `Settings.published: String = ""` (the stored `update.json`), `Settings.notesSeen: Int = 0`, `Settings.nextCheck: Long = 0`
  - `Repo.setUpdates(on: Boolean)`, `Repo.setNotesSeen(id: Int)`, `Repo.setPublished(text: String?, next: Long)`; null keeps the stored file
  - `internal fun looksForUpdates(context: Context): Boolean`, `internal fun installed(context: Context): Installed`
  - `internal sealed interface UpdateStep { Idle; Loading(part: Float); Confirm(intent: Intent); Installing; Failed(text: Int) }`
  - `internal object Updates { val step: StateFlow<UpdateStep>; suspend fun check(context: Context); fun install(context: Context, update: Update); fun confirmed(); fun cancel(context: Context) }`
  - `internal suspend fun fetchUpdate(client: HttpClient, url: String): String?`: body of a 200 that `parseUpdate` accepts, at most 256 KiB, otherwise null
  - `internal suspend fun download(client: HttpClient, update: Update, out: OutputStream, progress: (Float) -> Unit)`: throws `BadFile` when size or SHA-256 differ, stops as soon as more than `size` bytes arrive
  - `internal fun afterStatus(status: Int, asked: Boolean): UpdateStep`

- [ ] **Step 1: Failing tests** with `MockEngine`: `followsTheRedirectToTheFile`, `aMissingReleaseIsNoUpdate` (404), `aPageInsteadOfTheFileIsNoUpdate`, `writesTheWholeFile`, `refusesAnotherChecksum`, `refusesALongerFile`, `refusesAShorterFile`, `cancellingInTheDialogIsNoError` (`STATUS_FAILURE_ABORTED` with `asked` gives Idle, without gives Failed), `tooLittleSpaceIsNamed`.
- [ ] **Step 2: Run** `./gradlew :androidApp:testDebugUnitTest`. Expected: compile errors.
- [ ] **Step 3: Implement.** The client is separate from `Repo`'s: follows redirects, no cookie, no request timeout for the download, 30 seconds of silence end it. The install session sets `setAppPackageName(context.packageName)`, `setSize`, and `USER_ACTION_NOT_REQUIRED` from API 31. Older own sessions are abandoned first. The result comes to the receiver `UpdateResult`, not exported, by an explicit mutable `PendingIntent`; a status with another session id is ignored. `Confirm` hands the system's intent to the sheet, which starts it while the app is in front. The check runs in `PairApp` under `repeatOnLifecycle(STARTED)`. `update_url` is a `resValue` from the Gradle property `updateUrl`, by default the address above.
- [ ] **Step 4: Run** `./gradlew :androidApp:testDebugUnitTest :androidApp:lintDebug`. Expected: PASS, no new lint errors.
- [ ] **Step 5: Commit** "Look for a new release and install it".

### Task 4: Hint, sheet and settings

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Update.kt`, `res/drawable/ic_download.xml`, `res/drawable/ic_sparkles.xml` (lucide, like the others)
- Modify: `ui/Banner.kt`, `ui/Main.kt`, `ui/Account.kt`, all `values*/strings.xml`

**Interfaces:**
- Consumes: `Updates`, `Settings`, Task 2 functions, `Repo.setNotesSeen`, `Repo.setUpdates`.
- Produces: `rememberUpdate(settings: Settings): Update?` (null when off, unsupported or not fitting), `UpdateHint(update: Update, seen: Int, view: () -> Unit)`, `UpdateSheet(update: Update, state: State, local: Boolean, close: () -> Unit)`, `WhatsNew(close: () -> Unit)`; `Banner(status, message, held: Boolean, otherwise: @Composable () -> Unit)`.

- [ ] **Step 1:** `Banner` shows `otherwise` when it has nothing to say itself. `held` (a drag is running) keeps the pending line away as before.
- [ ] **Step 2:** The hint and the sheet as in the spec. Close, Later and ✕ call `Updates.cancel`; Later and ✕ also store the highest note id. A rotation does not cancel. The open sheet is `rememberSaveable`. The permission question replaces the button text until `canRequestPackageInstalls()` is true, checked on every resume.
- [ ] **Step 3:** Settings, above the build line: "Update available" (only when there is one), "What's new", and the "Look for updates" switch (only when supported).
- [ ] **Step 4: Run** `./gradlew :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleRelease`. Expected: PASS.
- [ ] **Step 5: Commit** "Show new versions and what is new in them".

### Task 5: Publish `update.json`

**Files:**
- Create: `mobile/update-json.sh`
- Modify: `android-release.sh`

**Interfaces:**
- Produces: `mobile/update-json.sh <signed.apk> <apk-url>` prints `update.json` with exactly the fields of `Update`.

- [ ] **Step 1:** `update-json.sh` reads build, name and minSdk with `aapt2 dump badging`, the certificate with `apksigner verify --print-certs`, size and SHA-256 from the file, `protocol` from `Version.kt`, notes from the asset. It stops when one is missing.
- [ ] **Step 2:** `--publish` checks for `jq` before the build, prints the entries added since the previous tag or that nobody will see a hint, uploads both files with `--latest`, and builds the text of the release from those entries.
- [ ] **Step 3: Verify** with an APK signed by a throwaway key: `bash mobile/update-json.sh <apk> https://example.test/a.apk | jq -e '.build > 0 and .minSdk == 26 and .protocol == 1 and (.certificate|length) == 64 and (.sha256|length) == 64 and (.notes|length) > 0'`. Expected: `true`. `bash -n` on both scripts passes.
- [ ] **Step 4: Commit** "Publish update.json with each Android release".

### Task 6: Docs and the whole path on an emulator

**Files:**
- Modify: `AGENTS.md`, `README.md`, `docs/user-guide.md`, `docs/android.md`, `docs/architecture.md`, `docs/troubleshooting.md`, `SECURITY.md`

- [ ] **Step 1:** Docs as listed in the spec. `AGENTS.md`: the rule for release notes and the rule for `PROTOCOL`.
- [ ] **Step 2: Try it** on an emulator with two release builds signed by a throwaway key and `-PupdateUrl=http://127.0.0.1:<port>/update.json`: hint, dismiss, settings row, permission, install, tasks still there, no hint afterwards; then a wrong checksum.
- [ ] **Step 3: Run** `pnpm run check`, `pnpm run test:cloudflare` and the Gradle tests and lint. Expected: all pass.
- [ ] **Step 4: Commit** "Document updates and release notes".
