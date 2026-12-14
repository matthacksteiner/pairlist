# Pairlist Redesign – Design

Stand: 14.12.2026 · Basis: `main` @ `6cb268a`

## Warum

Das heutige Design wirkt langweilig: Systemschrift, gedecktes Grün auf Weiß, kaum Bewegung. Pairlist soll ruhig bleiben, aber moderner wirken. Die Referenz ist das Dribbble-Shot „TODO Logo Design“ (MAHMOD): flache Flächen, Nachtblau, Zitronengelb, große Rundungen, runde Haken, geometrische Schrift. Bewegung soll dazukommen, ohne eine UI-Library.

Gewählt wurden zwei Entwürfe aus der Entwurfsrunde (`.superpowers/brainstorm/…/richtungen.html`):

- **Hell = Richtung B „Hell & minimal“:** Weiß, viel Luft, große fette Überschrift, Zeilen mit feinen Trennlinien, Gelb nur als Akzent.
- **Dunkel = Richtung C „Dunkel“:** Nachtblau als Fläche, Zeilen als leicht abgesetzte Flächen, Gelb als Akzent.

Das Grün fällt komplett weg, auch aus Logo, Icons, Theme-Farbe und Android.

## Ziele

- Neues visuelles System für die gesamte Web-Oberfläche: Login, Seitenleiste, alle Ansichten, Dialoge, Toasts, leere Zustände.
- Neues Logo im Stil der Referenz, überall eingesetzt: Web, Favicon, Manifest, Android-Icon, Android-Widget.
- Wenige, spürbare Animationen, die Handlungen bestätigen (siehe „Bewegung“).
- Hell und Dunkel folgen der Systemeinstellung. Der vorhandene Schalter „System / Hell / Dunkel“ im Konto (`appearance` in `public/extras.js`) bleibt.

## Nicht-Ziele

- Keine UI-Library, kein Framework, kein Build-Schritt.
- Kein Umbau des Renderings: `app.js` baut Ansichten weiter per `innerHTML` neu auf.
- Keine neuen Funktionen, keine Änderung an Server-API oder Datenmodell.
- Keine Änderung der nativen Android-Logik (Java). Nur Ressourcen: Farben, Logo, Theme, Widget-Optik.

## Anti-Ziele (wäre ein Misserfolg, auch wenn es technisch läuft)

- Verspielt: kein Konfetti, kein Hüpfen, keine Dauerbewegung.
- Mehrere konkurrierende Akzentfarben. Gelb ist der einzige Akzent.
- Bewegung beim 8-Sekunden-Polling oder bei Änderungen des Partners. Die Liste darf nicht zucken, während man liest.
- Abhaken fühlt sich langsamer an als heute.
- Text oder Bedienelemente mit schlechtem Kontrast, zum Beispiel gelber Text auf Weiß.

## Vorgehen (Approaches)

Betrachtet wurden drei Wege:

1. **Neues CSS + View Transitions API** – gewählt. Design-Tokens als CSS-Variablen für Hell und Dunkel, Templates in `app.js` nur so weit angepasst, wie das Layout es braucht. Animationen entstehen, indem der bestehende Neuaufbau in `document.startViewTransition()` läuft und Elemente stabile `view-transition-name`s tragen. Wenig Code, passt zum Stack. Browser ohne Unterstützung bekommen keine Animation, die App funktioniert unverändert.
2. **Neues CSS + eigenes FLIP in JS** – läuft überall, aber deutlich mehr eigener Code für dasselbe Ergebnis.
3. **Rendering auf Zeilen-Diffing umbauen** – maximale Kontrolle, aber ein großer Umbau von `app.js`, für ein Redesign übertrieben.

Der Nutzer hat Weg 1 gewählt.

## Visuelle These

Ein ruhiges Papier-Werkzeug: Weiß (bzw. Nachtblau), große geometrische Typografie, feine Linien, ein einziger gelber Akzent, der nur dort auftaucht, wo etwas erledigt oder gerade aktiv ist.

