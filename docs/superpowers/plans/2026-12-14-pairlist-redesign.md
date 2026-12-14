# Pairlist Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Pairlist bekommt das neue helle/dunkle Design aus dem Spec (Outfit, Nachtblau/Gelb, neues Logo, kein Grün) und wenige Animationen über die View Transitions API.

**Architecture:** Design-Tokens als CSS-Variablen in `style.css`, Templates in `app.js` nur so weit angepasst, wie das Layout es braucht. Ein neues kleines Modul `public/motion.js` kapselt View Transitions und die reinen Hilfsfunktionen (Namen, Heute-Fortschritt), damit sie in Node testbar sind. Rendering bleibt `innerHTML`-basiert.

**Tech Stack:** Plain JS (ES-Module, kein Build), CSS, Node 24 `node:test`, Prettier 3.10.2, Android-Ressourcen (XML).

**Spec:** `docs/superpowers/specs/2026-12-14-pairlist-redesign-design.md`

## Global Constraints

- Keine UI-Library, kein Framework, kein Build-Schritt.
- Keine Server-API- oder Datenmodell-Änderung; `server.js` nur in der `files`-Map (neue statische Dateien).
- Keine Java-Änderung unter `android/src/main/java`.
- CSS in `rem`; nur Hairlines (1–2px Linien, Fokus-Ring) in `px`. Keine Inline-Styles im Markup (CSP `default-src 'self'` blockiert sie); `element.style.*` per JS ist erlaubt.
- Keine externen Ressourcen zur Laufzeit; Schrift selbst gehostet unter `public/fonts/`.
- Tokens exakt wie im Spec: Hell `--bg #ffffff`, `--surface #f4f5f7`, `--ink #121726`, `--muted #8a8f9c`, `--line #eeeef0`; Dunkel `--bg #121726`, `--surface #1c2235`, `--ink #f4f5f8`, `--muted #8c93a8`, `--line #232a3d`; beide `--accent #fff46b`, `--on-accent #121726`, `--partner #5f8cf2`; `--danger` Hell `#e5484d`, Dunkel `#ff7a7a`; P2 `#f5a524`.
- Gelb nie als Text- oder Linienfarbe auf Weiß. Balken im Hellmodus `--ink`, im Dunkelmodus `--accent`.
- Animationen 150–450 ms, Kurve `cubic-bezier(0.2, 0.8, 0.2, 1)`; bei `prefers-reduced-motion: reduce` keine View Transitions, keine Keyframes, keine Transitions.
- View Transitions nur nach eigener Handlung (Klick, Tastatur, Drag), nie bei Polling, `wait`, Fokus-Rückkehr oder Partner-Änderungen.
- Dunkelmodus über das bestehende `data-theme="dark"` auf `<html>` (gesetzt von `applyTheme()` in `app.js`); keine zweite Mechanik.
- `pnpm run check` (Prettier + alle Tests) bleibt grün. Prettier-Format des Repos (Spaces) gilt, nicht Tabs.
- Service-Worker-Shell: jede neue statische Datei in `shell` (`public/sw.js`) und `shellName` auf `pairlist-shell-v1.4.0` anheben.

## Review Focus

1. **Doppelklick auf den Haken** während der 300-ms-Wartezeit: Der zweite Klick darf keinen zweiten Request mit veralteter Version senden (sonst 409-Toast). Erwartet: Button nach dem ersten Klick deaktiviert. → Task 5, Step 2.
2. **Doppelte `view-transition-name`** im DOM (gleiche Task-ID zweimal, etwa in Kalender und Liste): Chrome bricht die Transition ab und wirft `InvalidStateError`. Erwartet: Namen eindeutig, Fehler abgefangen, Ansicht trotzdem aktualisiert. → Task 1 (`nameRows` dedupliziert) und Task 5, Step 4.
3. **Polling während der Nutzer tippt oder eine Transition läuft:** Suche verliert Fokus nicht, keine Animation. → Task 5, Step 5.
4. **Offline-Aufgaben mit negativer ID:** Name `task-tmp<abs>`, kein ungültiger Bezeichner. → Task 1, Test `transitionName`.
5. **Reduzierte Bewegung:** keine Transition, sofortiges Update. → Task 1, Test `transition` + Task 6 Screenshot-Prüfung.

---

### Task 1: `public/motion.js` – View-Transition-Helfer und Heute-Fortschritt

