# Troubleshooting

Problems people run into when they host Pairlist. Errors that only occur behind nginx are also covered in [operations.md](operations.md#nginx-on-the-host).

**`docker compose up` stops with `required variable DOMAIN is missing a value`.** Set `DOMAIN` in `.env` next to `compose.yaml` (`cp .env.example .env`). The `ops/` scripts do not read `.env`; pass the hostname as the last argument.

**Port 80 or 443 is already in use.** Another web server runs on the host. Use it as the proxy instead of Caddy: see [Existing nginx on the host](configuration.md#existing-nginx-on-the-host) (`PROXY=host`).

**The site does not load or the browser warns about the certificate.** Caddy can only get a certificate when the DNS record for `DOMAIN` points at the host and ports 80 and 443 are reachable from the internet. Check `docker compose logs proxy` and allow both ports in the firewall of the host and of your provider.

**Sign-in does not work over plain HTTP on a LAN address.** Cookies carry the `Secure` flag, and `INSECURE=1` is ignored unless `HOST` is `127.0.0.1`. Use HTTPS, or reach a development server on `127.0.0.1` through an SSH tunnel (`ssh -L 3847:127.0.0.1:3847 your-server`) or, for a phone over USB, `adb reverse tcp:3847 tcp:3847`.

**Uploads fail with 413 behind nginx.** nginx limits request bodies to 1 MB by default. Attachments are sent as base64, so 5 MiB becomes about 7 MB. Set `client_max_body_size 8m;` as in `ops/nginx.conf.example`.

**Live updates stall or the proxy returns 504 after a minute.** A proxy timeout is shorter than the 25 second long poll. Keep `proxy_read_timeout` at 60 s or more.

**Reminders do not arrive.** Check that the device has enabled reminders (**Enable reminders** in the account menu) and that notifications are allowed. Web push needs HTTPS and a browser from the supported list. On Android, allow alarms and reminders and exempt the app from aggressive battery saving. Delivery is best effort, and reminders missed during an interruption are not sent later.

**Sign-in returns 429 "Try again in a minute".** Per minute, the server allows 30 attempts per client address and 3 failed attempts per account and address. It also runs at most two password calculations at once. Wait a minute. If it happens to several people at once, the app sees the proxy's address for every request: check that the proxy sets `X-Forwarded-For` and that `TRUST_PROXY=1` is set.

**Someone forgot their password.** Run `docker compose exec -T app node server/index.js recover USERNAME` and pass them the code privately. It is valid for 15 minutes; they enter it under **Forgot password?**.

**The server stops with `pairlist: PORT must be…`, `INSECURE must be 0 or 1…` or `cannot open the database in DATA=…`.** The message names the variable. `PORT` must be a whole number up to 65535, `INSECURE` and `TRUST_PROXY` must be `0` or `1`, `UPDATE_URL` must be a web address or empty, and `DATA` must be a directory the server can create and write to.

**The server fails on start or `pnpm install` warns about the engine.** Pairlist needs Node 24 for `node:sqlite`. Check `node -v`.

**Moving a task says "Move or delete subtasks first".** The server is older than the app and cannot move a task together with its subtasks. [Update the server](../README.md#updating).

**The browser does not mention a new version of the server.** Only the first account sees **Update your server** in the sidebar, and only for versions with something new to tell. Phones show it only in the account menu. The server asks at most once a day and needs outbound access to `raw.githubusercontent.com`. Check that `UPDATE_URL` is not set to an empty value. A version from before this feature needs one update without the hint.

**The Android app says a new version needs a newer server.** The new version uses something your server does not have yet. [Update the server](../README.md#updating), open the app again and tap **Update**.

**The Android app does not find a new version.** On its own it asks at most once a day. Tap **Look for updates now** in the settings to ask at once. Only the releases from the releases page look for updates. A version with only small fixes shows no line above the list, but **Update available** in the settings. Check that **Look for updates** is on. A version from before this feature needs one update by hand.

**Android does not install the update.** Allow **Install unknown apps** for Pairlist in the Android settings and free some storage. If it still fails, download the APK from the [releases page](https://github.com/matthacksteiner/pairlist/releases) and open it. Do not uninstall the app first: that deletes the data stored only on the phone and unsent changes.

## Cloudflare Workers

**Sign-in fails with error 1102.** Check the Worker's metrics for whether Cloudflare stopped the request for CPU or memory use. Sign-in uses scrypt to hash passwords. If requests exceed the Workers Free CPU limit, upgrade to Workers Paid for a higher Worker CPU budget. See [Cloudflare's error reference](https://developers.cloudflare.com/workers/observability/errors/) and [Workers limits](https://developers.cloudflare.com/workers/platform/limits/).

**A new `workers.dev` address gives a TLS error.** On a first deploy, certificate provisioning can take a few minutes. Wait and retry the HTTPS URL printed by Wrangler. If it persists, check that the `workers.dev` route is enabled for your Worker. See [Cloudflare's `workers.dev` settings](https://developers.cloudflare.com/workers/configuration/routing/workers-dev/).
