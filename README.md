# Pairlist

Self-hosted tasks for two. Node 24, SQLite, plain browser JavaScript and a native Android app built with Kotlin and Jetpack Compose. The same server supplies both interfaces. Use the same HTTPS address on all devices.

## Features

- **Offline mode** with automatic re-sync, a UUID-keyed write queue and conflict detection.
- **Instant Android push** via a foreground "Live" service, native alarms and two home-screen widgets (a task list and an add button).
- **Comments and file attachments** on shared tasks (up to 5 MiB, stored in SQLite).
- **Calendar view**, **filters**, **favourite projects**, **dark mode**, **drag-to-reorder**, and an **activity report**, grouped by day with filters for project, person, kind and date.
- **Subprojects** over four levels, as in Todoist: fold them, search and manage them on the **Projects** page, and drag them into another place or another project.
- A **project menu** behind the three dots at the top of an open project: edit, favourite, add a section, share, copy the link, show its completed tasks or its activity, delete. The Inbox and Today have one for their completed tasks and activity, in Today those of the day. In the browser the same dots (or a right click) also sit next to each project in the sidebar, where they add a project above or below.
- **Reminders at places**: when you arrive somewhere or leave. Set and delivered by the Android app; the browser can reuse places you already have.
- **Paste images** from the clipboard into new and existing tasks.
- **German and English** interface, switchable in the account menu.
- Recurring tasks anchored to the original day across DST; German and English quick-input parsing.
- **Seven themes** with their own colors and font (Lemon, Lime, Neon, Amethyst, Brass, Lagoon, Coral), each in light and dark. Pick one in the account menu; it syncs to the other devices of your account. Light or dark stays a choice per device.
- **Todoist's keyboard shortcuts** in the browser: press `?` for the overview, or open it from the account menu. They act on the focused task, otherwise on the one under the mouse. `Z` undoes the last steps, except deleting.
- **A menu on every task** with date, priority, reminder, move, duplicate, copy and delete: right-click it, use its three dots or press `.`. On selected tasks it changes all of them. On Android a tap opens the task as a sheet from below, with the menu behind its three dots.
- Web push for browsers; a two-person permission model (shared projects, private inbox).
- One-command Docker/Compose deploy behind Caddy, online backups and a verified recovery flow.

## Import from Todoist

Open your account menu while online and select **Import from Todoist**. Choose a Todoist backup ZIP or one or more UTF-8 project CSVs. Preview sends the files to your own Pairlist server without saving the archive or creating projects. The limits per import are 5 MiB uploaded, 100 CSVs, 8 MiB unpacked and 15,000 rows.

- Select projects, review dates and rename any conflicting projects. Each selection creates a new private project, including a nonempty Todoist Inbox. To share, enter a registered partner’s username under **Project & sharing**. Map assignees to yourself or your partner there. Unmapped names stay in notes.
- Sections, nested tasks, descriptions, priorities and inline labels are supported. Recognized dates are filled in. Enter the next occurrence to activate a supported recurrence. Unresolved schedules, reminders and task comments stay in notes. No alarms are scheduled. Project comments appear in project settings. Attachment files are not copied.
- The import is atomic. Pairlist detects repeats by Todoist project ID in backup filenames or by project name and CSV contents. The confirmation dialog lets you undo the entire batch for 15 minutes while the projects remain unchanged.

## Deploy on a VPS

1. Point a DNS record such as tasks.example.org at the VPS. Allow TCP ports 80 and 443 and make sure they are free. Install Docker Engine with Compose. Copy the contents of the source archive onto the VPS and open its directory.
2. Run the following, replacing the example hostname. The .env file contains only the public hostname. Caddy manages TLS. If you already run a proxy, omit the proxy service and publish the app on 127.0.0.1:3847:3847 behind your existing HTTPS proxy.

```sh
printf 'DOMAIN=tasks.example.org\n' > .env
docker compose up -d --build
docker compose exec -T app node server.js invite
```

