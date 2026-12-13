# Pairlist Android 1.2.0

## Builds for this handoff

- `android/build/dist.0lNBcI3m/Pairlist-debug.apk` uses `app.pairlist` and the existing debug certificate. Version code 4 updates the original debug build if that certificate matches the device.
- `android/build/dist.0lNBcI3m/Pairlist-release.apk` uses `app.pairlist.release`. It installs alongside debug and starts with its own server, cookies and permissions. Sign in separately. Enabling reminders in both copies can produce duplicate notifications.

Neither variant was installed. Keep the existing app and its data. The older APK under build/outputs was left intact. Both new APKs passed apksigner verification, zipalign checks and Android lint (six warnings per variant, no errors). Checked the packaged components, loopback network policy, previous debug certificate and release certificate across two builds. Device behavior still needs testing.

## Building and signing

On this Mac run `./android-release.sh` from the repository root with JDK 21, SDK 36 and Build Tools 36.0.0. Each run creates a new android/build/dist.* directory and prints both verified APK paths. Gradle clean removes build outputs, so archive distributed APKs separately. Increment versionCode before publishing an update.

The first run creates a 4096-bit RSA key with a 15,000-day certificate in an encrypted PKCS#12 store under the user's Library/Application Support/Pairlist Signing directory. The random password is held by macOS Keychain under Pairlist-APK. Later runs reuse both and fail if either is missing. Signing happens after Gradle. Do not enable shell tracing or log environment variables. Protect encrypted backups of both the keystore and login keychain. Restore both before rebuilding on another machine. Losing the key prevents in-place release updates.

## Web integration

Only use your own trusted Pairlist origin and trusted page scripts. The WebView bridge is available to frames, so avoid embedding third-party content. Use HTTPS in production. For USB testing run `adb reverse tcp:3847 tcp:3847` with the device connected and select `http://127.0.0.1:3847` in either variant. The reverse mapping requires a connected host and may need re-establishing after reconnecting.

- Call `window.PairAndroid.live(true)` from a user action while the app is visible. Android 13+ requests notification permission if needed. Read `isLive()` when returning to the UI to check the saved preference. Permission requests are asynchronous. The preference does not guarantee current network connectivity. Call `live(false)` or use Stop in the ongoing notification to disable it.
- `sync(json)` continues to accept the mobile alarm and notice array. On logout clear the session cookie and call `sync("[]")`. Server changes, missing sessions and HTTP 401 clear the widget and alarm schedule and disable Live.
- Single file input opens the system document picker. Select an openable document with known length up to 5 MiB. The server must also validate the upload. Call `saveFile(name,base64)` from a download action with standard Base64 and no data URL prefix. The system asks where to create a new file, with a sanitized suggested filename. Only one picker is active at a time. Cancel or process death discards pending data. No broad storage permission is requested.

## Delivery and device checks

Live uses a user-enabled specialUse foreground service for self-hosted alerts. Google Play distribution would require a review of this use case. No Firebase credentials are needed. Native requests send only the current WebView pair cookie to the configured origin, with redirects disabled. The cursor stays in memory. POST /api wait returns a cursor on change or after about 25 seconds. Allow at least 40 seconds through the proxy. The service then fetches mobile and, when installed, widget. Failures back off to a minute.

Android may suspend delivery in Doze, on restricted networks, after force-stop or under Samsung battery management. Live uses additional power and mobile data. Reopen after reboot to resume Live. Persisted network jobs request a 15-minute interval independently. Boot restores cached alarms. Allow exact alarms for precise timing. The widget shows the first four returned tasks and their due dates on the home screen, visible to anyone with access to it. Tap to open Pairlist. Offline content can be stale.

Before relying on delivery, add the widget, enable alerts and Live, then background the app. Assign a task from another account and check the alert and widget without reopening. Check a timed reminder, reconnect after airplane mode, stop Live, and verify logout clears the widget. Test picker cancellation, a 5 MiB round trip and rejection above the limit.