**Files:**
- Create: `public/motion.js`
- Create: `motion.test.js`
- Modify: `server.js` (`files`-Map: `"/motion.js": ["public/motion.js", "text/javascript"]`)
- Modify: `public/sw.js` (`shell` + `shellName` → `pairlist-shell-v1.4.0`)

**Interfaces:**
- Produces:
  - `transitionName(id: number): string` → `"task-12"` für `12`, `"task-tmp3"` für `-3`.
  - `nameRows(root: ParentNode): void` – setzt `el.style.viewTransitionName = transitionName(+el.dataset.task)` auf jedes `[data-task]` unter `root`; ein zweites Element mit derselben ID bekommt `"none"`.
  - `transition(update: () => void, { animate = false } = {}): Promise<void>` – ruft `update` direkt auf, wenn `!animate`, `document.startViewTransition` fehlt, `matchMedia("(prefers-reduced-motion: reduce)").matches` oder bereits eine Transition läuft; sonst `document.startViewTransition(update)`. Resolved nach `updateCallbackDone`; Fehler der Transition (`finished`/`ready`-Rejections) werden geschluckt, Fehler aus `update` weitergereicht.
  - `localDay(ms: number): string` – lokales Datum `YYYY-MM-DD`.
  - `todayProgress(history: {action: string, task: number, created: number}[], open: number, day: string): {done: number, open: number, ratio: number} | null` – `done` = Anzahl verschiedener `task` mit `action` `"complete"` oder `"repeat"` und `localDay(created) === day`; `null`, wenn `done + open === 0`; `ratio = done / (done + open)`.

- [ ] **Step 1: Tests schreiben** in `motion.test.js` (Import `./public/motion.js`; `document`/`matchMedia` als Fakes auf `globalThis` setzen, wie `offline.test.js` es mit `localStorage` macht):
  - `transitionName`: `transitionName(12) === "task-12"`, `transitionName(-3) === "task-tmp3"`.
  - `todayProgress`: History `[{action:"complete",task:1,created:<heute 09:00>}, {action:"repeat",task:1,created:<heute 10:00>}, {action:"complete",task:2,created:<gestern>}, {action:"edit",task:3,created:<heute>}]`, `open = 3` → `{done:1, open:3, ratio:0.25}`; `todayProgress([], 0, day) === null`.
  - `transition` ohne `animate`: `update` wird synchron einmal aufgerufen, `startViewTransition` nie.
  - `transition` mit `animate` und Fake-`startViewTransition`: wird einmal mit `update` aufgerufen.
  - `transition` mit `animate`, aber `matchMedia(...).matches === true`: kein `startViewTransition`.
  - `transition` mit `animate`, während eine vorige Transition noch läuft (Fake gibt `finished` als offenes Promise zurück): zweiter Aufruf ruft `update` direkt.
  - `nameRows`: Fake-Root mit drei Elementen `data-task` `5`, `-2`, `5` → Namen `task-5`, `task-tmp2`, `none`.
- [ ] **Step 2:** `node --test motion.test.js` → FAIL (Modul fehlt).
- [ ] **Step 3:** `public/motion.js` mit den fünf Exporten oben implementieren.
- [ ] **Step 4:** `node --test motion.test.js` → PASS.
- [ ] **Step 5:** `server.js`-Route und `sw.js`-Shell ergänzen, `shellName` anheben. `pnpm run check` → alle Tests grün.
- [ ] **Step 6: Commit** `git add public/motion.js motion.test.js server.js public/sw.js && git commit -m "Add motion helpers for view transitions and today progress"`

### Task 2: Schrift und Design-Tokens

