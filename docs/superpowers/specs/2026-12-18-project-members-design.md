# Projekte mit mehreren Mitgliedern

Stand: 18.12.2026

## Absicht

Heute teilt ein Projekt genau zwei Personen: den Besitzer und einen Partner (`projects.partner`). Matthias möchte eine Liste auch mit zwei oder drei weiteren Personen teilen können. Alle Mitglieder sehen und bearbeiten alle Aufgaben des Projekts, genau wie der Partner heute. Nur der Besitzer fügt Mitglieder hinzu oder entfernt sie.

## Ziele

- Ein Projekt hat einen Besitzer und beliebig viele Mitglieder. Es gibt keine feste Obergrenze (jedes Mitglied muss ein registriertes Konto sein, das begrenzt die Zahl ohnehin), die Oberfläche ist auf eine Handvoll Leute ausgelegt.
- Mitglieder haben dieselben Rechte wie der Partner heute: Aufgaben anlegen, bearbeiten, erledigen, verschieben, löschen, kommentieren, Dateien anhängen, Abschnitte anlegen, das Projekt für sich selbst einsortieren und favorisieren.
- Nur der Besitzer ändert Namen und Mitglieder und löscht das Projekt (wie heute).
- Zuweisen geht an den Besitzer oder ein beliebiges Mitglied. Bei zwei Personen heißt „niemand Bestimmtes“ weiter „Beide“, ab drei „Alle“; technisch bleibt es `assigned = 0` (Entscheidung Claude).
- Live-Updates erreichen den Besitzer und alle Mitglieder. Erinnerungen ohne Zuweisung gehen an alle Beteiligten, zugewiesene Erinnerungen und Zuweisungsmeldungen weiter nur an die zugewiesene Person (wie heute).
- Web und Android können mehrere Mitglieder anzeigen und verwalten.
- Bestehende geteilte Projekte laufen nach dem Update ohne Zutun weiter.

## Nicht-Ziele

- Keine Rollen (nur lesen, Admin). Alle Mitglieder sind gleichberechtigt, der Besitzer verwaltet.
- Kein Einladen durch Mitglieder.
- Der Todoist-Import behält genau einen optionalen Partner pro Projekt. Weitere Mitglieder fügt der Besitzer danach hinzu.
- Einladungscodes für neue Konten ändern sich nicht (weiter nur das erste Konto in der App, sonst per CLI).
- Kein Umbenennen der App, und die Texte „Partner einladen“ im Konto bleiben.
- Keine eigene Farbe pro Person. Alle anderen Personen bekommen die Partner-Farbe und ihren Anfangsbuchstaben.

## Anti-Ziele

- Der Server liefert einem entfernten Mitglied ab sofort nichts mehr aus dem Projekt: keine Aufgaben, Aktivität, Benachrichtigungen, Abschnitte, Widget-Einträge oder Erinnerungen. Lokal gespeicherte Daten auf seinen Geräten verschwinden beim nächsten erfolgreichen Abgleich, genau wie heute beim Entziehen des Partners. Bereits angezeigte System-Benachrichtigungen räumen wir nicht zusätzlich auf.
- Ein Update darf keinen bestehenden Partner verlieren.
- Eine ältere Android-App darf beim Umbenennen eines Projekts nicht unbemerkt Mitglieder entfernen, die sie gar nicht anzeigt (siehe Kompatibilität).

## Ansätze

1. **Tabelle `members(p, u)` ersetzt die Spalte `partner` (gewählt).** Jede Rechteprüfung lautet „Besitzer oder Mitglied“. Sauber, ohne Grenze. Alle rund 20 Stellen mit `partner` in `server.js`, `service.js`, `todoist.js` werden angepasst.
2. `partner` behalten und nur weitere Personen in eine neue Tabelle. Weniger Migration, aber jede Prüfung an zwei Stellen. Verworfen, weil fehleranfällig.
3. Mitglieder als JSON-Liste in `projects`. Abfragen in SQLite umständlich und ohne Index. Verworfen.

## Datenmodell

