# Android-App ohne Server und ohne Konto

Stand: 18.12.2026

## Absicht

Die Android-App funktioniert heute nur mit einem eigenen Pairlist-Server: Beim ersten Start fragt `ServerPicker.kt` nach einer Adresse, danach braucht es ein Konto mit Einladungscode. Wer die App nur ausprobieren oder alles auf dem Handy haben will, kommt nicht hinein. Das ist auch die Voraussetzung dafür, die App später in den Play Store zu bringen.

Die App bekommt deshalb einen lokalen Modus: Sie läuft vollständig auf dem Gerät, ohne Server, ohne Konto und ohne Anmeldung. Ein Server bleibt möglich. Wer später einen anbindet, überträgt dabei alle lokalen Daten einschließlich der Anhänge, und die App läuft danach im Server-Modus weiter.

## Ziele

- Beim ersten Start wählt man zwischen „Auf diesem Gerät starten“ und „Mit Server verbinden“. Der lokale Modus fragt nach nichts: kein Konto, kein Name, kein Passwort, keine E-Mail.
- Der lokale Modus kann alles, was nicht an mehrere Personen oder Geräte gebunden ist: Aufgaben und Unteraufgaben, Projekte, Unterprojekte, Abschnitte, Reihenfolge, Favoriten, Prioritäten, Labels, Termine, Wiederholungen, Erinnerungen (Zeit und Ort), Widgets, Suche, Filter, Kalender, Kommentare, Anhänge, Aktivitätsbericht, Todoist-Import mit Rückgängig, Spracheingabe, Themes, Sprachen.
- Die Daten sind gesichert: automatisch über das Android-Backup ins Google-Konto und manuell als Exportdatei, die sich auf einem anderen Gerät wieder einlesen lässt.
- Ein Server lässt sich später leicht anbinden: Adresse eingeben, auf dem Server anmelden oder registrieren, die App überträgt alles und läuft danach im Server-Modus. Bricht die Übertragung ab, macht sie beim nächsten Versuch an derselben Stelle weiter, ohne Duplikate.
- Der Server-Modus verhält sich für bestehende Nutzer genau wie heute.

## Nicht-Ziele

- Kein fortlaufender Abgleich zwischen lokalem Modus und Server. Der Wechsel ist eine einmalige Übertragung, danach gilt der Server.
- Kein Weg zurück vom Server in den lokalen Modus mit Übernahme der Server-Daten.
- Im lokalen Modus kein Teilen, keine Mitglieder, keine Zuweisung, keine Einladungen, keine Wiederherstellungscodes, keine Web-App, kein Live-Dienst und kein Web-Push. Die Oberfläche blendet diese Funktionen dort aus.
- Mehrere lokale Profile auf einem Gerät.
- Spracheingabe ohne Cloud-Dienst in der ersten Version. Offline-Modelle zum Herunterladen kommen als zweite Stufe (siehe Spracheingabe).
- Die Spracherkennung von Android (`SpeechRecognizer`). Sie kann den Ton an Google schicken und hilft damit weder Nutzern mit eigenem Key noch denen, die keine Cloud wollen (Entscheidung Matthias).
- Eine iOS-App.

## Anti-Ziele

- Datenverlust: beim Gerätewechsel, bei einer abgebrochenen Übertragung, bei einem App-Update mit Schemaänderung. Lokale Daten werden erst gelöscht, wenn der Server die vollständige Übertragung bestätigt hat.
- Ein lokaler Modus, der sich wie eine Demo anfühlt, mit Funktionen, die erst nach dem Anbinden eines Servers gehen, obwohl sie ohne gehen könnten.
- Lokale und Server-Logik, die unbemerkt auseinanderlaufen. Eine Aufgabe, die lokal anders wiederholt, sortiert oder importiert wird als auf dem Server, ist ein Fehler.
- Cookies, Sessions oder Server-Snapshots im Android-Backup.

## Rahmen

