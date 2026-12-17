# Wiederholung und Priorität wie in Todoist (Android und Web)

## Ziel

Die Wiederholung wählt man dort, wo man das Datum wählt, mit fertigen Vorschlägen statt mit einem Formular. Bisher klappte im Eingabefenster ein Formular auf (Art, Intervall, Berechnungsgrundlage, Enddatum), und einzelne Wochentage ließen sich gar nicht antippen. Die Priorität ist eine kurze Liste, aus der ein Tipp wählt.

Nicht dabei: Änderungen am Server oder am Parser, „endet nach n Malen“, Dauer, mehrere Aufgaben auf einmal.

## Ansätze

- **A – Wiederholung in der Datumsauswahl, wie Todoist (gewählt).** Eine Wiederholung braucht ohnehin ein Datum, und die Vorschläge hängen daran („Wöchentlich am Donnerstag“). Nachteil: „Heute“ über das Icon braucht auf Android einen Tipp mehr.
- B – eigenes Icon mit eigener Liste. Verworfen: zwei Stellen für eine Sache.
- C – das Formular aufräumen. Verworfen: Das Eingabefenster bliebe hoch, und die Wochentage fehlten weiter.

## Verhalten

Vorschläge, abgeleitet vom gewählten Tag: Keine, Täglich, Wöchentlich am Donnerstag, Werktags (Mo–Fr), Monatlich am 17., Jährlich am 17. Dezember, Benutzerdefiniert …

Benutzerdefiniert:

- Basiert auf: Fälligkeit oder Erledigung
- Alle: Zahl von 1 bis 365 und Stunden, Tage, Werktage, Wochen, Monate, Jahre
- Am, bei Wochen: die sieben Wochentage, mindestens einer
- Am, bei Monaten: am 17. · am 3. Donnerstag · am letzten Donnerstag · am letzten Tag
- Endet: nie oder am Datum, nicht vor der Fälligkeit

Eine Regel, die nur der Titel ausdrücken kann (etwa `monthly:15,-1`), steht als zusätzliche Wahl da und geht nicht verloren. Passt der gewählte Tag nicht zur Regel, rückt er auf den ersten passenden danach. „Kein Datum“ entfernt auch die Wiederholung.

Android: Zeile „Wiederholung“ unter der Uhrzeit im Datums-Sheet, dazu die Schnellwahl „Kein Datum“. Das Textfeld versteht auch „jeden Montag 8 Uhr“. Im Eingabefenster entfällt das Icon für die Wiederholung. Das Kalender-Icon öffnet direkt das Sheet und zeigt eine Wiederholung als Symbol neben dem Datum. Die Priorität erscheint als Karte über dem Eingabefenster, die Tastatur bleibt offen. Aufgabenansicht, Editor und „Planen“ in der Benachrichtigung nutzen dasselbe Sheet. Erinnerung, Enddatum und Import bleiben ohne Wiederholung.

Web: Der Chip „Datum“ öffnet ein Popover mit Textfeld, Schnellwahl, Monat, Uhrzeit und Wiederholung. Tag und Schnellwahl schließen es, Uhrzeit und Wiederholung wirken sofort und lassen es offen. „Benutzerdefiniert“ ersetzt den Inhalt des Popovers. Auf schmalen Bildschirmen ist es ein Sheet von unten. Der Chip „Wiederholung“ entfällt, die Priorität ist eine Liste am Chip. Alles geht mit der Tastatur; Escape schließt nur das oberste.

Die Uhrzeit beim Datum ist die Erinnerung an diesem Tag, wie bisher auf Android (`2026-12-17-when-picker-design.md`).

Eine erledigte Aufgabe hat keine Zeile für die Wiederholung.