3. Use the one-time invitation code privately within 24 hours. Open your HTTPS site, select **Have an invitation? Create account**, then choose your username and a unique password of at least 10 characters. Save your credentials in a password manager. There is no email reset.
4. Select your username in the sidebar (on phones under **Browse**) and choose **Invite partner**. Send them the site address and the new code privately. Only the first account can generate codes in the UI. The server command can issue another if needed.
5. Create a project using **New** beside Projects. Open the project, choose **Share**, and enter their exact username. Either person can add, edit, complete, move and delete tasks. **Manage** lets the owner revoke access by clearing the username. An inbox is private. A shared project has one partner at a time. Moving a task into your inbox removes it from the shared list.

To create a subproject, pick a **Parent project** in the project dialog. In the browser, drag a project in the sidebar or on the **Projects** page (click the heading above the list); in the Android app, open **Browse → Manage projects** and drag the handle. Moving sideways changes the level. Each person arranges the projects for themselves, so a shared project can sit in a different place for your partner. Deleting a project moves its subprojects up one level.

## Android and reminders

Use Android 8 or later. **Before upgrading from the WebView app, open it online and let all pending changes sync.** The new app can reuse your server and session on an in-place update. It cannot import unsent edits from browser storage. Enter the full HTTPS origin without a path. Use **Change server** on the sign-in screen or under your username to switch servers. Local and VPS accounts are separate.

On each device open your account and select **Enable reminders**. Allow notifications and, on Android, alarms and reminders for precise timing. A due date controls Today and Upcoming. Set **Remind at** separately for a one-time notification. On Android, a time picked together with the date sets that reminder too. Both people receive unassigned shared reminders. Assigned reminders go to the assignee. Reminder timestamps follow the device time zone. Due dates are calendar dates.

- Android schedules alarms locally and refreshes the list on boot from the last saved schedule. While open it waits for server changes using long polling. WorkManager requests background sync every 15 minutes. Battery saving, connectivity and Android scheduling can delay it. Open the app after urgent changes. A previously scheduled alarm can still fire before a cancellation syncs.
- A reminder on Android shows the task, its project and when it is due, with three buttons: **Complete**, **Schedule** (pick another date without opening the app) and **Snooze**. Snoozing only affects this device and leaves the task as it is. Choose the length, from 5 minutes to a day, in your account under **When snoozed**. A reminder that came due while the phone was off is marked as missed. In the browser a notification shows the task and its date; a click opens the task.
- For a reminder at a place, open a task, tap **Reminder** and then **At a place**. Android needs the precise location **all the time** and **Location Accuracy** switched on. Google Play services watches the places on the device; your position is never sent to the Pairlist server. The chosen place (name, coordinates, radius) is stored with the task, so in a shared project your partner sees it. Searching an address uses Android's geocoder, usually Google's. Up to 100 places are watched, the newest first. Android may report an arrival a few minutes late, and devices without Google Play services do not report it.
- Web push requires HTTPS or localhost and a supported browser with permission. The server checks every ten seconds and attempts delivery once. Push delivery relies on the browser provider. Reminders are best effort. Editing tasks requires a connection.
- Build from `mobile/` with JDK 21, Android SDK 36 and `./gradlew :androidApp:assembleDev`. Install `androidApp/build/outputs/apk/dev/androidApp-dev.apk` for testing alongside your current app. See [Android builds, migration and checks](ANDROID.md) for debug upgrades and signed releases.

## Maintenance

Keep the same Compose project directory name. Data and push keys live in the tasks volume. Back up the entire volume privately, including SQLite sidecar files. For a consistent snapshot, stop writes first.

```sh
docker compose stop app
docker compose run --rm --no-deps -T app tar -C /data -czf - . > pairlist-backup.tar.gz
docker compose start app
```

Protect backups with encryption. Restore into an empty tasks volume with the app stopped using `docker compose run --rm --no-deps -T app tar -C /data -xzf - < pairlist-backup.tar.gz`. Never use down -v unless intentionally deleting all data. Update with `docker compose up -d --build` after backing up.

## Local development on this Mac

