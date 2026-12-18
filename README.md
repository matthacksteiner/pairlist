# Pairlist

Pairlist is a self-hosted task manager for two people, such as a couple or two flatmates, or a few more. It has private inboxes, shared projects, reminders and a native Android app. You run it on your own server, so your tasks stay with you. It is a small Node 24 server with a SQLite file, a plain JavaScript web app without a build step, and an Android app written in Kotlin and Jetpack Compose. The same server supplies both interfaces.

## Contents

- [Features](#features)
- [Quick start (Docker)](#quick-start-docker)
- [Requirements](#requirements)
- [Configuration](#configuration)
- [Deployment options](#deployment-options)
- [Running without Docker](#running-without-docker)
- [Updating](#updating)
- [Backups and restore](#backups-and-restore)
- [Using the app](#using-the-app)
- [Android app](#android-app)
- [Architecture at a glance](#architecture-at-a-glance)
- [Troubleshooting](#troubleshooting)
- [Tests and development](#tests-and-development)
- [Contributing](#contributing)
- [Security](#security)
- [Licence](#licence)

## Features

**Tasks and projects**

- Recurring tasks anchored to the original day across daylight saving changes, with German and English quick-input parsing.
- Subtasks to any depth, completed, repeated and deleted together with their parent.
- Subprojects over four levels: fold them, search and manage them on the **Projects** page, and drag them into another place or another project.
- Comments and file attachments on shared tasks (up to 5 MiB each, stored in SQLite).
- Paste images from the clipboard into new and existing tasks.
- Import from Todoist (backup ZIP or project CSVs).

**Views and interface**

- Calendar view, filters, favourite projects, drag-to-reorder and an activity report, grouped by day with filters for project, person, kind and date.
- A project menu behind the three dots at the top of an open project: edit, favourite, add a section, share, copy the link, show its completed tasks or its activity, delete. The Inbox and Today have one for their completed tasks and activity, in Today those of the day. In the browser the same dots (or a right click) also sit next to each project in the sidebar, where they add a project above or below.
- A menu on every task with date, priority, reminder, move, duplicate, copy and delete: right-click it, use its three dots or press `.`. On selected tasks it changes all of them. On Android a tap opens the task as a sheet from below, with the menu behind its three dots.
- Keyboard shortcuts in the browser: press `?` for the overview, or open it from the account menu. They act on the focused task, otherwise on the one under the mouse. `Z` undoes the last steps, except deleting.
- German and English interface, switchable in the account menu.
- Seven themes with their own colors and font (Lemon, Lime, Neon, Amethyst, Brass, Lagoon, Coral), each in light and dark. Pick one in the account menu; it syncs to the other devices of your account. Light or dark stays a choice per device.

**Reminders and sync**

- Offline mode with automatic re-sync, a UUID-keyed write queue and conflict detection (see [OFFLINE.md](OFFLINE.md)).
- Web push for browsers.
- Instant Android push through a foreground "Live" service, native alarms and two home-screen widgets (a task list and an add button).
- Reminders at places: when you arrive somewhere or leave. They are set and delivered by the Android app; the browser can reuse places you already have.

**Accounts and operations**

- A small permission model: projects shared with one or more people and a private inbox. Signup is by invitation only.
- One-command Docker Compose deployment with automatic HTTPS through Caddy, online backups and a verified recovery flow.

## Quick start (Docker)

You need a Linux host with Docker Engine and the Compose plugin, a DNS record for your hostname that points at the host, and ports 80 and 443 free. Caddy gets and renews the TLS certificate itself.

```sh
git clone https://github.com/matthacksteiner/pairlist.git && cd pairlist
cp .env.example .env
# edit .env and set DOMAIN=tasks.example.org (your hostname)
docker compose up -d --build
docker compose ps
docker compose exec -T app node server.js invite
```

`docker compose ps` should show `app` and `backup` as healthy and `proxy` as running. The last command prints a one-time signup code that is valid for 24 hours.

Create the first account:

1. Open `https://tasks.example.org` (your hostname) and select **Have an invitation? Create account**.
2. Enter the code, choose a username and a password of at least 10 characters. Save the password in a password manager.
3. For your partner, select your username in the sidebar (on phones under **Browse**), choose **Invite partner** and send them the site address and the new code privately. Only the first account can create codes in the app. On the server, `docker compose exec -T app node server.js invite` makes another one.

There is no email-based password reset. See [Accounts and invitations](#accounts-and-invitations).

## Requirements

- For the Docker deployment: Linux with Docker Engine and Docker Compose v2, a hostname and ports 80 and 443. Plan for about 1 GiB of RAM on a small server, because each sign-in hashes the password with scrypt (about 128 MiB per calculation, at most two at the same time).
- For development without Docker: Node 24 (`engines` is `>=24 <25`) and pnpm 12, which `corepack enable` provides.
- For the Android app: Android 8 or later. To build it yourself you need JDK 21 and Android SDK 36. See [ANDROID.md](ANDROID.md).

## Configuration

The server reads its settings from environment variables. Invalid values stop the start with a one-line message that begins with `pairlist:`.

**Server (`server.js`)**

| Variable | Default | Required | Meaning |
| --- | --- | --- | --- |
| `PORT` | `3847` | no | Port to listen on, 0 to 65535. |
| `HOST` | `127.0.0.1` | no | Address to listen on. The Docker image sets `0.0.0.0`. |
| `DATA` | `data` | no | Directory for the SQLite database (`pair.db`). The image uses `/data`. |
| `INSECURE` | `0` | no | `1` sends cookies without the `Secure` flag so sign-in works over plain HTTP. Only honoured when `HOST` is `127.0.0.1`, otherwise ignored with a warning. For development only. |
| `TRUST_PROXY` | `0` | no | `1` takes the client address from the last `X-Forwarded-For` entry. Only for a server that is reachable solely through exactly one trusted proxy. Compose sets it for the app container. |
| `CONTACT` | `mailto:admin@example.org` | no | Contact for the web push (VAPID) subject: an `https:` URL or a `mailto:` address. Compose sets it to your `DOMAIN`. |

**Docker Compose (`.env`)**

| Variable | Default | Required | Meaning |
| --- | --- | --- | --- |
| `DOMAIN` | none | yes | Public hostname. Caddy requests its certificate for it. |
| `BACKUP_KEEP` | `14` | no | Number of backup snapshots to keep (positive integer). |
| `BACKUP_HOURS` | `24` | no | Hours between snapshots, 1 to 168. |
| `APP_PORT` | `3847` | no | Only with `PROXY=host`: loopback port the app is published on. |

`PROXY=host` is not a `.env` setting. It is an environment variable of `ops/deploy.sh` that skips Caddy (see [Deployment options](#deployment-options)).

[`.env.example`](.env.example) is the template. Plain `docker compose` reads `.env`. The scripts in `ops/` deliberately do not: they run Compose with `--env-file /dev/null`, take `DOMAIN` from their arguments and the optional settings from the environment of the command. [OPERATIONS.md](OPERATIONS.md) explains this. Never commit `.env`.

## Deployment options

**Caddy through Compose (default).** The Quick start above. Compose runs three services: `app`, `backup` (a network-isolated snapshot loop) and `proxy` (Caddy with automatic HTTPS). Only Caddy publishes ports. Data lives in the named volume `tasks`, snapshots in `backups`. Keep the project directory name the same between runs, because Compose derives the volume names from it.

**Existing nginx on the host.** If the host already serves ports 80 and 443, skip Caddy and publish the app on `127.0.0.1:3847` only:

```sh
PROXY=host bash ops/deploy.sh init pairlist tasks.example.org
```

Use the same `PROXY=host` for every later `upgrade`, otherwise the script starts Caddy and it collides with nginx. [`ops/nginx.conf.example`](ops/nginx.conf.example) is a complete, commented vhost for this setup: HTTP to HTTPS redirect, TLS, an 8 MB request limit for attachments, 60 s proxy timeouts and `X-Forwarded-For` overwritten with the client address. [OPERATIONS.md](OPERATIONS.md) has the step-by-step installation, including the certificate. Without the scripts, use `docker compose -f compose.yaml -f ops/host-proxy.yaml up -d --build app backup`.

**One trusted proxy only.** The app is built for exactly one reverse proxy in front of it (Caddy or nginx). With `TRUST_PROXY=1` it uses the last `X-Forwarded-For` entry as the client address for its sign-in rate limit. With a second proxy or a CDN in front, the app sees that proxy's address, and everyone shares one limit. Never expose the app port directly to the internet when `TRUST_PROXY=1` is set.

**Automatic deploys.** The workflow in `.github/workflows/check.yml` can deploy `main` over SSH after the checks pass. It does nothing unless the repository secret `DEPLOY_HOST` is set. See [OPERATIONS.md](OPERATIONS.md).

## Running without Docker

For development and trying the app on your own machine:

```sh
corepack enable
pnpm install --frozen-lockfile
pnpm dev
```

`pnpm dev` serves plain HTTP on <http://127.0.0.1:3847> with `INSECURE=1` and keeps data in `./data`. Create a signup code in another terminal with `node server.js invite`. Use `PORT=38472 pnpm dev` for another port.

Production without Docker is not a supported setup and this repository has no systemd unit or similar. If you want it anyway, note what it needs: Node 24, `pnpm install --prod --frozen-lockfile`, and a writable `DATA` directory that you back up yourself (the backup service exists only in Compose). The app speaks plain HTTP, so you must put a TLS-terminating proxy in front of it. Without `INSECURE=1` it sets `Secure` cookies and the browser keeps them only over HTTPS. Start it with `node server.js` (or `pnpm start`) and set `TRUST_PROXY=1` only as described above. The server stops cleanly on `SIGTERM` and `SIGINT`, and `GET /` works as a health check.

## Updating

Back up first (see below), then fetch the new code and rebuild:

```sh
docker compose exec -T backup node ops/backup.mjs once
git pull
docker compose up -d --build
```

The server extends its database schema by itself on start. Update the server before the Android app. Since projects can have several members, an older server no longer runs on the updated database; to go back, restore the snapshot taken before the update. For a deployment managed with the scripts, run `bash ops/deploy.sh upgrade pairlist tasks.example.org` instead. It builds the images, takes a verified snapshot and then replaces the containers. With `PROXY=host`, pass the same value again.

## Backups and restore

The `backup` service writes a verified snapshot of the database, including attachments, every 24 hours and keeps the newest 14 (`BACKUP_HOURS`, `BACKUP_KEEP`). Snapshots are files named `pair-<timestamp>.db` in the `backups` volume. This volume is local and unencrypted, so copy snapshots to encrypted storage off the host.

```sh
docker compose exec -T backup node ops/backup.mjs once   # snapshot now
docker compose exec -T backup ls -t /backups             # list snapshots
```

Restore always goes into a fresh Compose project, so the old stack stays intact until the new one works. [OPERATIONS.md](OPERATIONS.md) describes the procedure (`ops/recover.yaml`), retention, export and monitoring. Never run `docker compose down -v` unless you want to delete all data, because it removes the volumes. `bash ops/smoke.sh` rehearses backup and restore with synthetic data on a machine with Docker.

## Using the app

### Accounts and invitations

Signup needs a one-time invitation code, valid for 24 hours. Create one with `node server.js invite` (in Docker: `docker compose exec -T app node server.js invite`). The first account can also create codes in the app under **Invite partner**. Passwords have 10 to 200 characters.

If someone forgets their password, they select **Forgot password?** on the sign-in screen and enter a recovery code with a new password. A signed-in user creates a recovery code in the account menu (it asks for the password and is valid for one year; a new code replaces the old one). The operator can issue one that is valid for 15 minutes with `node server.js recover USERNAME`. A reset signs the account out everywhere.

### Sharing and projects

Create a project with **New** beside Projects. Open it, choose **Share** and enter the exact usernames of the people to share it with, separated by commas. Every member can add, edit, complete, move and delete tasks. Only the owner changes the members: **Manage** revokes access when you remove a name. The inbox is private. Moving a task into your inbox removes it from the shared list. An Android app from before members shows only the first member and can change the members only of a project with at most one; update it to manage more.

To create a subproject, pick a **Parent project** in the project dialog. In the browser, drag a project in the sidebar or on the **Projects** page (click the heading above the list). In the Android app, open **Browse → Manage projects** and drag the handle. Moving sideways changes the level. Each person arranges the projects for themselves, so a shared project can sit in a different place for each member. Deleting a project moves its subprojects up one level.

### Quick input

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

Recognized parts are highlighted while you type. After `#`, `/` and `@` a list of projects, sections or labels appears. Tap an entry or choose it with the arrow keys and Enter. `#Inbox` (or `#Eingang`, depending on the interface language) puts the task into the inbox. Recognition is rule-based. Dates such as 31.12.2027 and 2027-12-31 work as well. It understands common German and English date phrases, apart from durations such as `for 45 min` and relative reminders such as `!30 min before`. A bare number like `3.` or `24.12` counts as a date only at the end of the title or after a word such as `am` or `on`. A recognized time sets a reminder. Choose an existing project with `#` and an existing section of that project with `/`. Add new sections through the **Section** field. Unknown parts such as `#123` or `/milk` stay in the title. Search finds `@labels`. P1 is the highest priority, P4 the lowest.

### Recurring tasks and subtasks

Completing a recurring task keeps the finished date in the history and calculates the next future one. Missed dates are skipped. A repetition ends when you select **None**, or after its end date under **Until**.

**Add subtask** in an open task lets you divide it to any depth; you type one after the other and tick them off right there. Subtasks inherit project and section. To make an existing task a subtask, indent it in the list or choose its **Parent task** in the open task. Lists show how many subtasks are done and fold them. Completing a task completes its open subtasks as well, and **Undo** in the message reopens exactly those. When a recurring task moves on, its subtasks are open again and their dates move by the same number of days. Subtasks with their own repetition keep their rhythm. Deleting a task deletes its subtasks.

### Reminders and web push

A due date controls Today and Upcoming. Set **Remind at** separately for a one-time notification. On Android, a time picked together with the date sets that reminder too. Everyone in a shared project receives its unassigned reminders. Assigned reminders go to the assignee, and a task assigned to someone else shows up in their notifications. Reminder timestamps follow the device time zone. Due dates are calendar dates.

On each device open your account and select **Enable reminders**, then allow notifications. In the browser:

- Web push needs HTTPS (or localhost) and a supported browser with permission. Pairlist accepts only the push services of Chrome, Firefox, Safari and Edge.
- The server checks for due reminders every ten seconds and attempts delivery once. Delivery depends on the browser's push provider, so reminders are best effort. Reminders missed during an interruption are not delivered later.
- Pairlist checks an enabled subscription when you sign in, open the app, return to the page and after a lost connection. If the permission is missing, the app shows a hint; allow notifications in the browser settings and tap it. Signing out removes the local activation.

Android reminders are described in the next section.

### Import from Todoist

Open your account menu while online and select **Import from Todoist**. Choose a Todoist backup ZIP or one or more UTF-8 project CSVs. Preview sends the files to your own Pairlist server without saving the archive or creating projects. The limits per import are 5 MiB uploaded, 100 CSVs, 8 MiB unpacked and 15,000 rows.

- Select projects, review dates and rename any conflicting projects. Each selection creates a new private project, including a nonempty Todoist Inbox. To share, enter a registered partner's username under **Project & sharing**. Map assignees to yourself or your partner there. Unmapped names stay in notes.
- Sections, nested tasks, descriptions, priorities and inline labels are supported. Recognized dates are filled in. Check the suggested next occurrence of each supported recurrence. A time of day becomes a reminder, except a passed one on a single task. Todoist reminders, unresolved schedules and task comments stay in notes. Project comments appear in project settings, up to 50,000 characters per project. Attachment files are not copied.
- The import is atomic. Pairlist detects repeats by Todoist project ID in backup filenames or by project name and CSV contents. The confirmation dialog lets you undo the entire batch for 15 minutes while the projects remain unchanged.

## Android app

The native app needs Android 8 or later and talks to your server over HTTPS. Enter the full HTTPS origin without a path. Use **Change server** on the sign-in screen or under your username to switch servers. Local and VPS accounts are separate.

**Before upgrading from the old WebView app, open it online and let all pending changes sync.** The new app can reuse your server and session on an in-place update. It cannot import unsent edits from browser storage.

- Android schedules alarms locally and refreshes the list on boot from the last saved schedule. While open it waits for server changes using long polling. Pull down at the top of a list to sync at once. WorkManager requests background sync every 15 minutes. Battery saving, connectivity and Android scheduling can delay it. Open the app after urgent changes. A previously scheduled alarm can still fire before a cancellation syncs.
- On each device open your account, select **Enable reminders**, and allow notifications and, for precise timing, alarms and reminders.
- A reminder shows the task, its project and when it is due, with three buttons: **Complete**, **Schedule** (pick another date without opening the app) and **Snooze**. Snoozing only affects this device and leaves the task as it is. Choose the length, from 5 minutes to a day, in your account under **When snoozed**. A reminder that came due while the phone was off is marked as missed.
- For a reminder at a place, open a task, tap **Reminder** and then **At a place**. Android needs the precise location **all the time** and **Location Accuracy** switched on. Google Play services watches the places on the device; your position is never sent to the Pairlist server. The chosen place (name, coordinates, radius) is stored with the task, so in a shared project the other members see it. Searching an address uses Android's geocoder, usually Google's. Up to 100 places are watched, the newest first. Android may report an arrival a few minutes late, and devices without Google Play services do not report it.

Build instructions, build variants, signing and release steps are in [ANDROID.md](ANDROID.md).

## Architecture at a glance

- `server.js`: the HTTP server, the SQLite schema and its migrations, accounts, sessions and rate limits, web push, the static files and the command line (`invite`, `recover`). All app traffic goes through one endpoint, `POST /api`, with the operation named in the JSON body (`action`).
- `service.js`: comments, attachments, ordering, task details, the widget data and the long-poll registry.
- `recurrence.js`: calculates the next occurrence of a repeating task.
- `todoist.js`: parses and imports Todoist backups.
- `public/`: the web app as plain ES modules, with no build step and no framework. `app.js` is the main view, `input.js` the quick-input parser, `offline.js` the offline queue, `sw.js` the service worker (shell cache and push), `push.js` the browser push registration.
- `ops/`: backup service (`backup.mjs`), deploy and recovery scripts, the nginx example and the Compose overrides.
- `mobile/`: the Android app. `shared/` holds the code shared with tests (including the Kotlin port of the quick-input parser), `androidApp/` the Compose app.

Data lives in one SQLite file (`pair.db`, WAL mode), including attachments. Clients stay current with long polling: a waiting `wait` request is answered after a change or after 25 seconds, so there are no WebSockets. Browsers keep a local snapshot and a write queue, so tasks can be changed offline and are replayed on reconnect (see [OFFLINE.md](OFFLINE.md)). The only runtime dependencies are `@js-temporal/polyfill`, `csv-parse`, `fflate` and `web-push`.

## Troubleshooting

**`docker compose up` stops with `required variable DOMAIN is missing a value`.** Set `DOMAIN` in `.env` next to `compose.yaml` (`cp .env.example .env`). The `ops/` scripts do not read `.env`; pass the hostname as the last argument.

**Port 80 or 443 is already in use.** Another web server runs on the host. Use it as the proxy instead of Caddy: see [Deployment options](#deployment-options) (`PROXY=host`).

**Sign-in does not work over plain HTTP on a LAN address.** Cookies carry the `Secure` flag, and `INSECURE=1` is ignored unless `HOST` is `127.0.0.1`. Use HTTPS, or reach a development server on `127.0.0.1` through an SSH tunnel (`ssh -L 3847:127.0.0.1:3847 your-server`) or, for a phone over USB, `adb reverse tcp:3847 tcp:3847`.

**Uploads fail with 413 behind nginx.** nginx limits request bodies to 1 MB by default. Attachments are sent as base64, so 5 MiB becomes about 7 MB. Set `client_max_body_size 8m;` as in `ops/nginx.conf.example`.

**Live updates stall or the proxy returns 504 after a minute.** A proxy timeout is shorter than the 25 second long poll. Keep `proxy_read_timeout` at 60 s or more.

**Reminders do not arrive.** Check that the device has enabled reminders (**Enable reminders** in the account menu) and that notifications are allowed. Web push needs HTTPS and a browser from the supported list. On Android, allow alarms and reminders and exempt the app from aggressive battery saving. Delivery is best effort, and reminders missed during an interruption are not sent later.

**Sign-in returns 429 "Try again in a minute".** The server allows 30 attempts per client address, 3 failed attempts per account and address, and two password calculations at once, each per minute. Wait a minute. If it happens to both people at once, the app sees the proxy's address for every request: check that the proxy sets `X-Forwarded-For` and that `TRUST_PROXY=1` is set.

**The server stops with `pairlist: PORT must be…`, `INSECURE must be 0 or 1…` or `cannot open the database in DATA=…`.** The message names the variable. `PORT` must be a whole number up to 65535, `INSECURE` and `TRUST_PROXY` must be `0` or `1`, and `DATA` must be a directory the server can create and write to.

**The server fails on start or `pnpm install` warns about the engine.** Pairlist needs Node 24 for `node:sqlite`. Check `node -v`.

## Tests and development

```sh
pnpm install --frozen-lockfile
pnpm test            # all tests (node --test)
pnpm run check       # Prettier check, then the tests
bash ops/smoke.sh    # Docker backup and restore rehearsal
```

The tests in the repository root (`*.test.js`) start the real server with a temporary database. Some of them read files in `mobile/`, so run them from a complete checkout. The Android tests are described in [ANDROID.md](ANDROID.md). [CONTRIBUTING.md](CONTRIBUTING.md) has the details.

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first. For larger changes, open an issue before you start.

## Security

Please report vulnerabilities privately, not in public issues. See [SECURITY.md](SECURITY.md).

## Licence

[MIT](LICENSE)
