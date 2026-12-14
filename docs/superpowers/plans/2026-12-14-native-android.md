# Pairlist nativ für Android – Umsetzungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Die WebView-App unter `android/` durch eine native Kotlin/Compose-App unter `mobile/` ersetzen, mit gemeinsamer Logik in einem KMP-Modul `shared` und voller Funktionsgleichheit zur Web-Oberfläche.

**Architecture:** `mobile/shared` (Kotlin Multiplatform, nur Android-Target) enthält Modelle, API-Client, Offline-Queue, Schnelleingabe-Parser und Ansichtslogik als reine Funktionen. `mobile/androidApp` enthält Compose-UI, Persistenz, ein prozessweites `Repo` mit Mutex sowie Alarme, Live-Service, WorkManager-Sync und Glance-Widget. Der Server bleibt unverändert.

**Tech Stack:** AGP 9.4.1, Kotlin 2.4.21, Gradle 9.8.2, Compose BOM 2026.06.01, Material3 1.5.0-alpha18, kotlinx.serialization, kotlinx-coroutines, kotlinx-datetime, Ktor Client (OkHttp-Engine), DataStore Preferences, WorkManager, Glance 1.2.0, navigation-compose 2.9.8, AppCompat 1.8.0, JUnit 4 / kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-14-native-android-design.md`

## Global Constraints

- Server, Web-Oberfläche und `android/` (bis Task 18) bleiben unverändert.
- `applicationId` `app.pairlist`, Release-Suffix `.release`, zusätzlicher Build-Typ `dev` mit Suffix `.dev` und App-Name „Pairlist Dev“. versionCode 5, versionName `2.0.0`. minSdk 26, compileSdk/targetSdk 36.
- Versionen wie in `~/Sites/alpenwetter/android/gradle/libs.versions.toml` (Material3 1.5.0-alpha18, keine Libs, die compileSdk 37 verlangen). Neue Libs (Ktor, kotlinx-datetime, KMP-Plugin `com.android.kotlin.multiplatform.library` mit `android {}`-Block) vor Benutzung per Context7 prüfen.
- JDK: `JAVA_HOME=/opt/homebrew/opt/openjdk@21`. SDK: `~/Library/Android/sdk` (in `mobile/local.properties`, gitignored).
- Tabs, `indent_size = 2` (`.editorconfig` wie Alpenwetter). Funktionen statt Klassen, keine Factories. Keine Farb- oder Größenliterale in Composables, alles aus `Tokens.kt`.
- Verhalten ist dem JS-Code nachgebaut, nicht der Beschreibung: bei Zweifel gilt `public/*.js`, `server.js`, `service.js`.
- Sprachen: Englisch als Default-Ressource, Deutsch in `values-de`. Deutsche Texte aus `public/language.js` und den `tr(de,en)`-Aufrufen übernehmen.
- Pakete: `app.pairlist.shared` in `shared`, `app.pairlist` in `androidApp`.
- Kein `git commit`. Änderungen bleiben im Arbeitsbaum. Nie Dateien außerhalb der im Task genannten anfassen; `Notizen.md` gar nicht.
- Gerätetests nur mit dem `dev`-Build (`./gradlew :androidApp:installDev`). `app.pairlist` auf den Geräten nicht überschreiben. Gerät: `-s R58R44HWMCM` (Galaxy A52); das zweite Gerät nicht anfassen.
- Lokaler Server für Tests: `DATA=$(mktemp -d) INSECURE=1 node server.js` (Port 3847), Einladung mit `DATA=… node server.js invite`, Gerät per `adb -s R58R44HWMCM reverse tcp:3847 tcp:3847`, Serveradresse `http://127.0.0.1:3847`.

## Review Focus

- **Offline angelegte Aufgabe mit offline angelegter Unteraufgabe und Bearbeitung danach:** nach Wiederverbinden genau eine Aufgabe mit genau einer Unteraufgabe, alle Edits angekommen. → Test in Task 5 (`createChildEditReplaysOnce`).
- **Gleichzeitiger Refresh aus Vordergrund, Worker und Live:** keine doppelt gesendeten Queue-Einträge, kein verlorener Eintrag. → Test in Task 7 (`concurrentRefreshSendsEachOpOnce`).
- **Wiederkehrende Aufgabe offline abgehakt:** sie erscheint erledigt, ihr Alarm wird nicht neu geplant; nach Sync zeigt sie das nächste Datum vom Server. → Test in Task 6 (`remindersSkipOfflineDone`) und Task 5 (`repeatToggleBlocksFurtherWrites`).
- **Session läuft ab (401) während Live oder Worker läuft:** Alarme, Hinweise und Widget werden geleert, Live stoppt, Queue des Kontos bleibt erhalten. → Test in Task 7 (`unauthorizedClearsButKeepsQueue`).
- **Schnelleingabe am Monats-/Jahresende und um Mitternacht** (`31.02.`, `heute 23:59` um 23:58, Wochentag mit vergangener Uhrzeit): Ergebnis wie `input.js`. → Fälle in Task 4.

---

### Task 1: Gradle-Gerüst `mobile/`

**Files:**
- Create: `mobile/settings.gradle.kts`, `mobile/build.gradle.kts`, `mobile/gradle.properties`, `mobile/gradle/libs.versions.toml`, `mobile/gradle/wrapper/*` (Gradle 9.8.2, aus `android/gradle/wrapper` kopieren), `mobile/gradlew`, `mobile/gradlew.bat`, `mobile/.editorconfig`, `mobile/.gitignore` (`.gradle/`, `build/`, `.kotlin/`, `local.properties`)
- Create: `mobile/shared/build.gradle.kts`, `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Version.kt` (`const val PROTOCOL = 1`), `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/SmokeTest.kt`
- Create: `mobile/androidApp/build.gradle.kts`, `mobile/androidApp/src/main/AndroidManifest.xml`, `mobile/androidApp/src/main/kotlin/app/pairlist/MainActivity.kt` (zeigt „Pairlist“ in Compose), `mobile/androidApp/proguard-rules.pro`
- Modify: `.gitignore` (Root): `mobile/.gradle/`, `mobile/build/`, `mobile/*/build/`, `mobile/.kotlin/`, `mobile/local.properties`

**Interfaces:**
- Produces: Module `:shared`, `:androidApp`; Build-Typen `debug`, `dev` (`initWith(debug)`, `applicationIdSuffix = ".dev"`, `resValue("string","app_name","Pairlist Dev")`), `release` (Suffix `.release`, minify + shrink). Task `:shared:testAndroidHostTest` bzw. der vom KMP-Plugin erzeugte JVM-Testtask (Name im Task festhalten und in der Ausgabe nennen).

- [ ] **Step 1:** Gerüst anlegen wie in „Files“; `gradle.properties` wie Alpenwetter (`-Xmx4g`, caching, configuration-cache, `useAndroidX`, `nonTransitiveRClass`).
- [ ] **Step 2:** `SmokeTest` mit `assertEquals(1, PROTOCOL)`.
- [ ] **Step 3:** Run: `cd mobile && JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :shared:allTests :androidApp:assembleDev :androidApp:assembleDebug`. Expected: BUILD SUCCESSFUL, Test grün.
- [ ] **Step 4:** Run: `./gradlew :androidApp:installDev` und `adb -s R58R44HWMCM shell monkey -p app.pairlist.dev 1`; Screenshot mit `adb exec-out screencap -p > /tmp/…png` zeigt „Pairlist“. Danach `adb uninstall` nicht nötig, `dev` bleibt.

### Task 2: Modelle und JSON

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Model.kt`
- Create: `mobile/shared/src/commonTest/resources/state.json` (echte Antwort von `state` eines lokalen Servers mit zwei Konten, geteiltem Projekt, Abschnitt, Unteraufgabe, wiederkehrender Aufgabe mit Alarm, Kommentar, Anhang, Hinweis, Favorit; per `curl` gegen den lokalen Server erzeugt)
- Test: `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/ModelTest.kt`

