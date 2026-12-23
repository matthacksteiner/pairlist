#!/usr/bin/env bash
# Prints the update.json of a signed release APK. The app reads it to find out about a new version, see shared/Update.kt.
# Usage: mobile/update-json.sh <signed.apk> <download address of the APK>
set -euo pipefail
die() { echo "update-json.sh: $*" >&2; exit 1; }
[[ $# == 2 && -f "$1" ]] || die "usage: update-json.sh <signed.apk> <download address>"
apk="$1"
address="$2"
here="$(cd "$(dirname "$0")" && pwd)"
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/36.0.0"
badging="$("$tools/aapt2" dump badging "$apk")"
signing="$("$tools/apksigner" verify --print-certs "$apk")"
first() { sed -nE "s/$1/\\1/p" | head -n 1; }
build="$(first "^package:.* versionCode='([0-9]+)'.*" <<<"$badging")"
name="$(first "^package:.* versionName='([^']*)'.*" <<<"$badging")"
min_sdk="$(grep -m 1 -E '^(minSdkVersion|sdkVersion):' <<<"$badging" | tr -dc 0-9 || true)"
certificate="$(first ".*certificate SHA-256 digest: ([0-9a-f]{64})$" <<<"$signing")"
protocol="$(first "^const val PROTOCOL = ([0-9]+)$" <"$here/shared/src/commonMain/kotlin/app/pairlist/shared/Version.kt")"
[[ -n "$build" && -n "$min_sdk" && -n "$certificate" && -n "$protocol" ]] || die "could not read build, minSdk, certificate or protocol of $apk"
jq -n \
  --argjson build "$build" --arg name "$name" --arg apk "$address" \
  --argjson size "$(wc -c <"$apk" | tr -d ' ')" --arg sha256 "$(shasum -a 256 "$apk" | cut -d ' ' -f 1)" \
  --arg certificate "$certificate" --argjson minSdk "$min_sdk" --argjson protocol "$protocol" \
  --slurpfile notes "$here/androidApp/src/main/assets/release-notes.json" \
  '{$build, $name, $apk, $size, $sha256, $certificate, $minSdk, $protocol, notes: $notes[0]}'
