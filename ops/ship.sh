#!/usr/bin/env bash
# Server-side deploy hook for GitHub Actions. Installed as /usr/local/bin/pairlist-deploy
# and run via sudo as the forced command of the deploy key. Reads a git archive (tar.gz)
# of the release from stdin, replaces the code in TARGET and upgrades the running stack.
set -euo pipefail

target=${TARGET:-/opt/pairlist}
project=${PROJECT:-pairlist}
domain=${DOMAIN:-pairlist.matthiashacksteiner.net}

exec 9>/run/lock/pairlist-deploy.lock
flock -n 9 || { echo 'Another deploy is running' >&2; exit 1; }

bundle=$(mktemp -d)
trap 'rm -rf "$bundle"' EXIT
tar -xzf - -C "$bundle"
test -f "$bundle/compose.yaml" && test -f "$bundle/ops/deploy.sh" && test -f "$bundle/server.js"

rsync -rlt --delete "$bundle/" "$target/"
cd "$target"
PROXY=host bash ops/deploy.sh upgrade "$project" "$domain"
docker image prune -f --filter "label=com.docker.compose.project=$project"
curl --fail --silent --show-error --output /dev/null "https://$domain/"
echo "Deployed $project to https://$domain/"