**Interfaces:**
- Produces: `@Serializable data class Me(id: Long, name: String)`, `Notice(id, task, actor, title)`, `Project(id, name, owner, partner: Long?, todoistKey: String?, importNotes: String?, creator: String, guest: String?)`, `Section(p: Long, name: String)`, `Task(id: Long, title, notes, p: Long, u: Long, due: String, alarm: Long, priority: Int, assigned: Long, done: Int, v: Long, repeat: String, zone: String, anchor: Int, interval: Int, fromDone: Int, parent: Long, section: String, labels: String, starred: Int, pos: Int?, commentCount: Int, fileCount: Int)` – alle mit Defaults wie bei einem neuen Task in `offline.js`, `History(id, u, p, actor, action, task, title, created: Long)`, `State(me: Me, pushEnabled: Boolean, notices, projects, sections, tasks, history)`, `Comment`, `FileInfo`, `Details(comments, files)`. `val json: Json` (`ignoreUnknownKeys`, `coerceInputValues`, `encodeDefaults`). `fun Task.toJson(): JsonObject`, `fun JsonObject.toTask(): Task`.

- [ ] **Step 1:** Fixture erzeugen (Skript-Schritte im Task-Report festhalten, nicht ins Repo).
- [ ] **Step 2:** Test `decodesRealState`: Fixture decodiert, `tasks.size`, ein Feld je Typ (z. B. `repeat == "weekly"`, `alarm > 0`, `pos` null bzw. Zahl, `partner` null beim Inbox-freien Projekt) geprüft; `roundTripTask`: `toJson().toTask() == task`.
- [ ] **Step 3:** Run JVM-Test aus Task 1 → FAIL, implementieren, → PASS.

