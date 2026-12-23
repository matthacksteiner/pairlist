# Pairlist operations

Run commands from the project root. For Docker, use a trusted Linux host with Bash and Docker Compose supporting `up --wait`. The Docker examples use project `pairlist` and hostname `tasks.example.org`. Substitute the actual values. Use a single deployment operator at a time.

## Quick start (Docker Compose with Caddy)

You need a host with Docker, a DNS record for your hostname pointing at it, and ports 80 and 443 free (Caddy gets and renews the certificate itself).

```sh
git clone https://github.com/matthacksteiner/pairlist.git && cd pairlist
cp .env.example .env        # then set DOMAIN=tasks.example.org in .env
docker compose up -d --build
docker compose ps           # app and backup become healthy, proxy is running
```

Without `DOMAIN`, Compose stops with `required variable DOMAIN is missing a value`. The stack has three services: `app`, `backup` (network-isolated snapshot loop) and `proxy` (Caddy). Only Caddy publishes ports. Data lives in the named volume `tasks`, snapshots in `backups`.

To try the app on your own machine without a domain or TLS, do not use Compose: run `pnpm install && pnpm dev` (plain HTTP on `127.0.0.1:3847`, data in `./data`).

### Which commands read `.env`

- Plain `docker compose up`, `ps` and `logs` in the project root read `.env` from the project directory.
- `ops/deploy.sh` and `ops/smoke.sh` do not. They run Compose with `--env-file /dev/null` so a stray `.env` cannot change a production deploy. `DOMAIN` comes from the arguments. `BACKUP_KEEP`, `BACKUP_HOURS`, `APP_PORT` and `PROXY` come from the environment of the command, for example `BACKUP_KEEP=30 bash ops/deploy.sh upgrade pairlist tasks.example.org`. Set non-default options on every deployment.
- `ops/ship.sh` (the automatic deploy hook) does not read `.env` either. It reads `/etc/pairlist-deploy.env` (see below).

All variables are listed in `.env.example`. Pick one way of operating a host, plain Compose or `ops/deploy.sh`, and use the same project name (`docker compose ls`) afterwards.

## Deployment with the scripts

Keep an encrypted off-host copy of the previous data and release. Ensure adequate free disk space, DNS pointing to the VPS, ports 80 and 443 available to Caddy and outbound access for certificates, notifications and the hint about new versions. Use the complete release including ops/, public/, server/ and the pnpm lockfile.

For a first installation, run `bash ops/deploy.sh init pairlist tasks.example.org`. Init refuses existing containers or the default tasks volume. For an existing running deployment, confirm the original project name with `docker compose ls` and run the following in a maintenance window.

```sh
bash ops/deploy.sh upgrade pairlist tasks.example.org
```

The upgrade verifies the running app's project volume and domain, builds both images, then takes a verified online snapshot before replacing containers. Pause user activity during upgrades because writes after the snapshot are outside its recovery point. A failed preflight or backup stops the upgrade. If a health check fails after replacement, inspect service status and logs before retrying or recovering. Use the matching prior release and a pre-upgrade snapshot if recovery requires a database downgrade.

