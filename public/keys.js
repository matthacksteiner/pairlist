// Keyboard shortcuts, taken over from Todoist. This one table feeds both the
// key handler in app.js and the overview, so the two cannot drift apart.
//
// A row is [command, keys, German, English, context]. In `keys`, "|" separates
// alternatives, a space separates keys pressed one after the other. "mod" is
// Cmd on a Mac and Ctrl elsewhere. Rows without a command are handled by the
// browser or the task dialog and are only listed. The context says when a
// shortcut applies: with a focused or selected "task", in a "project", in a
// sortable "list" (inbox and projects) or in the "calendar".
export const groups = [
  [
    "Allgemein",
    "General",
    [
      ["", "Enter", "Aufgabe öffnen", "Open task"],
      ["up", "ArrowUp|k", "Fokus nach oben", "Move focus up"],
      ["down", "ArrowDown|j", "Fokus nach unten", "Move focus down"],
      ["left", "ArrowLeft", "Fokus in die Seitenleiste", "Focus the sidebar"],
      ["right", "ArrowRight", "Fokus in die Liste", "Focus the list"],
      ["swap", "F6", "Seitenleiste ↔ Liste", "Sidebar ↔ list"],
      ["select", "x", "Aufgabe auswählen", "Select task", "task"],
      [
        "extendDown",
        "shift+ArrowDown",
        "Auswahl nach unten erweitern",
        "Extend selection down",
      ],
      [
        "extendUp",
        "shift+ArrowUp",
        "Auswahl nach oben erweitern",
        "Extend selection up",
      ],
      ["selectAll", "mod+a", "Alle Aufgaben auswählen", "Select all tasks"],
      ["bulk", ",", "Fokus auf die Auswahlleiste", "Focus the selection bar"],
      ["cancel", "Escape", "Abbrechen", "Cancel"],
      ["undo", "z|mod+z", "Rückgängig machen", "Undo"],
      ["search", "mod+k|/|f", "Suchen", "Search"],
      ["help", "?", "Kurzbefehle anzeigen", "Show shortcuts"],
      ["sidebar", "m", "Seitenleiste ein-/ausblenden", "Toggle the sidebar"],
      [
        "foldAll",
        "mod+alt+0",
        "Alle Unteraufgaben ein-/ausklappen",
        "Collapse or expand all subtasks",
      ],
      [
        "copyLink",
        "mod+shift+c",
        "Link zur Aufgabe oder Ansicht kopieren",
        "Copy link to task or view",
      ],
    ],
  ],
  [
    "Navigieren",
    "Navigate",
    [
      ["home", "g h|h", "Startansicht", "Home view"],
      ["inbox", "g i", "Eingang", "Inbox"],
      ["today", "g t", "Heute", "Today"],
      ["upcoming", "g u", "Demnächst", "Upcoming"],
      ["filters", "g v", "Filter", "Filters"],
      ["activity", "g a", "Verlauf", "Activity"],
      ["openProject", "g p", "Projekt öffnen …", "Open project…"],
      ["openSection", "g /", "Abschnitt öffnen …", "Open section…"],
      ["openLabel", "g l", "Etikett öffnen …", "Open label…"],
      [
        "showInProject",
        "shift+g",
        "Aufgabe in ihrem Projekt zeigen",
        "Show task in its project",
        "task",
      ],
      ["notices", "o n", "Benachrichtigungen", "Notifications"],
      ["account", "o u|o s", "Konto und Einstellungen", "Account and settings"],
      ["theme", "o t", "Darstellung", "Appearance"],
    ],
  ],
  [
    "Aufgabe hinzufügen",
    "Add a task",
    [
      ["add", "q", "Schnelleingabe", "Quick add"],
      ["addLast", "a", "Am Ende der Liste", "At the end of the list"],
      ["addFirst", "shift+a", "Am Anfang der Liste", "At the top of the list"],
      [
        "",
        "shift+Enter",
        "Speichern, nächste darunter",
        "Save, add another below",
      ],
      [
        "",
        "mod+Enter",
        "Nach A: speichern, nächste darüber",
        "After A: save, add another above",
      ],
      ["", "#", "Projekt", "Project"],
      ["", "/", "Abschnitt", "Section"],
      ["", "+", "Person", "Person"],
      ["", "@", "Etikett", "Label"],
      ["", "!", "Erinnerung", "Reminder"],
      ["", "p1|p2|p3|p4", "Priorität", "Priority"],
      ["", "ArrowDown", "Beschreibung", "Description"],
      ["", "shift+ArrowDown", "Mehr", "More"],
    ],
  ],
  [
    "Aufgabe bearbeiten",
    "Edit a task",
    [
      ["edit", "mod+e", "Bearbeiten", "Edit", "task"],
      ["complete", "e", "Erledigen", "Complete", "task"],
      ["comment", "c", "Kommentieren", "Comment", "task"],
      ["date", "t", "Datum", "Date", "task"],
      ["noDate", "shift+t", "Datum entfernen", "Remove date", "task"],
      ["priority", "y", "Priorität", "Priority", "task"],
      ["p1", "1", "Priorität 1", "Priority 1", "task"],
      ["p2", "2", "Priorität 2", "Priority 2", "task"],
      ["p3", "3", "Priorität 3", "Priority 3", "task"],
      ["p4", "4", "Priorität 4", "Priority 4", "task"],
      ["assign", "shift+r", "Zuweisen", "Assign", "task"],
      ["labels", "l", "Etiketten", "Labels", "task"],
      ["move", "v", "Verschieben", "Move to…", "task"],
      ["indent", "mod+]", "Einrücken", "Indent", "task"],
      ["outdent", "mod+[", "Ausrücken", "Outdent", "task"],
      [
        "fold",
        "shift+e",
        "Unteraufgaben ein-/ausklappen",
        "Collapse or expand subtasks",
        "task",
      ],
      ["remove", "shift+Delete|mod+Backspace", "Löschen", "Delete", "task"],
      ["more", ".|shift+.", "Weitere Aktionen", "More actions", "task"],
      [
        "",
        "mod+ArrowDown|mod+ArrowUp",
        "Speichern, nächste/vorige öffnen",
        "Save, open next/previous",
      ],
      ["", "mod+Enter", "Speichern", "Save"],
    ],
  ],
  [
    "Per Tastatur verschieben",
    "Move with the keyboard",
    [
      ["pickUp", "shift+Space", "Aufgabe aufnehmen", "Pick up task", "task"],
      ["", "ArrowUp|ArrowDown", "Position wählen", "Choose position"],
      [
        "",
        "F6",
        "Projekt in der Seitenleiste wählen",
        "Choose project in the sidebar",
      ],
      ["", "Space", "Ablegen", "Drop"],
      ["", "Escape", "Zurücklegen", "Put back"],
    ],
  ],
  [
    "Projekte",
    "Projects",
    [
      ["newProject", "alt+p", "Neues Projekt", "New project"],
      ["section", "s", "Abschnitt hinzufügen", "Add section", "project"],
      ["share", "shift+s", "Projekt teilen", "Share project", "project"],
      ["project", "w", "Projekt verwalten", "Manage project", "project"],
      ["sortDue", "d", "Nach Datum sortieren", "Sort by date", "list"],
      [
        "sortPriority",
        "p",
        "Nach Priorität sortieren",
        "Sort by priority",
        "list",
      ],
      ["sortName", "n", "Nach Name sortieren", "Sort by name", "list"],
      [
        "sortPerson",
        "r",
        "Nach Person sortieren",
        "Sort by assignee",
        "project",
      ],
    ],
  ],
  [
    "Kalender",
    "Calendar",
    [
      [
        "calendarToday",
        "t|alt+shift+y",
        "Zurück zu heute",
        "Back to today",
        "calendar",
      ],
      [
        "nextMonth",
        "shift+ArrowRight",
        "Nächster Monat",
        "Next month",
        "calendar",
      ],
      [
        "previousMonth",
        "shift+ArrowLeft",
        "Voriger Monat",
        "Previous month",
        "calendar",
      ],
    ],
  ],
];

