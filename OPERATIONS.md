# Pairlist operations

Run commands from the project root on a trusted Linux Docker host with Bash and Docker Compose supporting `up --wait`. The examples use project `pairlist` and hostname `tasks.example.org`. Substitute the actual values. The scripts explicitly use `compose.yaml` and skip `.env` files. Set non-default backup options in the invoking environment on every deployment. Use a single deployment operator at a time.

## Deployment

Keep an encrypted off-host copy of the previous data and release. Ensure adequate free disk space, DNS pointing to the VPS, ports 80 and 443 available to Caddy and outbound access for certificates and notifications. Only Caddy publishes ports. Use the complete release including ops/, public/, service.js and the pnpm lockfile.

If the host already runs an HTTPS proxy on ports 80 and 443, prefix both deploy commands with `PROXY=host`. The script then skips Caddy and publishes the app on `127.0.0.1:3847` (`APP_PORT` changes the host port). Point your proxy there and let it overwrite `X-Forwarded-For` with the client address.

For a first installation, run `bash ops/deploy.sh init pairlist tasks.example.org`.

Optional automatic deploys: after the checks pass on `main`, the `deploy` job in `.github/workflows/check.yml` pipes a `git archive` over SSH to the host. There, `ops/ship.sh` (installed as root-owned `/usr/local/bin/pairlist-deploy`) replaces the code and runs the upgrade. The deploy key in `authorized_keys` carries `restrict,command="sudo -n /usr/local/bin/pairlist-deploy"`, and a sudoers rule allows exactly that command without arguments. The job needs the secrets `DEPLOY_SSH_KEY`, `DEPLOY_HOST` and `DEPLOY_KNOWN_HOSTS`. After changing `ops/ship.sh`, copy it to the host again. Init refuses existing containers or the default tasks volume. For an existing running deployment, confirm the original project name with `docker compose ls` and run the following in a maintenance window.

```sh
bash ops/deploy.sh upgrade pairlist tasks.example.org
```

The upgrade verifies the running app's project volume and domain, builds both images, then takes a verified online snapshot before replacing containers. Pause user activity during upgrades because writes after the snapshot are outside its recovery point. A failed preflight or backup stops the upgrade. If a health check fails after replacement, inspect service status and logs before retrying or recovering. Use the matching prior release and a pre-upgrade snapshot if recovery requires a database downgrade.

Check service status and the public endpoint separately. Compose readiness does not establish DNS or certificate success.

```sh
env DOMAIN=tasks.example.org docker compose --env-file /dev/null -p pairlist -f compose.yaml ps
curl --fail --silent --show-error --output /dev/null https://tasks.example.org/
```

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

## Local verification and runtime upgrades

Run `bash ops/smoke.sh` on a Docker development machine. It uses unique project names, internal networking, synthetic data and separate volumes. It never starts the proxy. The test waits for an automatic backup, adds a probe, takes manual and upgrade backups, checks retention of two, drops the source probe, restores to another project, checks overwrite refusal, waits for app health and reads the recovered probe. Cleanup removes both temporary projects and their volumes.

Docker and the primary CI job pin Node 24.24.0. Because node:sqlite may change, CI also runs the application tests and isolated recovery exercise with the latest Node 24 patch in a disposable checkout. Before changing the pin, update Dockerfile and the workflow together, rerun both jobs and rehearse migrations against a sanitized prior-version fixture. The synthetic restore test alone cannot establish compatibility with every historical database.
