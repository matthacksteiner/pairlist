<p align="center">
  <img src="public/icon.svg" width="96" height="96" alt="Pairlist logo: two check marks">
</p>

<h1 align="center">Pairlist</h1>

<p align="center">
  <strong>Shared tasks for your household, on your own server, on Cloudflare Workers or just on your phone.</strong><br>
  Type them, speak them, share them. In the browser and on Android.<br>
  Free and open source, with every feature for everyone.
</p>

<p align="center">
  <a href="https://pairlist.app/demo/"><strong>Try the demo</strong></a> ·
  <a href="https://pairlist.app">Website</a> ·
  <a href="#quick-start">Quick start</a> ·
  <a href="docs/user-guide.md">User guide</a> ·
  <a href="docs/android.md">Android app</a> ·
  <a href="#documentation">All docs</a>
</p>

---

Pairlist is a task manager for a couple, a family or flatmates. Everyone has a private inbox, and you share projects with the people they concern. Reminders reach you in the browser and on your phone, and your tasks stay on the server you choose. The Android app also works on its own, without a server or account.

The [demo](https://pairlist.app/demo/) shows an example household. It runs in your browser, without an account, and starts over when you reload.

Pairlist is free. There is no paid plan, no locked feature and no cap on people, projects or tasks.

It is deliberately small: a Node server with a single SQLite file, a web app without a build step and a native Android app.

## Three ways to run it

The web app and the Android app work the same way with both kinds of server.

- **Your own server.** Your tasks stay on hardware you control. One `docker compose up` gives you HTTPS and daily verified backups.
- **Cloudflare Workers.** There is no server to patch or watch. Cloudflare hosts the database with point-in-time recovery, on the Free or the Paid plan.
- **Android app alone.** It needs no server, no account and no setup. Your tasks stay on your phone, backed up by Android or by an export file. To share projects, connect the app to a server. Your local tasks stay on the phone.

## Speak your tasks

Hold the plus button on your phone, or tap the microphone, and say everything at once:

> 🎙️ *“Call the dentist tomorrow at 9, pay the rent on Friday, it's urgent, and buy milk for home.”*

Pairlist splits it into separate tasks and shows them for a quick check before anything is saved:

```text
Call the dentist   tomorrow 9am
Pay the rent       Friday p1
Buy milk           #Home
```

Fix a line, drop one, then add them all with one tap.

Voice input works with your own API key. Pairlist has no speech service of its own and takes no cut: you pick the service and pay it directly. That can be OpenRouter, OpenAI or any other with an OpenAI-compatible API, including one on your own hardware. [Set it up](docs/configuration.md#voice-input) once for the whole server, or [on your phone](docs/user-guide.md#voice-input) when you use the Android app without a server.

## Type your tasks

Write a task the way you would say it, and the date, project, priority and repetition are set for you:

```text
tomorrow 8am Buy milk #Home p1
every last Friday of the month Pay the bills
```

The input understands English plus the interface language: German, French, Spanish, Italian or Dutch.

## What else you get

**Together**
- Shared projects with any number of members. Everyone can add, edit and complete tasks.
- Assign a task to one person or leave it for everyone.
- A notification when someone assigns you a task, or completes one you created or were assigned.
- Comments and file attachments on tasks.

**Organised**
- Recurring tasks, subtasks, sections, labels and subprojects.
- Today, Upcoming, a calendar, filters and an activity report.
- Import from Todoist (backup ZIP or project CSVs).

**Always with you**
- Reminders by web push, and on Android by alarm, even when you arrive at or leave a place.
- Works offline in the browser and on Android, and syncs when you are back.
- An Android app with home-screen widgets, built from this repository. Share a link or text from any app to add it as a task. A link gets a card that shows what it is about.

**Yours**
- Seven colour themes, each in light and dark.
- Keyboard shortcuts in the browser.
- The interface in English, German, French, Spanish, Italian and Dutch.

The [user guide](docs/user-guide.md) describes every feature.

## Quick start

### On your own server with Docker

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

Each person needs their own code. Create one with the command above, or in the app: select your username in the sidebar (on phones under **Lists**) and choose **Invite partner**. Only the first account has this button. Send the address and the code privately. Once they have signed up, open a project, choose **Share** and enter their usernames.

**5. Turn on voice input (optional)**

With the first account, open **Voice input** in the account menu, enter the API key of your speech service and save. The microphone then appears for everyone. Details are in [Configuration](docs/configuration.md#voice-input).

There is no email-based password reset. Create a recovery code in the account menu and keep it in your password manager. As the operator you can always issue one with `docker compose exec -T app node server/index.js recover USERNAME`.

Already run nginx on ports 80 and 443? Use it instead of Caddy, see [Configuration](docs/configuration.md#existing-nginx-on-the-host).

### On Cloudflare Workers

You need a Cloudflare account and a GitHub account, both free. Only the person who sets up Pairlist needs these accounts. Everyone else joins with an invitation code.

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/matthacksteiner/pairlist)

1. Select the button. Cloudflare copies Pairlist into your GitHub account and creates everything it needs in your Cloudflare account.
2. When it asks for `ADMIN_TOKEN`, choose a long password and save it in your password manager. This is your setup password.
3. When the deploy is done, open the address Cloudflare shows for the Worker. Pairlist asks you to set it up: choose a username and a password and enter the setup password. That creates the first account.

Every push to your copy on GitHub deploys again. To invite the others, select your username in the sidebar (on phones under **Lists**), choose **Invite partner** and send them the code.

To deploy from your own computer instead, you need a Cloudflare account, Node 24 and pnpm. Wrangler uploads the setup password from your environment as the `ADMIN_TOKEN` Worker secret.

```sh
git clone https://github.com/matthacksteiner/pairlist.git && cd pairlist
pnpm install --frozen-lockfile
pnpm exec wrangler login
export ADMIN_TOKEN=$(openssl rand -hex 24) && echo "$ADMIN_TOKEN"
pnpm exec wrangler deploy --secrets-file .dev.vars.example
```

Open the HTTPS address Wrangler prints and create the first account with the setup password, as in step 3 above. See [Cloudflare configuration](docs/configuration.md#cloudflare-workers) for plans and custom domains.

## Try it on your own computer

You need Node 24 and pnpm (`corepack enable` provides it).

```sh
corepack enable
pnpm install --frozen-lockfile
pnpm dev
```

`pnpm dev` serves <http://127.0.0.1:3847> over plain HTTP and keeps data in `./data`. Get a signup code with `node server/index.js invite` in a second terminal.

## Android app

The app needs Android 8 or later. Download the APK from the [releases page](https://github.com/matthacksteiner/pairlist/releases) and install it, or build it yourself as described in [docs/android.md](docs/android.md). The app tells you when there is something new and [updates itself when you ask](docs/user-guide.md#updating-the-android-app).

On first start, a short introduction shows the main features. Then choose **Only on this phone** to keep your tasks on your phone, or **With my server** to use an account and sync across devices.

## Updating

On Cloudflare, follow the [update instructions](docs/operations.md#update-a-cloudflare-deployment). On Docker, take a snapshot, fetch the new code and rebuild:

```sh
docker compose exec -T backup node ops/backup.mjs once &&
git pull &&
docker compose up -d --build
```

If you installed with `ops/deploy.sh`, update with [that script](docs/operations.md#deployment-with-the-scripts) instead.

Pairlist tells the first account in the browser when there is something new, with these commands to copy. It never updates the server itself. [Turn the hint off](docs/configuration.md#server-settings) if you do not want it.

The server updates its database by itself on start. Update the server before the Android app; the app does not offer a version your server is too old for. To go back to an older Docker version, restore the snapshot you took before the update: an older server does not run on a newer database.

## Backups

Cloudflare deployments use [point-in-time recovery](docs/operations.md#restore-cloudflare-data). The commands below apply to Docker.

The `backup` service writes a verified snapshot of the whole database, attachments included, every 24 hours and keeps the newest 14. Copy them to encrypted storage off the server; the `backups` volume itself is local and unencrypted.

```sh
docker compose exec -T backup node ops/backup.mjs once   # snapshot now
docker compose exec -T backup ls -t /backups             # list snapshots
```

Never run `docker compose down -v`: it deletes the volumes and with them all tasks. How to restore a snapshot is in [docs/operations.md](docs/operations.md#recover-into-a-fresh-project).

## Documentation

| Document | Contents |
| --- | --- |
| [User guide](docs/user-guide.md) | Accounts, sharing, quick input, voice input, reminders, the Android app, Todoist import |
| [Configuration](docs/configuration.md) | Environment variables, `.env`, voice input, nginx instead of Caddy, running without Docker, Cloudflare Workers |
| [Operations](docs/operations.md) | Deploy scripts, automatic deploys, backup policy, recovery, operator commands on Cloudflare |
| [Troubleshooting](docs/troubleshooting.md) | Common errors and their fixes |
| [Android](docs/android.md) | Building, signing and testing the Android app |
| [Architecture](docs/architecture.md) | How the code is organized |
| [Offline mode](docs/offline.md) | How the offline queue works |

## Contributing, security and licence

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first and open an issue before larger changes. Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md), not in public issues.

Pairlist is released under the [MIT licence](LICENSE). The bundled fonts are under the SIL Open Font License ([`public/fonts/OFL.txt`](public/fonts/OFL.txt)) and the Lucide icons under the ISC and MIT licences ([`public/icons-license.txt`](public/icons-license.txt)). The licences that ship inside the Android app are in [`mobile/androidApp/src/main/assets/licenses/`](mobile/androidApp/src/main/assets/licenses).
