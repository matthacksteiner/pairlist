# Pairlist

Self-hosted tasks for two. Node 24, SQLite, plain browser JavaScript and a native Android app built with Kotlin and Jetpack Compose. The same server supplies both interfaces. Use the same HTTPS address on all devices.

## Features

- **Offline mode** with automatic re-sync, a UUID-keyed write queue and conflict detection.
- **Instant Android push** via a foreground "Live" service, native alarms and two home-screen widgets (a task list and an add button).
- **Comments and file attachments** on shared tasks (up to 5 MiB, stored in SQLite).
- **Calendar view**, **filters**, **favourite projects**, **dark mode**, **drag-to-reorder**, and an **activity history**.
- A **project menu** behind the three dots next to each project (or a right click in the browser): add a project above or below, edit, favourite, share, copy the link, show its activity, delete. The same dots at the top of an open project also add sections.
- Recurring tasks anchored to the original day across DST; German and English quick-input parsing.
- **Seven themes** with their own colors and font (Lemon, Lime, Neon, Amethyst, Brass, Lagoon, Coral), each in light and dark. Pick one in the account menu; the choice stays on the device.
- **Todoist's keyboard shortcuts** in the browser: press `?` for the overview, or open it from the account menu. They act on the focused task, otherwise on the one under the mouse. `Z` undoes the last steps, except deleting.
- **A menu on every task** with date, priority, reminder, move, duplicate, copy and delete: right-click it, use its three dots or press `.`. On selected tasks it changes all of them. On Android a tap opens the task as a sheet from below, with the menu behind its three dots.
- Web push for browsers; a two-person permission model (shared projects, private inbox).
- One-command Docker/Compose deploy behind Caddy, online backups and a verified recovery flow.

## Import from Todoist

Open your account menu while online and select **Import from Todoist**. Choose a Todoist backup ZIP or one or more UTF-8 project CSVs. Preview sends the files to your own Pairlist server without saving the archive or creating projects. The limits per import are 5 MiB uploaded, 100 CSVs, 8 MiB unpacked and 15,000 rows.

- Select projects, review dates and rename any conflicting projects. Each selection creates a new private project, including a nonempty Todoist Inbox. To share, enter a registered partner’s username under **Project & sharing**. Map assignees to yourself or your partner there. Unmapped names stay in notes.
- Sections, nested tasks, descriptions, priorities and inline labels are supported. Recognized dates are filled in. Enter the next occurrence to activate a supported recurrence. Unresolved schedules, reminders and task comments stay in notes. No alarms are scheduled. Project comments appear in project settings. Attachment files are not copied.
- The import is atomic. Pairlist detects repeats by Todoist project ID in backup filenames or by project name and CSV contents. The confirmation dialog lets you undo the entire batch for 15 minutes while the projects remain unchanged.

## Deploy on a VPS

1. Point a DNS record such as tasks.example.org at the VPS. Allow TCP ports 80 and 443 and make sure they are free. Install Docker Engine with Compose. Copy the contents of the source archive onto the VPS and open its directory.
2. Run the following, replacing the example hostname. The .env file contains only the public hostname. Caddy manages TLS. If you already run a proxy, omit the proxy service and publish the app on 127.0.0.1:3847:3847 behind your existing HTTPS proxy.

```sh
printf 'DOMAIN=tasks.example.org\n' > .env
docker compose up -d --build
docker compose exec -T app node server.js invite
```

3. Use the one-time invitation code privately within 24 hours. Open your HTTPS site, select **Have an invitation? Create account**, then choose your username and a unique password of at least 10 characters. Save your credentials in a password manager. There is no email reset.
4. Select your username in the sidebar (on phones under **Browse**) and choose **Invite partner**. Send her the site address and the new code privately. Only the first account can generate codes in the UI. The server command can issue another if needed.
5. Create a project using **New** beside Projects. Open the project, choose **Share**, and enter her exact username. Either person can add, edit, complete, move and delete tasks. **Manage** lets the owner revoke access by clearing the username. An inbox is private. A shared project has one partner at a time. Moving a task into your inbox removes it from the shared list.

