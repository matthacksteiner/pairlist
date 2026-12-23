import test from "node:test";
import assert from "node:assert/strict";
import {
  transitionName,
  nameRows,
  transition,
  reveal,
  localDay,
  todayProgress,
  dueTone,
} from "../public/motion.js";

function fakeDocument({ reduced = false, finished, rows = [] } = {}) {
  const calls = [];
  globalThis.matchMedia = () => ({ matches: reduced });
  globalThis.document = {
    documentElement: { dataset: {} },
    querySelectorAll: () => rows,
    startViewTransition(update) {
      calls.push(update);
      const done = Promise.resolve().then(update);
      return {
        updateCallbackDone: done,
        ready: done,
        finished: finished ?? done,
      };
    },
  };
  return calls;
}

test.afterEach(() => {
  delete globalThis.document;
  delete globalThis.matchMedia;
});
globalThis.innerHeight = 800;

test("transitionName handles saved and offline ids", () => {
  assert.equal(transitionName(12), "task-12");
  assert.equal(transitionName(-3), "task-tmp3");
});

test("todayProgress counts distinct tasks completed today", () => {
  const at = (days, hour) => {
    const d = new Date();
    d.setDate(d.getDate() + days);
    d.setHours(hour, 0, 0, 0);
    return d.getTime();
  };
  const day = localDay(Date.now());
  const history = [
    { action: "complete", task: 1, created: at(0, 9) },
    { action: "repeat", task: 1, created: at(0, 10) },
    { action: "complete", task: 2, created: at(-1, 12) },
    { action: "edit", task: 3, created: at(0, 11) },
  ];
  assert.deepEqual(todayProgress(history, 3, day), {
    done: 1,
    open: 3,
    ratio: 0.25,
  });
  assert.equal(todayProgress([], 0, day), null);
  assert.equal(localDay(at(0, 0)), day);
});

test("todayProgress leaves out a task reopened after its completion", () => {
  const now = Date.now(),
    day = localDay(now);
  // Newest first, as the server sends the history.
  const reopened = [
    { id: 2, action: "reopen", task: 1, created: now },
    { id: 1, action: "complete", task: 1, created: now },
  ];
  assert.equal(todayProgress(reopened, 0, day), null);
  const completedAgain = [
    { id: 4, action: "complete", task: 2, created: now },
    { id: 3, action: "reopen", task: 2, created: now },
  ];
  assert.deepEqual(todayProgress(completedAgain, 1, day), {
    done: 1,
    open: 1,
    ratio: 0.5,
  });
});

test("transition without animate updates directly", async () => {
  const calls = fakeDocument();
  let updates = 0;
  await transition(() => updates++);
  assert.equal(updates, 1);
  assert.equal(calls.length, 0);
});

test("transition with animate uses a view transition", async () => {
  const calls = fakeDocument();
  let updates = 0;
  await transition(() => updates++, { animate: true });
  assert.equal(calls.length, 1);
  assert.equal(updates, 1);
});

test("transition marks its type on the root while it runs", async () => {
  let finish;
  fakeDocument({ finished: new Promise((r) => (finish = r)) });
  await transition(() => {}, { animate: true, type: "switch" });
  assert.equal(document.documentElement.dataset.transition, "switch");
  finish();
  await new Promise((r) => setTimeout(r));
  assert.equal(document.documentElement.dataset.transition, undefined);
});

test("transition respects reduced motion", async () => {
  const calls = fakeDocument({ reduced: true });
  let updates = 0;
  await transition(() => updates++, { animate: true });
  assert.equal(calls.length, 0);
  assert.equal(updates, 1);
});

test("transition skips animation while another one runs", async () => {
  let finish;
  const calls = fakeDocument({ finished: new Promise((r) => (finish = r)) });
  let updates = 0;
  await transition(() => updates++, { animate: true });
  await transition(() => updates++, { animate: true });
  assert.equal(calls.length, 1);
  assert.equal(updates, 2);
  finish();
  await new Promise((r) => setTimeout(r));
  await transition(() => updates++, { animate: true });
  assert.equal(calls.length, 2);
});