- Es gelten die Regeln aus `AGENTS.md`: keine Verweise auf andere Produkte außerhalb des Todoist-Imports, ein gemeinsames Größenraster für Web und Android, Doku im selben Change.
- Parallel entsteht auf `matthacksteiner/cloudflare` eine Cloudflare-Variante des Servers (Plan: `docs/superpowers/plans/2026-12-18-cloudflare.md`, auf jenem Branch). Sie zieht die Server-Logik aus `server/index.js` in einen plattformfreien Kern `server/app.js` mit `db.transaction()` und prüft jede Server-Funktion gegen Node und Cloudflare. Alles, was dieser Spec am Server ändert, wird erst gebaut, wenn dieser Kern (Task 2 des Plans) auf `main` ist. Es geht dann direkt in `server/app.js` und muss auf beiden Zielen bestehen. Die App-Seite hängt nicht davon ab und kann sofort beginnen.
- Auf Cloudflare gelten CPU-Limits pro Anfrage (der Plan rechnet im Free-Plan schon beim Login mit Fehler 1102). Die Übertragung muss deshalb in kleinen Anfragen laufen, nie als eine große.
- Registrieren auf dem Server verlangt heute einen Einladungscode, auch für das erste Konto (`server/index.js:347`). Für den leichten Wechsel ist das eine Hürde. Ob das erste Konto eines leeren Servers ohne Einladung registrieren darf, wird auf dem Cloudflare-Branch entschieden, nicht hier. Die App muss beide Fälle können: mit und ohne Code.
- Das Android-Backup ins Google-Konto ist laut Android-Doku auf 25 MB pro App begrenzt (nicht erneut geprüft). Mit Anhängen bis 5 MiB pro Datei kann die lokale Datenbank darüber wachsen. Dann sichert Android nichts mehr, ohne dass der Nutzer es merkt.
- `minSdk` 26, `targetSdk` 36.

## Ansätze

1. **Server-Logik nach Kotlin portieren (gewählt).** Die App bekommt eine Kotlin-Version der Server-Aktionen, die in eine lokale SQLite-Datenbank schreibt. Die App bleibt nativ, schnell und ohne fremde Laufzeit, und die Arbeit hängt nicht am Cloudflare-Branch. Der Preis ist doppelte Logik (grob 2000 Zeilen Kotlin), die bei jeder Server-Änderung mitgezogen werden muss. Gemeinsame Testfälle für Server und App fangen das Auseinanderlaufen ab. Das Repo macht es beim Parser (`Parse.kt`) und bei den Wiederholungen im Datumswähler (`Repeat.kt`) schon so.
2. **Den Server-Kern in der App ausführen.** Die App lässt `server/app.js` aus dem Cloudflare-Branch in einer eingebetteten JS-Engine (etwa QuickJS) gegen ihr lokales SQLite laufen. Die Logik gäbe es dann nur einmal. Verworfen wegen der Risiken im täglichen Betrieb: zwei Sprachen in einer App, Fehlersuche in der Engine, ein Interpreter ohne JIT beim Kaltstart von Widget und Erinnerungen und bei großen Importen, eine fremde native Bibliothek, ein dritter Server-Adapter. Außerdem müsste der Ansatz auf den Cloudflare-Branch warten. Die Wahl kippt nur, wenn auf dem Server künftig laufend neue Funktionen dazukommen, und das ist nicht absehbar.
3. Room als lokale Datenbank. Verworfen, weil es KSP und eine eigene Entity-Schicht mitbringt. Mit reinem SQLite im Schema des Servers bleibt die portierte Logik nah an den SQL-Abfragen von `server/service.js` und `server/index.js` (Entscheidung Claude).

## Entscheidungen

### Erster Start

`ServerPicker.kt` bietet zwei Wege: „Auf diesem Gerät starten“ führt ohne weitere Frage in die App mit leerer Inbox, „Mit Server verbinden“ in den heutigen Ablauf. Bestehende Installationen mit Server sehen die Auswahl nicht. In den Einstellungen (`Account.kt`) zeigt der lokale Modus statt Server-Adresse und Abmelden die Punkte „Mit Server verbinden“, „Daten exportieren“ und „Daten importieren“.

### Lokales Backend hinter `Repo`

`Repo.kt` schickt heute jede Aktion über `request: Request` (`suspend (server, CookieJar, action, body) -> JsonElement`) an den Server. Im lokalen Modus wird an dieser Stelle eine Kotlin-Implementierung eingesetzt, die dieselben Aktionen mit denselben Antworten bedient. Warteschlange, Vorschau (`Offline.kt`), Snapshot und Oberfläche bleiben unverändert. Im lokalen Modus ist die App nie offline, und die Warteschlange leert sich sofort (Entscheidung Claude). Woran `Repo` den lokalen Modus erkennt, etwa an einer reservierten Server-Kennung, legt der Builder fest.

Das lokale Backend kennt genau einen Nutzer, der intern angelegt wird und für den Nutzer unsichtbar bleibt. `State.me` kommt von ihm. Aktionen für Konten, Sessions, Einladungen, Wiederherstellung, Geräte und Push gibt es lokal nicht. Sie antworten mit einem Fehler, und die Oberfläche bietet sie im lokalen Modus nicht an.

### Lokale Datenbank

