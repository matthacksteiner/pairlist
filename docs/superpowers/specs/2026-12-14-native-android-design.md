# Pairlist nativ für Android – Design

Stand: 14.12.2026 · Basis: `main` @ `553b106` plus die uncommitteten Todoist-Änderungen im Arbeitsbaum

## Warum

Die Android-App ist heute ein Java-Wrapper (`android/`, rund 590 Zeilen), der die Web-Oberfläche in einer `WebView` anzeigt und Alarme, Live-Service, Sync-Job und Widget nativ ergänzt. Matthias will die schnellste und nativste Variante, so wie Alpenwetter (`~/Sites/alpenwetter/android`): Kotlin und Jetpack Compose. Eine iOS-App soll später möglich sein, ist aber noch kein Ziel. Deshalb wird die Logik so geschnitten, dass eine spätere SwiftUI-App sie wiederverwenden kann. Todoist macht es genauso: nativ pro Plattform, gemeinsame Logik über Kotlin Multiplatform.

## Ziele

- Komplette Funktionsgleichheit mit der heutigen Web-Oberfläche, nativ in Compose. Maßgeblich ist der Code, nicht die Beschreibung: `public/app.js`, `public/extras.js`, `public/input.js`, `public/offline.js`, `public/todoist.js`, `public/language.js`, `public/motion.js`.
- Alle nativen Funktionen der heutigen App bleiben erhalten: exakte Erinnerungen mit Wiederherstellung nach Neustart, Live-Long-Poll als Foreground-Service mit Stopp-Aktion, Hintergrund-Sync alle 15 Minuten, Homescreen-Widget, Datei-Upload und -Download bis 5 MiB, Serverwahl.
- Die App aktualisiert die vorhandene Installation auf dem Galaxy A52, und Matthias bleibt dabei angemeldet (siehe „Umstieg“).
- Sie fühlt sich spürbar schneller an als die WebView: Start ohne weißen Blitz, Liste sofort aus dem lokalen Snapshot, Abhaken ohne Wartezeit.

## Nicht-Ziele

- Keine iOS-App, kein iOS-Target in Gradle. Nur die Modulgrenze wird so gezogen, dass es später passt.
- Keine Änderung an der Web-Oberfläche. Die `window.PairAndroid`-Aufrufe in `public/app.js` bleiben stehen und laufen im Browser ins Leere wie bisher.
- Keine Änderung an Server-API oder Datenmodell. Die App nutzt `POST /api` genau so, wie es der Web-Client tut.
- Kein FCM, keine Play-Store-Veröffentlichung, keine Wear-OS- oder Tablet-Sonderlayouts.

## Anti-Ziele (wäre ein Misserfolg, auch wenn es läuft)

- Erinnerungen gehen verloren oder kommen doppelt.
- Offline-Änderungen gehen verloren oder werden doppelt angelegt.
- Nach dem Update ist Matthias abgemeldet oder muss den Server neu eingeben.
- Die App wirkt langsamer oder zuckt beim Hintergrund-Refresh. Wie im Redesign gilt: keine Bewegung bei Polling oder Partneränderungen.
- Optik weicht vom Redesign ab (Outfit, Nachtblau, Gelb nur als Fläche).

## Vorgehen (Approaches)

Betrachtet wurden drei Wege:

- **A: Reine Android-App wie Alpenwetter.** Ein Modul, am schnellsten aufgesetzt. Für iOS müssten Offline-Logik und Parser später herausgelöst werden.
- **B: Kotlin Multiplatform vorbereitet, vorerst nur Android.** Logik in `shared`, Compose-UI in `androidApp`. Etwas mehr Gradle-Aufwand, dafür muss iOS später nur die Oberfläche bauen. **Gewählt von Matthias.**
- **C: Compose Multiplatform.** Auch die UI wäre geteilt, auf iOS dann aber nicht nativ. Passt nicht zum Ziel „so nativ wie möglich“.

Die Web-Version auf Astro umzustellen wurde besprochen und verworfen: Pairlist ist durchgehend interaktiv, Astro brächte nur einen Build-Schritt dazu.

## Aufbau

### Verzeichnis und Module