- Neue Tabelle `members(p INTEGER REFERENCES projects(id) ON DELETE CASCADE, u INTEGER, PRIMARY KEY(p,u))` und ein Index auf `u`. `PRAGMA foreign_keys=ON` ist schon gesetzt.
- Migration in der bestehenden Migrations-Transaktion in `server.js`: Hat `projects` noch die Spalte `partner`, kommen alle `partner IS NOT NULL` als Zeile nach `members`. Danach fallen der Trigger `project_unshared` und die Spalte `partner` weg (`ALTER TABLE projects DROP COLUMN partner`).
- Der Trigger `project_unshared` wird ersetzt durch einen Trigger `AFTER DELETE ON members`, der dasselbe für `OLD.u` und `OLD.p` tut: die eigene Projektverschachtelung des entfernten Mitglieds aufräumen (`projectParents`).
- Beim Entfernen eines Mitglieds: Aufgaben, die ihm zugewiesen waren, gehen auf `assigned = 0` (wie heute beim Entziehen des Partners). Seine Positionen und Favoriten bleiben liegen wie heute; sie sind ohne Mitgliedschaft unsichtbar.

## Rechteprüfung

Ein Ausdruck für „Projekte, die u sieht“: `SELECT id FROM projects WHERE owner=? UNION SELECT p FROM members WHERE u=?`. Er ersetzt jedes `owner=? OR partner=?` in Tasks, Widget, Aktivität, Report, Abschnitten, Erinnerungen und Benachrichtigungen. Die Benachrichtigungs-Abfrage prüft „n.u ist Besitzer oder Mitglied des Projekts“.

Eine kleine Funktion `people(p)` in `service.js` liefert Besitzer plus alle Mitglieder und ersetzt jedes `owner, partner`:

- `notify` (Live-Updates): alle aus `people(p)`. Beim Ändern der Mitglieder werden bisherige und neue Mitglieder benachrichtigt, damit auch Entfernte sofort neu laden. Beim Löschen eines Projekts werden die Empfänger vor dem Löschen erfasst.
- Erinnerungen: `assigned ≠ 0` an die zugewiesene Person, sonst an alle aus `people(p)`.
- Zuweisungsmeldung: unverändert an die zugewiesene Person.

## API

- `state.projects[]` bekommt `members: [{id, name}]` (ohne Besitzer, sortiert nach Hinzufügen). Für ältere Android-Apps bleiben `partner` (ID) und `guest` (Name) erhalten und zeigen auf das erste Mitglied, sonst `null`.
- `project` (Besitzer, bestehendes Projekt) nimmt optional `members: ["name", …]` entgegen: die vollständige neue Liste von Benutzernamen. Leer heißt nicht geteilt. Fehlt das Feld, bleiben die Mitglieder unverändert. Unbekannte Namen und der eigene Name werden mit einer Fehlermeldung abgelehnt, doppelte Namen still zusammengefasst. Keine eigene Obergrenze, es gilt die bestehende Größenbegrenzung für Requests.
- Die Clients schicken `members` nur, wenn der Besitzer das Feld im Dialog tatsächlich geändert hat. Ein reines Umbenennen oder Verschieben fasst die Mitglieder so nicht an, auch wenn der Dialog einen veralteten Stand zeigt.
- `save` akzeptiert als `assigned`: 0, den Besitzer oder ein Mitglied.

### Kompatibilität mit älteren Android-Apps

Alte Apps schicken beim Speichern des Projektdialogs immer `guest` und nie `members`.

- `guest` gleich dem Namen eines aktuellen Mitglieds, oder leer bei einem Projekt ohne Mitglieder: Mitglieder bleiben unverändert. So entfernt ein Umbenennen in einer alten App niemanden.
- Sonst, bei höchstens einem Mitglied: Die Liste wird zu genau `[guest]` bzw. leer, also das bisherige Verhalten.
- Sonst, bei zwei oder mehr Mitgliedern: Der Server lehnt die Änderung mit „Update the app to change several members“ ab (409) und ändert nichts. So kann eine alte App keine Mitglieder entfernen, die sie nicht anzeigt.
- Kommen `members` und `guest` zusammen, gilt `members`. `members: null` heißt unverändert. Die neue Android-App schickt `members` (Liste oder `null`) und zusätzlich `guest` mit dem ersten Mitglied, damit ein noch nicht aktualisierter Server beim Umbenennen den Partner nicht entfernt.

