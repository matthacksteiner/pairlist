import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";
import { files } from "../server/files.js";

const storage = new Map();
Object.defineProperty(globalThis, "localStorage", {
  configurable: true,
  value: {
    getItem: (k) => storage.get(k) ?? null,
    setItem: (k, v) => storage.set(k, v),
    removeItem: (k) => storage.delete(k),
  },
});
let n = 0;
const tab = () => import("../public/offline.js?tab=" + ++n);
const down = async () => {
  throw new TypeError("network");
};
const denied = (status) => async () => {
  throw Object.assign(Error("rejected"), { status });
};
const state = (id = 1) => ({
  me: { id },
  tasks: [{ id: 10, v: 1, title: "Initial", done: 0 }],
  sections: [],
});
async function start() {
  storage.clear();
  const app = await tab();
  await app.offlineApi("state", {}, async () => state());
  return app;
}

test("offline reload, parent IDs, chained versions and FIFO replay", async () => {
  const app = await start();
  const add = (action, data) => app.offlineApi(action, data, down);
  const parent = await add("save", { title: "Parent" });
  const child = await add("save", { title: "Child", parent: parent.id });
  await add("save", { ...child, title: "Edited", parent: parent.id });
  await add("toggle", { id: child.id, v: 2 });
  await add("delete", { id: 10, v: 1 });
  const other = await tab();
  const cached = await other.offlineApi("state", {}, down);
  assert.deepEqual(
    cached.tasks.map((t) => [t.title, t.done, t.v]),
    [
      ["Edited", 1, 3],
      ["Parent", 0, 1],
    ],
  );
  assert.equal(other.offlineStatus().pending, 5);
  const sent = [];
  await other.offlineApi("state", {}, async (a, d) => {
    if (a === "state") return state();
    sent.push([a, d]);
    return { id: d.id || sent.length + 20, v: (d.v || 0) + 1 };
  });
  assert.deepEqual(
    sent.map(([a, d]) => [a, d.id, d.parent, d.v]),
    [
      ["save", undefined, undefined, undefined],
      ["save", undefined, 21, undefined],
      ["save", 22, 21, 1],
      ["toggle", 22, undefined, 2],
      ["delete", 10, undefined, 1],
    ],
  );
  assert.equal(new Set(sent.map(([, d]) => d.op)).size, 5);
  for (const [, d] of sent) {
    assert.match(d.op, /^[a-f0-9-]{36}$/);
    assert.equal(d.accountId, 1);
  }
  assert.deepEqual(other.offlineStatus(), {
    pending: 0,
    offline: false,
    conflict: null,
  });
});

test("lost acknowledgement retries the same UUID after restart", async () => {
  const app = await start();
  const committed = new Set();
  const server = async (a, d) => {
    if (a === "state") return state();
    if (!committed.has(d.op)) {
      committed.add(d.op);
      return down();
    }
    return {};
  };
  await app.offlineApi("toggle", { id: 10, v: 1 }, server);
  const other = await tab();
  await other.offlineApi("state", {}, server);
  assert.equal(committed.size, 1);
  assert.equal(other.offlineStatus().pending, 0);
});

test("conflict keeps current server state, discards dependent writes only", async () => {
  const app = await start();
  await app.offlineApi("save", { id: 10, v: 1, title: "Local" }, down);
  await app.offlineApi("toggle", { id: 10, v: 2 }, down);
  await app.offlineApi("save", { title: "Independent" }, down);
  const live = state();
  live.tasks[0].title = "Remote";
  const result = await app.offlineApi("state", {}, async (a) =>
    a === "state" ? live : denied(409)(),
  );
  assert.deepEqual(
    result.tasks.map(({ title, done }) => [title, done]),
    [
      ["Independent", 0],
      ["Remote", 0],
    ],
  );
  assert.equal(app.offlineStatus().conflict, "rejected");
  await app.resolveOffline();
  assert.equal(app.offlineStatus().pending, 1);
  const sent = [];
  await app.offlineApi("state", {}, async (a, d) => {
    if (a === "state") return live;
    sent.push(d.title);
    return { id: 23, v: 1 };
  });
  assert.deepEqual(sent, ["Independent"]);
});