### Task 3: API-Client und Serveradresse

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Api.kt`, `.../Server.kt`
- Test: `.../ApiTest.kt` (Ktor `MockEngine`), `.../ServerTest.kt`

**Interfaces:**
- Produces:
  - `fun normalizeServer(input: String): String?` – Regeln aus `android/src/main/java/app/pairlist/Main.java:48-49` (trim, Slashes am Ende weg, lowercase, `:443` weg; gültig nur `https://host[:port]` oder genau `http://127.0.0.1:3847`).
  - `data class CookieJar(val read: suspend () -> String?, val write: suspend (String?) -> Unit)` – Wert ist nur der Hex-Token.
  - `class ApiError(val status: Int, override val message: String) : Exception(message)`; `fun isTemporary(e: Throwable): Boolean` (Netzwerkfehler, 5xx, 408, 425, 429).
  - `fun api(origin: String, cookies: CookieJar, engine: HttpClientEngine): Api`; `class Api { suspend fun call(action: String, body: JsonObject = JsonObject(emptyMap())): JsonElement }`. Header `X-Pairlist: 1`; `X-Attachment: 1` bei `upload`, `todoistPreview`, `todoistImport`; Redirects aus; Timeout 20 s, `upload`/`download` ohne, `wait` 40 s. `Set-Cookie: pair=…` → `cookies.write(token)`, `Max-Age=0` → `write(null)`. 401 → `ApiError(401, …)`.

- [ ] **Step 1:** Tests: `normalizesOrigins` (Fälle: `HTTPS://Tasks.Example.org/` → `https://tasks.example.org`, `https://a.b:443` → `https://a.b`, `https://a.b/path` → null, `http://a.b` → null, `http://127.0.0.1:3847` bleibt); `sendsHeadersAndCookie`; `storesSetCookie`; `clearsCookieOnLogout`; `attachmentHeaderOnlyForUploads`; `mapsErrorBody` (`{"error":"Username taken"}` 400 → `ApiError(400,"Username taken")`); `temporaryClassification`.
- [ ] **Step 2:** FAIL → implementieren → PASS.

### Task 4: Schnelleingabe-Parser

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Parse.kt`
- Test: `.../ParseTest.kt`

**Interfaces:**
- Produces: `data class Parsed(title: String, project: Long?, unknown: String?, due: String, alarm: String, repeat: String, interval: Int, fromDone: Boolean, priority: Int?, section: String?, labels: String, invalid: Boolean)` (`alarm` als `"YYYY-MM-DDTHH:MM"` lokal oder `""`, wie `input.js`); `fun parseTask(raw: String, projects: List<Project>, now: LocalDateTime, sections: List<Section>, selectedProject: Long): Parsed`; `fun localAlarmMillis(alarm: String, zone: TimeZone): Long`.

- [ ] **Step 1:** Alle Parser-Fälle aus `features.test.js:3-33,65-90` 1:1 als Kotlin-Tests übernehmen (gleiche Uhrzeit `2026-12-13T16:00`), plus Review-Focus-Fälle: `31.02.` → `invalid`; `heute 23:59` um 23:58 → heute; `montag 9 uhr` an einem Montag um 10:00 → +7 Tage; `jeden werktag` an einem Samstag → Montag; `every 400 days` → `invalid`; `12pm`/`12am`; `p5` bleibt im Titel.
- [ ] **Step 2:** FAIL → `public/input.js` Zeile für Zeile portieren (kotlinx-datetime, Regex mit Unicode-Klassen) → PASS.

### Task 5: Offline-Queue

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Offline.kt`
- Test: `.../OfflineTest.kt`