## Visuelles System

### Schrift

- **Outfit** (SIL Open Font License), selbst gehostet als variable `woff2` unter `public/fonts/`, mit Lizenzdatei. Die CSP (`default-src 'self'`) erlaubt keine externen Quellen. Route in `server.js` (`files`-Map) und Eintrag im Service-Worker-Cache ergänzen.
- Nur diese eine Schrift. Gewichte 400, 500, 600, 700, 800.
- Ansichtsüberschrift („Heute“, „Eingang“, Projektname): 2.6rem, 800, `letter-spacing: -0.03em`. Zeilentitel 1rem, 500. Meta 0.75rem.

### Farben (Tokens)

| Token | Hell | Dunkel | Verwendung |
|---|---|---|---|
| `--bg` | `#ffffff` | `#121726` | Seite |
| `--surface` | `#f4f5f7` | `#1c2235` | Eingabefelder, Hover, Dialog-Abschnitte, Zeilen (nur dunkel) |
| `--ink` | `#121726` | `#f4f5f8` | Text, Icons, primäre Buttons (hell) |
| `--muted` | `#8a8f9c` | `#8c93a8` | Meta, Platzhalter, erledigte Titel |
| `--line` | `#eeeef0` | `#232a3d` | Trennlinien |
| `--accent` | `#fff46b` | `#fff46b` | Füllung des Hakens, Fortschritt, aktive Navigation, Fokus-Hintergrund |
| `--on-accent` | `#121726` | `#121726` | Inhalt auf Gelb |
| `--partner` | `#5f8cf2` | `#5f8cf2` | Nur Avatar und Zuweisung der zweiten Person, kein Akzent |
| `--danger` | `#e5484d` | `#ff7a7a` | Überfällig, Löschen, P1 |

Gelb erscheint nie als Text- oder Linienfarbe auf Weiß, sondern nur als Fläche mit dunklem Inhalt. Fokus-Ringe sind `--ink` (2px-Hairline bleibt in `px`, alles andere in `rem`). Prioritäten: P1 `--danger`, P2 `#f5a524`, P3 `--partner`, P4 ohne Farbe. Das ist die einzige Stelle mit mehr als zwei Farben und bleibt auf kleine Punkte beschränkt.

### Formen und Layout

- Rundungen: Buttons und Chips voll rund (`99rem`), Eingabefelder 0.9rem, Dialoge 1.5rem, Zeilen im Dunkelmodus 1.2rem.
- Hell: Aufgabenzeilen ohne Fläche, nur `--line`-Trennlinie. Dunkel: Zeilen als `--surface`-Fläche mit 0.5rem Abstand, wie im Entwurf C.
- Haken: 1.75rem-Kreis, Rand `--muted` (hell) bzw. `#4b5470` (dunkel); erledigt gefüllt mit `--accent`, Häkchen in `--on-accent`. Im Hellmodus bleibt der erledigte Kreis zusätzlich mit einer `--ink`-Hairline umrandet, damit er auf Weiß sichtbar ist.
- Kopf jeder Aufgabenansicht: große Überschrift, darunter eine Zeile mit Datum und Anzahl offener Aufgaben („Montag, 14. Dezember · 3 offen“).
- Fortschrittsbalken **nur in „Heute“** (0.35rem hoch). Erledigte Aufgaben haben kein Abschlussdatum, deshalb zählt der Balken aus `state.history`: erledigt = verschiedene Task-IDs mit Ereignis `complete` oder `repeat`, deren `created` auf das heutige lokale Datum fällt; offen = Anzahl der Zeilen in „Heute“ (inklusive Überfälliger). Wert = erledigt / (erledigt + offen); bei 0 Aufgaben kein Balken. Die Datumszeile lautet dann „… · 2 erledigt, 3 offen“. Keine Server-Änderung.
- Balkenfarbe: Hell `--ink` auf `--line` (Gelb wäre auf Weiß unsichtbar), Dunkel `--accent` auf `--line`.
- Seitenleiste: kein Kasten, Einträge als ruhige Liste; der aktive Eintrag bekommt eine `--accent`-Pille. Zähler rechtsbündig in `--muted`, mit Abstand zum Namen.
- Hinzufügen: breiter Button am Listenende „+ Aufgabe hinzufügen“ in `--surface` mit rundem `--ink`-Plus.
- Avatare: Kreise mit Initial, eigene Person `--accent`, Partner `--partner`. Im Kopf erscheinen sie **nur in der Ansicht eines geteilten Projekts** (ich + Partner dieses Projekts), nicht global, weil jedes Projekt einen eigenen Partner haben kann.
- Zuweisung in der Zeile: statt Icon + Name ein 1.4rem-Avatarkreis des Zugewiesenen am Zeilenende (Farbe wie oben), mit dem Namen als `aria-label` und `title`. Unzugewiesene Aufgaben ohne Avatar.
- Keine Schatten außer bei Dialog und Toast (ein weicher Schatten). Keine Verläufe.