const mac = /Mac|iP(hone|ad|od)/.test(globalThis.navigator?.platform || "");

// The pressed keys in the table's notation, or "" for a bare modifier and for
// combinations that belong to the system.
export function combo(e, isMac = mac) {
  if (["Shift", "Control", "Alt", "Meta", "AltGraph"].includes(e.key))
    return "";
  if (isMac ? e.ctrlKey : e.metaKey) return "";
  let key = e.key,
    alt = e.altKey,
    shift = e.shiftKey;
  if (key === " ") key = "Space";
  else if (e.code === "Period" && shift) key = ".";
  // Many layouts need Alt to type a bracket at all.
  else if (key === "[" || key === "]") alt = shift = false;
  else if (key.length === 1 || key === "Dead") {
    // Alt changes the character (⌥P is "π" on a Mac), the key code does not.
    if (alt) key = String.fromCharCode(e.keyCode);
    key = key.toLowerCase();
    // Symbols like "?" and "/" need Shift on some layouts and not on others.
    if (!/\p{L}/u.test(key)) shift = false;
  }
  return (
    ((isMac ? e.metaKey : e.ctrlKey) ? "mod+" : "") +
    (alt ? "alt+" : "") +
    (shift ? "shift+" : "") +
    key
  );
}

const bindings = groups.flatMap(([, , rows]) =>
  rows.flatMap(([command, keys, , , context]) =>
    command
      ? keys.split("|").map((press) => ({ press, command, context }))
      : [],
  ),
);