## Android and reminders

Use Android 8 or later. **Before upgrading from the WebView app, open it online and let all pending changes sync.** The new app can reuse your server and session on an in-place update. It cannot import unsent edits from browser storage. Enter the full HTTPS origin without a path. Use **Change server** on the sign-in screen or under your username to switch servers. Local and VPS accounts are separate.

On each device open your account and select **Enable reminders**. Allow notifications and, on Android, alarms and reminders for precise timing. A due date controls Today and Upcoming. Set **Remind at** separately for a one-time notification. Both people receive unassigned shared reminders. Assigned reminders go to the assignee. Reminder timestamps follow the device time zone. Due dates are calendar dates.

- Android schedules alarms locally and refreshes the list on boot from the last saved schedule. While open it waits for server changes using long polling. WorkManager requests background sync every 15 minutes. Battery saving, connectivity and Android scheduling can delay it. Open the app after urgent changes. A previously scheduled alarm can still fire before a cancellation syncs.
- Web push requires HTTPS or localhost and a supported browser with permission. The server checks every ten seconds and attempts delivery once. Push delivery relies on the browser provider. Reminders are best effort. Editing tasks requires a connection.
- Build from `mobile/` with JDK 21, Android SDK 36 and `./gradlew :androidApp:assembleDev`. Install `androidApp/build/outputs/apk/dev/androidApp-dev.apk` for testing alongside your current app. See [Android builds, migration and checks](ANDROID.md) for debug upgrades and signed releases.

## Maintenance

Keep the same Compose project directory name. Data and push keys live in the tasks volume. Back up the entire volume privately, including SQLite sidecar files. For a consistent snapshot, stop writes first.

```sh
docker compose stop app
docker compose run --rm --no-deps -T app tar -C /data -czf - . > pairlist-backup.tar.gz
docker compose start app
```

Protect backups with encryption. Restore into an empty tasks volume with the app stopped using `docker compose run --rm --no-deps -T app tar -C /data -xzf - < pairlist-backup.tar.gz`. Never use down -v unless intentionally deleting all data. Update with `docker compose up -d --build` after backing up.

## Local development on this Mac

