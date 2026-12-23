# Configuration and deployment

This page lists every setting and the supported ways to put Pairlist on a server. The [README](../README.md#quick-start) has the short path. [operations.md](operations.md) has the step-by-step procedures for scripts, nginx, backups and recovery.

## Server settings

The Node server reads its settings from environment variables. Invalid values stop the start with a one-line message that begins with `pairlist:`.

| Variable | Default | Meaning |
| --- | --- | --- |
| `PORT` | `3847` | Port to listen on, 0 to 65535. |
| `HOST` | `127.0.0.1` | Address to listen on. The Docker image sets `0.0.0.0`. |
| `DATA` | `data` | Directory for the SQLite database (`pair.db`). The image uses `/data`. |
| `INSECURE` | `0` | `1` sends cookies without the `Secure` flag so sign-in works over plain HTTP. Only honoured when `HOST` is `127.0.0.1`, otherwise ignored with a warning. For development only. |
| `TRUST_PROXY` | `0` | `1` takes the client address from the last `X-Forwarded-For` entry. Only for a server that is reachable solely through exactly one trusted proxy. Compose sets it for the app container. |
| `CONTACT` | `mailto:admin@example.org` | Contact for the web push (VAPID) subject: an `https:` URL or a `mailto:` address. Compose sets it to `https://` plus your `DOMAIN`. |
| `UPDATE_URL` | the release notes on `main` in the Pairlist repository on GitHub | Where the server looks for newer release notes, to tell the first account about a new version. It asks at most once a day and only while that account uses the browser. Set it to an empty value to turn it off. |

None of them is required.

## Docker Compose settings (`.env`)

| Variable | Default | Required | Meaning |
| --- | --- | --- | --- |
| `DOMAIN` | none | yes | Public hostname. Caddy requests its certificate for it. |
| `BACKUP_KEEP` | `14` | no | Number of backup snapshots to keep (positive integer). |
| `BACKUP_HOURS` | `24` | no | Hours between snapshots, 1 to 168. |
| `UPDATE_URL` | see above | no | `UPDATE_URL=` without a value turns off the hint about new versions. |
| `APP_PORT` | `3847` | no | Only with `PROXY=host`: loopback port the app is published on. |

[`.env.example`](../.env.example) is the template. Plain `docker compose` reads `.env` next to `compose.yaml`. The scripts in `ops/` deliberately do not: they run Compose with `--env-file /dev/null`, take `DOMAIN` from their arguments and the optional settings from the environment of the command, for example `BACKUP_KEEP=30 bash ops/deploy.sh upgrade pairlist tasks.example.org`. Never commit `.env`.

`PROXY=host` is not a `.env` setting either. It is an environment variable of `ops/deploy.sh` that skips Caddy (see below).

## Deployment options

The sign-in page asks search engines not to list it (`noindex`), so the address of your server does not turn up in search results. This does not protect the server; accounts and invitations do.

### Caddy through Compose (default)

This is the [Quick start](../README.md#quick-start). Compose runs three services:

- `app`: the Pairlist server.
- `backup`: a snapshot loop without network access.
- `proxy`: Caddy with automatic HTTPS.

Only Caddy publishes ports (80 and 443). Data lives in the named volume `tasks`, snapshots in `backups`. Keep the project directory name the same between runs, because Compose derives the volume names from it. All containers run with a read-only root file system, no Linux capabilities (Caddy keeps the one that binds ports 80 and 443) and `no-new-privileges`.

### Existing nginx on the host

If the host already serves ports 80 and 443, skip Caddy and publish the app on `127.0.0.1:3847` only:

```sh
PROXY=host bash ops/deploy.sh init pairlist tasks.example.org
```

Use the same `PROXY=host` for every later `upgrade`, otherwise the script starts Caddy and it collides with nginx. [`ops/nginx.conf.example`](../ops/nginx.conf.example) is a complete, commented vhost for this setup: HTTP to HTTPS redirect, TLS, an 8 MB request limit for attachments, 60 s proxy timeouts and `X-Forwarded-For` overwritten with the client address. [operations.md](operations.md#nginx-on-the-host) has the step-by-step installation, including the certificate. Without the scripts, use `docker compose -f compose.yaml -f ops/host-proxy.yaml up -d --build app backup`.

### One trusted proxy only

The app is built for exactly one reverse proxy in front of it (Caddy or nginx). With `TRUST_PROXY=1` it uses the last `X-Forwarded-For` entry as the client address for its sign-in rate limit. With a second proxy or a CDN in front, the app sees that proxy's address, and everyone shares one limit. Never expose the app port directly to the internet when `TRUST_PROXY=1` is set.

### Automatic deploys

The workflow in `.github/workflows/check.yml` can deploy `main` over SSH after the checks pass. It does nothing unless the repository secret `DEPLOY_HOST` is set, so forks are not affected. See [operations.md](operations.md#automatic-deploys-from-github).

### Without Docker

Production without Docker is not a supported setup, and this repository has no systemd unit or similar. If you want it anyway, you need:

- Node 24 and `pnpm install --prod --frozen-lockfile`.
- A writable `DATA` directory that you back up yourself. The backup service exists only in Compose.
- A TLS-terminating proxy in front. The app speaks plain HTTP, and without `INSECURE=1` it sets `Secure` cookies that the browser keeps only over HTTPS.

Start it with `node server/index.js` (or `pnpm start`) and set `TRUST_PROXY=1` only as described above. The server stops cleanly on `SIGTERM` and `SIGINT`, and `GET /` works as a health check.

### Cloudflare Workers

Deploy with the **Deploy to Cloudflare** button or from a clone, both described in the [Cloudflare quick start](../README.md#on-cloudflare-workers). The root `wrangler.jsonc` configures the Worker, static assets and a SQLite-backed Durable Object for your data. The button copies the repository into your GitHub account and connects that copy to Workers Builds, so each push to it deploys again. It reads the required secret from `.dev.vars.example` and its description from `cloudflare.bindings` in `package.json`.

- **`ADMIN_TOKEN`** is a required Worker secret. Use a strong random value. While no account exists, the app asks for it as the setup password to create the first account. It also guards [operator requests](operations.md#first-invitation-and-password-recovery). For the first deploy, export it in your shell and pass `--secrets-file .dev.vars.example` so Wrangler uploads it with the Worker. Set or rotate it on a deployed Worker with `pnpm exec wrangler secret put ADMIN_TOKEN` from the checkout. See [Cloudflare's secret setup](https://developers.cloudflare.com/workers/configuration/secrets/#secrets-on-deployed-workers).
- **`CONTACT`** is optional and not part of the setup form. To set it, add it to `wrangler.jsonc` under `vars`. Use an `https:` URL or a `mailto:` address as the web push contact. If the value is missing, blank or invalid (an invalid value is logged as a warning), Pairlist uses the HTTPS origin of the first app request, saves it in the database and keeps it, also after a restart.
- **`UPDATE_URL`** is a variable in `wrangler.jsonc` under `vars`, with the same meaning as on Node. The setup form needs a value, so keep it there. To turn off the hint about new versions, set it to `""` in `wrangler.jsonc` and deploy again.
- **Workers Free and Workers Paid** both support the SQLite storage Pairlist uses. Free has a daily request cap and a smaller CPU budget for the Worker. The Durable Object has its own limits for requests, active duration and storage. Open clients use long polling, which keeps the object active. Paid raises limits and can charge for usage beyond its included amounts. See [Workers limits](https://developers.cloudflare.com/workers/platform/limits/) and [Durable Objects pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/).
- **Custom domain.** Start with the `workers.dev` address Wrangler prints. To attach a hostname in an active Cloudflare zone, add it as a Custom Domain in `wrangler.jsonc` under `routes`, for example `"routes": [{ "pattern": "tasks.example.org", "custom_domain": true }]`, and redeploy. Cloudflare creates the DNS record and TLS certificate. See [Cloudflare Custom Domains](https://developers.cloudflare.com/workers/configuration/routing/custom-domains/).
- **Voice input.** Use a speech provider that the deployed Worker can reach over the internet. A provider reachable only on your local network works with Node running on that network.

For local development, export a test `ADMIN_TOKEN` and run `pnpm run cf:dev`. You can also use a local `.dev.vars` based on [`.dev.vars.example`](../.dev.vars.example). Git ignores `.dev.vars`.

## Server commands

Run these on the Node server. In Docker, prefix them with `docker compose exec -T app`. On Cloudflare, use the [operator endpoint](operations.md#first-invitation-and-password-recovery).

| Command | What it does |
| --- | --- |
| `node server/index.js invite` | Prints a one-time signup code, valid for 24 hours. |
| `node server/index.js recover USERNAME` | Prints a password recovery code for that account, valid for 15 minutes. |

## Voice input

Voice input sends a recording to a speech service and gets the tasks back. Pairlist works with any service that offers an OpenAI-compatible API. The form starts with OpenRouter and the recommended models filled in; the feature stays hidden until the form is saved once.

Sign in with the first account and open **Voice input** in the account menu (in the Android app under your username). The settings apply to every account on the server.

| Field | Meaning |
| --- | --- |
| **Base URL** | The API address up to and including the version, for example `https://openrouter.ai/api/v1` or `https://api.openai.com/v1`. Pairlist appends `/audio/transcriptions` and `/chat/completions`. On Node, `http:` is allowed for a service in your own network. On Cloudflare, use a provider reachable from the internet. |
| **API key** | Sent as `Authorization: Bearer`. Once a key is saved, the field gives way to a line that says **Saved**, with **Replace** to enter a new key and **Remove** to delete it on save. A new address on another host deletes the saved key unless you enter one again; the line says so before you save. A local service without a key works too. |
| **Models** | With an OpenRouter address, pick one of the pairs below or **Own models**. The two model fields show only for **Own models**, and always for any other address, since the suggestions are OpenRouter model ids. Picking a suggestion first fills them, so own models can start from one. |
| **Transcription model** (optional) | A speech-to-text model such as `mistralai/voxtral-mini-transcribe-3-0` on OpenRouter or `whisper-1` on OpenAI. Pairlist first gets the transcript and then sends the text to the task model. |
| **Task model** | A chat model that turns the transcript into tasks. Without a transcription model it receives the recording itself as WebM, Ogg, MP4 or M4A audio, so it must understand audio in these formats, such as `xiaomi/mimo-v2.6-flash` on OpenRouter. OpenAI's own chat models take WAV and MP3 only: with OpenAI, set a transcription model. |

The suggestions for OpenRouter, tested in December 2026 with a German recording:

| Suggestion | Transcription model | Task model | Notes |
| --- | --- | --- | --- |
| Recommended | `mistralai/voxtral-mini-transcribe-3-0` | `anthropic/claude-haiku-5.5` | Most accurate; drops filler words. About 5 seconds and a tenth of a cent per recording. |
| Cheapest | `nvidia/nemotron-3.5-transcribe` | `xiaomi/mimo-v2.6-flash` | About a third of the cost; now and then guesses a project that was not mentioned. |
| One step | (empty) | `xiaomi/mimo-v2.6-flash` | The task model listens itself. Slower, and filler words may end up in titles. |

Model names change often. Take them from your provider's model list; on OpenRouter you can filter it by input modality (audio) and output (transcription).

How it works: the browser or app records (WebM, Ogg or MP4 in the browser, MP4/AAC on Android) and sends the recording to your server, which forwards it to the service. Both calls together may take up to 55 seconds, which stays below the 60 second timeouts of the nginx example. A recording may be up to 5 MiB, which is far more than the 5 minutes a client records. Each account can start 6 recognitions per minute. Costs depend on your provider.

What leaves your server: the recording or its transcript, the current date and time, and the names of the account's projects, sections, people and labels, so the service can assign them. Pick a provider whose data policy you accept. On OpenRouter you can restrict your account to providers without data retention (Zero Data Retention). Some models then fail with an error 424, because none of their providers qualifies; that was the case for Google's Gemini models in December 2026. The three suggestions work with it.

## Resource needs

Plan for about 1 GiB of RAM on a small Node server. Each sign-in hashes the password with scrypt (about 128 MiB per calculation, at most two at the same time). The database grows with attachments, which are stored inside it (up to 5 MiB each). Budget disk space for the database, every retained snapshot and one staging copy.
