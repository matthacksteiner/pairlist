import { test } from "node:test";
import assert from "node:assert/strict";
import {
  named,
  onChoices,
  onText,
  presets,
  readRule,
  ruleText,
  settle,
} from "../public/repeat.js";
import { validRule } from "../public/input.js";
import { setLanguage } from "../public/language.js";

globalThis.localStorage ??= { getItem: () => null, setItem() {} };
const german = () => setLanguage("de");
const english = () => setLanguage("en");

// A Thursday, the third one of its month.
const day = "2026-12-17";
const again = (repeat, interval = 1, due = day) =>
  settle(readRule(repeat, interval, due), due);

test("The suggestions follow the chosen day", async () => {
  const texts = (due = day) =>
    presets(due).map((x) => (x.name + " " + x.detail).trim());
  await german();
  assert.deepEqual(texts(), [
    "Täglich",
    "Wöchentlich am Donnerstag",
    "Werktags (Mo–Fr)",
    "Monatlich am 17.",
    "Jährlich am 17. Dezember",
  ]);
  await english();
  assert.deepEqual(texts(), [
    "Daily",
    "Weekly on Thursday",
    "Weekdays (Mon–Fri)",
    "Monthly on the 17th",
    "Yearly on the 17th of December",
  ]);
  for (const x of presets(day)) assert.match(x.repeat, validRule);
});
test("Rules read as text in both languages", async () => {
  await german();
  assert.equal(ruleText("weekly:1,3,5"), "Mo, Mi, Fr");
  assert.equal(ruleText("monthly:1,15,-1"), "1., 15., letzter Tag");
  assert.equal(ruleText("monthly:3#1,-1#w"), "3. Montag, letzter Werktag");
  assert.equal(ruleText("yearly:5/3#1,7/1"), "3. Montag im Mai, 1. Juli");
  assert.equal(ruleText("monthly:-1", true), "letzten Tag");
  await english();
  assert.equal(ruleText("weekly:1,3,5"), "Mon, Wed, Fri");
  assert.equal(ruleText("monthly:1,2,3,11,22"), "1st, 2nd, 3rd, 11th, 22nd");
  assert.equal(ruleText("monthly:3#1,-1#w"), "3rd Monday, last weekday");
  assert.equal(ruleText("yearly:5/3#1,7/1"), "3rd Monday of May, 1st of July");
});
test("A rule comes back as it was", () => {
  for (const repeat of [
    "hourly",
    "daily",
    "weekdays",
    "weekly",
    "weekly:1,4",
    "monthly",
    "last",
    "monthly:3#4",
    "monthly:-1",
    "monthly:15,-1",
    "monthly:-1#w",
    "yearly",
    "yearly:5/3#1",
  ])
    for (const interval of [1, 2])
      assert.equal(again(repeat, interval).repeat, repeat, repeat);
});
test("Weekdays become the shortest rule", () => {
  const week = (days, interval = 1) =>
    settle({ unit: "week", interval, days }, day).repeat;
  assert.equal(week([3, 1]), "weekly:1,3");
  assert.equal(week([1]), "weekly");
  assert.equal(week([1, 2, 3, 4, 5]), "weekdays");
  // Every second week from Monday to Friday is not every second weekday.
  assert.equal(week([1, 2, 3, 4, 5], 2), "weekly:1,2,3,4,5");
});
test("The day moves to the first one that fits", () => {
  const due = (repeat, from = day) => again(repeat, 1, from).due;
  assert.equal(due("daily"), day);
  assert.equal(due("weekly"), day);
  assert.equal(due("weekly:1,3"), "2026-12-21");
  assert.equal(
    settle({ unit: "week", interval: 1, days: [1] }, day).due,
    "2026-12-21",
  );
  // A Saturday is no weekday.
  assert.equal(due("weekdays", "2026-12-19"), "2026-12-21");
  assert.equal(due("last"), "2026-12-31");
  assert.equal(due("monthly:3#4"), day);
  assert.equal(due("monthly:-1"), "2026-12-31");
  assert.equal(due("yearly:5/3#1"), "2027-05-17");
});
test("The end of a month stays the plain rule", () => {
  assert.deepEqual(again("monthly", 1, "2026-12-31"), {
    repeat: "monthly",
    due: "2026-12-31",
  });
});
test("A month offers its days, and what only a title can say", async () => {
  const texts = (due, current = "monthly") =>
    onChoices("month", due, current).map((x) => onText(x, due));
  await german();
  assert.deepEqual(texts(day), [
    "am 17.",
    "am 3. Donnerstag",
    "am letzten Donnerstag",
    "am letzten Tag",
  ]);
  // There is no fifth Thursday in most months.
  assert.deepEqual(texts("2026-12-31"), [
    "am 31.",
    "am letzten Donnerstag",
    "am letzten Tag",
  ]);
  assert.equal(texts(day, "monthly:15,-1#w").at(-1), "am 15., letzten Werktag");
  assert.deepEqual(onChoices("year", day, "yearly"), ["yearly"]);
  assert.deepEqual(onChoices("year", day, "yearly:5/3#1"), [
    "yearly",
    "yearly:5/3#1",
  ]);
  await english();
  assert.equal(onText("last", day), "on the last Thursday");
});
test("A plain rule can name its day", () => {
  assert.equal(named("weekly", day), "weekly:4");
  assert.equal(named("monthly", day), "monthly:17");
  assert.equal(named("yearly", day), "yearly:12/17");
  assert.equal(named("last", day), "monthly:-1#4");
  assert.equal(named("daily", day), "");
});