test("expired session blocks cached reads, isolates users and resumes on same login", async () => {
  const app = await start();
  await app.offlineApi("save", { title: "Private" }, down);
  const other = await tab();
  await assert.rejects(other.offlineApi("state", {}, denied(401)), {
    status: 401,
  });
  await assert.rejects((await tab()).offlineApi("state", {}, down), TypeError);
  await other.offlineApi("login", {}, async () => ({}));
  await other.offlineApi("state", {}, async (a) => {
    assert.equal(a, "state");
    return state(2);
  });
  assert.equal(other.offlineStatus().pending, 0);
  assert.equal((await other.offlineApi("state", {}, down)).me.id, 2);
  await assert.rejects(app.offlineApi("save", { title: "stale" }, down), {
    status: 401,
  });
  await other.offlineApi("logout", {}, async () => ({}));
  const back = await tab();
  let sent = 0;
  await back.offlineApi("state", {}, async (a, d) => {
    if (a === "state") return state();
    assert.equal(d.accountId, 1);
    sent++;
    return { id: 45, v: 1 };
  });
  assert.equal(sent, 1);
  back.forgetOffline();
  assert.equal(storage.size, 0);
});

test("online validation failures roll back, transient errors remain pending", async () => {
  const app = await start();
  await assert.rejects(
    app.offlineApi("save", { title: "Invalid" }, denied(400)),
    { status: 400 },
  );
  assert.equal(app.offlineStatus().pending, 0);
  await app.offlineApi("delete", { id: 10, v: 1 }, denied(503));
  assert.equal(app.offlineStatus().pending, 1);
  assert.equal((await app.offlineApi("state", {}, down)).tasks.length, 0);
});

test("service worker restores shell only and retains push handlers", async () => {
  const handlers = {};
  const origin = "https://example.test";
  let paths;
  const self = {
    location: { origin },
    addEventListener: (name, fn) => (handlers[name] = fn),
    skipWaiting() {},
  };
  const cache = {
    addAll: (requests) =>
      (paths = requests.map((r) => new URL(r.url).pathname)),
    match: async () => "offline",
  };
  vm.runInNewContext(
    await readFile(new URL("../public/sw.js", import.meta.url), "utf8"),
    { self, URL, Request, fetch: down, caches: { open: async () => cache } },
  );
  let response;
  await handlers.install({ waitUntil: (p) => (response = p) });
  await response;
  // Everything the server delivers for the page, and nothing it does not have.
  const page = await readFile(
    new URL("../public/index.html", import.meta.url),
    "utf8",
  );
  const needed = Object.keys(files).filter(
    (path) =>
      !["/sw.js", "/fonts/OFL.txt", "/icons-license.txt"].includes(path) &&
      // Pages from before an update still ask for the icons by an older name.
      (!path.startsWith("/icons.") || page.includes(`"${path}"`)),
  );
  assert.deepEqual([...paths].sort(), needed.sort());
  assert.equal(typeof self.onpush, "function");
  assert.equal(typeof handlers.pushsubscriptionchange, "function");
  for (const [path, method] of [
    ["/api", "POST"],
    ["/api", "GET"],
    ["/", "GET"],
  ]) {
    response = null;
    handlers.fetch({
      request: new Request(origin + path, { method }),
      respondWith: (p) => (response = p),
    });
    assert.equal(await response, path === "/" ? "offline" : null);
  }
});

test("forget during a delayed response cannot restore an old snapshot", async () => {
  const app = await start();
  const late = app.offlineApi("state", {}, async () => {
    app.forgetOffline();
    return state();
  });
  await assert.rejects(late, { status: 401 });
  await assert.rejects(app.offlineApi("state", {}, down), TypeError);
  assert.equal(storage.size, 0);
});

