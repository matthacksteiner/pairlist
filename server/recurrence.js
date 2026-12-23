import { Temporal } from "@js-temporal/polyfill";
import { fits } from "../public/input.js";

// The first day after `base` and `today` that a rule such as "weekly:1,3" names.
// Weeks, months or years that the interval leaves out are skipped as a whole.
function nextNamed(rule, step, base, today) {
  const unit = { w: "week", m: "month", y: "year" }[rule[0]];
  const start = (day) =>
    unit === "week"
      ? day.subtract({ days: day.dayOfWeek - 1 })
      : day.with(unit === "month" ? { day: 1 } : { month: 1, day: 1 });
  const first = start(base);
  // Starts after today at once: walking there from a due date centuries ago
  // would hold up the server for seconds.
  const later = Temporal.PlainDate.compare(base, today) > 0 ? base : today;
  let day = later.add({ days: 1 });
  while (true) {
    const period = start(day);
    const passed = first.until(period, { largestUnit: unit })[unit + "s"];
    if (passed % step) day = period.add({ [unit + "s"]: 1 });
    else if (fits(rule, day.year, day.month, day.day)) return day;
    else day = day.add({ days: 1 });
  }
}

// Counts in real hours, so it also works across a clock change.
function nextHour(task, now, zoned) {
  const step = (task.interval || 1) * 3600000;
  const from = task.fromDone || !task.alarm ? now - (now % 60000) : task.alarm;
  const steps = Math.max(1, Math.floor((now - from) / step) + 1);
  const at = from + steps * step;
  return {
    due: zoned(at).toPlainDate().toString(),
    alarm: task.alarm ? at : 0,
  };
}

// Advance from the original calendar date so that February never erases a 31st.
export function nextOccurrence(task, now) {
  const zoned = (ms) =>
    Temporal.Instant.fromEpochMilliseconds(ms).toZonedDateTimeISO(task.zone);
  if (task.repeat === "hourly") return nextHour(task, now, zoned);
  const today = zoned(now).toPlainDate();
  const due = Temporal.PlainDate.from(task.due);
  const base = task.fromDone ? today : due;
  const step = task.interval || 1;
  const anchor = task.fromDone ? base.day : task.anchor;
  let next = base;
  const elapsed = Math.max(0, base.until(today).days);
  switch (task.repeat) {
    case "daily":
    case "weekly": {
      const days = step * (task.repeat === "weekly" ? 7 : 1);
      next = base.add({ days: days * (Math.floor(elapsed / days) + 1) });
      break;
    }
    case "weekdays": {
      // Skip full groups of work weeks while retaining the interval phase.
      const weeks = Math.floor(elapsed / (7 * step)) * step;
      next = base.add({ days: 7 * weeks + 1 });
      let count = 0;
      while (true) {
        if (
          next.dayOfWeek <= 5 &&
          ++count % step === 0 &&
          Temporal.PlainDate.compare(next, today) > 0
        )
          break;
        next = next.add({ days: 1 });
      }
      break;
    }
    case "monthly":
    case "yearly":
    case "last": {
      const months = step * (task.repeat === "yearly" ? 12 : 1);
      let n = Math.max(
        1,
        Math.floor(
          ((today.year - base.year) * 12 + today.month - base.month) / months,
        ),
      );
      do {
        next = base.add({ months: months * n++ });
        if (task.repeat === "last") {
          next = next.with({ day: next.daysInMonth });
          next = next.subtract({
            days: (next.dayOfWeek - due.dayOfWeek + 7) % 7,
          });
        } else next = next.with({ day: anchor });
      } while (Temporal.PlainDate.compare(next, today) <= 0);
      break;
    }
    default:
      if (!task.repeat.includes(":")) throw Error("Invalid recurrence");
      next = nextNamed(task.repeat, step, base, today);
  }
  const alarm = task.alarm
    ? zoned(task.alarm).add({ days: due.until(next).days }).epochMilliseconds
    : 0;
  return { due: next.toString(), alarm };
}

// Moves a subtask as many days as the task above it went from `from` to `to`.
export function shifted({ due, alarm, zone }, from, to) {
  const days = Temporal.PlainDate.from(from).until(to).days;
  return {
    due: due && Temporal.PlainDate.from(due).add({ days }).toString(),
    alarm:
      alarm &&
      Temporal.Instant.fromEpochMilliseconds(alarm)
        .toZonedDateTimeISO(zone)
        .add({ days }).epochMilliseconds,
  };
}
