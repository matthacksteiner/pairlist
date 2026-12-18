# Pairlist

Pairlist is a task manager you host yourself, for a household or a small group: a couple, a family, flatmates. Everyone has a private inbox, and you share projects with the people they concern. Reminders reach you in the browser and on Android. Your tasks stay on your server.

It is deliberately small: a Node server with a single SQLite file, a web app without a build step and a native Android app. One `docker compose up` gives you all of it with HTTPS and daily backups.

## What you get

- **Shared projects with any number of members.** Everyone can add, edit and complete tasks; assign them to one person or leave them for everyone.
- **Quick input in German and English.** Type `tomorrow 8am Buy milk #Home p1` or `jeden letzten Freitag im Monat Abrechnung` and the date, project, priority and repetition are set.
- **Voice input.** Speak several tasks in one go, check them and add them all. You choose the speech service: OpenRouter, OpenAI or any other with an OpenAI-compatible API, including one on your own hardware.
- **Recurring tasks, subtasks, sections, labels and subprojects**, plus comments and file attachments on shared tasks.
- **Today, Upcoming, a calendar, filters and an activity report.**
- **Reminders** by web push and on Android by alarm, including reminders when you arrive at or leave a place.
- **Works offline** in the browser and on Android, and syncs when you are back.
- **Android app** with home-screen widgets, built from this repository.
- **Seven colour themes**, light and dark, and keyboard shortcuts in the browser.
- **Import from Todoist** (backup ZIP or project CSVs).

The [user guide](docs/user-guide.md) describes every feature.

## Quick start

You need:

- A Linux server with Docker Engine and the Compose plugin, and about 1 GiB of RAM.
- A hostname, for example `tasks.example.org`, whose DNS record points at the server.
- Ports 80 and 443 free and reachable. Caddy gets and renews the TLS certificate itself.

**1. Download and configure**

```sh
git clone https://github.com/matthacksteiner/pairlist.git && cd pairlist
cp .env.example .env
```

Open `.env` and set `DOMAIN` to your hostname. Nothing else is required.

**2. Start**

```sh
docker compose up -d --build
docker compose ps
```

After a minute, `app` and `backup` show as healthy and `proxy` as running.

**3. Create the first account**

```sh
docker compose exec -T app node server/index.js invite
```

This prints a one-time signup code that is valid for 24 hours. Open `https://tasks.example.org`, select **Have an invitation? Create account**, enter the code and choose a username and a password of at least 10 characters.

**4. Invite the others**

Each person needs their own code. Create one with the command above, or in the app: select your username in the sidebar (on phones under **Browse**) and choose **Invite partner**. Only the first account has this button. Send the address and the code privately. Once they have signed up, open a project, choose **Share** and enter their usernames.

There is no email-based password reset. Create a recovery code in the account menu and keep it in your password manager. As the operator you can always issue one with `docker compose exec -T app node server/index.js recover USERNAME`.

Already run nginx on ports 80 and 443? Use it instead of Caddy, see [Configuration](docs/configuration.md#existing-nginx-on-the-host).

## Try it on your own computer

You need Node 24 and pnpm (`corepack enable` provides it).

```sh
corepack enable
pnpm install --frozen-lockfile
pnpm dev
```

`pnpm dev` serves <http://127.0.0.1:3847> over plain HTTP and keeps data in `./data`. Get a signup code with `node server/index.js invite` in a second terminal.

## Android app

The app needs Android 8 or later. There is no prebuilt download yet: build the APK from `mobile/` as described in [docs/android.md](docs/android.md). In the app, enter your server's address, for example `https://tasks.example.org`, and sign in with your account.

## Updating

Take a snapshot, fetch the new code and rebuild:

```sh
docker compose exec -T backup node ops/backup.mjs once
git pull
docker compose up -d --build
```

The server updates its database by itself on start. Update the server before the Android app. To go back to an older version, restore the snapshot you took before the update: an older server does not run on a newer database.

## Backups

The `backup` service writes a verified snapshot of the whole database, attachments included, every 24 hours and keeps the newest 14. Copy them to encrypted storage off the server; the `backups` volume itself is local and unencrypted.

```sh
docker compose exec -T backup node ops/backup.mjs once   # snapshot now
docker compose exec -T backup ls -t /backups             # list snapshots
```

Never run `docker compose down -v`: it deletes the volumes and with them all tasks. How to restore a snapshot is in [docs/operations.md](docs/operations.md#recover-into-a-fresh-project).

## Documentation

| Document | Contents |
| --- | --- |
| [User guide](docs/user-guide.md) | Accounts, sharing, quick input, reminders, the Android app, Todoist import |
| [Configuration](docs/configuration.md) | Environment variables, `.env`, nginx instead of Caddy, running without Docker |
| [Operations](docs/operations.md) | Deploy scripts, automatic deploys, backup policy, recovery |
| [Troubleshooting](docs/troubleshooting.md) | Common errors and their fixes |
| [Android](docs/android.md) | Building, signing and testing the Android app |
| [Architecture](docs/architecture.md) | How the code is organized |
| [Offline mode](docs/offline.md) | How the offline queue works |

## Contributing, security and licence

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first and open an issue before larger changes. Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md), not in public issues.

Pairlist is released under the [MIT licence](LICENSE).