**Interfaces:**
- Consumes: `State`, `Task`, `ApiError`, `isTemporary`.
- Produces: `@Serializable data class Entry(action: String, target: Long, repeat: Boolean, created: Long, data: JsonObject)`; `@Serializable data class Record(base: State?, queue: List<Entry> = emptyList(), next: Long = -1, conflict: String? = null)`; `fun preview(record: Record): State?`; `fun enqueue(record: Record, action: String, data: JsonObject, now: Long, uuid: () -> String): Pair<Record, JsonObject>` (wirft `ApiError(409, "Task changed. Reopen it to see the latest version.")`, `ApiError(400,"Move or delete subtasks first")`, `ApiError(409,"Sync first")`, bzw. die Konfliktmeldung); `suspend fun flush(record: Record, send: suspend (String, JsonObject) -> JsonObject, now: Long, direct: Boolean): Pair<Record, Boolean /* disconnected */>`; `fun independentQueue(queue: List<Entry>): List<Entry>`; `fun resolve(record: Record): Record`; `fun apply(state: State, entry: Entry, result: JsonObject?): State`.

- [ ] **Step 1:** Alle 18 Tests aus `offline.test.js` nach Kotlin übertragen (gleiche Eingaben, gleiche Erwartungen), plus `createChildEditReplaysOnce` (offline: Aufgabe anlegen, Unteraufgabe mit `parent = -1`, Titel der Unteraufgabe ändern; `flush` gegen Fake-Server, der IDs 10/11 vergibt und `op` dedupliziert; erwartet: Server hat genau zwei Tasks, Unteraufgabe `parent == 10`, letzter Titel angekommen, `send` pro `op` genau einmal) und `repeatToggleBlocksFurtherWrites`.
- [ ] **Step 2:** FAIL → `public/offline.js` portieren (ohne Web-Locks/Tabs-Logik; die Serialisierung macht `Repo` in Task 7) → PASS.

### Task 6: Ansichtslogik und Erinnerungen

