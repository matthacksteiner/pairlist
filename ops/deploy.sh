#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
fail() { echo "$1" >&2; exit 1; }
command -v docker >/dev/null || fail 'Docker is not installed or not in PATH.'
docker compose version >/dev/null 2>&1 || fail 'Docker Compose v2 (docker compose) is required.'
mode=${1:-}
project=${2:-}
export DOMAIN=${3:-}
[[ $# == 3 && $project =~ ^[a-z0-9][a-z0-9_-]*$ ]] || fail 'Usage: bash ops/deploy.sh init|upgrade PROJECT DOMAIN'
[[ $DOMAIN =~ ^([a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?\.)+[a-zA-Z]{2,63}$ ]] || fail 'Expected a DNS hostname'
# Optional settings come from the environment, never from .env (see --env-file below).
[[ ${APP_PORT:-3847} =~ ^[0-9]{2,5}$ ]] || fail 'APP_PORT must be a port number.'
files=(-f compose.yaml)
services=(app backup proxy)
if [[ ${PROXY:-caddy} == host ]]; then
  files+=(-f ops/host-proxy.yaml)
  services=(app backup)
fi
[[ ${PROXY:-caddy} == host || ${PROXY:-caddy} == caddy ]] || fail 'PROXY must be unset, caddy or host.'
if [[ $mode == smoke-upgrade ]]; then
  [[ $project =~ ^pairlistcheck[0-9]+$ && $DOMAIN == isolated.invalid ]] || fail 'Invalid isolated test target'
  files+=(-f ops/smoke.yaml)
  services=(app backup)
  mode=upgrade
fi
dc() { docker compose --env-file /dev/null -p "$project" "${files[@]}" "$@"; }
dc config --quiet
case $mode in
  init)
    [[ -z $(dc ps -aq) ]] || fail 'Existing project. Use upgrade.'
    if docker volume inspect "${project}_tasks" >/dev/null 2>&1; then fail 'Existing tasks volume. Refusing init.'; fi
    ;;
  upgrade)
    app=$(dc ps -q app)
    [[ -n $app ]] || fail 'Expected running app. Check project name.'
    volume=$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/data"}}{{.Name}}{{end}}{{end}}' "$app")
    [[ $volume == "${project}_tasks" ]] || fail 'Unexpected data volume. Aborting.'
    dc exec -T app node -e 'if(process.env.CONTACT !== process.argv[1]) process.exit(1)' "https://$DOMAIN" || fail 'Domain mismatch.'
    ;;
  *) fail 'Choose init or upgrade.' ;;
esac
dc build app backup
if [[ $mode == upgrade ]]; then
  dc run --rm --no-deps -T backup node ops/backup.mjs once
fi
dc up -d --no-build --wait --wait-timeout 180 "${services[@]}"
dc exec -T backup node ops/backup.mjs health
echo "Compose services ready for $project"