Die Datenbank ist SQLite über das Android-Framework, in einer Datei, mit den Tabellen und Spalten des Servers, soweit der lokale Modus sie braucht: Aufgaben, Projekte, Abschnitte, Positionen, Projektpositionen, Unterprojekte, Favoriten, Kommentare, Anhänge (als BLOB wie auf dem Server), Verlauf, Todoist-Rückgängig und Einstellungen. Das Schema hat eine Versionsnummer, und Migrationen laufen beim Start wie auf dem Server. Was der Snapshot in `Store.kt` heute für den Server-Modus speichert, bleibt dort.

### Was portiert wird

Alle Aktionen, die der lokale Modus braucht, mit dem Verhalten des Servers. Dazu gehören `state`, `save`, `toggle`, `delete`, `order`, Projekte und Abschnitte, Favoriten, Verschieben von Projekten, Kommentare, Anhänge (`upload`, `download`, Entfernen), Aktivität, Hinweise, Widget-Daten und Theme. Wiederholungen werden aus `server/recurrence.js` portiert, der Todoist-Import mit Vorschau, Import und Rückgängig aus `server/todoist.js`. Für ZIP und CSV nimmt die App, was Android und Kotlin selbst mitbringen. Die JS-Fassung bleibt die Quelle, wie bei `Parse.kt`.

### Gemeinsame Testfälle

Jede portierte Aktion bekommt Testfälle in einem gemeinsamen JSON-Format: Ausgangsdaten, eine Folge von Aktionen, erwartete Antworten und erwarteter `state`. Dieselben Dateien laufen mit `node --test` gegen den echten Server und als Kotlin-Test gegen das lokale Backend. Ein neuer Testfall für den Server ist damit automatisch einer für die App. Wo Server und App absichtlich abweichen (Nutzer, Zeitstempel, IDs), regelt das Format das ausdrücklich. Das Format und den Ort im Repo legt der Builder fest.

Der Cloudflare-Plan baut in Task 5 eigene Contract-Tests (`test/contract.test.js`), die Abläufe über HTTP gegen Node und Cloudflare prüfen. Damit es nicht zwei Formate für denselben Zweck gibt, legt dieser Spec das Format zuerst fest. Im Cloudflare-Plan wird vermerkt, dass die Contract-Tests dieselben Dateien lesen. So läuft jeder Testfall gegen Node, Cloudflare und die App (Entscheidung Matthias).

### Spracheingabe

**Erste Stufe: eigener Key (Entscheidung Matthias).** Der lokale Modus bekommt den Ablauf aus `server/voice.js` in Kotlin: Die App schickt die Aufnahme an einen OpenAI-kompatiblen Dienst, den der Nutzer mit Adresse, Key und Modellen einrichtet (Transkription, dann Zerlegung mit demselben Prompt wie auf dem Server). Die Voreinstellungen sind dieselben. Der Dienst liefert eine Zeile pro Aufgabe, jede läuft durch `Parse.kt`, danach folgt dieselbe Prüfansicht wie heute (`ui/Voice.kt`). Eingerichtet wird das im vorhandenen Einstellungsdialog. Ohne Key ist die Spracheingabe im lokalen Modus ausgeblendet. Prompt und Voreinstellungen bleiben in `server/voice.js` die Quelle, gemeinsame Testfälle halten beide Seiten gleich.

Der Key liegt verschlüsselt mit dem Android Keystore auf dem Gerät. Er kommt nicht ins Android-Backup, nicht in die Exportdatei und wird bei der Übertragung nicht an den Server geschickt, dort richtet das erste Konto den Dienst selbst ein.

**Zweite Stufe: offline (nicht Teil der ersten Version).** Für Nutzer, die keine Cloud wollen: Spracherkennung mit Whisper als Download, Zerlegung in Aufgaben mit einem kleinen Sprachmodell wie Gemma als Download, sonst nach Sprechpausen anhand der Zeitstempel von Whisper. Vorher klärt ein Wegwerf-Test auf einem Mittelklasse-Handy mit 20 bis 30 deutschen Diktaten, ob Whisper „base“ oder „small“ genau genug und schnell genug ist und ob Gemma mit dem Prompt aus `server/voice.js` zuverlässig zerlegt. Erst danach wird diese Stufe entworfen.

### Erinnerungen, Orte, Widgets

Diese Funktionen laufen schon heute auf dem Gerät und lesen aus `State` (`Alarms.kt`, `Places.kt`, `Widget.kt`). Sie funktionieren im lokalen Modus ohne Änderung. Der Live-Dienst (`Live.kt`) startet im lokalen Modus nicht.

### Backup und Export