**Files:**
- Create: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Views.kt`, `.../Reminders.kt`
- Test: `.../ViewsTest.kt`, `.../RemindersTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface View { Inbox; Today; Upcoming; Calendar; Favorites; Filters; Search; Completed; Activity; data class ProjectView(id: Long) }`
  - `data class Filter(scope: Long? = null /* null=alle, 0=Inbox */, priority: Int? = null, person: String = "" /* "", "me", "other", "none" */, tag: String = "", due: String = "" /* "", "overdue", "none" */)`
  - `fun visible(state: State, view: View, today: LocalDate, date: LocalDate, filter: Filter, query: String): List<Task>` (Regeln `app.js:251-276`, `extras.js:30-100`; Upcoming schließt undatierte aus)
  - `fun sorted(tasks: List<Task>, manual: Boolean): List<Task>` (`app.js:356-367`)
  - `data class Node(task: Task, children: List<Node>)`; `fun tree(tasks: List<Task>): List<Node>` (`app.js:998-1002`)
  - `fun grouped(state: State, projectId: Long, nodes: List<Node>): List<Pair<String /* "" = ohne Abschnitt */, List<Node>>>`
  - `fun count(state: State, view: View, today: LocalDate): Int`
  - `data class Progress(done: Int, open: Int)`; `fun todayProgress(state: State, today: LocalDate, zone: TimeZone): Progress` (`motion.js:58-69`)
  - `data class Reminder(id: Long, title: String, alarm: Long, notice: Boolean)`; `fun reminders(state: State, now: Long): List<Reminder>` (`app.js:486-505`)

- [ ] **Step 1:** Tests je Funktion mit kleinen handgebauten States: Today enthält Überfälliges, Upcoming ohne undatierte, Suche über Titel/Notizen/Abschnitt/Labels/Projektname inkl. erledigter, Filter-Kombinationen, Sortierung mit `pos` nur bei `manual`, verwaiste Unteraufgabe auf Wurzelebene, Abschnittsreihenfolge = Reihenfolge in `state.sections`, Fortschritt zählt `repeat`/`complete` von heute ohne offene Today-Tasks; `remindersSkipOfflineDone` (Task `done=1` im Preview → kein Reminder), Hinweise als `id = -notice.id`, Titel `"actor → title"`, nur `assigned in (0, me)`, nur `alarm > now`.
- [ ] **Step 2:** FAIL → implementieren → PASS.

### Task 7: Persistenz, `Repo` und Übernahme der alten App

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/Store.kt` (DataStore: `server`, `language`, `appearance`, `live`, `cookie:<server>`, `seenIds`, `migrated`; Snapshot-Dateien `files/state-<hash(server)>-<accountId>.json` atomar), `.../Repo.kt`, `.../Migrate.kt`
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/RepoTest.kt`

**Interfaces:**
- Consumes: Tasks 2, 3, 5, 6.
- Produces (prozessweites `object Repo`, init mit `Context`):
  - `val state: StateFlow<State?>`, `val status: StateFlow<Status>` mit `data class Status(pending: Int, offline: Boolean, conflict: String?, signedIn: Boolean)`
  - `suspend fun refresh(): State?` – unter `Mutex`: `state` holen, Konto wählen, `flush`, ggf. erneut `state`, speichern, `onChanged` auslösen.
  - `suspend fun write(action: String, data: JsonObject): JsonObject` – Queue-Aktionen (`save`, `toggle`, `delete`) über `enqueue` + `flush(direct = true)`.
  - `suspend fun online(action: String, data: JsonObject = …): JsonElement` – alles andere direkt.
  - `suspend fun signIn(action: String /* login|register|reset */, data: JsonObject)`, `suspend fun signOut()`, `suspend fun resolveConflict()`, `suspend fun changeServer(origin: String)`.
  - `var onChanged: (State?) -> Unit` – Task 17 hängt Alarme/Widget dran. Bei 401/Abmelden/Serverwechsel: Callback mit `null`, Queue des Kontos bleibt.
  - `fun migrateFromWebView(context: Context)` in `Migrate.kt`: einmalig (`migrated`-Flag) `server`, `live`, `language`, `seenIds` aus SharedPreferences `pair` und das `pair`-Cookie aus `android.webkit.CookieManager.getInstance().getCookie(server + "/")` übernehmen.

- [ ] **Step 1:** Tests (JVM, Fake-`send` statt Netz, Snapshot in Temp-Ordner): `concurrentRefreshSendsEachOpOnce` (drei parallele `refresh()` mit gefüllter Queue → jede `op` genau einmal gesendet, Queue leer); `unauthorizedClearsButKeepsQueue` (401 → `onChanged(null)`, `status.signedIn == false`, Snapshot-Datei mit Queue existiert noch); `snapshotSurvivesRestart`.
- [ ] **Step 2:** FAIL → implementieren → PASS. Migration auf dem Gerät prüfen: im `dev`-Paket per `adb shell run-as app.pairlist.dev` eine `shared_prefs/pair.xml` mit `server` anlegen, App starten, Serverwahl übersprungen.

### Task 8: Theme, Schrift, Icons, Strings, Logo

**Files:**
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Tokens.kt` (Werte aus `public/style.css`, Tabelle in der Spec-Inventur: hell/dunkel `bg`, `surface`, `ink`, `muted`, `line`, `accent #fff46b`, `onAccent`, `partner #5f8cf2`, `danger`, `p2 #f5a524`, `check`, `field`; Radien, Abstände, Motion `cubic-bezier(0.2,0.8,0.2,1)`, 150–450 ms), `.../ui/Theme.kt` (`PairTheme(appearance)`), `.../ui/Type.kt`
- Create: `res/font/outfit.ttf` (variable TTF von Google Fonts), `assets/licenses/OFL-Outfit.txt`, `res/drawable/ic_*.xml` (alle Lucide-Icons aus der Liste in `public/icons.min.js`, als Vector Drawables mit Stroke), `assets/licenses/lucide.txt`, adaptives Icon `res/mipmap-anydpi/ic_launcher.xml` + `drawable/ic_launcher_foreground.xml` (aus `public/icon.svg`), `_background` (`#121726`), `_monochrome`
- Create: `res/values/strings.xml`, `res/values-de/strings.xml`, `res/xml/locales_config.xml`; Manifest: `localeConfig`, `AppLocalesMetadataHolderService`
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/StringsTest.kt` – jeder Key in `values` hat einen in `values-de`

- [ ] **Step 1:** `StringsTest` schreiben → FAIL.
- [ ] **Step 2:** Alle UI-Texte der App jetzt schon als Ressourcen anlegen (aus `language.js` und `tr()`-Aufrufen in `app.js`, `extras.js`, `todoist.js`; auch Fehlertexte des Servers als `error_*`-Keys plus `fun errorText(context, message): String`) → PASS.
- [ ] **Step 3:** `dev` installieren, Hell/Dunkel per `adb shell cmd uimode night yes|no`, Screenshots prüfen: Outfit sichtbar, Farben stimmen.

### Task 9: Anmelden, Registrieren, Zurücksetzen, Serverwahl

**Files:**
- Create: `.../ui/Auth.kt`, `.../ui/ServerPicker.kt`, `.../PairModel.kt` (das `AndroidViewModel`, hält UI-Zustand mit `mutableStateOf`, Navigation-Routen `auth`, `main`, `task/{id}`, `project/{id}`, `account`, `todoist`)
- Modify: `MainActivity.kt` (edge-to-edge, `PairTheme`, NavHost, Startroute je nach `Repo.status.signedIn`, Serverwahl wenn kein Server)

**Interfaces:**
- Consumes: `Repo.signIn`, `Repo.changeServer`, `normalizeServer`, `errorText`.

- [ ] **Step 1:** UI nach `app.js:229-247`: Logo-Siegel, „Welcome back“/„Create your account“, Benutzername, Passwort (min 10), Einladungscode, „Forgot password?“ → Zurücksetzen-Dialog, Umschalt-Links, „Change server“, Sprachwahl. Clientseitige Prüfung wie Server (Name-Regex, 10–200 Zeichen) vor dem Senden.
- [ ] **Step 2:** Auf dem Gerät gegen lokalen Server: Registrieren mit Einladung, Abmelden-Kill-Neustart bleibt angemeldet, falsches Passwort zeigt deutsche Meldung, ungültige Serveradresse wird abgelehnt.

### Task 10: Hauptansicht, Aufgabenliste, Vordergrund-Sync

**Files:**
- Create: `.../ui/Main.kt` (Drawer mit Ansichten, Zählern, Projekten, Konto-Button; Kopf mit Titel, Datumszeile, Fortschritt in Heute, Avataren im geteilten Projekt), `.../ui/TaskRow.kt` (Haken mit Animation und 300 ms Verzögerung, Stern, Metazeile wie `app.js:1003-1035`, Avatar, Priorität), `.../ui/Banner.kt` (Sync-Status, Konflikt mit Bestätigung → `Repo.resolveConflict`), `.../ui/Toast.kt`, `.../ui/Empty.kt`
- Modify: `PairModel.kt` (Vordergrund-Schleife mit `repeatOnLifecycle(STARTED)`: `wait`-Long-Poll, bei neuem Cursor `Repo.refresh()`; bei Fehler 8-s-Polling; Neuzeichnen bei Tageswechsel)

- [ ] **Step 1:** Liste aus `visible` → `sorted` → `tree` → `grouped`, verschachtelte Unteraufgaben eingerückt, Abschnittsköpfe mit „+“ und Löschen. Abhaken über `Repo.write("toggle", …)`; Toast „Next · <Datum>“ bei `next`. Keine Animation beim Hintergrund-Refresh (Liste nur ändern, `animateItem` nur nach eigener Handlung).
- [ ] **Step 2:** Gerät: Aufgaben vom zweiten Konto (per `curl`) erscheinen innerhalb ~2 s ohne Zucken; Abhaken wiederkehrender Aufgabe zeigt Toast; Flugmodus → Banner „Offline · 1 pending“, wieder online → Banner weg.

### Task 11: Aufgaben-Editor mit Schnelleingabe

**Files:**
- Create: `.../ui/Editor.kt`, `.../ui/Chips.kt`

**Interfaces:**
- Consumes: `parseTask`, `localAlarmMillis`, `Repo.write("save"|"delete", …)`.

- [ ] **Step 1:** Alles aus `app.js:1062-1472`: Titel mit Live-Parsing und Rückfall auf Ausgangswerte, „Use exact title“, Vorschläge für `#`, `/`, `@` (max 5), Chips/Panels Datum, Priorität, Erinnerung, Wiederholung (nicht bei erledigten), Zuständig (nur geteiltes Projekt), Mehr (Labels, Elternaufgabe), Projekt und Abschnitt unten, Löschen, „Add subtask“, Standardwerte je Ansicht, Validierung mit denselben Meldungen, Rückfrage beim Projektwechsel, `zone` = Gerätezone bzw. beibehalten bei wiederkehrender Aufgabe mit unverändertem Alarm.
- [ ] **Step 2:** Gerät: `morgen 8uhr Tee p1 #<Projekt> @Tee` legt korrekt an; Erinnerung in der Vergangenheit wird abgelehnt; Unteraufgabe erbt Projekt und Abschnitt.

