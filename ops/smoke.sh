#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
project="pairlistcheck$(date +%s)$$"
export DOMAIN=isolated.invalid BACKUP_HOURS=24 BACKUP_KEEP=2 SOURCE_VOLUME="${project}_backups"
dc() { docker compose --env-file /dev/null -p "$project" -f compose.yaml -f ops/smoke.yaml "$@"; }
recovery() {
  docker compose --env-file /dev/null -p "${project}restore" -f compose.yaml -f ops/smoke.yaml -f ops/recover.yaml "$@"
}
cleanup() {
  local result=$?
  recovery down -v --rmi local >/dev/null 2>&1 || result=1
  dc down -v --rmi local >/dev/null 2>&1 || result=1
  if ((result)); then echo "Check test and cleanup of $project and ${project}restore" >&2; fi
  exit "$result"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
dc build app backup
dc up -d --wait --wait-timeout 120 app backup
dc exec -T app node -e '
const db = new (require("node:sqlite").DatabaseSync)("/data/pair.db");
db.exec("CREATE TABLE restore_probe(value INTEGER); INSERT INTO restore_probe VALUES(42)")'
dc exec -T backup node ops/backup.mjs once
bash ops/deploy.sh smoke-upgrade "$project" "$DOMAIN"
dc exec -T backup node -e '
const fs = require("node:fs");
const snapshots = fs.readdirSync("/backups").filter(name => name.endsWith(".db"));
if(snapshots.length !== 2) process.exit(1);
for (const name of snapshots) fs.chmodSync("/backups/" + name, 0o400)'
dc exec -T app node -e '
new (require("node:sqlite").DatabaseSync)("/data/pair.db").exec("DROP TABLE restore_probe")'
recovery build app recover
recovery run --rm --no-deps -T recover
if recovery run --rm --no-deps -T recover 2>/dev/null; then
  echo "Overwrite guard failed" >&2
  exit 1
fi
recovery up -d --wait --wait-timeout 120 app
recovery exec -T app node -e '
const db = new (require("node:sqlite").DatabaseSync)("/data/pair.db",{readOnly:true});
if(db.prepare("SELECT value FROM restore_probe").get()?.value !== 42) process.exit(1);
if((require("node:fs").statSync("/data/pair.db").mode & 0o777) !== 0o600) process.exit(1)'
echo "Isolated backup, retention, overwrite guard and restored app passed"