- Die `data_extraction_rules` geben genau die lokale Datenbank und die Einstellungen des lokalen Modus für Cloud-Backup und Geräteübertragung frei. Alles andere bleibt ausgeschlossen, auch Cookies und Snapshots des Server-Modus. `allowBackup` wird entsprechend gesetzt.
- „Daten exportieren“ schreibt eine einzelne Datei über den Dateiauswahldialog von Android. Sie enthält alles, auch die Anhänge. „Daten importieren“ liest eine solche Datei ein, ersetzt nach einer Rückfrage die lokalen Daten und führt nötige Migrationen aus. Das Format legt der Builder fest. Eine Kopie der SQLite-Datei mit Schemaversion liegt nahe.
- Wird die Datenbank zu groß für das Android-Backup, zeigt der lokale Modus in den Einstellungen einen Hinweis, dass nur noch der Export sichert.

### Server anbinden und übertragen

1. In den Einstellungen „Mit Server verbinden“: Adresse eingeben, dann anmelden oder registrieren, mit oder ohne Einladungscode, je nach Server.
2. Die App überträgt alles in kleinen Anfragen an eine neue Server-Aktion: Projekte mit Unterprojekten, Abschnitte, Aufgaben mit Unteraufgaben, Positionen, Favoriten, Kommentare und den Verlauf. Anhänge gehen danach einzeln über die vorhandene Aktion `upload`. Die Oberfläche zeigt den Fortschritt.
3. Jede Anfrage trägt eine eindeutige ID, der Server erkennt Wiederholungen daran (wie heute über die Tabelle `operations`). Die Zuordnung von lokalen zu Server-IDs speichert die App bei sich, so kann sie nach einem Abbruch an derselben Stelle weitermachen.
4. Das Zielkonto darf schon Daten haben, lokale Daten kommen als neue dazu. Die Inbox wird zusammengeführt. Ein lokales Projekt wird nur dann mit einem gleichnamigen Projekt auf derselben Ebene zusammengeführt, wenn dieses dem Nutzer gehört und nicht geteilt ist. Sonst entsteht ein neues Projekt, damit private lokale Inhalte nie ungefragt bei anderen Personen landen (Entscheidung Matthias).
5. Sobald eine Übertragung begonnen hat, ist der lokale Modus nur noch lesbar, bis sie fertig ist oder abgebrochen wird. Ändern ist gesperrt, ein Knopf „Fortsetzen“ setzt eine unterbrochene Übertragung fort. Deshalb schickt die Übertragung nur Neues und braucht keine Konfliktregeln (Entscheidung Matthias).
6. Abbrechen ist möglich. Danach ist der lokale Modus wieder voll nutzbar, und bereits Übertragenes bleibt auf dem Server. Mit dem Abbrechen verwirft die App die ID-Zuordnung, ein späterer Versuch überträgt alles neu. Vor dem Abbrechen weist sie darauf hin, dass bereits Übertragenes auf dem Server bleibt und bei einem neuen Versuch mit demselben Konto doppelt dort stehen würde (Entscheidung Matthias, Neubeginn Entscheidung Claude).
7. Erst wenn der Server alles bestätigt hat, schaltet die App in den Server-Modus und löscht die lokale Datenbank.

Die Server-Aktion wird nach dem Cloudflare-Kern in `server/app.js` gebaut, mit Tests gegen Node und Cloudflare. Ob ihr Body unter die normale Grenze von 32000 Zeichen passt oder sie zu den Aktionen mit großem Body kommt, entscheidet der Builder zusammen mit der Größe der Häppchen.

### Reihenfolge

1. Lokales Backend, lokale Datenbank, erster Start und gemeinsame Testfälle. Das kann sofort beginnen.
2. Backup und Export.
3. Spracheingabe mit eigenem Key.
4. Übertragung auf einen Server: App-Seite jederzeit, Server-Seite nach dem Cloudflare-Kern.

Auf den Cloudflare-Branch wartet nur die Server-Seite der Übertragung.

### Doku

Im selben Change wie der Code: Pitch in `README.md` (App ohne Server und Konto nutzbar), `docs/user-guide.md` (lokaler Modus, Export, Server anbinden), `docs/android.md`, `docs/architecture.md` (lokales Backend, gemeinsame Testfälle), `SECURITY.md` (lokale Daten, Android-Backup ins Google-Konto, der Key für die Spracheingabe und dass Aufnahmen dann an den gewählten Dienst gehen), `description` in `package.json`.

## Dem Builder überlassen

Namen von Klassen, Dateien und der neuen Server-Aktion; wie `Repo` den Modus erkennt; das Format der gemeinsamen Testfälle und der Exportdatei; die Größe der Übertragungshäppchen; wie `wait` lokal antwortet; welche Spalten wie `todoistKey`, `doneAt`, `past` oder `sent` die Übertragung mitnimmt; wie ein wiederholtes `upload` keine doppelten Anhänge erzeugt; womit die Kotlin-Tests SQLite ausführen; die genaue Aufteilung in Tasks.
