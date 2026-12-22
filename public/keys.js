import { L } from "./language.js";

// Keyboard shortcuts. This one table feeds both the
// key handler in app.js and the overview, so the two cannot drift apart.
//
// A row is [command, keys, name, context]. The names are English, language.js
// translates them. In `keys`, "|" separates
// alternatives, a space separates keys pressed one after the other. "mod" is
// Cmd on a Mac and Ctrl elsewhere. Rows without a command are handled by the
// browser or the task dialog and are only listed. The context says when a
// shortcut applies: with a focused or selected "task", in a "project", in a
// sortable "list" (inbox and projects) or in the "calendar".
/** @type {[name: string, rows: string[][]][]} */
export const groups = [
  [
    "General",
    [
      ["", "Enter", "Open task"],
      ["up", "ArrowUp|k", "Move focus up"],
      ["down", "ArrowDown|j", "Move focus down"],
      ["left", "ArrowLeft", "Focus the sidebar"],
      ["right", "ArrowRight", "Focus the list"],
      ["swap", "F6", "Sidebar ↔ list"],
      ["select", "x", "Select task", "task"],
      ["extendDown", "shift+ArrowDown", "Extend selection down"],
      ["extendUp", "shift+ArrowUp", "Extend selection up"],
      ["selectAll", "mod+a", "Select all tasks"],
      ["bulk", ",", "Focus the selection bar"],
      ["cancel", "Escape", "Cancel"],
      ["undo", "z|mod+z", "shortcut|Undo"],
      ["search", "mod+k|/|f", "shortcut|Search"],
      ["help", "?", "Show shortcuts"],
      ["sidebar", "m", "Toggle the sidebar"],
      ["foldAll", "mod+alt+0", "Collapse or expand all subtasks"],
      ["copyLink", "mod+shift+c", "Copy link to task or view"],
    ],
  ],
  [
    "Navigate",
    [
      ["home", "g h|h", "Home view"],
      ["inbox", "g i", "Inbox"],
      ["today", "g t", "Today"],
      ["upcoming", "g u", "Upcoming"],
      ["filters", "g v", "Filters"],
      ["activity", "g a", "Activity"],
      ["openProject", "g p", "Open project…"],
      ["openSection", "g /", "Open section…"],
      ["openLabel", "g l", "Open label…"],
      ["showInProject", "shift+g", "Show task in its project", "task"],
      ["notices", "o n", "Notifications"],
      ["account", "o u|o s", "Account and settings"],
      ["theme", "o t", "Theme"],
    ],
  ],
  [
    "Add a task",
    [
      ["add", "q", "Quick add"],
      ["voice", "shift+q", "Speak tasks"],
      ["addLast", "a", "At the end of the list"],
      ["addFirst", "shift+a", "At the top of the list"],
      ["", "shift+Enter", "Save, add another below"],
      ["", "mod+Enter", "After A: save, add another above"],
      ["", "#", "Project"],
      ["", "/", "Section"],
      ["", "+", "Person"],
      ["", "@", "Label"],
      ["", "!", "Reminder"],
      ["", "p1|p2|p3|p4", "Priority"],
      ["", "ArrowDown", "Description"],
      ["", "shift+ArrowDown", "Labels"],
    ],
  ],
  [
    "Edit a task",
    [
      ["edit", "mod+e", "Edit", "task"],
      ["complete", "e", "Complete", "task"],
      ["comment", "c", "Comment", "task"],
      ["date", "t", "Date", "task"],
      ["noDate", "shift+t", "Remove date", "task"],
      ["priority", "y", "Priority", "task"],
      ["p1", "1", "Priority 1", "task"],
      ["p2", "2", "Priority 2", "task"],
      ["p3", "3", "Priority 3", "task"],
      ["p4", "4", "Priority 4", "task"],
      ["assign", "shift+r", "Assign", "task"],
      ["labels", "l", "Labels", "task"],
      ["move", "v", "shortcut|Move to…", "task"],
      ["indent", "mod+]", "Indent", "task"],
      ["outdent", "mod+[", "Outdent", "task"],
      ["fold", "shift+e", "Collapse or expand subtasks", "task"],
      ["remove", "mod+Backspace|shift+Delete", "Delete", "task"],
      ["more", ".|shift+.", "More actions", "task"],
      ["", "mod+ArrowDown|mod+ArrowUp", "Save, open next/previous"],
      ["", "mod+Enter", "Save"],
    ],
  ],
  [
    "Move with the keyboard",
    [
      ["pickUp", "shift+Space", "Pick up task", "task"],
      ["", "ArrowUp|ArrowDown", "Choose position"],
      ["", "F6", "Choose project in the sidebar"],
      ["", "Space", "Drop"],
      ["", "Escape", "Put back"],
    ],
  ],
  [
    "Projects",
    [
      ["newProject", "alt+p", "New project"],
      ["section", "s", "Add section", "project"],
      ["share", "shift+s", "Share project", "project"],
      ["project", "w", "Manage project", "project"],
      ["sortDue", "d", "Sort by date", "list"],
      ["sortPriority", "p", "Sort by priority", "list"],
      ["sortName", "n", "Sort by name", "list"],
      ["sortPerson", "r", "Sort by assignee", "project"],
    ],
  ],
  [
    "Calendar",
    [
      ["calendarToday", "t|alt+shift+y", "Back to today", "calendar"],
      ["nextMonth", "shift+ArrowRight", "Next month", "calendar"],
      ["previousMonth", "shift+ArrowLeft", "Previous month", "calendar"],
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

const bindings = groups.flatMap(([, rows]) =>
  rows.flatMap(([command, keys, , context]) =>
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
const apple = { mod: "⌘", alt: "⌥", Backspace: "⌫" };

// "g h|h" as [[["G"], ["H"]], [["H"]]]: alternatives, steps, keys.
export function keyCaps(keys, isMac = mac) {
  const names = {
    alt: "Alt",
    ...symbols,
    mod: L("key|Ctrl"),
    Space: L("key|Space"),
    Delete: L("key|Delete"),
    Backspace: L("key|Backspace"),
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

export function keysHtml(keys) {
  return keyCaps(keys)
    .map((steps) =>
      steps
        .map((caps) => caps.map((cap) => `<kbd>${cap}</kbd>`).join(""))
        .join(`<small>${L("then")}</small>`),
    )
    .join(`<small>${L("or")}</small>`);
}

export function overview() {
  return groups
    .map(
      ([group, rows]) =>
        `<section><h3>${L(group)}</h3><dl>${rows
          .map(
            ([, keys, name]) =>
              `<div><dt>${L(name)}</dt><dd>${keysHtml(keys)}</dd></div>`,
          )
          .join("")}</dl></section>`,
    )
    .join("");
}

// The first key of a command as plain text, for the menu of a task.
export const shortcut = (command, isMac = mac) =>
  keyCaps(
    groups.flatMap(([, rows]) => rows).find(([name]) => name === command)[1],
    isMac,
  )[0]
    .flat()
    .join(" ");