test("account guard mismatch suspends replay instead of discarding changes", async () => {
  const app = await start();
  await app.offlineApi("toggle", { id: 10, v: 1 }, down);
  await assert.rejects(
    app.offlineApi("state", {}, async (a) => {
      if (a === "state") return state();
      throw Object.assign(Error("Sign in again"), { status: 409 });
    }),
    { status: 401 },
  );
  await assert.rejects(app.offlineApi("state", {}, down), TypeError);
  await app.offlineApi("state", {}, async (a) =>
    a === "state" ? state(2) : assert.fail(),
  );
  assert.equal(app.offlineStatus().pending, 0);
  await app.offlineApi("state", {}, async (a) =>
    a === "state" ? state() : down(),
  );
  assert.equal(app.offlineStatus().pending, 1);
});

test("concurrent saves share one ordered queue and reject stale edits", async () => {
  const app = await start();
  await Promise.all(
    [1, 2, 3].map((i) => app.offlineApi("save", { title: String(i) }, down)),
  );
  const snapshot = await app.offlineApi("state", {}, down);
  assert.deepEqual(
    snapshot.tasks.map((t) => t.id),
    [-3, -2, -1, 10],
  );
  await app.offlineApi("toggle", { id: -2, v: 1 }, down);
  await assert.rejects(app.offlineApi("delete", { id: -2, v: 1 }, down), {
    status: 409,
  });
  assert.equal(app.offlineStatus().pending, 4);
});

test("the status follows what another tab queued", async () => {
  const app = await start();
  assert.equal(app.offlineStatus().pending, 0);
  const other = await tab();
  await other.offlineApi("state", {}, down);
  await other.offlineApi("save", { title: "From another tab" }, down);
  assert.equal(app.offlineStatus().pending, 1);
  await other.offlineApi("state", {}, async (action) =>
    action === "state" ? state() : { id: 11, v: 1 },
  );
  assert.equal(app.offlineStatus().pending, 0);
});

test("saving a task that left the list says it is unavailable, not changed", async () => {
  const app = await start();
  await app.offlineApi("state", {}, async () => ({ ...state(), tasks: [] }));
  await assert.rejects(
    app.offlineApi("save", { id: 10, v: 1, title: "Edited" }, down),
    { status: 403, message: "Task unavailable" },
  );
  assert.equal(app.offlineStatus().pending, 0);
});

test("reset detaches the old account before the request and never queues credentials", async () => {
  const app = await start();
  await app.offlineApi("save", { title: "Private" }, down);
  const payload = { code: crypto.randomUUID() };
  await app.offlineApi("reset", payload, async (action, data) => {
    assert.equal(action, "reset");
    assert.equal(data, payload);
    assert.equal(app.offlineStatus().pending, 0);
    return {};
  });
  assert.equal(
    [...storage.values()].some((value) => value.includes(payload.code)),
    false,
  );
  await assert.rejects(app.offlineApi("state", {}, down), TypeError);
  await app.offlineApi("state", {}, async (a) =>
    a === "state" ? state(2) : assert.fail(),
  );
  assert.equal(app.offlineStatus().pending, 0);
});

test("stale authentication calls leave the other tab's account and queue active", async () => {
  const stale = await start();
  const app = await tab();
  await app.offlineApi("login", {}, async () => ({}));
  await app.offlineApi("state", {}, async () => state(2));
  await app.offlineApi("save", { title: "Pending" }, down);
  for (const action of ["login", "register", "reset"]) {
    await assert.rejects(stale.offlineApi(action, {}, assert.fail), {
      status: 401,
    });
  }
  assert.equal(app.offlineStatus().pending, 1);
  assert.equal((await app.offlineApi("state", {}, down)).me.id, 2);
});

test("quota failure on a first snapshot leaves no active account", async (t) => {
  storage.clear();
  const app = await tab();
  const quota = new DOMException("Storage full", "QuotaExceededError");
  const write = t.mock.method(localStorage, "setItem", () => {
    throw quota;
  });
  await assert.rejects(
    app.offlineApi("state", {}, async () => state()),
    quota,
  );
  assert.equal(storage.size, 0);
  write.mock.restore();
  assert.equal(
    (await app.offlineApi("state", {}, async () => state())).me.id,
    1,
  );
});