### Logo

Ein abgerundetes Quadrat (Radius 25 %) in `--ink`/Nachtblau `#121726` mit zwei gelben (`#fff46b`) Haken nebeneinander, wie die bisherigen zwei Haken, nur in neuer Form: dicker Strich, runde Enden. Daneben die Wortmarke „Pairlist“ in Outfit 800. Einsatz:

- `public/icon.svg` (Favicon, Manifest), `brand` in `app.js`
- `manifest.webmanifest` und `<meta name="theme-color">`: Hell `#ffffff`, Dunkel `#121726` (zwei `theme-color`-Metas mit `media`)
- `android/src/main/res/drawable/logo.xml` (App-Icon), Widget `drawable/card.xml` und `layout/row.xml` auf Nachtblau/Gelb umstellen
- Android-Theme: neue Ressourcen `res/values/themes.xml` und `res/values-night/themes.xml` mit einem Day/Night-Theme (Fensterhintergrund `#ffffff` bzw. `#121726`, Akzent Nachtblau bzw. Gelb, passende Status- und Navigationsleiste), Manifest auf dieses Theme umstellen. Damit folgt der WebView (`targetSdk` 36) bei „System“ dem Dunkelmodus des Telefons, und der native Server-Dialog verliert das Material-Türkis. Grenze: Die Systemleisten folgen nur der Telefoneinstellung, nicht der In-App-Wahl „Hell/Dunkel“; dafür wäre Java nötig, das bleibt außen vor.

### Login und leere Zustände

Die grüne Landschaftsgrafik (`landscape` in `app.js`, `.art` in `extras.css`) entfällt. Login: Logo groß, Überschrift „Willkommen zurück“ in Outfit 800, Formular darunter, viel Weißraum, ein großes gelbes Haken-Motiv als einziges grafisches Element. Leerer Zustand: großer gelber Kreis mit dunklem Haken, darunter „Alles erledigt“.

## Bewegung

Alle Animationen kurz (150–450 ms), Kurve `cubic-bezier(0.2, 0.8, 0.2, 1)`. Bei `prefers-reduced-motion: reduce` keine View Transitions und keine Keyframes.

1. **Abhaken:** Klick füllt den Kreis sofort gelb (kurzer Pop auf 1.15) und zeichnet das Häkchen ein (CSS, `stroke-dashoffset`). Der API-Aufruf startet sofort wie heute. Der Neuaufbau, der die Zeile entfernt, läuft in einer View Transition: Die Zeile gleitet nach rechts und blendet aus, die darunterliegenden rücken weich nach. Damit das Häkchen sichtbar bleibt, startet der Neuaufbau frühestens 300 ms nach dem Klick.
2. **Ansichtswechsel:** Wechsel zwischen Seitenleisten-Einträgen als View Transition: Überschrift und Liste blenden mit leichtem Aufsteigen (0.6rem) ein, die alte Ansicht blendet aus. Die Seitenleiste bleibt stehen.
3. **Umsortieren:** Das optimistische Neuzeichnen nach Drag oder Tastatur läuft in einer View Transition, Zeilen gleiten an ihren neuen Platz.
4. **Dialoge und Toasts:** Öffnen und Schließen per CSS (`@starting-style`, `transition-behavior: allow-discrete`): Dialog skaliert von 0.96 und blendet ein, Backdrop blendet ein. Kein JS.
5. **Fortschrittsbalken:** Breite animiert per CSS-Transition.

