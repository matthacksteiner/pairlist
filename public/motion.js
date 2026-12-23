// View transitions, the "Today" progress and the color of due dates, kept free
// of app state so they can be tested in Node.

export const transitionName = (id) =>
  id < 0 ? "task-tmp" + -id : "task-" + id;

// Each task row on screen gets its own name, so a view transition can move it.
// Every name costs a snapshot, so in a long list the rows far from the screen
// stay without one. A second row for the same task would abort the transition,
// so it gets none either.
export function nameRows(root) {
  const seen = new Set(),
    rows = [...root.querySelectorAll("[data-task]")],
    // All are measured before the first one changes, so the browser lays out
    // the page once.
    boxes = rows.map((row) => row.getBoundingClientRect()),
    height = globalThis.innerHeight;
  rows.forEach((row, i) => {
    const name = transitionName(Number(row.dataset.task)),
      near = boxes[i].bottom > -height / 2 && boxes[i].top < height * 1.5;
    row.style.viewTransitionName = near && !seen.has(name) ? name : "none";
    if (near) seen.add(name);
  });
}

let running = null;

// Runs update() inside a view transition when the user caused the change,
// motion is allowed and no other transition is still on screen. A type is
// set as data-transition on <html> while it runs, so CSS can tell
// view switches from completions. Only without a type do rows move one by one,
// a view switch replaces the list as a whole.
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
  else nameRows(doc);
  const current = doc.startViewTransition(() => {
    update();
    if (!type) nameRows(doc);
  });
  running = current;
  current.ready.catch(() => {});
  current.finished
    .catch(() => {})
    .finally(() => {
      if (running !== current) return;
      running = null;
      if (type) delete html.dataset.transition;
      else
        for (const row of doc.querySelectorAll("[data-task]"))
          row.style.viewTransitionName = "";
    });
  return current.updateCallbackDone;
}

// Scrolls to the row of a task just added, unless it is already in sight. On
// phones the tab bar covers the end of the page.
export function reveal(row) {
  if (!row) return;
  const { top, bottom } = row.getBoundingClientRect(),
    bar = document.querySelector(".tabbar")?.getBoundingClientRect().top;
  if (top >= 0 && bottom <= (bar || innerHeight)) return;
  row.scrollIntoView({
    block: "center",
    behavior: matchMedia("(prefers-reduced-motion: reduce)").matches
      ? "instant"
      : "smooth",
  });
}

export function localDay(ms) {
  const offset = new Date(ms).getTimezoneOffset() * 60000;
  return new Date(ms - offset).toISOString().slice(0, 10);
}

// Tasks finished today against the ones still open for today. The latest
// completion or reopening of a task today decides whether it counts.
export function todayProgress(history, open, day) {
  const last = new Map();
  for (const h of history)
    if (
      ["complete", "repeat", "reopen"].includes(h.action) &&
      localDay(h.created) === day &&
      !(last.get(h.task)?.id > h.id)
    )
      last.set(h.task, h);
  const done = [...last.values()].filter((h) => h.action !== "reopen").length;
  return done + open ? { done, open, ratio: done / (done + open) } : null;
}

// How close a due date is, as the class of its chip. A date a week
// or more away has no color. `alarm` and `now` are local "…T08:00".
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