Neues Gradle-Projekt unter `mobile/` (später kommt `mobile/iosApp/` dazu):

- `mobile/shared/`: Kotlin Multiplatform mit Plugin `com.android.kotlin.multiplatform.library` und dem `android {}`-Block (AGP ≥ 8.12; `androidLibrary {}` ist veraltet). Nur Android-Target. Enthält ausschließlich plattformneutralen Code in `commonMain`, plus `androidMain` nur wo unvermeidbar.
- `mobile/androidApp/`: die App, Compose, alle Android-Komponenten.

`android/` wird gelöscht, sobald die neue App auf dem Gerät läuft und die Prüfliste (unten) besteht. `android-release.sh` zeigt dann auf `mobile/`.

### Was in `shared` liegt

Alles, was eine spätere iOS-App genauso bräuchte, als reine Funktionen und Datenklassen:

- **Modelle** für alles, was `state`, `details`, `todoistPreview` usw. liefern, mit kotlinx.serialization (`ignoreUnknownKeys`, `coerceInputValues`). Felder und Typen wie in `server.js`/`service.js`.
- **API-Client** auf Ktor (Engine OkHttp auf Android): `POST {server}/api`, Header `X-Pairlist: 1`, bei `upload`/`todoistPreview`/`todoistImport` zusätzlich `X-Attachment: 1`, Redirects aus, Timeouts wie im Web-Client (20 s, `upload`/`download` ohne Timeout, `wait` 40 s Lesetimeout). Fehler als eine Exception mit HTTP-Status und Servermeldung. 5xx, 408, 425, 429 und Netzwerkfehler gelten als „offline/temporär“ wie in `public/offline.js`.
- **Cookie:** Der Client verwaltet nur das `pair`-Cookie. Gespeichert wird es über eine von der App gelieferte Funktion (lesen/schreiben/löschen), nicht in `shared` selbst.
- **Offline-Warteschlange:** Port von `public/offline.js` mit identischer Semantik (Queue nur für `save`/`toggle`/`delete`, `op`-UUID und `accountId` pro Eintrag, negative temporäre IDs mit Umschreiben nach dem Create, Versionsprüfung gegen die Vorschau, Konflikt hält die Queue an, `independentQueue`-Verwerfen, 89-Tage-Ablauf, 401/409-„Sign in again“-Behandlung, Vorschau = Basis + Queue). Persistenz über zwei von der App gelieferte Funktionen (`load(accountId)`/`save(accountId, json)`), Format: ein JSON-Dokument pro Konto wie im Web. Testorakel ist `offline.test.js`.
- **Schnelleingabe-Parser:** Port von `public/input.js` (`parseTask`) mit kotlinx-datetime, beide Sprachen gleichzeitig, inklusive aller Eigenheiten (Datum mit 12 Uhr gegen DST, Wochentag + vergangene Uhrzeit = +7 Tage, Werktage auf Montag schieben, Intervall vor einfachen Wiederholungen). Testorakel sind die Parser-Fälle in `features.test.js`.
- **Ansichtslogik:** Filter der neun Ansichten, Sortierung, Verschachtelung, Abschnitte, Zähler, Today-Fortschritt (`motion.js:58-69`), Text der Wiederholung, Erinnerungs-Payload (`mobile`-Format) – alles als reine Funktionen über dem State.
- **Fehlertexte:** Die englischen Servermeldungen bleiben Schlüssel; die Übersetzung liegt in der App (Android-Ressourcen), damit iOS später eigene Strings nutzen kann.

Wiederholungen berechnet weiter nur der Server (`recurrence.js`). Die App portiert das nicht.

### Was in `androidApp` liegt

