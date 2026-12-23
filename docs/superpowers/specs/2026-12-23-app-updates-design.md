# Updates and release notes in the Android app

## Intent

Everyone who uses Pairlist on Android should get new versions without looking for them on GitHub. The app tells them quietly that there is something new, shows what it is in words that matter to them, and makes the update as easy as Android allows. It never installs anything on its own: people who host their own server decide for themselves when to update.

The repository is still private and becomes public soon. Everything has to be in place by then, so that updates work from that moment without another change.

## Goals

- A quiet hint in the app when a newer version has something new for the user.
- Release notes that list only what users notice, in German and English.
- Someone who skipped several versions sees everything their version is missing.
- Update from inside the app: read, tap, done, apart from what Android itself asks.
- No update that needs a newer server than the one the user is connected to.
- Several releases a day do not bother anyone.

## Non-goals

- Automatic or background installation.
- Push notifications about updates.
- Updating the server, or telling its operator about a new server version.
- Release notes in the web app.
- A pre-release channel, staged rollout or downgrades.
- A manual "check now".

## Anti-goals

- A dialog on start, or a hint that comes back after it was dismissed.
- Commit messages as release notes.
- An access token in the APK.
- An update that leaves the app unable to talk to its server.

## Approaches

1. **Install silently in the background after one consent.** Keeps everyone current, and Android 12 and later mostly allow it. Rejected: self-hosters should decide themselves when something is installed.
2. **A hint, release notes and an update started by the user (chosen).** Less machinery: no background job, and the user is present when Android asks something. Some people will stay on old versions, which is their choice.
3. **Leave it to Obtainium or a store.** No code of our own, but everyone has to set it up, or releases depend on the store's review. Obtainium keeps working next to the chosen way.

## Design

### Release notes file

`mobile/androidApp/src/main/assets/release-notes.json`, newest entry first:

```json
[
	{ "id": 2, "en": "Select several tasks and move them together", "de": "Mehrere Aufgaben auswählen und zusammen verschieben" },
	{ "id": 1, "en": "Share text from other apps as a task", "de": "Text aus anderen Apps als Aufgabe teilen" }
]
```

- One short sentence per entry, at most 120 characters. `id` counts up and is never reused.
- An entry needs no build number. The file is part of the APK, so the app has the list of its own version. New for the user is every published entry with an `id` higher than the highest one in the installed APK.
- The app shows German when its language is German, English in every other language.
- `AGENTS.md` gets the rule: add an entry in the same change when users of the Android app will notice it. No refactoring, no internals, no small fixes. An important fix may get an entry. It also has to follow the wording rules for Pairlist.
- The file starts with one entry, for this feature.

### What a release contains

`android-release.sh --publish` uploads a second file next to the APK, `update.json`:

| Field | Meaning |
| --- | --- |
| `build`, `name` | Version code and version name |
| `apk` | Download URL of the APK in this release, with its tag |
| `size`, `sha256` | Of the signed APK |
| `certificate` | SHA-256 of the signing certificate |
| `minSdk` | Lowest Android API level the APK installs on |
| `protocol` | Server protocol the app needs, from `PROTOCOL` in `Version.kt` |
| `notes` | The whole release notes file |

- The text of the GitHub release is built from the entries added since the previous release, in English, instead of from commits. Without new entries it says "Small fixes and improvements."
- The script prints the new entries before it builds, or says that there are none and nobody will see a hint.
- The release becomes public only once both files are uploaded.
- Only Android releases may be marked as the latest release of the repository, because the app reads from there.

### Looking for an update

- The app reads `https://github.com/matthacksteiner/pairlist/releases/latest/download/update.json`. This needs no token and does not use the GitHub API with its hourly limit. The request carries no account, server or device data beyond what every HTTPS request shows, such as the IP address.
- It checks when the app comes to the foreground, at most once in 24 hours after a successful check and at most once an hour after a failed one. There is no background job.
- Offline, a 404 or an unreadable file means "no update". No message is shown. This is also the state while the repository is private.
- The last result is stored on the device, so the hint also shows offline. It is compared with the installed build each time, so it disappears after an update.
- It works the same with a server and in local mode.
- Only the release package `app.pairlist.release` checks, and it ignores a release whose `certificate` differs from its own. Dev and debug builds and releases someone signed themselves could not install the APK, so they never show a hint.
- A release whose `minSdk` is above the device's level is ignored.

### The hint

A single line above the task list, in the place of the sync line (`Banner`), only when all of this is true:

- the published build is newer than the installed one,
- it has release notes the installed version does not have,
- the user has not dismissed these notes,
- there is no offline, sync or conflict line to show. That one goes first.

```
 New version available              View   ✕

 ┌─ New in Pairlist ─────────────────────┐
 │ • Select several tasks and move them  │
 │   together                            │
 │ • Share text from other apps as a     │
 │   task                                │
 │                                       │
 │ Pairlist closes for the update.       │
 │ [ Update ]               Later        │
 └───────────────────────────────────────┘
```