test("quota failure publishing an account switch leaves the current account usable", async (t) => {
  const app = await start();
  const quota = new DOMException("Storage full", "QuotaExceededError");
  const setItem = localStorage.setItem;
  const write = t.mock.method(localStorage, "setItem", (name, value) => {
    if (name.endsWith(":active")) throw quota;
    setItem(name, value);
  });
  await assert.rejects(
    app.offlineApi("state", {}, async () => state(2)),
    quota,
  );
  assert.equal((await app.offlineApi("state", {}, down)).me.id, 1);
  write.mock.restore();
  assert.equal(
    (await app.offlineApi("state", {}, async () => state(2))).me.id,
    2,
  );
});

test("quota failures protect unsent edits and preserve acknowledged operation IDs", async (t) => {
  const app = await start();
  const quota = new DOMException("Storage full", "QuotaExceededError");
  const setItem = localStorage.setItem;
  let full = true;
  t.mock.method(localStorage, "setItem", (name, value) => {
    if (full) throw quota;
    setItem(name, value);
  });
  const edit = { id: 10, v: 1 };
  await assert.rejects(app.offlineApi("toggle", edit, assert.fail), quota);
  assert.equal(app.offlineStatus().pending, 0);
  let operation;
  full = false;
  await assert.rejects(
    app.offlineApi("toggle", edit, async (action, data) => {
      assert.equal(action, "toggle");
      operation = data.op;
      full = true;
      return { id: 10, v: 2 };
    }),
    quota,
  );
  assert.equal(app.offlineStatus().pending, 1);
  full = false;
  await app.offlineApi("state", {}, async (action, data) => {
    if (action === "state") return state();
    assert.equal(data.op, operation);
    return { id: 10, v: 2 };
  });
  assert.equal(app.offlineStatus().pending, 0);
});

function recurringState() {
  const snapshot = state();
  Object.assign(snapshot.tasks[0], {
    repeat: "daily",
    due: "2030-01-02",
    alarm: Date.UTC(2030, 0, 2, 9),
  });
  return snapshot;
}

test("a task completed offline keeps the time it was completed", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: 1000 });
  const app = await start();
  await app.offlineApi("toggle", { id: 10, v: 1 }, down);
  t.mock.timers.setTime(90000000);
  const cached = await app.offlineApi("state", {}, down);
  assert.equal(cached.tasks[0].doneAt, 1000);
});

test("recurring toggle returns and caches the server occurrence, including a cleared alarm", async () => {
  const app = await start();
  await app.offlineApi("state", {}, async () => recurringState());
  const result = { id: 10, v: 2, next: "2030-01-03", nextAlarm: 0 };
  assert.deepEqual(
    await app.offlineApi("toggle", { id: 10, v: 1 }, async () => result),
    result,
  );
  const [task] = (await app.offlineApi("state", {}, down)).tasks;
  assert.equal(task.v, 2);
  assert.equal(task.done, 0);
  assert.equal(task.due, result.next);
  assert.equal(task.alarm, result.nextAlarm);
});

test("rejected recurring toggles restore the occurrence and preserve independent edits", async () => {
  const app = await start();
  const live = async () => recurringState();
  const toggle = { id: 10, v: 1 };
  await app.offlineApi("state", {}, live);
  await assert.rejects(app.offlineApi("toggle", toggle, denied(409)), {
    status: 409,
  });
  assert.equal(app.offlineStatus().pending, 0);
  assert.deepEqual(await app.offlineApi("state", {}, down), recurringState());

  await app.offlineApi("toggle", toggle, down);
  assert.equal((await app.offlineApi("state", {}, down)).tasks[0].done, 1);
  // The next occurrence is unknown offline, so edits wait for the sync.
  await assert.rejects(
    app.offlineApi("save", { id: 10, v: 2, title: "Dependent" }, down),
    { message: "Sync first" },
  );
  const independent = await app.offlineApi(
    "save",
    { title: "Independent" },
    down,
  );
  const preview = await app.offlineApi("state", {}, async (action) =>
    action === "state" ? live() : denied(409)(),
  );
  assert.deepEqual(
    preview.tasks.find(({ id }) => id === 10),
    recurringState().tasks[0],
  );
  assert.equal(
    preview.tasks.find(({ id }) => id === independent.id).title,
    "Independent",
  );
  assert.equal(app.offlineStatus().pending, 2);
  await app.resolveOffline();
  assert.equal(app.offlineStatus().pending, 1);
  assert.deepEqual(
    (await app.offlineApi("state", {}, down)).tasks,
    preview.tasks,
  );
});