- **Compose-Oberfläche**, eine Activity, `navigation-compose`, ein `AndroidViewModel` mit `mutableStateOf`-Zustand wie bei Alpenwetter.
- **Bildschirme:** Anmelden/Registrieren/Passwort zurücksetzen mit Serverwahl; Hauptansicht mit Seitenleiste als Drawer (Inbox, Heute, Demnächst, Kalender, Favoriten, Filter, Suche, Erledigt, Aktivität, Benachrichtigungen, Projekte); Aufgaben-Editor mit Schnelleingabe, Chips und Panels wie im Web-Dialog; Kommentare und Anhänge; Projekt-Dialog mit Teilen und Löschen; Konto (Sprache, Darstellung, Live, Wiederherstellungscode, Erinnerungen aktivieren, Todoist-Import, Partner einladen, Server wechseln, Abmelden); Todoist-Import-Ablauf in allen Schritten.
- **Umsortieren** per Drag-Griff wie im Web, nur in Inbox und Projekten, nur unter Geschwistern, nur online.
- **Persistenz:** Snapshot und Queue als JSON-Datei pro Konto im App-Speicher, atomar geschrieben (`.tmp` und umbenennen, wie Alpenwetters `Snapshot.kt`). Einstellungen (Server, Sprache, Darstellung, Live, Cookie) in DataStore Preferences. `allowBackup=false` bleibt.
- **Sprache:** Deutsch und Englisch als Android-Ressourcen, Per-App-Sprache über AppCompat wie bei Alpenwetter; Auswahl in Anmeldung und Konto.
- **Hintergrund:**
  - Erinnerungen: `AlarmManager` exakt mit Fallback, Neuplanung bei Boot und bei geänderter Alarm-Berechtigung, Hinweise auf neue Zuweisungen, „gesehen“-Liste pro Server – Verhalten wie `Reminder.java`.
  - Live: Foreground-Service `specialUse` mit `wait`-Long-Poll, Backoff 1–60 s, Stopp-Aktion – Verhalten wie `Live.java`.
  - Periodischer Sync alle 15 Minuten und einmaliger Sync nach Änderungen über WorkManager (ersetzt den `JobScheduler`).
  - Widget mit Glance, gleiche Daten wie heute (erste vier Einträge aus `widget`), gleiche Leer- und Abgemeldet-Texte.
- **Ein Besitzer für State und Queue (Entscheidung des Builders):** Ein prozessweites Objekt hält Snapshot und Queue und serialisiert jeden Lese-Schreib-Zyklus mit einem `Mutex`. ViewModel, WorkManager-Worker und Live-Service gehen alle durch dieses Objekt, nie direkt an Datei oder API. Anders als im Web sendet die App die Queue auch im Hintergrund: Worker und Live rufen dieselbe Refresh-Funktion auf (`state` holen, Queue abspielen, `state` erneut holen). Doppelte Anlage verhindert der Server über die `op`-Quittungen. Offline gemachte Änderungen gehen so raus, sobald wieder Netz da ist, auch bei geschlossener App.
- **Erinnerungen kommen aus der lokalen Vorschau (Entscheidung des Builders):** Die zu planenden Alarme und Hinweise berechnet die App aus Basis + Queue mit derselben Regel wie `app.js:486-505`, nicht aus der Server-Aktion `mobile`. So plant der Hintergrund keine Erinnerung für eine offline abgehakte Aufgabe neu. `mobile` wird nicht mehr gebraucht; `widget` wird weiter vom Server geholt.
- **Vordergrund-Aktualisierung:** Solange die App sichtbar ist, läuft eine `wait`-Schleife; ändert sich der Cursor, wird `state` neu geladen. Zusätzlich Refresh bei Rückkehr in den Vordergrund und nach jeder eigenen Änderung. Fällt `wait` aus, Rückfall auf 8-s-Polling wie im Web.
- **Dateien:** Storage Access Framework über Activity-Result-Verträge, 5 MiB-Grenze, Dateinamen-Bereinigung wie `Documents.java`.

### Optik

- Farben, Radien und Abstände aus `public/style.css` (das CSS gilt, wo es von der Redesign-Spec abweicht). Als Kotlin-Konstanten in einer Datei, mit Verweis auf `style.css` als Quelle. Kein Token-Generator.
- Schrift Outfit (variable TTF aus Google Fonts, OFL-Lizenz mitliefern).
- Icons: die genutzten Lucide-Icons (Liste in `public/icons.min.js` bzw. der Inventur) als Vector Drawables, Lizenz mitliefern.
- Logo als adaptives Launcher-Icon (Vordergrund aus `public/icon.svg`, Hintergrund Nachtblau, monochrome Variante).
- Bewegung wie `motion.js`: nur nach eigener Handlung (Ansicht wechseln, Abhaken mit Haken-Animation, Umsortieren), keine bei Refresh, aus bei reduzierter Bewegung.
- Hell/Dunkel nach System, umschaltbar im Konto (System/Hell/Dunkel).