**Files:**
- Create: `public/fonts/outfit.woff2` (variable, Latin-Subset aus `@fontsource-variable/outfit`, Datei `files/outfit-latin-wght-normal.woff2`; exakte Paketversion in `public/fonts/OFL.txt` oben vermerken)
- Create: `public/fonts/OFL.txt` (Lizenztext aus `google/fonts` `ofl/outfit/OFL.txt`)
- Modify: `server.js` (`files`: `"/fonts/outfit.woff2": ["public/fonts/outfit.woff2", "font/woff2"]`, `"/fonts/OFL.txt": ["public/fonts/OFL.txt", "text/plain"]`; den `readFileSync`-Pfad nicht ändern; für `/fonts/` denselben `immutable`-Cache-Header wie `/icons.`)
- Modify: `public/sw.js` (`/fonts/outfit.woff2` in `shell`)
- Modify: `public/style.css` (`@font-face` + `:root`-Tokens + `:root[data-theme="dark"]`-Tokens; alte Variablen `--green`, `--soft`, `--line` ersetzen)
- Modify: `public/extras.css`, `public/compose.css` (alle Farbliterale und `--green`/`--accent`-Bezüge auf die neuen Tokens; bestehenden Dunkel-Block in `extras.css:9` auf die Tokens reduzieren)
- Modify: `public/index.html` (`<link rel="preload" href="/fonts/outfit.woff2" as="font" type="font/woff2" crossorigin>`)

**Interfaces:**
- Produces: CSS-Variablen `--bg --surface --ink --muted --line --accent --on-accent --partner --danger --p2 --ease` (`--ease: cubic-bezier(0.2, 0.8, 0.2, 1)`), Schriftfamilie `Outfit` als `font` auf `:root`. Alle späteren Tasks nutzen nur diese Variablen.

- [ ] **Step 1:** Schrift und Lizenz ablegen; `curl -sI http://127.0.0.1:<port>/fonts/outfit.woff2` liefert `200` und `content-type: font/woff2`.
- [ ] **Step 2:** Tokens und `@font-face` in `style.css`; Farbliterale in allen drei CSS-Dateien ersetzen.
- [ ] **Step 3: Prüfen:** `grep -nE "#13685f|#10564e|#e0efea|#edf3f0|--green|--soft" public/*.css public/*.js public/*.html` → keine Treffer. `pnpm run check` → grün.
- [ ] **Step 4: Prüfen im Browser** (Chrome for Testing, Dev-Server mit Testdaten, eigener Tab): `getComputedStyle(document.body).fontFamily` beginnt mit `Outfit`; `document.fonts.check("16px Outfit") === true`; mit `data-theme="dark"` ist `getComputedStyle(document.body).backgroundColor === "rgb(18, 23, 38)"`.
- [ ] **Step 5: Commit** „Add Outfit and light/dark design tokens, drop green“.

### Task 3: Logo, Theme-Farben, Android-Ressourcen

**Files:**
- Modify: `public/icon.svg` – 48×48, `rect rx="12" fill="#121726"`, zwei Haken in `#fff46b`, `stroke-width` 4, runde Enden, Pfade `M9 25l6 6 12-15` und `M21 25l6 6 12-15`.
- Modify: `public/app.js:81` (`brand`: gleiches `<img src="/icon.svg">` + Wortmarke; Klasse `brand` bleibt)
- Modify: `public/manifest.webmanifest` (`theme_color` und `background_color` `#ffffff`)
- Modify: `public/index.html` (zwei `theme-color`-Metas: `content="#ffffff" media="(prefers-color-scheme: light)"`, `content="#121726" media="(prefers-color-scheme: dark)"`)
- Modify: `android/src/main/res/drawable/logo.xml` (gleiches Motiv als Vector), `drawable/card.xml` (`#121726`), `layout/row.xml` (Textfarben hell auf Nachtblau, Akzent `#fff46b`)
- Create: `android/src/main/res/values/themes.xml`, `android/src/main/res/values-night/themes.xml` – Theme `Pairlist` mit Parent `android:Theme.DeviceDefault.DayNight.NoActionBar` bzw. `android:Theme.Material.NoActionBar` (Nacht) / `android:Theme.Material.Light.NoActionBar` (Tag); Items `android:windowBackground`, `android:colorAccent`, `android:statusBarColor`, `android:navigationBarColor`, `android:windowLightStatusBar` (Tag `true`, Nacht `false`). Tag: Hintergrund/Leisten `#ffffff`, Akzent `#121726`. Nacht: `#121726`, Akzent `#fff46b`.
- Modify: `android/src/main/AndroidManifest.xml` (`android:theme="@style/Pairlist"`)

- [ ] **Step 1:** Web-Assets ändern; im Browser `document.querySelectorAll('meta[name=theme-color]').length === 2`.
- [ ] **Step 2:** Android-Ressourcen ändern; `JAVA_HOME=/opt/homebrew/opt/openjdk@21 ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew assembleDebug` in `android/` → `BUILD SUCCESSFUL`.
- [ ] **Step 3:** `grep -rn "13685f\|142F30" public android/src/main/res` → keine Treffer. `pnpm run check` → grün.
- [ ] **Step 4: Commit** „New Pairlist logo, theme colors and Android day/night theme“.

