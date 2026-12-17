// View transitions, the "Today" progress and the color of due dates, kept free
// of app state so they can be tested in Node.

export const transitionName = (id) =>
  id < 0 ? "task-tmp" + -id : "task-" + id;

// Each task row gets its own name, so a view transition can move it.
// A second row for the same task would abort the transition, so it gets none.
export function nameRows(root) {
  const seen = new Set();
  for (const row of root.querySelectorAll("[data-task]")) {
    const name = transitionName(Number(row.dataset.task));
    row.style.viewTransitionName = seen.has(name) ? "none" : name;
    seen.add(name);
  }
}

let running = null;

// Runs update() inside a view transition when the user caused the change,
// motion is allowed and no other transition is still on screen. A type is
// set as data-transition on <html> while it runs, so CSS can tell
// view switches from completions.
export function transition(update, { animate = false, type = "" } = {}) {
  const doc = globalThis.document;
  // While a transition waits for its own update, later ones run after it,
  // so an older update cannot overwrite a newer one.
  if (animate && running)
    return running.updateCallbackDone.catch(() => {}).then(update);
  if (
    !animate ||
    !doc?.startViewTransition ||
    globalThis.matchMedia?.("(prefers-reduced-motion: reduce)").matches
  ) {
    update();
    return Promise.resolve();
  }
  const html = doc.documentElement;
  if (type) html.dataset.transition = type;
  const current = doc.startViewTransition(update);
  running = current;
  current.ready.catch(() => {});
  current.finished
    .catch(() => {})
    .finally(() => {
      if (running !== current) return;
      running = null;
      if (type) delete html.dataset.transition;
    });
  return current.updateCallbackDone;
}

export function localDay(ms) {
  const offset = new Date(ms).getTimezoneOffset() * 60000;
  return new Date(ms - offset).toISOString().slice(0, 10);
}

// Tasks finished today against the ones still open for today.
export function todayProgress(history, open, day) {
  const finished = new Set();
  for (const h of history)
    if (
      (h.action === "complete" || h.action === "repeat") &&
      localDay(h.created) === day
    )
      finished.add(h.task);
  const done = finished.size;
  return done + open ? { done, open, ratio: done / (done + open) } : null;
}

// How close a due date is, as the class of its chip. Like in Todoist, a date a
// week or more away has no color. `alarm` and `now` are local "…T08:00".
export function dueTone(due, alarm, now) {
  if (!due) return "";
  const days = (Date.parse(due) - Date.parse(now.slice(0, 10))) / 864e5;
  if (days < 0 || (!days && alarm.slice(0, 10) === due && alarm < now))
    return "late";
  return days === 0
    ? "today"
    : days === 1
      ? "tomorrow"
      : days < 7
        ? "week"
        : "";
}