### Konventionen

Wie Alpenwetter: AGP 9.4.1 mit eingebautem Kotlin, Kotlin 2.4.21, Compose BOM 2026.06.01, Gradle 9.8.2, compileSdk/targetSdk 36, Versionskatalog, Tabs (`.editorconfig`), Funktionen statt Klassen, keine Farb- oder Größenliterale in Composables, JUnit-Tests für reine Funktionen. Bibliotheksversionen prüft der Builder gegen Context7 bzw. die aktuellen Releases. minSdk bleibt 26.

## Umstieg auf dem Gerät

- `applicationId` bleibt `app.pairlist` (Release `app.pairlist.release`), versionCode 5, versionName 2.0.0. Debug wird mit dem vorhandenen Debug-Schlüssel signiert, damit das Update über die installierte App geht.
- **Angemeldet bleiben:** Beim ersten Start liest die App einmalig `server`, `live` und `language` aus den alten SharedPreferences `pair` und das `pair`-Cookie aus dem WebView-`CookieManager` für diesen Server. Danach benutzt sie nur noch ihre eigene Speicherung.
- **Zwischenstände nebeneinander (Entscheidung des Builders):** Ein zusätzlicher Build-Typ `dev` (wie debug, `applicationIdSuffix ".dev"`, Name „Pairlist Dev“) läuft neben der installierten App. Alle Etappen werden als `dev` auf dem Gerät geprüft. Die Übernahme aus der alten App wird mit `dev` gegen eine Kopie getestet, soweit möglich (eigene SharedPreferences/Cookie im `dev`-Paket vorbelegen). Erst ganz am Ende wird `debug` als `app.pairlist` über die alte App installiert, und zwar erst nach Rückfrage bei Matthias, nur auf seinem A52. Das zweite Gerät (CPH2747) wird nicht angefasst.
- Die „gesehen“-Liste der Hinweise (`seenIds`) wird mit übernommen, damit offene Hinweise nicht doppelt klingeln. Der Alarm-Receiver behält Action `app.pairlist.ALARM` und die Request-Codes, damit alte Alarme gelöscht werden können.
- **Offline-Queue der WebView** liegt im `localStorage` und lässt sich nicht übernehmen. Vor dem Update muss die alte App einmal online synchronisiert haben. Das kommt in die Release-Notiz.
- Geplante Alarme der alten App werden beim ersten Start gelöscht und aus dem frischen State neu geplant (gleiche Request-Codes = Task-IDs, gleiche Action).

## Prüfung

- Unit-Tests in `shared`: Parser (Fälle aus `features.test.js`), Offline-Queue (Fälle aus `offline.test.js`), Ansichtslogik, Erinnerungs-Payload.
- `./gradlew :shared:allTests :androidApp:testDebugUnitTest :androidApp:lintDebug assembleDebug` grün.
- Auf dem Galaxy A52: Debug-APK über die alte installieren, angemeldet bleiben, alle Ansichten durchgehen, Aufgabe mit Schnelleingabe anlegen, abhaken (auch wiederkehrend), umsortieren, Kommentar und Anhang hin und zurück, Flugmodus-Änderung und Wiederverbinden, Erinnerung feuert, Live und Widget reagieren auf Änderung vom zweiten Konto, Abmelden leert Widget und Alarme. Die Prüfliste aus `ANDROID.md` („Delivery and device checks“) gilt weiter.
- Der Server läuft dafür lokal (`adb reverse tcp:3847 tcp:3847`, `http://127.0.0.1:3847`) oder auf dem VPS.

## Dem Builder überlassen

Paketstruktur innerhalb der Module, Namen von Dateien und Funktionen, Wahl der Reorder-Lösung (Bibliothek oder selbst gebaut), genaue Compose-Komponenten, Reihenfolge der Etappen, solange jede Etappe auf dem Gerät lauffähig ist.