- **View** opens the sheet. **✕** and **Later** store the highest `id` seen, and the hint stays away until a release has a newer entry. Closing the sheet by swiping or with back leaves the hint in place.
- The sheet lists all missing entries and scrolls when there are many.
- Sizes, colours and radii come from the existing tokens.

### Settings

- **Update available** opens the same sheet. The row shows whenever a newer build exists, also after dismissing and for releases without notes; the sheet then says "Small fixes and improvements."
- **What's new** shows the entries of the installed version, newest first, from the file in the APK. It works offline.
- **Look for updates** turns the check off, for people who use Obtainium or do not want the app to contact GitHub. On by default. Off also hides the hint and the "Update available" row. It is hidden in builds that never check.

### Server version

- The server adds `protocol` to its `state` answer, a constant in the shared server code, starting at 1. A missing value counts as 1. The contract test covers it on both platforms, and `types/data.d.ts` gets the field.
- When the app starts to depend on something new in the server, both the server's number and `PROTOCOL` in `Version.kt` go up in the same change. This rule goes into `AGENTS.md`. Something the app can do without does not raise it.
- If `update.json` needs a higher protocol than the server reported, the sheet shows the notes and, instead of the **Update** button, "This version needs a newer Pairlist server. Update the server first." The hint still appears, because the operator is often the same person.
- The last `state` counts, also when it comes from the offline snapshot. Local mode skips this check. A signed-out app shows neither hint nor settings, so an update waits until the user has signed in.

### Installing

1. **Update** checks whether Pairlist may install apps. If not, a sentence explains it and a button opens the Android setting for Pairlist. Back in the app with the permission granted, the user taps **Update** again. Android 11 is expected to end the app when the permission is granted, so the open sheet has to survive that.
2. The app downloads the APK straight into a `PackageInstaller` session and shows progress in the sheet. Closing the sheet cancels the download. Check and download use their own HTTP client: it follows redirects, HTTPS only, has no overall time limit for the download and never carries the session cookie. The client for the Pairlist server keeps refusing redirects.
3. Size and SHA-256 have to match `update.json`, otherwise the session is discarded. The session is bound to the package name of the installed app (`setAppPackageName`), so Android also refuses an APK with another package name or certificate.
4. The app commits the session. On Android 12 and later it asks to go without another confirmation (`USER_ACTION_NOT_REQUIRED`), because the user has just tapped **Update**. If Android wants a confirmation anyway, the app opens it. Android 8 to 11 always ask.
5. Android closes the app while it installs. Pending edits are kept in the existing offline queue. The user opens Pairlist again. The Live service starts again at that point, as it does today.

Any failure (no network, not enough space, wrong checksum, cancelled in the Android dialog) returns to the sheet with a short message and the **Update** button. Cancelling is not an error and shows no message. Unfinished sessions are discarded on the next attempt.

New permissions: `REQUEST_INSTALL_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION`.

## Before it goes live

Not part of the code, for the repository owner:

1. Make this repository public, at the same address and with its full history. The build number is the commit count: a fresh or squashed copy would start below the published builds, and no update would install.
2. Publish the first release with this feature. Everyone installs that one by hand; from then on the app finds updates itself.
3. Register as a verified developer with Google and register `app.pairlist.release` before the worldwide requirement announced for 2027. Without it, updates of the app are expected to fail on certified devices.

## Docs and tests

- Kotlin unit tests for the decisions: is there a hint, which entries are new, dismissed, protocol too old, foreign certificate, `minSdk`, when to check again, broken `update.json`.
- A unit test for `release-notes.json`: valid, ids unique and falling, both languages filled, length.
- `test/contract.test.js`: `state` contains `protocol`.
- A Gradle property sets another address for `update.json`, so that the whole path can be tried while the repository is private. `http://127.0.0.1` is allowed for this, as it is in the app today, also for the APK. `android-release.sh` never sets it.
- Manual check with two signed release builds on Android 8 to 10, on 11 and on 12 or later: hint, dismiss, sheet, permission, download, cancel, install, data and session still there, no hint afterwards. Also a wrong checksum and a server that is too old.
- New strings in all `values*` files.
- Update `README.md` (Android section, updating), `docs/user-guide.md`, `docs/android.md` (publishing, `update.json`, test address, and the sentence that redirects are disabled), `docs/architecture.md`, `docs/troubleshooting.md` (install permission, server too old) and `SECURITY.md` (what is requested from GitHub, how the APK is checked, the new permissions).

## Decided while writing

These were not discussed and are open to change: the **Look for updates** switch, **What's new** in the settings, the sync line going before the hint, the limits of 24 hours and one hour, and 120 characters per entry.

## Left to the builder

- How the script writes `update.json` and which tool it uses, as long as a missing tool stops it before the build.
- How the decision logic is split between `shared` and `androidApp`.
- Final wording of the strings and the icons in the settings.
- Whether the sheet reuses an existing dialog or sheet component.