test("a later animated update never runs before a pending one", async () => {
  const order = [];
  globalThis.matchMedia = () => ({ matches: false });
  let release;
  const gate = new Promise((r) => (release = r));
  globalThis.document = {
    documentElement: { dataset: {} },
    querySelectorAll: () => [],
    startViewTransition(update) {
      const done = gate.then(update);
      return { updateCallbackDone: done, ready: done, finished: done };
    },
  };
  const first = transition(() => order.push("first"), { animate: true });
  const second = transition(() => order.push("second"), { animate: true });
  release();
  await Promise.all([first, second]);
  assert.deepEqual(order, ["first", "second"]);
});

test("transition works without view transition support", async () => {
  globalThis.document = {};
  let updates = 0;
  await transition(() => updates++, { animate: true });
  assert.equal(updates, 1);
});

// A row of 40px whose top edge is at `top`, in a window 800px high.
const row = (task, top = 0) => ({
  dataset: { task },
  style: {},
  getBoundingClientRect: () => ({ top, bottom: top + 40 }),
});
const names = (rows) => rows.map((r) => r.style.viewTransitionName);

test("nameRows gives each task one unique name", () => {
  const rows = [row("5"), row("-2"), row("5")];
  nameRows({ querySelectorAll: () => rows });
  assert.deepEqual(names(rows), ["task-5", "task-tmp2", "none"]);
});

test("nameRows leaves out rows far from the screen", () => {
  const rows = [row("1", -900), row("2", -300), row("3", 1100), row("4", 1300)];
  nameRows({ querySelectorAll: () => rows });
  assert.deepEqual(names(rows), ["none", "task-2", "task-3", "none"]);
  // A second row of a task far away does not take the name of the near one.
  const twice = [row("5", -900), row("5", 100)];
  nameRows({ querySelectorAll: () => twice });
  assert.deepEqual(names(twice), ["none", "task-5"]);
});

test("rows have names only while they move, and none in a view switch", async () => {
  const rows = [row("1")];
  let finish;
  fakeDocument({ rows, finished: new Promise((r) => (finish = r)) });
  await transition(() => {}, { animate: true });
  assert.deepEqual(names(rows), ["task-1"]);
  finish();
  await new Promise((r) => setTimeout(r));
  assert.deepEqual(names(rows), [""]);
  fakeDocument({ rows });
  await transition(() => {}, { animate: true, type: "switch" });
  assert.deepEqual(names(rows), [""]);
});

test("the color of a due date says how close it is", () => {
  const tone = (due, alarm = "") => dueTone(due, alarm, "2026-12-17T16:00");
  assert.equal(tone(""), "");
  assert.equal(tone("2026-12-16"), "late");
  assert.equal(tone("2026-12-17"), "today");
  assert.equal(tone("2026-12-18"), "tomorrow");
  assert.equal(tone("2026-12-19"), "week");
  assert.equal(tone("2026-12-23"), "week");
  assert.equal(tone("2026-12-24"), "");
  assert.equal(tone("2026-12-17", "2026-12-17T15:00"), "late");
  assert.equal(tone("2026-12-17", "2026-12-17T18:00"), "today");
  assert.equal(tone("2026-12-17", "2026-12-16T15:00"), "today");
});

test("reveal scrolls only to a row that is out of sight", () => {
  const scrolled = (top, { bar = 0, reduced = false } = {}) => {
    const calls = [];
    globalThis.matchMedia = () => ({ matches: reduced });
    globalThis.document = {
      querySelector: () => ({ getBoundingClientRect: () => ({ top: bar }) }),
    };
    reveal({
      getBoundingClientRect: () => ({ top, bottom: top + 44 }),
      scrollIntoView: (options) => calls.push(options),
    });
    return calls;
  };
  assert.deepEqual(scrolled(300), []);
  assert.deepEqual(scrolled(740), []);
  assert.deepEqual(scrolled(-20), [{ block: "center", behavior: "smooth" }]);
  assert.equal(scrolled(790).length, 1);
  // Behind the tab bar of a phone.
  assert.equal(scrolled(740, { bar: 740 }).length, 1);
  assert.equal(scrolled(900, { reduced: true })[0].behavior, "instant");
  reveal(null);
});
