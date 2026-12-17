# Unteraufgaben wie in Todoist (Android und Web)

## Ziel

Unteraufgaben entstehen dort, wo man sie braucht: in der geöffneten Aufgabe oder durch Einrücken in der Liste. Das Auswahlfeld „Übergeordnete Aufgabe“ beim Anlegen verwirrt und entfällt. Die Liste zeigt auch in Android, wie weit eine Aufgabe ist. Eine Aufgabe und ihre Unteraufgaben gehören beim Erledigen, Wiederholen und Löschen zusammen.

Nicht dabei: eine Einstellung oder Rückfrage zum Zurücksetzen, unerledigbare Aufgaben, Verschieben einer Aufgabe mit Unteraufgaben in ein anderes Projekt, „Rückgängig“ für wiederkehrende Aufgaben in Android.

## Ansätze

- **A – Anlegen aufräumen, Android-Liste nachziehen, Abhaken ändern (gewählt).**
- B – nur das Feld streichen. Verworfen: Android bleibt ohne Überblick, und beim Abhaken bleiben offene Unteraufgaben verwaist zurück.
- C – Todoist vollständig nachbauen, mit Einstellung und Rückfrage beim Zurücksetzen. Verworfen: lohnt sich für zwei Personen nicht.

## Schritt 1: Anlegen und Anzeigen

**Anlegen.** Im Eingabefenster enthält „Mehr“ nur noch Etiketten und den Hinweis zur Schreibweise. Beim Bearbeiten bleibt das Feld für die übergeordnete Aufgabe, weil Ziehen in „Heute“ und „Demnächst“ nicht geht.

**Fortschritt.** Jede Aufgabe mit Unteraufgaben zeigt „erledigt/gesamt“ ihrer direkten Unteraufgaben, in beiden Listen und in der geöffneten Aufgabe nach derselben Zählung. Stehen Unteraufgaben in der Liste darunter, ist die Zahl zusammen mit einem Pfeil die Schaltfläche zum Einklappen. Sonst (alle erledigt und ausgeblendet, oder nicht Teil der Ansicht) steht sie ohne Pfeil bei den übrigen Angaben.

**Einklappen in Android.** Gilt pro Gerät, Server und Aufgabe und in allen Listen, wie im Web. Zieht man eine Aufgabe unter eine eingeklappte, klappt diese auf, und die Aufgabe steht am Ende ihrer Unteraufgaben.

## Schritt 2: Erledigen, Wiederholen, Löschen

**Erledigen.** Wer eine Aufgabe erledigt, erledigt alle offenen Unteraufgaben auf jeder Ebene mit, auch wiederkehrende. Jede steht einzeln in der Aktivität, damit der Tagesfortschritt stimmt. Wer sie von Hand wieder öffnet, öffnet nur sie selbst.

**Rückgängig.** Wurden Unteraufgaben miterledigt, sagt eine Meldung das mit Anzahl und bietet „Rückgängig“ an, in Web und Android. Es öffnet die Aufgabe und genau die miterledigten wieder. Im Web wirkt auch die Taste wie bisher, dort auch bei wiederkehrenden Aufgaben: Dafür speichert der Client wie bisher die alten Werte zurück, nun auch die der zurückgesetzten Unteraufgaben, und erledigt die vorher erledigten wieder. Ob die Aufgabe weitergerückt ist, erkennt er am aktuellen Stand, damit es auch nach einem Abschluss ohne Verbindung stimmt.

**Mehrere auf einmal (Web).** Sind eine Aufgabe und eine ihrer Unteraufgaben ausgewählt, gilt nur die obere, die untere kommt mit. Das gilt beim Löschen und beim Erledigen, dort nur unter den noch offenen: Eine offene Unteraufgabe einer schon erledigten Aufgabe wird selbst erledigt. Die Rückfrage zählt jede betroffene Aufgabe einmal, „Rückgängig“ gilt für die ganze Auswahl.

**Wiederholen.** Rückt eine wiederkehrende Aufgabe auf den nächsten Termin, gilt der Durchlauf als erledigt, offene Unteraufgaben stehen dafür einzeln in der Aktivität, und alle Unteraufgaben auf jeder Ebene sind für den nächsten offen. Datum und Erinnerung einer Unteraufgabe rücken um gleich viele Tage weiter wie die Aufgabe, egal ob sie vorher erledigt war, sonst wäre sie sofort überfällig. Unberührt bleiben:

- Frühere Termine einer wiederkehrenden Unteraufgabe. Der Server legt beim Erledigen eine Kopie an, die er bisher nicht von einer normalen Aufgabe unterscheiden kann. Eine neue Spalte `past` kennzeichnet sie. Bestehende Kopien erkennt die Umstellung an zwei Merkmalen zusammen: Daneben steht eine ältere wiederkehrende Aufgabe mit gleichem Titel, und in der Aktivität wurde die Kopie weder angelegt noch erledigt, was bei jeder normalen Aufgabe steht. Diese Kopien zählen auch nicht im Fortschritt.
- Unteraufgaben mit eigener Wiederholung. Sie behalten Status und Datum und folgen ihrem eigenen Rhythmus, auch wenn er beendet ist.

**Löschen.** Löschen entfernt die Unteraufgaben auf jeder Ebene mit. Die Rückfrage nennt ihre Anzahl.

## Schnittstelle

`toggle` und `delete` bekommen ein optionales Feld `below`, eine Liste von IDs:

- `toggle` ohne `below` verhält sich wie oben. Mit `below` betrifft es genau die genannten Unteraufgaben, eine leere Liste also keine. So öffnet „Rückgängig“ genau die richtigen. Die Antwort nennt in `below`, was mit umgeschaltet oder zurückgesetzt wurde. Rückt die Aufgabe weiter, stehen in `moved` dazu die neuen Daten und Erinnerungen, damit sie auch stimmen, wenn die Verbindung gleich danach abbricht. Beim Rückgängigmachen erkennt der Client die miterledigten am gleichen Zeitpunkt (`doneAt`), weil sich lokale IDs beim Abgleich ändern.
- `delete` braucht in `below` alle Unteraufgaben, die der Client kennt. Fehlt eine, weil die andere Person sie gerade angelegt hat, lehnt der Server mit 409 ab und löscht nichts. Ohne `below` gilt der bisherige Fehler, also auch für ältere Apps.

Alles läuft in einer Transaktion und erhöht die Version jeder betroffenen Aufgabe.

**Offline.** Web und Android rechnen das Miterledigen und Löschen in ihrer Vorschau nach. Lokale IDs in `below` werden beim Abgleich ersetzt wie bei `parent`. Wird eine Änderung nach einem Konflikt verworfen, gehen auch spätere Änderungen an den Unteraufgaben mit, die sie betroffen hätte, und was wiederum von diesen abhängt. Den nächsten Termin kennt nur der Server. Bis der Abschluss einer wiederkehrenden Aufgabe übertragen ist, sind deshalb auch ihre Unteraufgaben und das Löschen der Aufgaben darüber gesperrt („Bitte zuerst synchronisieren“).

Reihenfolge beim Ausliefern: zuerst der Server, dann die Android-App.

## Entscheidungen beim Bauen

Form und Platz der Zahl in der Zeile, Wortlaut der Meldungen, Namen im Code.
