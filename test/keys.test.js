import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  combo,
  findCommand,
  groups,
  keyCaps,
  shortcut,
  startsSequence,
} from "../public/keys.js";
import { parseTask } from "../public/input.js";
import { setLanguage } from "../public/language.js";

globalThis.localStorage ??= { getItem: () => null, setItem() {} };

const press = (key, more = {}, mac = false) =>
  combo({ key, code: "", keyCode: 0, ...more }, mac);

test("Key presses read the same on every layout", () => {
  assert.equal(press("J"), "j"); // Caps Lock
  assert.equal(press("G", { shiftKey: true }), "shift+g");
  // "?" needs Shift everywhere, "/" only on some layouts.
  assert.equal(press("?", { shiftKey: true }), "?");
  assert.equal(press("/", { shiftKey: true }), "/");
  assert.equal(press(":", { shiftKey: true, code: "Period" }), "shift+.");
  assert.equal(press(" ", { shiftKey: true }), "shift+Space");
  assert.equal(press("π", { altKey: true, keyCode: 80 }, true), "alt+p");
  assert.equal(press("k", { metaKey: true }, true), "mod+k");
  assert.equal(press("k", { ctrlKey: true }), "mod+k");
  // The other modifier belongs to the system.
  assert.equal(press("e", { ctrlKey: true }, true), "");
  assert.equal(press("e", { metaKey: true }), "");
  assert.equal(press("]", { ctrlKey: true, altKey: true }), "mod+]");
  assert.equal(press("Shift", { shiftKey: true }), "");
});
test("The same key means different things depending on the context", async () => {
  assert.equal(findCommand("t", ["task", "calendar"]), "date");
  assert.equal(findCommand("t", ["calendar"]), "calendarToday");
  assert.equal(findCommand("t"), undefined);
  assert.equal(findCommand("g t", ["task"]), "today");
  assert.equal(findCommand("e"), undefined);
  assert.equal(startsSequence("g"), true);
  assert.equal(startsSequence("h"), false);
  await setLanguage("de");
  assert.deepEqual(keyCaps("g h|mod+[", false), [
    [["G"], ["H"]],
    [["Strg", "["]],
  ]);
});
test("The task menu shows the first key of a command", () => {
  assert.equal(shortcut("edit", true), "⌘ E");
  assert.equal(shortcut("remove", true), "⌘ ⌫");
  assert.equal(shortcut("showInProject", false), "⇧ G");
});
test("Every shortcut is unique in its context and has an action", () => {
  const app = readFileSync("public/app.js", "utf8");
  const commands = app.slice(app.indexOf("const commands = {"));
  const seen = new Set();
  for (const [, rows] of groups)
    for (const [command, keys, name, context] of rows) {
      assert(name);
      if (!command) continue;
      assert.match(
        commands,
        new RegExp("^  (async )?" + command + "[:(,]", "m"),
        command,
      );
      for (const key of keys.split("|")) {
        assert(!seen.has(key + context), key);
        seen.add(key + context);
      }
    }
});
test("Moving with the keys names the position in the language of the app", () => {
  const app = readFileSync("public/app.js", "utf8"),
    move = app.slice(app.indexOf("function moveCarry("));
  assert.match(
    move.slice(0, move.indexOf("\n}\n")),
    /L\("Position \{n\} \/ \{count\}"/,
  );
});
test("+ assigns people of the chosen project only", () => {
  const parse = (text, p) =>
    parseTask(
      text,
      [{ id: 2, name: "Haus" }],
      new Date(2026, 11, 13, 16),
      [],
      p,
      [{ p: 2, id: 7, name: "Johanna" }],
    );
  const t = parse("Tee +johanna kochen", 2);
  assert.equal(t.assigned, 7);
  assert.equal(t.title, "Tee kochen");
  assert.deepEqual(t.marks, [{ start: 4, end: 12, kind: "+" }]);
  assert.equal(parse("Tee +Johanna #Haus", 0).assigned, 7);
  assert.equal(parse("Tee +Johanna", 0).assigned, undefined);
  assert.equal(parse("1 + 1 rechnen", 2).title, "1 + 1 rechnen");
});