### Task 4: Layout – Seitenleiste, Kopf, Zeilen, Login, leere Zustände

**Files:**
- Modify: `public/app.js`: `render()` (Kopf), `renderRows()` (Haken, Zuweisung), `auth()` (Login), leerer Zustand am Ende von `renderRows()`, Konstante `landscape` entfernen
- Modify: `public/style.css`, `public/extras.css` (`.art`-Regeln und `.welcome`-Landschaft entfernen)

**Interfaces:**
- Consumes: `todayProgress`, `localDay` aus Task 1; Tokens aus Task 2.
- Produces (für Task 5):
  - Haken-Button: `<button data-a="toggle:<id>" class="check" aria-label="…"><svg class="tick" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg></button>`; erledigte Zeilen haben weiterhin Klasse `done` an `.row`.
  - Kopf: `<header class="view-head"><h1>…</h1><p class="view-meta">…</p><div class="progress"><i></i></div></header>`; die Breite von `.progress i` setzt `app.js` per `element.style.width = ratio * 100 + "%"` (kein Inline-Style im Markup). Ohne Fortschritt kein `.progress`.
  - Klasse `ticked` an `.row` = sofort-Zustand nach Klick (gelb gefüllt, Häkchen gezeichnet).

- [ ] **Step 1: Kopf.** Unter dem `<h1>` die Zeile `view-meta`: Wochentag + Datum (`toLocaleDateString(lang, {weekday:"long", day:"numeric", month:"long"})`) und „N offen“ (`L("open")`, neue Übersetzung `open: "offen"`). In „Heute“ zusätzlich `todayProgress(state.history, <Zeilenanzahl>, today())`; ist das Ergebnis nicht `null`, Text „D erledigt, N offen“ (`L("done")` → `"erledigt"`) und `.progress`. In Projektansichten mit Partner: Avatare (`<span class="avatar me">`, `<span class="avatar partner">`, Initial, `title`/`aria-label` = Name) rechts im Kopf.
- [ ] **Step 2: Zeilen.** Toggle-Button wie im Interfaces-Block; Zuweisung statt `icon("user") + owner` als `<span class="avatar small me|partner" title="…" aria-label="…">X</span>` am Zeilenende. Restliche Meta-Angaben bleiben.
- [ ] **Step 3: CSS** für Seitenleiste (aktiver Eintrag `--accent`-Pille, Zähler `--muted`, kein Kasten), Kopf (2.6rem/800/`-0.03em`), Zeilen (Hell: `--line`-Trennlinie, Dunkel: `--surface`-Fläche, Radius 1.2rem, Abstand 0.5rem), `.check` (1.75rem, Rand wie Spec, `.done`/`.ticked` gefüllt `--accent`, Häkchen `--on-accent`, im Hellmodus zusätzlich `--ink`-Hairline), Avatare, „Aufgabe hinzufügen“ (`--surface`, rundes `--ink`-Plus).
- [ ] **Step 4: Login und leerer Zustand.** `landscape` entfernen; Login: großes Logo, „Willkommen zurück“, Formular, ein großes gelbes Haken-Motiv (SVG-Kreis `--accent` mit Haken `--on-accent`). Leerer Zustand: derselbe Kreis + Text wie bisher. `<center>` durch `<div class="empty">` ersetzen.
- [ ] **Step 5: Prüfen:** `pnpm run check` grün. Screenshots (Chrome for Testing, 390px und 1280px, Hell und Dunkel) von Login, Heute (mit 1 erledigter + 2 offenen Aufgaben → Balken 33 %), Projekt mit Partner (Avatare sichtbar), leerer Eingang. Im Hellmodus `getComputedStyle($(".progress i")).backgroundColor === "rgb(18, 23, 38)"`.
- [ ] **Step 6: Commit** „Restyle shell, header, rows, sign-in and empty state“.

### Task 5: Bewegung verdrahten

**Files:**
- Modify: `public/app.js`: `refresh()`, `case "go"`, `case "toggle"`, Drag-Callback in `list()`, Aufruf von `nameRows` nach jedem `renderRows`
- Modify: `public/style.css` (View-Transition-Regeln, Keyframes, `@starting-style` für Dialog/Toast, reduzierte Bewegung)

