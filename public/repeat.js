// Turns a stored repetition into the choices of the date picker and back.
// input.js explains how a rule is written. Repeat.kt in mobile/shared is a
// port of this file.
import { fits } from "./input.js";
import { lang, L, ordinal } from "./language.js";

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
const weekdayOf = (due) => new Date(due + "T12:00").getDay() || 7;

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
  // A week without days names no day, so the search stops after eleven years.
  for (
    let left = 4018;
    left &&
    rule &&
    !fits(rule, day.getFullYear(), day.getMonth() + 1, day.getDate());
    left--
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
// The named days of a rule in words: "Mon, Wed", "3rd Monday of May".
// After "on the" some languages change the words, "am letzten Tag"; `after`
// asks for that form.
export function ruleText(rule, after = false) {
  const [unit, on] = rule.split(":");
  // 2024-01-01 was a Monday.
  const weekday = (n, style) =>
    new Date(2024, 0, n, 12).toLocaleDateString(lang, { weekday: style });
  const monthday = (item) => {
    const [n, kind] = item.split("#");
    const noun = !kind
      ? L("day")
      : kind === "w"
        ? L("weekday")
        : weekday(+kind, "long");
    if (n === "-1")
      return L(after ? "on the|last {day}" : "last {day}", { day: noun });
    return kind
      ? L("{nth} {day}", { nth: ordinal(+n), day: noun })
      : ordinal(+n, "date");
  };
  return on
    .split(",")
    .map((item) => {
      if (unit === "weekly") return weekday(+item, "short").replace(".", "");
      if (unit === "monthly") return monthday(item);
      const [month, day] = item.split("/");
      const name = new Date(2024, month - 1, 1, 12).toLocaleDateString(lang, {
        month: "long",
      });
      return L(
        /^\d+$/.test(day) ? "date|{day} of {month}" : "{day} of {month}",
        {
          day: monthday(day),
          month: name,
        },
      );
    })
    .join(", ");
}
// The days a rule falls on as they read after "on the": "3rd Thursday".
export const onDays = (rule, due) => ruleText(named(rule, due), true);
// "on the 3rd Thursday"
export const onText = (rule, due) =>
  L("on the {days}", { days: onDays(rule, due) });
export function presets(due) {
  const weekday = new Date(due + "T12:00").toLocaleDateString(lang, {
    weekday: "long",
  });
  return [
    ["daily", L("Daily"), ""],
    ["weekly", L("Weekly"), L("on {weekday}", { weekday })],
    ["weekdays", L("preset|Weekdays"), L("(Mon–Fri)")],
    ["monthly", L("Monthly"), onText("monthly", due)],
    ["yearly", L("Yearly"), onText("yearly", due)],
  ].map(([repeat, name, detail]) => ({ repeat, name, detail }));
}