### Task 12: Kommentare und Anhänge

**Files:**
- Create: `.../ui/Discussion.kt`, `.../Documents.kt` (Activity-Result `OpenDocument` / `CreateDocument("application/octet-stream")`, 5 MiB, Namensbereinigung aus `android/.../Documents.java:35`)

- [ ] **Step 1:** Nach `extras.js:335-466`: `details` laden, Kommentare mit Autor und Zeit, Dateien „↓ name · N KB“, Löschen nur eigene mit Rückfrage, Kommentieren, Anhängen, Offline-Hinweis „Connect to view comments and attachments.“
- [ ] **Step 2:** Gerät: 5-MiB-Datei hoch und wieder herunter, Datei > 5 MiB abgelehnt, Picker abbrechen ohne Fehler.

### Task 13: Kalender, Filter, Suche, Erledigt, Aktivität, Benachrichtigungen

**Files:**
- Create: `.../ui/Calendar.kt`, `.../ui/Filters.kt`, `.../ui/Search.kt`, `.../ui/Activity.kt`, `.../ui/Notices.kt`

- [ ] **Step 1:** Kalender: 6×7-Raster ab Montag mit Tageszählern, heute/ausgewählt markiert, Monat vor/zurück, „Today“. Filter: fünf Auswahlen + Zurücksetzen, nicht gespeichert, veraltete Auswahl zurückgesetzt. Aktivität: `history` mit Aktionstexten aus `extras.js:150-161`, gelöschte nicht antippbar. Benachrichtigungen: Liste, „Mark as read“ (`read` mit neuester ID).
- [ ] **Step 2:** Gerät: jede Ansicht einmal mit Daten und leer.

