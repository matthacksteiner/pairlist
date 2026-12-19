import test from "node:test";
import assert from "node:assert/strict";
import { parseTask, setInputLanguage } from "../public/input.js";
import { STARTER, takeStarter, starterTasks } from "../public/starter.js";

/** A stand-in for localStorage that holds only the starter marker. */
const memory = (value) => {
  let saved = value;
  return {
    getItem: (key) => (key === STARTER ? saved : null),
    removeItem: (key) => {
      if (key === STARTER) saved = null;
    },
    get value() {
      return saved;
    },
  };
};

/** L() in one language, read from its file; English is the key itself. */
const inLanguage = async (code) => {
  const words =
    code === "en" ? {} : (await import(`../public/lang/${code}.js`)).default;
  return (text, values = {}) =>
    (words[text] ?? text).replace(/\{(\w+)\}/g, (_, k) => values[k]);
};

test("Seeds once for the account just registered", () => {
  const storage = memory("ana");
  assert.equal(takeStarter(storage, "ana", 0, 0), true);
  assert.equal(storage.value, null);
  assert.equal(takeStarter(storage, "ana", 0, 0), false);
});

test("A marker for another name or a filled account seeds nothing but is removed", () => {
  for (const [name, tasks, pending] of [
    ["bob", 0, 0],
    ["ana", 3, 0],
    ["ana", 0, 2],
  ]) {
    const storage = memory("ana");
    assert.equal(takeStarter(storage, name, tasks, pending), false);
    assert.equal(storage.value, null);
  }
});

test("Without a marker nothing is seeded", () => {
  assert.equal(takeStarter(memory(null), "ana", 0, 0), false);
});

test("The starter tasks depend on what the account and browser can use", async () => {
  const L = await inLanguage("en");
  const titles = (o) => starterTasks(L, o).map((t) => t.title);
  assert.deepEqual(titles({ voice: false, first: false, push: false }), [
    "Complete a task by clicking its circle",
    "Type a whole task in one line",
  ]);
  assert.deepEqual(titles({ voice: true, first: true, push: true }), [
    "Complete a task by clicking its circle",
    "Type a whole task in one line",
    "Speak several tasks at once",
    "Invite someone and share a project",
    "Turn on reminders",
  ]);
  assert.deepEqual(titles({ voice: false, first: true, push: false }), [
    "Complete a task by clicking its circle",
    "Type a whole task in one line",
    "Invite someone and share a project",
  ]);
});

test("The quick-input example parses to tomorrow 8:00 with priority 1 in every language", async () => {
  const now = new Date(2026, 11, 19, 10);
  for (const code of ["en", "de", "fr", "es", "it", "nl"]) {
    const L = await inLanguage(code);
    const example = L("tomorrow 8am Buy milk p1");
    const notes = starterTasks(L, {
      voice: false,
      first: false,
      push: false,
    })[1].notes;
    assert(notes.includes(example), code);
    setInputLanguage(code);
    const t = parseTask(example, [], now);
    assert.equal(t.due, "2026-12-20", code);
    assert.equal(t.alarm, "2026-12-20T08:00", code);
    assert.equal(t.priority, 1, code);
    assert(!t.title.includes("p1"), code);
  }
  setInputLanguage("");
});
