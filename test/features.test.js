import test from "node:test";
import assert from "node:assert/strict";
import { parseTask } from "../public/input.js";
import { nextOccurrence } from "../server/recurrence.js";
const parse = (text) =>
  parseTask(text, [{ id: 2, name: "Mein Haus" }], new Date(2026, 11, 13, 16), [
    { p: 2, name: "Küche" },
  ]);
test("DE and EN input, scheduling and metadata", () => {
  const t = parse("morgen 8uhr Tee aufstellen p1 #Mein Haus /Küche @Alex @Tee");
  assert.equal(t.title, "Tee aufstellen");
  assert.equal(t.project.id, 2);
  assert.equal(t.section, "Küche");
  assert.equal(t.labels, "@Alex @Tee");
  assert.equal(t.priority, 1);
  assert.equal(t.alarm, "2026-12-14T08:00");
  assert.equal(parse("tomorrow at 8:30 pm Tea").alarm, "2026-12-14T20:30");
  assert.equal(parse("31.12.2026 um 21:00 feiern").due, "2026-12-31");
  assert.equal(parse("31.02.2027 feiern").invalid, true);
  assert.equal(parse("Tee #missing").unknown, "missing");
  assert.equal(parse("jeden Montag um 9 Uhr Tee").alarm, "2026-12-14T09:00");
  assert.equal(parse("every Monday at 9am Tea").repeat, "weekly");
  assert.equal(parse("jeden Werktag Tee").due, "2026-12-14");
  assert.equal(parse("jeden letzten Freitag im Monat Tee").due, "2026-12-25");
  assert.equal(parse("alle 3 Tage Tee").interval, 3);
  assert.equal(parse("jeden! 3 Tage Tee").fromDone, true);
});
test("Recognized parts are marked where they stand in the raw title", () => {
  const marked = (text, p = 0) =>
    parseTask(
      text,
      [
        { id: 2, name: "Mein Haus" },
        { id: 0, name: "Eingang" },
      ],
      new Date(2026, 11, 13, 16),
      [{ p: 2, name: "Küche" }],
      p,
    ).marks.map((x) => text.slice(x.start, x.end));
  assert.deepEqual(
    marked("  Tee morgen 8uhr p1 #Mein Haus kochen /Küche @Alex @Tee "),
    ["morgen 8uhr", "p1", "#Mein Haus", "/Küche", "@Alex", "@Tee"],
  );
  assert.deepEqual(marked("jeden! 3 Tage Tee um 9"), ["jeden! 3 Tage", "um 9"]);
  assert.deepEqual(marked("Fix #123 in /etc"), []);
  assert.deepEqual(marked("Tee #Eingang", 2), ["#Eingang"]);
});
test("#Inbox moves a task out of the selected project", () => {
  const t = parseTask(
    "Tee #Inbox /Küche",
    [{ id: 0, name: "Inbox" }],
    new Date(),
    [{ p: 2, name: "Küche" }],
    2,
  );
  assert.equal(t.project.id, 0);
  assert.equal(t.section, "");
});
function next(due, repeat, now = due, options = {}) {
  return nextOccurrence(
    { due, zone: "Europe/Vienna", repeat, anchor: +due.slice(-2), ...options },
    Date.parse(now + "T12:00Z"),
  );
}
test("fixed cadence vs completion and skipped dates", () => {
  assert.equal(
    next("2026-12-13", "daily", "2026-12-17", { interval: 3 }).due,
    "2026-12-19",
  );
  assert.equal(
    next("2026-12-13", "daily", "2026-12-17", { interval: 3, fromDone: 1 }).due,
    "2026-12-20",
  );
  assert.equal(next("2026-12-25", "last").due, "2027-01-29");
  assert.equal(next("2026-12-25", "weekdays").due, "2026-12-28");
  assert.equal(next("2027-01-31", "monthly").due, "2027-02-28");
  assert.equal(
    next("2027-02-28", "monthly", undefined, { anchor: 31 }).due,
    "2027-03-31",
  );
});
test("Vienna reminders retain local clock time at DST boundaries", () => {
  assert.equal(
    next("2027-03-27", "daily", undefined, {
      alarm: Date.parse("2027-03-27T07:00Z"),
    }).alarm,
    Date.parse("2027-03-28T06:00Z"),
  );
  assert.equal(
    next("2027-10-30", "daily", undefined, {
      alarm: Date.parse("2027-10-30T06:00Z"),
    }).alarm,
    Date.parse("2027-10-31T07:00Z"),
  );
});
test("literal issue references and file paths coexist with valid project markers", () => {
  assert.equal(
    parse("Fix #123 login redirect").title,
    "Fix #123 login redirect",
  );
  assert.equal(parse("/etc backup prüfen").title, "/etc backup prüfen");
  assert.equal(
    parse("backup /etc/hosts #Mein Haus").title,
    "backup /etc/hosts",
  );
  assert.equal(parse("Fix #123 #Mein Haus /Küche").title, "Fix #123");
  assert.equal(parse("Fix #123 #Mein Haus /Küche").project.id, 2);
});
test("only existing sections in the selected project consume slash markers", () => {
  const sections = [
    { p: 1, name: "milk" },
    { p: 2, name: "Home" },
    { p: 2, name: "Home Office" },
  ];
  const input = (s, p = 2) =>
    parseTask(s, [{ id: 1, name: "Shop" }], new Date(), sections, p);
  for (const title of [
    "buy /milk",
    "see /var/log",
    "Fix #123",
    "check /Home/files",
  ]) {
    const t = input(title);
    assert.equal(t.title, title);
    assert.equal(t.section, "");
  }
  assert.equal(input("/home office tidy").section, "Home Office");
  assert.equal(input("buy /milk #Shop").section, "milk");
  assert.equal(input("buy /milk #Shop").title, "buy");
  assert.equal(input("buy /milk /Home").title, "buy /milk");
  assert.equal(input("buy /Home", 0).title, "buy /Home");
});