test("an unsynced recurring completion blocks a second toggle of that task", async () => {
  const app = await start();
  await app.offlineApi("state", {}, async () => recurringState());
  await app.offlineApi("save", { title: "Queued" }, down);
  await app.offlineApi("toggle", { id: 10, v: 1 }, down);
  await assert.rejects(app.offlineApi("toggle", { id: 10, v: 2 }, down), {
    message: "Sync first",
  });
  assert.equal(app.offlineStatus().pending, 2);
});

test("offline section moves advance nested versions before later edits", async () => {
  const app = await start();
  const save = (data) => app.offlineApi("save", data, down);
  const parent = await save({ p: 1, title: "Parent", section: "First" });
  const child = await save({ p: 1, title: "Child", parent: parent.id });
  const leaf = await save({ p: 1, title: "Leaf", parent: child.id });
  await save({ ...parent, section: "first" });
  await save({ ...parent, v: 2, section: "Next" });
  const snapshot = await app.offlineApi("state", {}, down);
  assert.deepEqual(
    snapshot.tasks.slice(0, 2).map((t) => [t.section, t.v]),
    [
      ["Next", 2],
      ["Next", 2],
    ],
  );
  await save({ ...leaf, v: 2, title: "Edited" });
  const sent = [];
  await app.offlineApi("state", {}, async (action, data) => {
    if (action === "state") return state();
    sent.push(data);
    return { id: data.id || sent.length, v: (data.v || 0) + 1 };
  });
  assert.equal(sent.at(-1).v, 2);
});

const projects = () => ({
  ...state(),
  projects: [
    { id: 1, owner: 1, members: [{ id: 2 }] },
    { id: 2, owner: 1, members: [] },
  ],
});
async function startShared() {
  storage.clear();
  const app = await tab();
  await app.offlineApi("state", {}, async () => ({
    ...projects(),
    tasks: [
      { id: 10, v: 1, p: 1, title: "Trip", parent: 0, section: "" },
      {
        ...{ id: 11, v: 1, p: 1, title: "Hotel", parent: 10, section: "" },
        assigned: 2,
      },
    ],
  }));
  return app;
}
const move = { id: 10, v: 1, p: 2, title: "Trip", parent: 0, section: "" };

test("an offline move to another project takes the subtasks along", async () => {
  const app = await startShared();
  await app.offlineApi("save", move, down);
  const child = (await app.offlineApi("state", {}, down)).tasks[1];
  assert.deepEqual([child.p, child.v, child.assigned], [2, 2, 0]);
  await app.offlineApi("save", { ...child, title: "Booked" }, down);
  const { tasks } = await app.offlineApi("state", {}, down);
  assert.deepEqual([tasks[1].title, tasks[1].v], ["Booked", 3]);
});

test("a refused move drops the later writes to its subtasks", async () => {
  const app = await startShared();
  await app.offlineApi("save", move, down);
  const child = (await app.offlineApi("state", {}, down)).tasks[1];
  await app.offlineApi("save", { ...child, title: "Booked" }, down);
  await app.offlineApi("save", { title: "Unrelated", p: 0 }, down);
  const sent = [];
  const server = async (action, data) => {
    if (action === "state") return projects();
    sent.push(data.title);
    if (data.title === "Trip") await denied(400)();
    return { id: 20, v: 1 };
  };
  await app.offlineApi("state", {}, server);
  assert.equal(app.offlineStatus().conflict, "rejected");
  await app.resolveOffline();
  assert.equal(app.offlineStatus().pending, 1);
  await app.offlineApi("state", {}, server);
  assert.deepEqual(sent, ["Trip", "Unrelated"]);
});

