#!/usr/bin/env bash
# Server-side deploy hook for GitHub Actions. Installed as /usr/local/bin/pairlist-deploy
# and run via sudo as the forced command of the deploy key. Reads a git archive (tar.gz)
# of the release from stdin, replaces the code in TARGET and upgrades the running stack.
#
# sudo starts it with an empty environment, so the settings come from a root-owned
# config file (shell syntax, one VAR=value per line):
#   /etc/pairlist-deploy.env
#     DOMAIN=tasks.example.org   # required
#     PROJECT=pairlist           # optional, default pairlist
#     TARGET=/opt/pairlist       # optional, default /opt/pairlist
#     BACKUP_KEEP=14             # optional, passed on to ops/deploy.sh
#     BACKUP_HOURS=24            # optional, passed on to ops/deploy.sh
#     APP_PORT=3847              # optional, passed on to ops/deploy.sh
#     UPDATE_URL=                # optional, empty turns off the hint about new versions
# The deploy always uses the host proxy variant (PROXY=host, see ops/nginx.conf.example).
set -euo pipefail

fail() { echo "$1" >&2; exit 1; }

config=${PAIRLIST_DEPLOY_CONFIG:-/etc/pairlist-deploy.env}
if [[ -e $config ]]; then
  # The file is sourced as root: refuse it unless only root can change it.
  mode=$(stat -c '%a' "$config")
  [[ $(stat -c '%u' "$config") == 0 ]] && (((8#$mode & 8#022) == 0)) ||
    fail "Refusing $config: it must be owned by root and not writable by group or others."
  set -a
  # shellcheck disable=SC1090
  . "$config"
  set +a
fi

target=${TARGET:-/opt/pairlist}
project=${PROJECT:-pairlist}
domain=${DOMAIN:-}
[[ -n $domain ]] || fail "DOMAIN is not set. Create $config containing DOMAIN=your.hostname (see docs/operations.md)."

exec 9>/run/lock/pairlist-deploy.lock
flock -n 9 || fail 'Another deploy is running'

bundle=$(mktemp -d)
trap 'rm -rf "$bundle"' EXIT
tar -xzf - --no-same-owner --no-same-permissions -C "$bundle"
# Only files whose path stays put, so the installed copy survives a change in the code layout.
for required in compose.yaml Dockerfile ops/deploy.sh; do
  [[ -f $bundle/$required ]] || fail "Archive is incomplete: $required is missing."
done

mkdir -p "$target"
# Keep a local .env (if any) out of the --delete sweep.
rsync -rlt --delete --exclude=/.env "$bundle/" "$target/"
cd "$target"
PROXY=host bash ops/deploy.sh upgrade "$project" "$domain"
docker image prune -f --filter "label=com.docker.compose.project=$project"
# GitHub shows this output in the log of the deploy job, which everyone can read in a public
# repository. So the domain stays out of it, also when curl fails: its own messages name the host.
curl --fail --silent --retry 5 --retry-delay 2 --retry-connrefused --output /dev/null "https://$domain/" || {
  code=$?
  echo "The site did not answer over HTTPS (curl exit code $code)." >&2
  exit "$code"
}
echo "Deployed $project"
