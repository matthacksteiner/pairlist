# Datum und Uhrzeit auf einer Seite (Android)

## Ziel

Datum und Uhrzeit wählt man auf Android in einem einzigen Sheet im Theme der App. Bisher gingen zwei Systemdialoge nacheinander auf: bei der Uhrzeit war das Datum nicht mehr zu sehen, und das Türkis passte nicht zur App. Die runde Uhr fällt weg.

Nicht dabei: die Web-App, Wiederholungen im Textfeld, Dauer, frei wählbare Standard-Uhrzeiten.

## Ansätze

- **A – ein eigenes Sheet für alle Stellen (gewählt).** Aufbau wie bei TickTick (Schnellwahl, Kalender, Uhrzeit), dazu das Textfeld von Todoist mit dem vorhandenen Parser.
- B – die Dialoge von Material 3 im Theme. Verworfen: weiterhin zwei Schritte, und die Uhrzeit wäre wieder eine runde Uhr oder ein Formular.
- C – eine Seite innerhalb des Aufgaben-Sheets. Verworfen: Das Aufgaben-Sheet ist nur so hoch wie sein Inhalt, die Uhrzeit läge oft unter dem Rand. Editor, Benachrichtigung und Import bräuchten zusätzlich eine zweite Hülle.

## Verhalten

- Kopf: zurück, Titel, darunter die aktuelle Wahl in Worten, rechts „Speichern“. Was noch fehlt oder nicht geht, steht an derselben Stelle.
- Textfeld: „morgen 8 Uhr“ stellt Kalender und Uhrzeit sofort um. Erkanntes ist markiert wie im Titel. Wird der Text gelöscht, gilt wieder die Wahl davor. Ein Tipp auf Tag oder Uhrzeit leert das Feld. Unverstandenes und Wiederholungen lassen sich nicht speichern.
- Schnellwahl: Heute, Morgen, Wochenende, Montag.
- Kalender: ein Monat, wischen oder Pfeile, immer sechs Zeilen hoch, damit nichts springt.
- Uhrzeit: 9:00, 12:00, 18:00 oder ein Feld für Ziffern (`9`, `930`, `1845`, bei 12-Stunden-Anzeige auch `6:30 pm`).

| Stelle | Uhrzeit |
| --- | --- |
| Aufgabe → Datum, Editor → Datum, Benachrichtigung → Planen | freiwillig |
| Aufgabe → Erinnerung, Editor → Erinnerung | nötig, nur in der Zukunft |
| Enddatum einer Wiederholung, Todoist-Import | keine |

Eine Uhrzeit beim Datum setzt die Erinnerung auf diesen Tag, wie „morgen 8 Uhr“ im Titel. Wer sie dort herausnimmt, entfernt die Erinnerung. Eine Erinnerung an einem anderen Tag als der Fälligkeit bleibt ohne neue Uhrzeit unberührt.

## Umsetzung

`ui/When.kt` enthält das Sheet und die Funktionen `clock`, `typedWhen` und `Task.dated` (getestet in `WhenTest`). `pickDate` und `pickAlarm` entfallen. Die Ein-Tipp-Vorschläge („In einer Stunde“, „Morgen“ …) bleiben.