test("a push names its task and opens it", async () => {
  const shown = [];
  const opened = [];
  const windows = [];
  const self = {
    location: { origin: "https://example.test" },
    addEventListener() {},
    registration: {
      showNotification: async (title, options) =>
        shown.push({ title, ...options }),
    },
  };
  const navigator = { language: "de-AT" };
  vm.runInNewContext(
    await readFile(new URL("../public/sw.js", import.meta.url), "utf8"),
    {
      self,
      navigator,
      URL,
      Request,
      Intl,
      clients: {
        matchAll: async () => windows,
        openWindow: async (url) => opened.push(url),
      },
    },
  );
  const now = new Date(2026, 11, 17, 8, 21, 45);
  const at = (day, hour = 8) => +new Date(2026, 11, day, hour, 21);
  const text = (due, alarm) => self.dueText(due, alarm, now);
  assert.equal(text("2026-12-17", at(17)), "Heute 08:21");
  assert.equal(text("2026-12-18", at(17)), "Morgen");
  assert.equal(text("2026-12-16", 0), "Gestern");
  assert.equal(text("2026-12-19", 0), "Samstag");
  assert.equal(text("2027-01-31", 0), "31. Jän. 2027");
  assert.equal(text("", at(17)), "");
  navigator.language = "en-GB";
  assert.equal(text("2026-12-17", at(17, 18)), "Today 18:21");
  navigator.language = "de-AT";

  const send = async (payload) => {
    let done;
    self.onpush({
      data: { json: () => payload },
      waitUntil: (p) => (done = p),
    });
    await done;
    return shown.at(-1);
  };
  assert.equal((await send({ title: "Test", id: 5, task: 5 })).title, "Test");
  const assigned = await send({
    title: "Milch",
    id: "assigned-7",
    task: 7,
    actor: "anna",
    project: "Haus",
  });
  assert.equal(assigned.title, "anna hat in Haus eine Aufgabe zugewiesen");
  assert.equal(assigned.body, "Milch");

  const click = async (data) => {
    let done;
    self.onnotificationclick({
      notification: { close() {}, data },
      waitUntil: (p) => (done = p),
    });
    await done;
  };
  await click({ task: 5 });
  assert.deepEqual(opened, ["/#task-5"]);
  const moves = [];
  windows.push({
    focus: async () => moves.push("focus"),
    navigate: async (url) => moves.push(url),
  });
  await click({ task: 5 });
  assert.deepEqual(moves, ["focus", "/#task-5"]);
  assert.equal(opened.length, 1);
});

const family = () => ({
  me: { id: 1 },
  tasks: [
    { id: 1, v: 1, title: "Trip", done: 0, parent: 0 },
    { id: 2, v: 1, title: "Hotel", done: 0, parent: 1 },
    { id: 3, v: 1, title: "Pay", done: 0, parent: 2 },
    { id: 4, v: 1, title: "Train", done: 1, parent: 1 },
  ],
  sections: [],
});
async function startFamily(change = () => {}) {
  storage.clear();
  const app = await tab(),
    state = family();
  change(state.tasks);
  await app.offlineApi("state", {}, async () => structuredClone(state));
  return app;
}
const brief = async (app, request = down) =>
  (await app.offlineApi("state", {}, request)).tasks.map((t) => [
    t.id,
    t.done,
    t.v,
  ]);

test("completing offline takes the open subtasks along, undo only those", async () => {
  const app = await startFamily();
  const { below } = await app.offlineApi("toggle", { id: 1, v: 1 }, down);
  assert.deepEqual(below, [2, 3]);
  assert.deepEqual(await brief(app), [
    [1, 1, 2],
    [2, 1, 2],
    [3, 1, 2],
    [4, 1, 1],
  ]);
  await app.offlineApi("toggle", { id: 1, v: 2, below }, down);
  assert.deepEqual(await brief(app), [
    [1, 0, 3],
    [2, 0, 3],
    [3, 0, 3],
    [4, 1, 1],
  ]);
  // On its own a task is reopened alone.
  await app.offlineApi("toggle", { id: 4, v: 1 }, down);
  await app.offlineApi("toggle", { id: 2, v: 3 }, down);
  await app.offlineApi("toggle", { id: 2, v: 4 }, down);
  assert.deepEqual(
    (await brief(app)).map(([, done]) => done),
    [0, 0, 1, 0],
  );
});