// The command for a key press. A shortcut with a context wins over one
// without, earlier contexts win over later ones.
export function findCommand(press, contexts = []) {
  const found = bindings.filter((x) => x.press === press);
  for (const context of [...contexts, undefined]) {
    const match = found.find((x) => x.context === context);
    if (match) return match.command;
  }
}
export const startsSequence = (press) =>
  bindings.some((x) => x.press.startsWith(press + " "));

const symbols = {
  ArrowUp: "↑",
  ArrowDown: "↓",
  ArrowLeft: "←",
  ArrowRight: "→",
  shift: "⇧",
  Escape: "Esc",
};
const german = {
  mod: "Strg",
  Space: "Leertaste",
  Delete: "Entf",
  Backspace: "Rücktaste",
};
const english = { mod: "Ctrl" };
const apple = { mod: "⌘", alt: "⌥", Backspace: "⌫" };

// "g h|h" as [[["G"], ["H"]], [["H"]]]: alternatives, steps, keys.
export function keyCaps(keys, lang, isMac = mac) {
  const names = {
    alt: "Alt",
    ...symbols,
    ...(lang === "de" ? german : english),
    ...(isMac && apple),
  };
  const cap = (key) => names[key] || (key.length < 3 ? key.toUpperCase() : key);
  return keys
    .split("|")
    .map((press) =>
      press
        .split(" ")
        .map((step) => (step === "+" ? ["+"] : step.split("+").map(cap))),
    );
}

export function keysHtml(keys, lang) {
  const de = lang === "de";
  return keyCaps(keys, lang)
    .map((steps) =>
      steps
        .map((caps) => caps.map((cap) => `<kbd>${cap}</kbd>`).join(""))
        .join(`<small>${de ? "dann" : "then"}</small>`),
    )
    .join(`<small>${de ? "oder" : "or"}</small>`);
}

export function overview(lang) {
  const de = lang === "de";
  return groups
    .map(
      ([german, english, rows]) =>
        `<section><h3>${de ? german : english}</h3><dl>${rows
          .map(
            ([, keys, inGerman, inEnglish]) =>
              `<div><dt>${de ? inGerman : inEnglish}</dt><dd>${keysHtml(keys, lang)}</dd></div>`,
          )
          .join("")}</dl></section>`,
    )
    .join("");
}

// The actions behind "More actions" on a task, with their keys.
export const taskActions = (lang) =>
  groups
    .flatMap(([, , rows]) => rows)
    // The way to the project comes last, after everything that edits.
    .toSorted((a, b) => (a[0] === "showInProject") - (b[0] === "showInProject"))
    .filter(
      ([command, , , , context]) =>
        context === "task" && !/^(p\d|select|more|pickUp)$/.test(command),
    )
    .map(([command, keys, inGerman, inEnglish]) => ({
      command,
      name: lang === "de" ? inGerman : inEnglish,
      keys: keys.split("|")[0],
    }));