Mit drei oder mehr Personen zeigt eine alte App bei Aufgaben, die einem weiteren Mitglied zugewiesen sind, ggf. einen falschen Namen, und ihr Editor setzt eine solche Zuweisung beim Bearbeiten auf „Beide“ zurück. Das ist bis zum App-Update hingenommen (Entscheidung Claude, siehe unten). Die Web-App kommt vom selben Server und ist nach dem Neuladen aktuell.

## Oberfläche (Web und Android)

- Teilen-Dialog: ein Feld „Teilen mit“, Benutzernamen durch Komma getrennt, vorbefüllt mit den aktuellen Mitgliedern. Hinweis: „Sie können alle Aufgaben bearbeiten. Namen löschen, um den Zugriff zu entziehen.“ Vor dem Speichern eine Rückfrage, die neue und entfernte Personen nennt.
- Kopf eines geteilten Projekts: die Avatare aller Personen außer mir, dazu mein eigener.
- Zuweisen-Auswahl und -Chip: „Alle“, dann Besitzer und alle Mitglieder.
- Avatar an einer Aufgabe: Name der zugewiesenen Person aus Besitzer und Mitgliedern.
- Filter und Aktivität („wer“): alle Personen aller sichtbaren Projekte, im Web auch der Personenfilter im Aktivitätsbericht (`public/extras.js`) und die Prüfung, ob die gewählte Person noch gültig ist (`public/app.js`, `reportPrefs.who`).
- „Geteilt“-Symbol in Seitenleiste und Projektlisten: wenn `members` nicht leer ist.
- Todoist-Import: unverändert ein Feld für eine Person. Server legt sie als Mitglied an. Der Undo-Schnappschuss (`snapshot` in `todoist.js`) nimmt die Mitglieder der Projekte geordnet auf, damit ein Undo ein inzwischen weiter geteiltes Projekt nicht löscht. Undo-Belege aus der Zeit vor dem Update scheitern danach mit „Import changed“; sie laufen ohnehin bald ab.

## Dokumentation und Betrieb

README (Abschnitt Teilen, Kurzbeschreibung), SECURITY.md und ANDROID.md beschreiben Projekte mit mehreren Mitgliedern statt „ein Partner“. Die Migration entfernt die Spalte `partner`; ein älterer Server-Build läuft danach nicht mehr gegen die Datenbank. Vor dem Update ein Backup der Datenbank anlegen, das steht im README beim Update-Hinweis.

## Tests

- Bestehende Tests in `collaboration.test.js` laufen über die Migration und das neue Feld weiter.
- Neu: drei Konten, zwei Mitglieder; beide sehen und bearbeiten, Zuweisung an das zweite Mitglied, Entfernen eines Mitglieds nimmt Sicht und Zuweisung weg, Migration eines alten `partner`-Werts, alter `guest`-Pfad (unverändert und geändert).
- Android: Unit-Tests der geteilten Logik, soweit vorhanden; `./gradlew` Tests und Lint.

## Entscheidungen von Claude (bitte prüfen)

- Alte Android-Apps dürfen Mitglieder nur bei Projekten mit höchstens einem Mitglied ändern (Sicherheit vor veraltetem Stand).
- Die Spalte `partner` wird gelöscht statt als tote Spalte behalten; dafür Backup-Hinweis.
- Alte Android-Apps können eine Zuweisung an ein drittes Mitglied beim Bearbeiten zurücksetzen. Hingenommen, weil eine Erkennung alter Clients mehr Aufwand ist als ein App-Update.
- Keine Versionsprüfung für gleichzeitige Mitglieder-Änderungen: nur der Besitzer ändert Mitglieder, und Clients schicken `members` nur bei echter Änderung.

## Dem Builder überlassen

- Genaue Wortlaute der Texte in beiden Sprachen.
- Ob die Zuordnung von Personen über eine kleine Hilfsfunktion pro Client läuft.
- Ob der Android-Teilen-Dialog Chips statt eines Kommafelds nutzt, solange das Verhalten gleich ist.