**Interfaces:**
- Consumes: `transition`, `nameRows` (Task 1); `.check`, `.ticked`, `.view-head`, `.progress i` (Task 4).
- Produces: `refresh(force = false, animate = false): Promise<void>` – Signatur erweitert, alle bestehenden Aufrufer bleiben ohne `animate`.

- [ ] **Step 1: `refresh`.** Den Block von `state = next` bis `if (grip) focusGrip(grip)` in eine lokale Funktion fassen und mit `await transition(apply, { animate })` ausführen. Polling (`setInterval`), `onReturn` und `wait` rufen weiter `refresh()` ohne `animate`.
- [ ] **Step 2: Abhaken.** In `case "toggle"`: sofort `button.disabled = true` und `button.closest(".row").classList.add("ticked")`; Startzeit merken; `api("toggle", …)` wie bisher; danach auf den Rest von 300 ms warten; `await refresh(false, true)`. Bei Fehler `ticked` entfernen und Button wieder aktivieren. **Prüfung (Review Focus 1):** per DevTools zweimal in 50 ms auf denselben Haken klicken → genau ein `toggle`-Request im Netzwerk-Log, kein 409-Toast.
- [ ] **Step 3: Ansichtswechsel und Umsortieren.** `case "go"`: `await transition(() => { view = id || s; render(); }, { animate: true })`, danach Fokus wie bisher. Drag-Callback: `list()` und `focusGrip(moved)` in `transition(…, { animate: true })`.
- [ ] **Step 4: CSS.** `.view-head` bekommt `view-transition-name: view-head`, `<article>` `view-content`. `::view-transition-old(view-content)` ausblenden, `::view-transition-new(view-content)` mit 0.6rem Aufsteigen einblenden (je 250 ms, `--ease`). Gruppen der Zeilen (`::view-transition-group(*)`) 350 ms `--ease`; eine entfernte Zeile (`::view-transition-old(*):only-child`) gleitet 1.5rem nach rechts und blendet aus. `.check` beim Wechsel zu `.ticked`: Pop auf 1.15 (Keyframe 300 ms), Häkchen per `stroke-dasharray: 20; stroke-dashoffset` 20 → 0 in 250 ms. Dialog und Toast: Öffnen per `@starting-style` (opacity 0, `scale(0.96)`), `transition-behavior: allow-discrete` für `display`/`overlay`, Backdrop blendet ein; 200 ms. `.progress i` `transition: width 450ms var(--ease)`. Unter `@media (prefers-reduced-motion: reduce)` alles davon aus, plus `::view-transition-group(*), ::view-transition-old(*), ::view-transition-new(*) { animation: none; }`. **Prüfung (Review Focus 2):** im Kalender, wo eine Aufgabe zweimal erscheinen kann, Ansicht wechseln → keine Konsolen-Fehler, Ansicht aktualisiert.
- [ ] **Step 5: Prüfen (Review Focus 3):** In „Suche“ tippen, währenddessen `refresh()` auslösen (DevTools: `dispatchEvent(new Event("focus"))` am `window`) → Fokus bleibt in `#query`, `document.getAnimations().length === 0`.
- [ ] **Step 6:** `pnpm run check` grün. Commit „Animate completion, view switches, reordering and dialogs“.

### Task 6: Abnahme auf Web und Galaxy

**Files:** keine Code-Änderung, außer Fehlerbehebungen aus den Prüfungen.

- [ ] **Step 1:** Screenshots wie in Task 4, zusätzlich mit `emulate` → `prefers-reduced-motion: reduce`: beim Abhaken `document.getAnimations().length === 0` (Review Focus 5).
- [ ] **Step 2:** Offline-Abhaken einer Aufgabe mit negativer ID (Netzwerk aus, Aufgabe anlegen, abhaken) → keine Konsolen-Fehler (Review Focus 4).
- [ ] **Step 3:** Debug-APK bauen und mit `adb install -r` auf das Galaxy; App-Icon, Widget und Hell/Dunkel nach Systemeinstellung prüfen (Test gegen eine Kopie der Dev-Datenbank auf eigenem Port, nicht gegen den laufenden Dev-Server).
- [ ] **Step 4:** `pnpm run check` grün; offene Abweichungen im Bericht nennen.