Check service status and the public endpoint separately. Compose readiness does not establish DNS or certificate success.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml ps
curl --fail --silent --show-error --output /dev/null https://tasks.example.org/
```

### Hardening and logs

All containers have a read-only root file system, all Linux capabilities dropped and `no-new-privileges`. `app` and `backup` run as the unprivileged `node` user; apart from a scratch `/tmp` in memory, `app` only writes to `/data` and `backup` only to `/backups`. Caddy runs as root inside its container and keeps only `NET_BIND_SERVICE` for ports 80 and 443. Logs use Docker's `json-file` driver, rotated at 3 files of 10 MB per container.

## nginx on the host

If the host already runs nginx on ports 80 and 443, use it instead of Caddy. Prefix both deploy commands with `PROXY=host`:

```sh
PROXY=host bash ops/deploy.sh init pairlist tasks.example.org
```

This skips Caddy and publishes the app only on `127.0.0.1:3847` (`APP_PORT` changes the host port; then change the port in the nginx file too). Always use the same `PROXY` value for every later upgrade, otherwise the script starts Caddy and it collides with nginx. `PROXY=host` is an environment variable of `ops/deploy.sh`, not a `.env` setting.

`ops/nginx.conf.example` is a complete, commented vhost: HTTP to HTTPS redirect with ACME passthrough, TLS 1.2/1.3, an 8 MB request limit for attachment uploads, 60 s proxy timeouts (the long poll on `/api` is held for up to 25 s), `X-Forwarded-For` overwritten with the client address, and an optional rate limit on `/api` that is commented out by default. It does not add security headers: the app sends HSTS, CSP and the others itself, and duplicating them is a bug. The app uses plain HTTP long polling, no WebSockets, so nothing else is needed. Steps on a Debian or Ubuntu style layout:

```sh
sudo cp ops/nginx.conf.example /etc/nginx/sites-available/pairlist
sudo sed -i 's/tasks\.example\.org/YOUR.DOMAIN/g' /etc/nginx/sites-available/pairlist
sudo ln -s /etc/nginx/sites-available/pairlist /etc/nginx/sites-enabled/pairlist
```

nginx cannot load the TLS block before the certificate exists. Comment out the `server` block for port 443, run `sudo nginx -t && sudo systemctl reload nginx`, get the certificate, then restore the block and reload again:

```sh
sudo certbot certonly --webroot -w /var/www/html -d YOUR.DOMAIN
# restore the 443 block, then:
sudo nginx -t && sudo systemctl reload nginx
curl --fail --silent --show-error --output /dev/null https://YOUR.DOMAIN/
```

The app container sets `TRUST_PROXY=1`: it takes the last `X-Forwarded-For` entry as the client address for its login rate limit. That is only right with exactly one proxy in front, and nginx must overwrite the header as the example does. With another proxy or CDN in front of nginx, the app sees that proxy's address instead; either terminate it differently or do not rely on per-client limits.

Troubleshooting:

- 502 Bad Gateway: the app is not running, not healthy or not published on the port nginx points at. Check `docker compose -p pairlist ps` and `curl http://127.0.0.1:3847/` on the host.
- 413 Request Entity Too Large on uploads: `client_max_body_size` is missing or too small (needs about 8m).
- Live updates or reminders stall, 504 after a minute: `proxy_read_timeout` is below the 25 s long poll, or another proxy in front has a shorter timeout.
- Everyone is rate limited together (for example logins fail for both users at once): the app sees nginx's address for every request. `X-Forwarded-For` is not set by nginx, or `TRUST_PROXY=1` is missing in the container.
- 429 on `/api` without the app's message: the optional nginx `limit_req` fired. Raise `rate` and `burst` or remove it.

## Automatic deploys from GitHub

After the checks pass on `main`, the `deploy` job in `.github/workflows/check.yml` pipes a `git archive` over SSH to the host. It only runs when the repository secret `DEPLOY_HOST` is set. In forks and clones without it, the job skips all steps and succeeds. The other secrets are `DEPLOY_SSH_KEY` and `DEPLOY_KNOWN_HOSTS`, and the SSH user on the host is `agent`. The job log shows the output of the deploy on the host without web addresses and without the text of curl errors, because the logs of a public repository are public.

On the host, `ops/ship.sh` is installed as root-owned `/usr/local/bin/pairlist-deploy` and replaces the code in `TARGET` before running the upgrade with `PROXY=host`. The deploy key in `authorized_keys` carries `restrict,command="sudo -n /usr/local/bin/pairlist-deploy"`, and a sudoers rule allows exactly that command without arguments. Because sudo starts the script with an empty environment, it reads its settings from the root-owned file `/etc/pairlist-deploy.env` (owner root, not writable by group or others, otherwise the script refuses it):

