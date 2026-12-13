import { Temporal } from "@js-temporal/polyfill";

// Advance from the original calendar date so that February never erases a 31st.
export function nextOccurrence(task, now) {
  const zoned = (ms) =>
    Temporal.Instant.fromEpochMilliseconds(ms).toZonedDateTimeISO(task.zone);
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
      throw Error("Invalid recurrence");
  }
  const alarm = task.alarm
    ? zoned(task.alarm).add({ days: due.until(next).days }).epochMilliseconds
    : 0;
  return { due: next.toString(), alarm };
}