### Task 14: Projekte, Abschnitte, Umsortieren

**Files:**
- Create: `.../ui/ProjectDialog.kt`, `.../ui/Reorder.kt`

- [ ] **Step 1:** Projekt anlegen (danach `refresh`, da keine ID zurückkommt), umbenennen, teilen/Zugriff entziehen mit Rückfrage (nur Besitzer), löschen mit Servermeldung, Todoist-Projektkommentare einklappbar. Abschnitt hinzufügen/löschen. Umsortieren per Griff nach `extras.js:224-334`: nur Inbox/Projekt, nur Geschwister mit gleichem `parent`/`p`/`section`, nur online, temporäre IDs → „Sync first“, `order` mit voller Geschwisterliste, bei Fehler `refresh`.
- [ ] **Step 2:** Gerät: Reihenfolge bleibt nach Neustart; Partnerkonto sieht eigene Reihenfolge.

### Task 15: Konto

**Files:**
- Create: `.../ui/Account.kt`

- [ ] **Step 1:** Sprache (AppCompat-Per-App-Locale), Darstellung (System/Hell/Dunkel, ohne Blitz beim Start), Live-Schalter (startet Task-17-Service, fragt `POST_NOTIFICATIONS`), Wiederherstellungscode (Passwort abfragen, Code markierbar anzeigen), „Enable reminders“ (Benachrichtigungen + exakte Alarme wie `Main.java:101-109`), Todoist-Import öffnen, Partner einladen (nur `me.id == 1`), Server wechseln, Abmelden (gesperrt bei `pending > 0`).
- [ ] **Step 2:** Gerät: Sprache wechseln ohne Neustart der App-Daten; Abmelden mit offener Queue zeigt Sperrhinweis.

### Task 16: Todoist-Import

**Files:**
- Create: `.../ui/Todoist.kt`