```sh
DOMAIN=tasks.example.org   # required, there is no default
PROJECT=pairlist           # default pairlist
TARGET=/opt/pairlist       # default /opt/pairlist
#BACKUP_KEEP=14            # optional, passed to ops/deploy.sh
#BACKUP_HOURS=24
#APP_PORT=3847
#UPDATE_URL=               # without a value: no hint about new versions
```

Without `DOMAIN` the script stops with a clear message. After changing `ops/ship.sh`, copy it to the host again. A local `.env` in `TARGET` survives the code sync.

## Backup policy

The network-isolated backup service mounts tasks read-only. It checks every minute, starting immediately if no current backup exists. It uses node:sqlite online backup to capture committed WAL changes in pair.db, including attachments stored in SQLite. It converts the copy to a standalone database, checks SQLite integrity, foreign keys and required tables, then renames it into place before pruning. The default keeps the newest 14 successful snapshots, including manual and upgrade snapshots. BACKUP_KEEP must be a positive integer. BACKUP_HOURS accepts 1 through 168 and defaults to 24. A manual snapshot restarts the interval.

Monitor backup container health, free space and backup logs. Failures retry after a minute. A missing snapshot or one older than the interval plus ten minutes fails the health probe. Budget storage for the active database, all retained copies and at least one staging copy. Inspect abandoned .partial files after an interrupted backup.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml exec -T backup node ops/backup.mjs once
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml exec -T backup ls -t /backups
```

The `pairlist_backups` volume is local and unencrypted. Restrict Docker access and replicate completed `pair-*.db` files to encrypted off-host storage with independent retention. To export a completed snapshot, replace `FILENAME` with a basename from the listing and use a private, mounted encrypted off-host destination.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml cp backup:/backups/FILENAME /mnt/encrypted-offsite/pairlist/
```

Verify the copy and periodically rehearse a restore. Caddy volumes and any future files outside SQLite need separate protection. Never display snapshot contents, include them in source archives or run Compose down with volume deletion on a deployment.

## Recover into a fresh project

Stop activity and the old stack before cutover. Retain its volumes and source. Use the release matching the snapshot. If recovering after host loss, first provision the external volume with the completed snapshot readable by the image's `node` user. Use a new project name for each recovery. The recovery service mounts the old backup volume read-only and runs without networking. It verifies a staged copy before publishing `pair.db` and refuses a target that already contains the database or its journal files.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml stop
env DOMAIN=tasks.example.org SOURCE_VOLUME=pairlist_backups docker compose --env-file /dev/null -p pairlistrecovered -f compose.yaml -f ops/recover.yaml run --build --rm --no-deps -T recover
```

By default this selects the newest completed snapshot. For a specific version append `node ops/backup.mjs restore FILENAME` after `recover`, using just the listed basename. On failure leave the old stack intact and investigate. On success, when ready to resume notifications and serve traffic, start the recovered stack. It gets fresh backup and Caddy volumes. Allow for certificate issuance.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlistrecovered -f compose.yaml up --build -d --wait
```

Verify HTTPS, expected tasks and permissions, and the new snapshot. Use pairlistrecovered as the project name for subsequent upgrades. Restores also roll back sessions and notification state. Review access and possible repeated reminders before resuming use.

## Cloudflare operations