Regeln für View Transitions:

- Nur nach einer eigenen Handlung (Klick, Tastatur, Drag). Neuaufbau durch Polling, `wait`, Fokus-Rückkehr oder Partner-Änderungen läuft ohne Transition.
- Jede Aufgabenzeile trägt `view-transition-name: task-<id>`. Temporäre IDs (negativ) bekommen `task-tmp<abs>`. Namen müssen pro Ansicht eindeutig sein.
- Ohne `document.startViewTransition` (ältere Browser) direkt neu aufbauen.
- Läuft bereits eine Transition, wird die neue übersprungen und sofort neu aufgebaut, damit nichts hängt.

## Constraints

- Plain JS als ES-Module, kein Build. CSS mit `rem` statt `px`, Hairlines (1–2px Linien, Fokus) dürfen `px` bleiben.
- Prettier-Format des Repos (`pnpm run check`) muss grün bleiben, ebenso alle Tests.
- CSP bleibt unverändert, also keine Inline-Styles und keine externen Ressourcen.
- Bestehende Barrierefreiheit (Tastatur-Reorder, Labels, Fokus) darf nicht schlechter werden.
- Ziel-Browser: aktuelles Chrome/Android-WebView, Safari, Firefox. View Transitions als Verbesserung, nicht als Voraussetzung.
- CSS bleibt bei den Komponenten: `style.css` (Grundlayout), `extras.css` (Zusatzansichten), `compose.css` (Aufgabendialog, von Codex in `6cb268a` neu). Keine neue Sammeldatei; Tokens zentral in `style.css`.

## Entscheidungen des Nutzers

- Hell = Entwurf B, Dunkel = Entwurf C.
- Grün komplett raus, neues Logo im Stil der Referenz.
- Weg 1: CSS + View Transitions, keine Library.

## Entscheidungen des Autors (zur Prüfung)

- Outfit als einzige Schrift, selbst gehostet.
- Logo mit zwei Haken, um das „Pair“ zu behalten.
- Fortschrittsbalken nur in „Heute“, gezählt aus der Aktivitätshistorie (Definition oben).
- Balken im Hellmodus in `--ink`, erledigter Haken mit `--ink`-Hairline (Kontrast).
- Avatare im Kopf nur in geteilten Projekten; Zuweisung in der Zeile als Avatarkreis.
- Android: Day/Night-Theme als Ressourcen, keine Java-Änderung.
- Keine Transition bei Polling und Partner-Änderungen.
- Abhaken wartet 300 ms bis zum Neuaufbau.

## Dem Builder überlassen

- Genaue Abstände, Dialog-Layouts im Detail, Hover-Zustände, im Rahmen der Tokens.
- Aufteilung der View-Transition-Hilfsfunktion (eine kleine Funktion in `app.js` genügt).
- Wie die Android-Widget-Zeilen farblich genau aussehen, solange Nachtblau/Gelb.

## Prüfung

- Bestehende Tests und Prettier grün.
- Screenshots in Chrome for Testing: Login, Heute, Projekt, Kalender, Aufgabendialog, Konto, jeweils Hell und Dunkel, Breite 390px und 1280px; zusätzlich mit `prefers-reduced-motion`.
- Auf dem Galaxy: Debug-APK bauen, Icon, Widget und Theme prüfen.