test("a finished date reopened by hand counts again", async () => {
  const app = await startFamily((tasks) => (tasks[3].past = 1));
  await app.offlineApi("toggle", { id: 4, v: 1 }, down);
  const { tasks } = await app.offlineApi("state", {}, down);
  assert.equal(tasks[3].past, 0);
});

test("deleting offline takes all subtasks along, if all are named", async () => {
  const app = await startFamily();
  await assert.rejects(
    app.offlineApi("delete", { id: 1, v: 1, below: [2, 3] }, down),
    { message: "Move or delete subtasks first" },
  );
  await app.offlineApi("delete", { id: 2, v: 1, below: [3] }, down);
  assert.deepEqual(
    (await brief(app)).map(([id]) => id),
    [1, 4],
  );
});

test("subtasks made offline are named by their new id", async () => {
  const app = await startFamily();
  const made = await app.offlineApi(
    "save",
    { title: "New", done: 0, parent: 1 },
    down,
  );
  const { below } = await app.offlineApi("toggle", { id: 1, v: 1 }, down);
  assert.ok(below.includes(made.id));
  await app.offlineApi("toggle", { id: 1, v: 2, below }, down);
  const sent = [];
  await app.offlineApi("state", {}, async (action, data) => {
    if (action === "state") return family();
    sent.push(data);
    return { id: data.id || 50, v: (data.v || 0) + 1, below: data.below };
  });
  assert.equal(sent[1].below, undefined);
  assert.deepEqual(sent[2].below.toSorted(), [2, 3, 50]);
  assert.equal(app.serverIds.get(made.id), 50);
});

test("an unsynced repeating completion also holds back its subtasks", async () => {
  const app = await startFamily(([trip]) => (trip.repeat = "daily"));
  await app.offlineApi("toggle", { id: 1, v: 1 }, down);
  for (const id of [2, 3, 4])
    await assert.rejects(app.offlineApi("toggle", { id, v: 1 }, down), {
      message: "Sync first",
    });
});

test("a task stays while a repeating one below it waits to be synced", async () => {
  const app = await startFamily((tasks) => (tasks[1].repeat = "daily"));
  await app.offlineApi("toggle", { id: 2, v: 1 }, down);
  await assert.rejects(
    app.offlineApi("delete", { id: 1, v: 1, below: [2, 3, 4] }, down),
    { message: "Sync first" },
  );
});

test("the next date reopens the subtasks the server names", async () => {
  const app = await startFamily(([trip]) => (trip.repeat = "daily"));
  await app.offlineApi("toggle", { id: 1, v: 1 }, async () => ({
    id: 1,
    v: 2,
    next: "2031-01-02",
    nextAlarm: 0,
    below: [4],
    moved: [{ id: 4, due: "2031-01-03", alarm: 7 }],
  }));
  const train = (await app.offlineApi("state", {}, down)).tasks[3];
  assert.deepEqual([train.due, train.alarm], ["2031-01-03", 7]);
  assert.deepEqual(await brief(app), [
    [1, 0, 2],
    [2, 0, 1],
    [3, 0, 1],
    [4, 0, 2],
  ]);
});

test("a discarded completion takes later edits of its subtasks with it", async () => {
  const app = await startFamily();
  await app.offlineApi("toggle", { id: 1, v: 1 }, down);
  // Reopens Hotel, then completes it again along with Pay.
  await app.offlineApi("toggle", { id: 2, v: 2, below: [3] }, down);
  await app.offlineApi("toggle", { id: 3, v: 3 }, down);
  await app.offlineApi("toggle", { id: 4, v: 1 }, down);
  await app.offlineApi("state", {}, async (action) =>
    action === "state" ? family() : denied(409)(),
  );
  await app.resolveOffline();
  assert.equal(app.offlineStatus().pending, 1);
  assert.deepEqual(
    (await brief(app)).map(([, done]) => done),
    [0, 0, 0, 0],
  );
});