For deployment and Worker settings, see the [Cloudflare quick start](../README.md#on-cloudflare-workers) and [configuration](configuration.md#cloudflare-workers).

### First invitation and password recovery

On a new deployment, open the app and create the first account with the `ADMIN_TOKEN` as the setup password. Once an account exists, the setup password no longer creates accounts. Invite the others from the first account under **Invite partner**, or with the command below.

Export the deployed Worker's `ADMIN_TOKEN` in your shell and replace the example host with your deployment's HTTPS hostname. The examples use `curl --json`, which sends a JSON body with `POST`.

```sh
curl -sS --json '{"command":"invite"}' \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  https://pairlist.example.workers.dev/admin
```

The response is `{"code":"…"}`. The signup code is valid for 24 hours and can be used once. Open the app and choose **Have an invitation? Create account** to use it.

Replace `USERNAME` with the account name to issue a password recovery code.

```sh
curl -sS --json '{"command":"recover","name":"USERNAME"}' \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  https://pairlist.example.workers.dev/admin
```

This also returns `{"code":"…"}`. Give the code to the account holder privately. It is valid for 15 minutes under **Forgot password?**.

If the Worker secret is unset or the bearer token is missing or incorrect, `/admin` returns 404. The endpoint allows ten requests per minute per client address (per /64 for IPv6), including failed authorization attempts. Further requests return 429.

### Restore Cloudflare data

Cloudflare can restore the Durable Object's SQLite database to a point within the last 30 days. This restores the entire database, including tasks, attachments, sessions and notification state. Pause changes while you restore and verify the data. Point-in-time recovery is available on deployed Workers. See [Cloudflare's SQLite recovery documentation](https://developers.cloudflare.com/durable-objects/api/sqlite-storage-api/#pitr-point-in-time-recovery-api).

Send `at` as a Unix timestamp in milliseconds. This example restores to about one minute ago. A newly created database may have no history for its first minutes. When Cloudflare rejects a time, `/admin` answers HTTP 400 with `{"error":"Cannot restore: …"}` and Cloudflare's reason.

```sh
curl -sS --json "{\"command\":\"restore\",\"at\":$(node -p 'Date.now() - 60000')}" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  https://pairlist.example.workers.dev/admin
```

Save the `undo` bookmark from the response `{"undo":"…"}`. The Durable Object shuts down about a second after the response and loads the restored database the next time it starts. Give it a moment to shut down, then wait for `/admin` to respond again before checking the data in the app. Send `{}` with the same authorization header to check readiness. Expect HTTP 400 with `{"error":"Invalid request"}`.

If you need to reverse the restore after checking the data, send the saved `undo` value as `bookmark`.

```sh
curl -sS --json '{"command":"restore","bookmark":"UNDO_BOOKMARK"}' \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  https://pairlist.example.workers.dev/admin
```

Wait for the restart and verify the data again. The reversal also returns an `undo` bookmark for the state it replaced.

### Update a Cloudflare deployment

If you deployed with the button, merge the new Pairlist version from `https://github.com/matthacksteiner/pairlist` into the copy in your GitHub account and push it. Workers Builds then deploys the new version. Keep the Worker name in `wrangler.jsonc` as it is, so the deployment continues to use its existing database.

If you deployed from a clone, run `git pull`, `pnpm install --frozen-lockfile` and `pnpm exec wrangler deploy` from that checkout. Keep the Worker name and account the same so the deployment continues to use its existing database. Wrangler keeps the deployed `ADMIN_TOKEN` secret.

## Local verification and runtime upgrades

Run `bash ops/smoke.sh` on a Docker development machine. It uses unique project names, internal networking, synthetic data and separate volumes. It never starts the proxy. CI additionally checks the shell syntax of the ops scripts and runs `nginx -t` on `ops/nginx.conf.example`. The test waits for an automatic backup, adds a probe, takes manual and upgrade backups, checks retention of two, drops the source probe, restores to another project, checks overwrite refusal, waits for app health and reads the recovered probe. Cleanup removes both temporary projects and their volumes.

Docker and the primary CI job pin Node 24.24.0. Because node:sqlite may change, CI also runs the application tests and isolated recovery exercise with the latest Node 24 patch in a disposable checkout. Before changing the pin, update Dockerfile and the workflow together, rerun both jobs and rehearse migrations against a sanitized prior-version fixture. The synthetic restore test alone cannot establish compatibility with every historical database.
