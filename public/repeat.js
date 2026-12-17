// Turns a stored repetition into the choices of the date picker and back.
// input.js explains how a rule is written. Repeat.kt in mobile/shared is a
// port of this file.
import { fits, ruleText } from "./input.js";

const units = {
  hourly: "hour",
  daily: "day",
  weekdays: "weekday",
  weekly: "week",
  monthly: "month",
  last: "month",
  yearly: "year",
};
const plain = { hour: "hourly", day: "daily", weekday: "weekdays" };
const parts = (due) => due.split("-").map(Number);
export const weekdayOf = (due) => new Date(due + "T12:00").getDay() || 7;

// The same rule with its days spelled out, or "" if it has none.
export function named(repeat, due) {
  if (repeat.includes(":")) return repeat;
  const [, month, day] = parts(due);
  return (
    {
      weekly: "weekly:" + weekdayOf(due),
      monthly: "monthly:" + day,
      yearly: "yearly:" + month + "/" + day,
      last: "monthly:-1#" + weekdayOf(due),
    }[repeat] || ""
  );
}
// { unit, interval, days, on }: `days` are the weekdays of a week, `on` is the
// rule for a month or a year.
export function readRule(repeat, interval, due) {
  const unit = units[repeat.split(":")[0]];
  return {
    unit,
    interval,
    days:
      unit === "week"
        ? named(repeat, due).split(":")[1].split(",").map(Number)
        : [],
    on: unit === "month" || unit === "year" ? repeat : "",
  };
}
// The rule to store, and the first day from `due` on that fits it.
export function settle({ unit, interval, days, on = "" }, due) {
  let repeat = plain[unit] || on,
    rule = unit === "weekday" ? "weekly:1,2,3,4,5" : named(repeat, due);
  if (unit === "week") {
    const list = [...days].sort().join();
    rule = "weekly:" + list;
    repeat =
      list === "1,2,3,4,5" && interval === 1
        ? "weekdays"
        : days.length > 1
          ? rule
          : "weekly";
  }
  // Noon, so a clock change cannot shift the day.
  const day = new Date(due + "T12:00");
  while (
    rule &&
    !fits(rule, day.getFullYear(), day.getMonth() + 1, day.getDate())
  )
    day.setDate(day.getDate() + 1);
  const pad = (n, size = 2) => String(n).padStart(size, "0");
  return {
    repeat,
    due: [
      pad(day.getFullYear(), 4),
      pad(day.getMonth() + 1),
      pad(day.getDate()),
    ].join("-"),
  };
}
// The rules a month or a year can follow. `current` stays a choice, even if
// only a title can say it.
export function onChoices(unit, due, current) {
  const week = Math.ceil(parts(due)[2] / 7),
    choices =
      unit === "year"
        ? ["yearly"]
        : [
            "monthly",
            ...(week < 5 ? [`monthly:${week}#${weekdayOf(due)}`] : []),
            "last",
            "monthly:-1",
          ];
  return choices.includes(current) ? choices : [...choices, current];
}
// "am 3. Donnerstag"
export function onText(rule, due, lang) {
  const text = ruleText(named(rule, due), lang);
  return lang === "de"
    ? "am " + text.replaceAll("letzter", "letzten")
    : "on the " + text;
}
export function presets(due, lang) {
  const de = lang === "de",
    weekday = new Date(due + "T12:00").toLocaleDateString(lang, {
      weekday: "long",
    });
  return [
    ["daily", de ? "Täglich" : "Daily", ""],
    ["weekly", de ? "Wöchentlich" : "Weekly", (de ? "am " : "on ") + weekday],
    ["weekdays", de ? "Werktags" : "Weekdays", de ? "(Mo–Fr)" : "(Mon–Fri)"],
    ["monthly", de ? "Monatlich" : "Monthly", onText("monthly", due, lang)],
    ["yearly", de ? "Jährlich" : "Yearly", onText("yearly", due, lang)],
  ].map(([repeat, name, detail]) => ({ repeat, name, detail }));
}
