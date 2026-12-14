# Android-Widgets wie bei Todoist

## Ziel

Auf dem Android-Homescreen gibt es die zwei Todoist-Widgets: eine konfigurierbare Aufgabenliste und einen 1×1-Plus-Button zum Erfassen. So lassen sich Aufgaben sehen, abhaken und anlegen, ohne erst durch die App zu navigieren.

Nicht dabei: das Produktivitäts- bzw. Karma-Widget, Ziele und Streaks (vom User ausgeschlossen), eine eigene Schnellerfassungsmaske neben dem `Editor` und Widgets auf iOS oder im Web.

## Ansätze

- **A – Plus öffnet die App direkt im bestehenden `Editor` (gewählt).** Ein Intent-Extra auf `MainActivity` navigiert zu `task/0`, wobei das Projekt aus dem Widget schon vorbelegt ist. Smart-Parsing und Chips kommen damit gratis mit, und es gibt nur eine Eingabemaske.
- B – eine eigene, durchsichtige Schnellerfassungs-Activity wie bei Todoist. Verworfen, weil daraus eine zweite Maske würde, die mit dem `Editor` auseinanderläuft.

## Widget 1: Aufgabenliste (bestehendes `Widget` ersetzen)

- Beim Platzieren öffnet sich eine Konfigurations-Activity. Dort wählt man, was das Widget zeigt: Inbox, Heute, Demnächst, ein Projekt oder ein Favorit. Die Auswahl wird pro `appWidgetId` gespeichert. Ein lange gedrücktes Widget lässt sich neu konfigurieren (`widgetFeatures="reconfigurable"`). Bereits platzierte Widgets fallen ohne Konfiguration auf „Heute“ zurück. *(Meine Entscheidung: „Heute“ kommt der bisherigen Liste „nächste Aufgaben“ am nächsten.)*
- Oben steht der Titel der Liste mit der Zahl der offenen Aufgaben, rechts der Plus-Button. Darunter folgt eine scrollbare Liste (Glance `LazyColumn`) aller passenden Aufgaben, nicht mehr nur vier.
- Jede Zeile hat einen Kreis zum Abhaken, den Titel, das Fälligkeitsdatum und eine Prioritätsfarbe am Kreis.
- Die Daten berechnet das Widget lokal mit `visible()` und `sorted()` aus `shared/Views.kt` auf `Repo.state`. Der Online-Abruf über den Endpunkt `widget` entfällt. Der Server-Endpunkt bleibt vorerst stehen, damit ältere Clients weiter funktionieren.
- Abhaken läuft über eine Glance-`ActionCallback`, die dieselbe Logik nutzt wie `PairModel.toggle`. Wiederkehrende Aufgaben, Alarme und die Offline-Warteschlange (`Repo.write("toggle", …)`) verhalten sich also genau wie in der App. Dafür wird die Logik aus `PairModel.toggle` in eine Funktion ohne UI-Abhängigkeit gezogen, die beide aufrufen.
- Ein Tipp auf eine Zeile öffnet die App mit dieser Aufgabe im `Editor`. Ein Tipp auf den Titel öffnet die App in der gewählten Ansicht.
- Ist der User nicht angemeldet, zeigt das Widget wie bisher „Anmelden“. Ist die Liste leer, steht dort „Alles erledigt“.

## Widget 2: Aufgabe hinzufügen (neu, 1×1)

- Das Widget zeigt nur das Plus-Icon im Pairlist-Akzent. Ein Tipp öffnet `MainActivity` direkt im `Editor` für eine neue Aufgabe.
- Dazu kommt ein eigener `GlanceAppWidgetReceiver` mit eigener `appwidget-provider`-XML und eigenem Vorschau-Label.

## Gemeinsam

- `MainActivity` wertet Intent-Extras aus (`open_task`, `new_task` mit optionalem Projekt, `open_view`), auch in `onNewIntent`.
- `updateWidget` aktualisiert beide Widget-Typen und wird an denselben Stellen aufgerufen wie heute (`SyncWorker`, `PairApplication`). Zusätzlich läuft es nach jedem lokalen Schreibvorgang, damit ein Haken in der App sofort im Widget erscheint.
- Die Texte gibt es auf Deutsch und Englisch in `values/strings.xml` und `values-de/strings.xml`. Die Farben kommen aus `Tokens`, Hell- und Dunkelmodus folgen dem System.
- In `ANDROID.md` werden Widget-Beschreibung und Testcheckliste angepasst.

## Offen für die Umsetzung

Die genaue Optik der Zeilen und die Prioritätsfarben richten sich nach `TaskRow` und `Tokens`. Wie die Konfigurations-Activity aussieht, entscheidet die Umsetzung, solange sie im Theme der App bleibt und dieselben Ansichten wie die Seitenleiste anbietet.