Use Node 24 and pnpm. Run `pnpm install --frozen-lockfile`, then `pnpm dev` if the server is not already running. In another terminal run `node server.js invite | pbcopy` to copy a private signup code. Open [Pairlist locally](http://127.0.0.1:3847/). For the Galaxy on USB run `adb reverse tcp:3847 tcp:3847` and enter the same URL. This forwarding lasts only while connected. Run `pnpm test` for the two-account integration test.

## Quick input

Choose the language when signing in or in the account menu. The input understands German and English regardless of the interface language. **Use exact title** keeps the wording unchanged.

- `tomorrow 8am Make tea p1 #Home /Kitchen @early`
- `every Monday at 9am Review notes p3 @work`
- `jeden letzten Freitag im Monat Abrechnung` repeats on the last Friday of every month.
- `alle 3 Tage Pflanzen gießen` keeps the planned rhythm.
- `jeden! 3 Tage Pflanzen gießen` counts from the day you complete it.
- `jeden Werktag um 7:30 Uhr Tasche packen` applies Monday to Friday, without a holiday calendar.
- `in 3 Monaten Zahnarzt`, `in two weeks`, `Ende des Monats`, `next weekend` and `übermorgen Abend` count from today.
- `every 3rd Monday and last workday until 31 Dec Report` repeats on the named days. The end date itself still counts.
- `every 2 hours Drink water`, `every Mon, Wed at 5pm Gym` and `jeden 15. und letzten Tag im Monat Miete` work as well.
- `no date` or `kein Datum` removes the date.

Recognized parts are highlighted while you type. After #, / and @ a list of projects, sections or labels appears. Tap an entry or choose it with the arrow keys and Enter. `#Inbox` (or `#Eingang`, depending on the interface language) puts the task into the inbox. Recognition is rule-based. Dates such as 31.12.2027 and 2027-12-31 work as well. It understands the German and English date phrases of Todoist, apart from durations such as `for 45 min` and relative reminders such as `!30 min before`. A bare number like `3.` or `24.12` counts as a date only at the end of the title or after a word such as `am` or `on`. A recognized time sets a reminder. Choose an existing project with # and an existing section of that project with /. Add new sections through the **Section** field. Unknown parts such as #123 or /milk stay in the title. Search finds @labels. P1 is the highest priority, P4 the lowest.

Completing a recurring task keeps the finished date in the history and calculates the next future one. Missed dates are skipped. A repetition ends when you select **None**, or after its end date under **Until**. **Add subtask** in an open task lets you divide it to any depth; you type one after the other and tick them off right there. Subtasks inherit project and section. To make an existing task a subtask, indent it in the list or choose its **Parent task** in the open task. Lists show how many subtasks are done and fold them. Completing a task completes its open subtasks as well, and **Undo** in the message reopens exactly those. When a recurring task moves on, its subtasks are open again and their dates move by the same number of days. Subtasks with their own repetition keep their rhythm. Deleting a task deletes its subtasks.

Assigning a task to the other person shows it in their notifications. Enable notifications on each device. Web push is triggered right away. Android uses locally planned reminders and shows new assignments at the next sync, which Android's power saving can delay while the app is closed. Allow alarms and reminders for precise timing.

Back up your data before updating. The server extends the existing database schema by itself. Update the server before the Android app.

## Running the server

Use `pnpm dev` for local HTTP on 127.0.0.1, and Compose or `pnpm start` for HTTPS. The server sets secure cookies by default. Only local development on the loopback address allows the exception INSECURE=1. TRUST_PROXY=1 is meant for the isolated app container behind Caddy. Enable it only if the server can be reached solely through the trusted proxy and that proxy sets the client IP as the last entry of X-Forwarded-For. The setting assumes exactly one trusted reverse proxy.

Existing passwords keep working. The server updates their hashes on a successful sign-in. Up to two calculations run at the same time, each needing about 128 MiB more. Plan for 1 GiB of RAM on a small VPS. A third simultaneous sign-in can briefly receive HTTP 429. After three failed attempts per account or 30 per IP a limit applies for the current minute. `pnpm run check` checks formatting and tests.

Testing over HTTP through the LAN IP does not work, even with INSECURE=1. On a phone use HTTPS or the USB forwarding to 127.0.0.1 described above.

## Web push after an interruption

Pairlist checks an enabled browser subscription when you sign in, open it, return to the page and after a lost connection. This works without an event from the service worker. Once the session has expired, sign in again. Signing out removes the local activation. If the permission is missing, Pairlist shows a hint in the app. Allow notifications in the browser settings and tap the hint. Reminders missed during an interruption are not delivered later.