- [ ] **Step 1:** Ablauf nach `public/todoist.js`: Dateien wählen (`.zip`/`.csv`, mehrere, ≤ 5 MiB gesamt), `todoistPreview` mit `zone` und `accountId`, Projektliste mit Auswahl, „Already imported“, Umbenennen, Teilen, Personenzuordnung, Datumsauswahl für `raw`, „Select all“, `todoistImport`, Rückfrage bei geteilten Projekten, Ergebnis mit Rückgängig (15 min, `todoistUndo`). Fehlermeldungen wie `todoist.js:228-313`.
- [ ] **Step 2:** Gerät: Import einer kleinen Todoist-CSV (aus `todoist.test.js`-Fixtures) und Rückgängig.

### Task 17: Erinnerungen, Live, Hintergrund-Sync, Widget

**Files:**
- Create: `.../Alarms.kt` (Receiver mit Action `app.pairlist.ALARM`, Request-Code = Task-ID, `setExactAndAllowWhileIdle` mit Fallback, Hinweise sofort, `seenIds` pro Server, Kanal `tasks` HIGH, Benachrichtigung öffnet die App), `.../Boot.kt` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` → aus gespeichertem Snapshot neu planen), `.../Live.kt` (Foreground-Service `specialUse`, Kanal `live` LOW, Benachrichtigung id 1 mit „Stop“/„Beenden“, `wait`-Schleife mit Backoff 1–60 s, bei Cursorwechsel `Repo.refresh()` + Widget, 401 → stoppen), `.../SyncWorker.kt` (periodisch 15 min + einmalig nach `Repo.write`, Netzbedingung, ruft `Repo.refresh()`), `.../Widget.kt` (Glance: Titel gelb, bis 4 Zeilen „○ Titel · fällig“, „Sign in“/„All done“, Tippen öffnet App; Daten aus `widget`)
- Modify: `Repo.onChanged` verdrahten: Alarme aus `reminders(preview, now)` neu planen (vorher alle alten Request-Codes aus dem letzten Plan löschen), Widget aktualisieren; `null` → alles löschen, Live aus.
- Manifest: Berechtigungen und Komponenten wie `android/src/main/AndroidManifest.xml`, FGS-Subtype-Text unverändert.
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/AlarmsTest.kt` – `planDiff(old: List<Reminder>, new: List<Reminder>)` liefert zu löschende und zu setzende Einträge; Hinweis nur einmal je `notice:<server>:<id>`.

- [ ] **Step 1:** `AlarmsTest` → FAIL → implementieren → PASS.
- [ ] **Step 2:** Gerät: Erinnerung in 2 min feuert bei geschlossener App; Neustart des Geräts nur nach Rückfrage bei Matthias, sonst `adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -p app.pairlist.dev` (falls erlaubt) und `dumpsys alarm | grep pairlist.dev`; Live an → Zuweisung vom zweiten Konto erzeugt Hinweis und Widget-Update ohne Öffnen; Stopp in der Benachrichtigung beendet Live; 401 (Session in DB löschen) leert Widget und Alarme.

### Task 18: Aufräumen, Release-Skript, Doku

**Files:**
- Modify: `android-release.sh` (auf `mobile/`, `./gradlew :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:lintDebug :androidApp:lintRelease`, APK-Pfade unter `mobile/androidApp/build/outputs/apk/…`, Keystore/Keychain-Logik unverändert)
- Modify: `README.md` (Android-Abschnitte), `ANDROID.md` (neu schreiben: Build, Module, Umstieg inkl. „vorher online synchronisieren“, Prüfliste), `.gitignore` (alte `android/`-Einträge entfernen)
- Delete: `android/` (erst nach Task 19 Schritt 1)

- [ ] **Step 1:** `./android-release.sh` läuft durch, beide APKs verifiziert (`apksigner verify`, `zipalign -c 4`).
- [ ] **Step 2:** `rg -n "android/" --glob '!mobile/**' --glob '!docs/**'` findet keine veralteten Pfade mehr.

### Task 19: Abnahme auf dem Gerät

- [ ] **Step 1:** Komplette Prüfliste aus der Spec („Prüfung“) mit dem `dev`-Build gegen den VPS oder lokalen Server; Ergebnis mit Screenshots im Bericht.
- [ ] **Step 2:** Matthias fragen, ob `debug` jetzt als `app.pairlist` über die alte App auf dem A52 installiert werden soll (Hinweis: alte App vorher einmal online öffnen). Erst nach Ja: `./gradlew :androidApp:installDebug`, prüfen, dass Server und Anmeldung übernommen sind.
