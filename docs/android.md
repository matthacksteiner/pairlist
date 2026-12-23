# Pairlist for Android

The native app targets Android 16 (API 36) and supports Android 8 (API 26) and later. Choose **Only on this phone** on first start to run it without an account. Choose **With my server** to use a Pairlist server (HTTPS only, plus `http://127.0.0.1:3847` for local development). See the [README](../README.md) for running the server and [the user guide](user-guide.md#android-app) for using the app.

Signed release APKs are on the [releases page](https://github.com/matthacksteiner/pairlist/releases), named `Pairlist-<build>.apk`. Each one updates the previous in place, from [inside the app](user-guide.md#updating-the-android-app) or with an app that installs from GitHub releases, such as Obtainium. To build the APK yourself, follow the steps below: the dev variant for a quick try, a signed release for everyday use. Its build number and name come from Git (see [Signing](#signing)). A release you sign yourself has a different certificate than the downloads, so it cannot update them in place.

## Upgrading from the WebView app

**Open your old app online first and wait until all pending changes have synced.** Verify important changes in the browser. The native app cannot read the WebView’s offline queue. Update the server first.

Install an update with the same package name and signing certificate. Keep the existing app installed and preserve its data. On first launch the native app reads the saved server, language, Live preference, seen notification IDs and session cookie. If your session has expired, sign in again. Check your tasks and reminder permissions before relying on alerts.

## Prerequisites

- JDK 21. Set `JAVA_HOME` if it is not the default `java`.
- Android SDK with platform 36 and Build Tools 36.0.0. Point Gradle at it with the `ANDROID_HOME` environment variable or a `sdk.dir` line in `mobile/local.properties` (Android Studio writes this file; it is git-ignored).
- Network access on the first build. Gradle and all dependency versions are pinned (`mobile/gradle/wrapper`, `mobile/gradle/libs.versions.toml`), and the wrapper checks the Gradle download against a checksum.

## Build variants

| Variant | Package | Intended use |
| --- | --- | --- |
| dev | `app.pairlist.dev` | Independent test install, shown as Pairlist Dev |
| debug | `app.pairlist` | In-place upgrade of a debug installation with the same signing key |
| release | `app.pairlist.release` | Distribution with your release certificate |

Each package has its own data, session and permissions. If you enable alerts in two packages on the same device, you may receive duplicates. Release builds are not minified (R8 and resource shrinking off): nobody has smoke-tested serialization, Ktor, Glance and WorkManager under R8 on a device.

## Build and test

Run these from `mobile/`:

```sh
./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest   # unit tests
./gradlew :androidApp:lintDebug                                       # lint
./gradlew :androidApp:assembleDev                                     # test APK
```

The test APK is `androidApp/build/outputs/apk/dev/androidApp-dev.apk`. The same tests and lint run in GitHub Actions (`.github/workflows/android.yml`) when `mobile/` changes. The quick-input parser in `shared` must give the same results as the web parser; both are checked against `mobile/shared/src/commonTest/resources/phrases.txt`.

## Use a local server

Start the server as described in the [README](../README.md#try-it-on-your-own-computer) (it listens on `127.0.0.1:3847`). Install the dev variant and forward the port from the phone to your computer:

```sh
./gradlew :androidApp:installDev
adb reverse tcp:3847 tcp:3847
```

Then enter `http://127.0.0.1:3847` in the app. With more than one device connected, select it explicitly with `ANDROID_SERIAL=<serial>` and `adb -s <serial> reverse …`. The mapping ends when the device disconnects; repeat the command after reconnecting. Cleartext traffic is allowed only for `127.0.0.1`. Use a trusted HTTPS origin in production.

## Code layout

The `shared` Kotlin Multiplatform module holds the API client, task models, offline queue, quick-input parser, list filters and reminder logic. The `androidApp` module contains Compose screens, account storage, synchronization, alarms, Live and the widgets. Settings and the session cookie are stored in DataStore in the app's private storage, which is excluded from cloud backup and device transfer. Each server and account has a separate snapshot with pending edits. The app retries task writes when it reconnects. Resolve any sync conflicts and let pending changes finish before signing out.

## Signing

Release builds are unsigned unless you sign them. No keystore or password is stored in this repository; never commit one (`mobile/.gitignore` excludes `*.jks`, `*.keystore` and `*.p12`).

### macOS: `android-release.sh`

Run `./android-release.sh` from the repository root. It needs macOS (Keychain), `openssl`, `keytool`, JDK 21 and Build Tools 36.0.0, and stops with a message when one is missing or when run on another system. It builds debug and unsigned release variants in a new `mobile/build/dist.*/work` directory and runs lint for both. It signs the release separately and checks both APKs with apksigner and zipalign before printing the paths to `Pairlist-debug.apk` and `Pairlist-release.apk`. Archive distributed APKs outside build directories before running clean. The build number (versionCode) is the commit count of `HEAD` and the version name the commit date and short hash, both read from Git at build time, so build releases from `main` with its full history. Without Git the build is 1 and named `dev`.

The first run creates a 4096-bit RSA key with a 15,000-day certificate in an encrypted PKCS#12 store under the user's Library/Application Support/Pairlist Signing directory. The random password is held by macOS Keychain under Pairlist-APK. Later runs reuse both and fail if either is missing. Do not enable shell tracing or log environment variables. Protect encrypted backups of both the keystore and login keychain. Restore both before rebuilding on another machine. Losing the key prevents in-place release updates.

### Publishing a release

`./android-release.sh --publish` builds and signs as above, then publishes the release APK on GitHub. It needs the GitHub CLI signed in (`gh auth login`) and stops before building unless `main` is checked out, `mobile/` has no uncommitted changes and `HEAD` matches `origin/main`. The release is tagged `android-<build>` at that commit and named after the version name. Only the release APK is uploaded, not the debug one, together with an `update.json`. The script needs `jq` for that. A build number can be published once, so commit something new before publishing again.

The text of the release lists the entries that `mobile/androidApp/src/main/assets/release-notes.json` gained since the previous `android-*` tag. The script prints them before it builds. Without a new entry the text says "Small fixes and improvements", and the app shows no hint for that release.

`update.json` is what the installed apps read, from the release that GitHub marks as the latest one. So only Android releases may carry that mark. `mobile/update-json.sh` writes the file from the signed APK: build, name, address, size and SHA-256 of the APK, the fingerprint of the certificate, the lowest Android API level, the server protocol from `Version.kt` and all release notes. The app ignores a release with another certificate than its own.

### Trying an update

An update can be tried without publishing anything. Only the package `app.pairlist.release` looks for updates, so use an emulator or a phone without the published app, and a throwaway key.

1. Build with `./gradlew :androidApp:assembleRelease -PupdateUrl=http://127.0.0.1:8765/update.json`, align and sign it as below, and install it. `-PupdateUrl` replaces the address of `update.json` and lets a release with any certificate look there; without it, only the published certificate does. `android-release.sh` never sets it.
2. Add an entry to the release notes, commit, and build and sign again. The second APK has a higher build number.
3. Write its file with `./update-json.sh <second.apk> http://127.0.0.1:8765/<second.apk> > update.json`. Serve both files on port 8765 and run `adb reverse tcp:8765 tcp:8765`.
4. Open the app. After a check it waits a day, or an hour if it found nothing. Clear the app's data to look again at once.

### Other systems

The script does not run elsewhere. Build the unsigned release with `./gradlew :androidApp:assembleRelease` (output `androidApp/build/outputs/apk/release/androidApp-release-unsigned.apk`), then align and sign it with your own key using the Build Tools:

```sh
zipalign -p 4 androidApp-release-unsigned.apk aligned.apk
apksigner sign --ks <your.p12> --ks-key-alias <alias> --out Pairlist-release.apk aligned.apk
apksigner verify --verbose Pairlist-release.apk
```

A different key than the one used for an existing install cannot update it in place; Android requires the same certificate.

## Delivery and device checks

Live uses a user-enabled specialUse foreground service for self-hosted alerts. Google Play distribution would require a review of this use case. No Firebase credentials are needed. Native requests send only the session cookie for the selected origin. Redirects are disabled. The check for updates and the download use a client of their own without a cookie, which follows the redirects of GitHub. The foreground UI and Live use the `wait` action on `POST /api`. Allow at least 40 seconds through the proxy.

Android may suspend delivery in Doze, on restricted networks, after force-stop or under Samsung battery management. Live uses additional power and mobile data. Reopen after reboot to resume Live. WorkManager separately requests background sync every 15 minutes with a network connection. Boot restores cached alarms. Allow notifications and exact alarms for precise timing. Reminders at places use geofences from Google Play services. They need precise location all the time and Location Accuracy. They are registered again after a reboot, an update and every sync, and removed on sign-out. There are two home-screen widgets. The task list asks for a list when placed (Inbox, Today, Upcoming or a project; long-press to change it on Android 9 and later) and shows its open tasks with due dates, scrollable. Tap the circle to complete a task, offline too: the change is queued like in the app. Tap a task to open it, the title to open the list, the plus to add a task there. Without Live, the list follows changes from other devices and people only with the background sync, so it can lag behind. The reload button next to the plus fetches the newest state at once; on Android 11 and older a short **Sync** notification shows meanwhile. Below the title, **Updated** shows the date and time the list last came from the server, in red and marked **Offline** when the last attempt failed. Both are hidden in the local mode. The 1×1 add widget opens the editor for a new Inbox task. Widget content is visible to anyone with access to the home screen. Offline content can be stale.

Use the dev package and a disposable test account for acceptance checks.

- Register, restart, sign out and back in. Check invalid credentials, server validation, language, appearance and theme changes. Widgets take the colors of the theme. Pick another theme, leave the app and check that the launcher shows that theme's icon, that the app starts from it and that long-pressing it still offers **Speak tasks**.
- Check the bottom bar (Inbox, Today, Upcoming, Lists) in every tab, that it hides while the keyboard is open, and that views opened from Lists show a back arrow (system back returns to Lists). The round plus opens the quick-add sheet; closing it with text asks before discarding. Hold a task, and one with subtasks, and drag it within and across sections: a copy floats beside the finger, a line in the accent color shows where it lands, moving sideways indents it under the task above or back out, and on release it glides into place. A tap still opens the task, a swipe still scrolls. Outside Inbox and projects, and offline, holding only explains that tasks cannot be moved.
- Open each list with data and empty. Create a task with quick input, add a subtask, assign it, change sections, reorder siblings and complete a recurring task. Check the next date.
- Tap a task: the sheet slides in over the list. Its fields stand in one line of text under the title, set ones are marked (`p2`, `@phone`). Change date, priority, assignee and reminder, go back with the system's back, and open the three dots: edit, duplicate (with subtasks), move, complete a recurring task once or forever, copy link and name, delete.
- Open the date sheet with **Date, time, repeat…** from the date of a task and from **Schedule** on a notification, and with the calendar icon in the quick-add sheet: shortcuts, calendar, time and repetition. The reminder uses the same sheet without the repetition. Type `tomorrow 8am` and watch calendar and time follow, then clear the text. Enter a time as digits (`930`, `1845`), swipe the months, and take the time out again, which removes the reminder. A time in the past cannot be saved, and in the reminder neither can text such as `every Monday`. Repeat with a 12-hour clock and the largest font.
- In the date sheet tap **Repeat** and pick a suggestion: they follow the chosen day, and weekdays on a Saturday move it to Monday. Under **Custom…** choose every 2 weeks on Monday and Thursday, the third Thursday of a month, from completion, and an end date; one before the first date cannot be saved. The system's back returns to the calendar. Type `every Monday 8am`. **No date** also takes out the repetition. A completed task offers none.
- Set a reminder at a place, once on arrival and once when leaving: search an address, use the current location, reuse a place. Allow the location only while using the app and check that the hint asks for more. On an emulator move with `adb emu geo fix <longitude> <latitude>` while a map app is open, otherwise nobody asks for the location.
- Let a timed reminder ring with the app closed. Tap it: the task opens. Complete one from the notification, also in airplane mode, and check the other client after reconnecting. Schedule another date from the notification; a time stays. Snooze one, change the snooze length in the account and restart the phone while one is snoozed. A reminder that comes due during a restart is marked as missed.
- Copy an image and paste it into a new and an existing task.
- Add a comment in the sheet with the keyboard open. Cancel each file picker, upload and download a 5 MiB file and check rejection above that size. The app uses the system document picker without broad storage access.
- In the quick-add sheet, tap the project icon: `#` appears in the title and the projects show in a card above the sheet, with the keyboard still open. Pick one, then a section the same way. Tap the icon again to take the symbol back. Naming another project clears the section. The tag types `@` and offers the labels in use; without any, type a new one. The three bars open the priorities the same way, and typing closes them. An icon turns into the text of its field once that is set, such as `p1` or `!08:00`.
- Pull the quick-add sheet up, by its handle and anywhere else on it, also starting on the title and the description: it follows the finger, the title grows, and the check circle, the marked fields and **Add subtask** come in one after the other. Let go halfway in both directions, flick it, and tap the handle. Back makes a large sheet small again; pulled down from there it closes, with text it asks first. In the large sheet, type a title: each letter rises into place without slowing the typing down, also fast, in the middle of a word and where the line wraps. Pasted text, a swiped or corrected word and a tapped `#` are there at once, and so is everything on the small sheet. Tap a marked field to change it and the project at the top right to pick another. Type several subtasks with the keyboard's next key, one of them with `p1` and a date, and send: they stand below the task in the order typed. In airplane mode they go by date and priority instead. Try it from the share window as well and with animations switched off in the system.
- In Lists a project row only opens the project, it has no menu. Open a project's three dots at the top right: add a section, edit, favorite, share, copy the link, show the completed tasks, show the activity, delete. Repeat in a project someone shares with you, where share and delete are missing and edit only changes the parent project.
- In Lists, fold and unfold a project with subprojects, then open **Manage projects**. Pull a project by its handle, and hold another one anywhere, up, down and sideways: the line shows the level it lands on, its subprojects move along, and nothing goes deeper than four levels. Tap a project to change its parent project in the dialog. Open a project with subprojects and delete it from its menu: they move up. Repeat in airplane mode, where dragging only explains that projects cannot be moved.
- Show the completed tasks of a project, of the Inbox and of Today, where it is those completed today from every project: they follow below the open ones, newest first, a completed subtask stays with its open parent. Drag an open task past them, and hold a completed one, which only explains that it has no order.
- Open the activity from Lists and from a project's menu, where back returns to the project. Change each filter, load older events, and open it in airplane mode, where the newest events known to the device show.
- Open a task with subtasks: tick one, open one and go back up through its parent, add several in a row.
- In a list, a task with open subtasks shows how many are done and folds at the arrow, which stays folded after a restart. Drop a task under a folded one: it becomes the last subtask and the list unfolds. The quick-add sheet offers no parent task, editing does. Complete a task with open subtasks, also in airplane mode: the message names their number, and **Undo** reopens exactly those. Complete a recurring one: its subtasks are open again and their dates move along. Delete a task with subtasks: the question names their number.
- Choose **Select tasks** in the menu of a list and tap tasks. Fold a parent with a selected subtask (the count drops), rotate (the selection stays) and press Back (it ends). Complete, date, move and delete several tasks and use **Undo** after the first three, also in airplane mode.
- Preview a Todoist CSV, import it and undo within 15 minutes before any edits.
- [Try an update](#trying-an-update) on Android 8 to 10, on 11 and on 12 or later: the line above the list, **Later**, **Update available** in the settings, the permission, the download, **Cancel** in the download and in Android's question. After the update the tasks, the session and unsent changes are there and the line is gone. Change a byte of the served APK and check that nothing is installed. Raise `protocol` in the served `update.json` and check that the app asks for a newer server.
- In airplane mode edit a task and restart the app. Reconnect and verify the change appears once on another client.
- Add both widgets and pick a project for the list. The add widget is about as large as an app icon. Complete a task in the widget online and in airplane mode, change the list on another device and tap the reload button, open a task, add a task from both widgets, and reconfigure the list. Enable alerts and Live, then background the app. Assign a task from another account and check the alert and widget without reopening. Complete a task of this account from another account and check the alert. Check a timed reminder, stop Live, and verify sign-out clears the widget and pending alarms.
- Test the actual upgrade separately, after verifying the old app has synced and confirming the correct signing key and package. Check that the selected server and valid session survive.
