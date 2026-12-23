#!/usr/bin/env bash
set +x
set -euo pipefail
umask 077
die() { echo "android-release.sh: $*" >&2; exit 1; }
# The signing key lives in the macOS Keychain and ~/Library; nothing here works elsewhere.
[[ "$(uname -s)" == Darwin ]] || die "macOS only (uses the Keychain). On other systems build with ./gradlew in mobile/ and sign the APK yourself, see docs/android.md."
publish=false
case "${1:-}" in
  "") ;;
  --publish) publish=true ;;
  *) die "unknown option '$1'. Usage: ./android-release.sh [--publish]" ;;
esac
for tool in security openssl keytool; do
  command -v "$tool" >/dev/null || die "'$tool' not found. Install a JDK 21 (keytool) and the macOS command line tools."
done
cd "$(dirname "$0")/mobile"
# A published build must match a pushed commit on main, so its build number only grows and anyone can rebuild it.
if $publish; then
  command -v gh >/dev/null || die "'gh' not found. Install the GitHub CLI and run 'gh auth login'."
  gh auth status >/dev/null 2>&1 || die "the GitHub CLI is not signed in. Run 'gh auth login'."
  [[ "$(git branch --show-current)" == main ]] || die "publish from main."
  [[ -z "$(git status --porcelain -- .)" ]] || die "mobile/ has uncommitted changes. Commit them before publishing."
  git fetch --quiet --tags origin main
  [[ "$(git rev-parse HEAD)" == "$(git rev-parse origin/main)" ]] || die "main differs from origin/main. Push or pull first."
  code="$(git rev-list --count HEAD)"
  name="$(git log -1 --format=%cd --date=format:%Y.%m.%d) · $(git rev-parse --short HEAD)"
  tag="android-$code"
  command -v jq >/dev/null || die "'jq' not found. Install it to publish."
  if git rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
    die "release $tag exists already. Commit something new first."
  fi
  # What the app shows is every entry the installed version lacks, so only new ones make it tell its users about this release.
  list=androidApp/src/main/assets/release-notes.json
  previous="$(git describe --tags --abbrev=0 --match 'android-*' 2>/dev/null || true)"
  before="$([[ -n "$previous" ]] && git show "$previous:mobile/$list" 2>/dev/null || echo '[]')"
  news="$(jq -r --argjson before "$before" '([$before[].id] | max // 0) as $newest | .[] | select(.id > $newest) | "- " + .en' "$list")"
  if [[ -n "$news" ]]; then
    printf 'New for users since %s:\n%s\n' "${previous:-the beginning}" "$news"
  else
    echo "No new entry in mobile/$list: the app will not point its users to this release."
  fi
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$ANDROID_HOME/build-tools/36.0.0"
[[ -x "$tools/apksigner" && -x "$tools/zipalign" && -x "$tools/aapt2" ]] || die "Android Build Tools 36.0.0 not found in $tools. Install them or set ANDROID_HOME."
store="$HOME/Library/Application Support/Pairlist Signing"
key="$store/release.p12"
item=(-s Pairlist-APK -a app.pairlist.release)
mkdir -p build
out="$(mktemp -d "$PWD/build/dist.XXXXXXXX")"
./gradlew -PdistributionDir="$out/work" \
  :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug :androidApp:lintRelease
apk_dir="$out/work/outputs/apk"
[[ -f "$apk_dir/debug/androidApp-debug.apk" && -f "$apk_dir/release/androidApp-release-unsigned.apk" ]] || {
  echo "Expected debug and unsigned release APKs in $apk_dir" >&2
  exit 1
}
(
 if [[ ! -e "$store" ]]; then
   if security find-generic-password "${item[@]}" >/dev/null 2>&1; then
     echo "Keychain entry already exists. Restore the original signing directory." >&2
     exit 1
   fi
   mkdir -m 700 "$store"
   pass="$(openssl rand -hex 32)"
   printf 'add-generic-password -s Pairlist-APK -a app.pairlist.release -w %s\n' "$pass" | security -i >/dev/null 2>&1
   [[ "$(security find-generic-password "${item[@]}" -w)" == "$pass" ]] || exit 1
   PAIR_STORE="$pass" keytool -genkeypair -alias pairlist -dname "CN=Pairlist" \
      -keystore "$key" -storetype PKCS12 -keyalg RSA -keysize 4096 -validity 15000 \
      -storepass:env PAIR_STORE -keypass:env PAIR_STORE
 fi
 [[ -f "$key" ]] || { echo "Missing keystore. Restore original before signing." >&2; exit 1; }
 security find-generic-password "${item[@]}" -w | "$tools/apksigner" sign \
   --ks "$key" --ks-key-alias pairlist --ks-pass stdin --out "$out/Pairlist-release.apk" \
   "$apk_dir/release/androidApp-release-unsigned.apk"
)
cp -n "$apk_dir/debug/androidApp-debug.apk" "$out/Pairlist-debug.apk"
for apk in "$out"/*.apk; do
 "$tools/apksigner" verify --verbose "$apk"
 "$tools/zipalign" -c 4 "$apk"
 echo "$apk"
done
if $publish; then
  asset="$out/Pairlist-$code.apk"
  cp "$out/Pairlist-release.apk" "$asset"
  notes="$out/notes.md"
  printf 'Install `Pairlist-%s.apk` on Android 8 or later. It updates earlier releases in place.\n' "$code" >"$notes"
  printf '\n%s\n' "${news:-Small fixes and improvements.}" >>"$notes"
  repo="$(gh repo view --json url --jq .url)"
  "$PWD/update-json.sh" "$asset" "$repo/releases/download/$tag/$(basename "$asset")" >"$out/update.json"
  # gh publishes the release once both files are there. The app reads update.json from the latest one.
  gh release create "$tag" "$asset" "$out/update.json" --latest --target "$(git rev-parse HEAD)" \
    --title "Pairlist for Android $name" --notes-file "$notes"
fi
