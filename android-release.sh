#!/usr/bin/env bash
set +x
set -euo pipefail
umask 077
die() { echo "android-release.sh: $*" >&2; exit 1; }
# The signing key lives in the macOS Keychain and ~/Library; nothing here works elsewhere.
[[ "$(uname -s)" == Darwin ]] || die "macOS only (uses the Keychain). On other systems build with ./gradlew in mobile/ and sign the APK yourself, see docs/android.md."
for tool in security openssl keytool; do
  command -v "$tool" >/dev/null || die "'$tool' not found. Install a JDK 21 (keytool) and the macOS command line tools."
done
cd "$(dirname "$0")/mobile"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$ANDROID_HOME/build-tools/36.0.0"
[[ -x "$tools/apksigner" && -x "$tools/zipalign" ]] || die "Android Build Tools 36.0.0 not found in $tools. Install them or set ANDROID_HOME."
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
