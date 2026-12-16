import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseTask, ruleText } from "./public/input.js";
import { nextOccurrence } from "./recurrence.js";

const now = new Date(2026, 11, 16, 16);
const lines = readFileSync(
  new URL(
    "mobile/shared/src/commonTest/resources/phrases.txt",
    import.meta.url,
  ),
  "utf8",
)
  .split("\n")
  .filter((line) => line.trim() && !line.startsWith("#"));

const summary = (text) => {
  const t = parseTask(text, [], now);
  const rule =
    t.repeat +
    (t.interval > 1 ? "*" + t.interval : "") +
    (t.fromDone ? "!" : "");
  return [t.due, t.alarm.slice(11), rule, t.until, t.title, t.invalid].join(
    " | ",
  );
};

for (const line of lines) {
  const [phrase, due, time = "", rule = "", until = "", title = ""] = line
    .split("|")
    .map((x) => x.trim());
  test("understands: " + phrase, () => {
    const expected = (name) =>
      [due, time, rule, until, name, false].join(" | ");
    assert.equal(summary(phrase), expected(title));
    if (!title) assert.equal(summary("Tee " + phrase), expected("Tee"));
  });
}

test("no date clears the due date", () => {
  for (const text of ["Tee kein Datum", "Tee no date"]) {
    const t = parseTask(text, [], now);
    assert.equal(t.noDate, true);
    assert.equal(t.title, "Tee");
    assert.equal(t.due, "");
  }
  assert.equal(parseTask("Tee", [], now).noDate, false);
});

test("intervals outside 1 to 365 are invalid", () => {
  for (const text of ["every 0 days", "every 400 days", "alle 0 Wochen"])
    assert.equal(parseTask(text, [], now).invalid, true, text);
  assert.equal(parseTask("every 365 days", [], now).invalid, false);
});

test("a phrase around another recognized part is marked without overlap", () => {
  const marked = (text) =>
    parseTask(text, [{ id: 2, name: "Home" }], now).marks.map((m) =>
      text.slice(m.start, m.end),
    );
  assert.deepEqual(marked("every month at 14 on the 4th monday"), [
    "every month at 14 on the 4th monday",
  ]);
  assert.deepEqual(marked("Tee jeden #Home Montag"), [
    "jeden",
    "#Home",
    "Montag",
  ]);
});

function dates(text, count = 3) {
  const { due, alarm, repeat, interval, fromDone } = parseTask(text, [], now);
  let task = {
    due,
    repeat,
    interval,
    fromDone,
    zone: "Europe/Vienna",
    anchor: +due.slice(-2),
    alarm: alarm ? Date.parse(alarm + "+01:00") : 0,
  };
  const found = [];
  while (found.length < count) {
    const at = task.alarm || Date.parse(task.due + "T12:00Z");
    task = { ...task, ...nextOccurrence(task, at) };
    found.push(task.due);
  }
  return found;
}
test("repeats on the days the rule names", () => {
  assert.deepEqual(dates("jeden Mo, Mi, Fr"), [
    "2026-12-18",
    "2026-12-21",
    "2026-12-23",
  ]);
  assert.deepEqual(dates("jeden 3. Montag"), [
    "2027-01-18",
    "2027-02-15",
    "2027-03-15",
  ]);
  assert.deepEqual(dates("alle 2 Monate am ersten Montag"), [
    "2027-03-01",
    "2027-05-03",
    "2027-07-05",
  ]);
  assert.deepEqual(dates("jeden 1. und 15."), [
    "2027-01-15",
    "2027-02-01",
    "2027-02-15",
  ]);
  assert.deepEqual(dates("jeden 31."), [
    "2027-01-31",
    "2027-02-28",
    "2027-03-31",
  ]);
  assert.deepEqual(dates("jeden letzten Tag"), [
    "2027-01-31",
    "2027-02-28",
    "2027-03-31",
  ]);
  assert.deepEqual(dates("jeden letzten Werktag"), [
    "2027-01-29",
    "2027-02-26",
    "2027-03-31",
  ]);
  assert.deepEqual(dates("jeden 3. Werktag"), [
    "2027-02-03",
    "2027-03-03",
    "2027-04-05",
  ]);
  assert.deepEqual(dates("every jan 1, jul 1"), [
    "2027-07-01",
    "2028-01-01",
    "2028-07-01",
  ]);
  assert.deepEqual(dates("jeden 3. Montag im Mai"), [
    "2028-05-15",
    "2029-05-21",
    "2030-05-20",
  ]);
  assert.deepEqual(dates("jeden 29. Februar"), [
    "2028-02-29",
    "2029-02-28",
    "2030-02-28",
  ]);
});

test("every other week keeps its rhythm with several weekdays and late completion", () => {
  const task = {
    due: "2026-12-16",
    repeat: "weekly:1,3",
    interval: 2,
    zone: "UTC",
    anchor: 16,
  };
  assert.equal(
    nextOccurrence(task, Date.parse("2026-12-16T12:00Z")).due,
    "2026-12-28",
  );
  assert.equal(
    nextOccurrence(task, Date.parse("2026-12-30T12:00Z")).due,
    "2027-01-11",
  );
});

test("hourly tasks move on by the clock and skip missed hours", () => {
  const zone = "Europe/Vienna",
    at = (s) => Date.parse(s);
  const task = {
    due: "2026-12-16",
    alarm: at("2026-12-16T19:00+01:00"),
    repeat: "hourly",
    interval: 3,
    zone,
    anchor: 16,
  };
  assert.deepEqual(nextOccurrence(task, at("2026-12-16T19:05+01:00")), {
    due: "2026-12-16",
    alarm: at("2026-12-16T22:00+01:00"),
  });
  assert.deepEqual(nextOccurrence(task, at("2026-12-16T23:30+01:00")), {
    due: "2026-12-17",
    alarm: at("2026-12-17T01:00+01:00"),
  });
  // Done early, the next one still follows the planned one.
  assert.equal(
    nextOccurrence(task, at("2026-12-16T18:00+01:00")).alarm,
    at("2026-12-16T22:00+01:00"),
  );
  assert.equal(
    nextOccurrence({ ...task, fromDone: 1 }, at("2026-12-16T20:10+01:00"))
      .alarm,
    at("2026-12-16T23:10+01:00"),
  );
  assert.equal(
    nextOccurrence({ ...task, alarm: 0 }, at("2026-12-16T23:00+01:00")).due,
    "2026-12-17",
  );
});

test("rules read as text in both languages", () => {
  assert.equal(ruleText("weekly:1,3,5", "de"), "Mo, Mi, Fr");
  assert.equal(ruleText("weekly:1,3,5", "en"), "Mon, Wed, Fri");
  assert.equal(ruleText("monthly:1,15,-1", "de"), "1., 15., letzter Tag");
  assert.equal(
    ruleText("monthly:1,2,3,11,22", "en"),
    "1st, 2nd, 3rd, 11th, 22nd",
  );
  assert.equal(
    ruleText("monthly:3#1,-1#w", "de"),
    "3. Montag, letzter Werktag",
  );
  assert.equal(ruleText("monthly:3#1,-1#w", "en"), "3rd Monday, last weekday");
  assert.equal(ruleText("yearly:5/3#1,7/1", "de"), "3. Montag im Mai, 1. Juli");
  assert.equal(
    ruleText("yearly:5/3#1,7/1", "en"),
    "3rd Monday of May, 1st of July",
  );
});