Use Node 24 and pnpm. Run `pnpm install --frozen-lockfile`, then `pnpm dev` if the server is not already running. In another terminal run `node server.js invite | pbcopy` to copy a private signup code. Open [Pairlist locally](http://127.0.0.1:3847/). For the Galaxy on USB run `adb reverse tcp:3847 tcp:3847` and enter the same URL. This forwarding lasts only while connected. Run `pnpm test` for the two-account integration test.

## Pairlist 1.1 • Schnelleingabe

Die Sprache wählst du bei der Anmeldung oder im Kontomenü. Die Eingabe versteht Deutsch und Englisch unabhängig von der Oberfläche. Die Vorschau zeigt erkannte Angaben. Über „Als reinen Titel übernehmen“ bleibt der Wortlaut unverändert.

- `morgen 8uhr Tee aufstellen p1 #Haushalt /Küche @früh`
- `jeden Montag um 9 Uhr Besprechung p2`
- `jeden letzten Freitag im Monat Abrechnung`
- `alle 3 Tage Pflanzen gießen` behält den geplanten Rhythmus.
- `jeden! 3 Tage Pflanzen gießen` zählt ab dem Abhaken.
- `jeden Werktag um 7:30 Uhr Tasche packen` gilt montags bis freitags, ohne Feiertagskalender.
- `every Monday at 9am Review notes p3 @work`

Erkannte Teile werden beim Tippen farbig hinterlegt. Nach #, / und @ erscheint eine Liste mit Projekten, Abschnitten oder Etiketten, die du antippst oder mit Pfeiltasten und Enter auswählst. `#Eingang` legt die Aufgabe in den Eingang. Die Erkennung arbeitet regelbasiert. Datumsangaben wie 31.12.2027 und 2027-12-31 funktionieren ebenfalls. Eine erkannte Uhrzeit setzt eine Erinnerung. Wähle ein vorhandenes Projekt mit #. Mit / wählst du einen vorhandenen Abschnitt im gewählten Projekt aus. Neue Abschnitte legst du über das Feld „Abschnitt“ an. Unbekannte Angaben wie #123 oder /milk bleiben im Titel. Die Suche findet @Etiketten. P1 ist die höchste, P4 die niedrigste Priorität.

Beim Abhaken einer Serie bleibt der erledigte Termin im Verlauf und die nächste zukünftige Fälligkeit wird berechnet. Verpasste Termine werden übersprungen. Wiederholungen enden, wenn du „Keine“ auswählst. Über „Unteraufgabe hinzufügen“ kannst du beliebig weiter unterteilen. Unteraufgaben erben Projekt und Abschnitt. Verschiebe oder löse Unteraufgaben vor dem Löschen der übergeordneten Aufgabe.

Wenn du eine Aufgabe der anderen Person zuweist, erscheint sie in deren Benachrichtigungen. Aktiviere Benachrichtigungen pro Gerät. Web Push wird direkt angestoßen. Android nutzt lokal geplante Erinnerungen und zeigt neue Zuweisungen bei der nächsten Synchronisierung an. Bei geschlossener App kann sich das durch die Android-Energiesparfunktionen verzögern. Für minutengenaue Android-Erinnerungen erlaube auch Alarme und Erinnerungen.

Für Updates zuerst die Daten sichern. Der Server erweitert das bestehende Datenbankschema automatisch. Aktualisiere den Server vor der Android-App.

## 1.1.1 • Betrieb

Für den lokalen HTTP-Test auf 127.0.0.1 verwende `pnpm dev`. Für HTTPS verwende Compose oder `pnpm start`. Der Server setzt standardmäßig sichere Cookies. Nur die lokale Entwicklung auf der Loopback-Adresse erlaubt die Ausnahme INSECURE=1. TRUST_PROXY=1 ist für den isolierten App-Container hinter Caddy vorgesehen. Aktiviere es nur, wenn der Server ausschließlich über den vertrauenswürdigen Proxy erreichbar ist und dieser die Client-IP als letzten Eintrag in X-Forwarded-For setzt.

Bestehende Passwörter funktionieren weiter. Der Server aktualisiert ihre Hashes bei erfolgreicher Anmeldung. Bis zu zwei Berechnungen laufen gleichzeitig, jede benötigt etwa 128 MiB zusätzlich. Plane für einen kleinen VPS mit Pairlist 1 GiB RAM ein. Eine dritte gleichzeitige Anmeldung kann während der beiden laufenden Berechnungen vorübergehend HTTP 429 erhalten. Nach drei Fehlversuchen pro Konto oder 30 pro IP greift eine Begrenzung für das laufende Minutenfenster. `pnpm run check` prüft Formatierung und Tests.

Der HTTP-Test über die LAN-IP funktioniert auch mit INSECURE=1 nicht. Nutze auf dem Smartphone HTTPS oder die oben beschriebene USB-Weiterleitung an 127.0.0.1. Die Proxy-Einstellung setzt genau einen vertrauenswürdigen Reverse Proxy voraus.

## Web-Push nach einer Unterbrechung

Pairlist prüft ein bereits aktiviertes Browser-Abo bei der Anmeldung, beim Öffnen, bei der Rückkehr zur Seite und nach einem Verbindungsabbruch. Das funktioniert auch ohne ein Ereignis des Service Workers. Nach Ablauf der Sitzung musst du dich dafür erneut anmelden. Eine ausdrückliche Abmeldung entfernt die lokale Aktivierung. Fehlt die Berechtigung, zeigt Pairlist einen Hinweis in der App. Erlaube Benachrichtigungen in den Browsereinstellungen und tippe auf den Hinweis. Während einer Unterbrechung verpasste Erinnerungen werden nicht nachträglich zugestellt.
