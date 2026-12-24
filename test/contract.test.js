import assert from "node:assert/strict";
import { randomBytes, randomUUID } from "node:crypto";
import { readFileSync } from "node:fs";
import { setTimeout as delay } from "node:timers/promises";
import { after, before, test } from "node:test";
import { files } from "../server/files.js";
import { start } from "./target.js";

let target, owner, fresh;
const password = randomUUID();
const draft = {
  p: 0,
  title: "Buy bread",
  notes: "",
  due: "",
  assigned: 0,
  priority: 4,
  alarm: 0,
};

function client(onCookie = () => {}) {
  let cookie = "";
  return async (action, data = {}, status = 200, options = {}) => {
    const res = await fetch(target.url + "/api", {
      method: "POST",
      headers: { cookie, "x-pairlist": "1", ...options.headers },
      body: options.body ?? JSON.stringify({ action, ...data }),
      signal: options.signal
        ? AbortSignal.any([options.signal, AbortSignal.timeout(10000)])
        : AbortSignal.timeout(10000),
    });
    const session = res.headers.get("set-cookie");
    if (session) {
      onCookie(session);
      cookie = session.split(";")[0];
    }
    const body = await res.json();
    assert.equal(res.status, status, body.error);
    return body;
  };
}

async function register(name, call = client()) {
  await call("register", { code: await target.invite(), name, password });
  return call;
}

before(async () => {
  target = await start();
  fresh = await client()("state", {}, 401);
  owner = await register("owner");
});
after(async () => target?.stop());

test("app shell and headers", async () => {
  const font = Object.keys(files).find((path) =>
    /^\/fonts\/.+\.\d+\.\d+\.\d+\.woff2$/.test(path),
  );
  assert.ok(font, "expected a versioned font path");
  for (const path of ["/", "/app.js", "/icons-license.txt", font, "/missing"]) {
    const res = await fetch(target.url + path, { redirect: "manual" });
    assert.equal(res.status, path === "/missing" ? 404 : 200, path);
    assert.equal(res.headers.get("x-content-type-options"), "nosniff", path);
    assert.ok(res.headers.get("content-security-policy"), path);
    assert.ok(res.headers.get("strict-transport-security"), path);
    if (path === "/") {
      assert.match(res.headers.get("content-type"), /^text\/html\b/);
      assert.match(await res.text(), /<!doctype html>/i);
    } else if (path === "/app.js") {
      assert.equal(await res.text(), readFileSync("public/app.js", "utf8"));
    } else if (path === "/missing") {
      assert.match(res.headers.get("content-type"), /^application\/json\b/);
      assert.deepEqual(await res.json(), { error: "Not found" });
    } else {
      await res.arrayBuffer();
    }
  }
});

test("setup is offered only with a setup password and before the first account", async () => {
  // The Cloudflare target has an ADMIN_TOKEN, the Node target has none.
  const cloudflare = process.env.PAIRLIST_TARGET === "cloudflare";
  assert.equal(fresh.setup, cloudflare ? true : undefined);
  assert.equal((await client()("state", {}, 401)).setup, undefined);
});

test("register, login and session cookie", async () => {
  let cookie;
  const account = await register(
    "session",
    client((header) => (cookie = header)),
  );
  assert.match(cookie, /^pair=[a-f0-9]+;/);
  for (const attribute of ["HttpOnly", "SameSite=Strict", "Secure"])
    assert.ok(cookie.split("; ").includes(attribute), attribute);
  const signIn = client();
  await signIn("login", { name: "session", password: randomUUID() }, 400);
  await signIn("state", {}, 401);
  const { me } = await account("state");
  assert.equal(me.name, "session");
  await signIn("login", { name: "session", password });
  assert.deepEqual((await signIn("state")).me, me);
});

test("tasks and conflicts", async () => {
  const saved = await owner("save", draft);
  const readTask = async () =>
    (await owner("state")).tasks.find((task) => task.id === saved.id);
  const task = await readTask();
  assert.equal(task.title, draft.title);
  assert.equal(task.v, saved.v);
  assert.equal(task.done, 0);
  const toggled = await owner("toggle", saved);
  await owner("save", { ...task, title: "Stale edit" }, 409);
  const completed = await readTask();
  assert.equal(completed.done, 1);
  assert.equal(completed.title, draft.title);
  assert.equal(completed.v, toggled.v);
});

test("a task keeps the card of its link", async () => {
  const card = JSON.stringify({
    url: "https://example.com/a",
    by: "Example",
    text: "What it is about",
    date: "2026-12-23",
  });
  const saved = await owner("save", { ...draft, card });
  // An app that does not know cards yet leaves the field out.
  await owner("save", { ...draft, ...saved, title: "Read this" });
  const state = await owner("state");
  assert.equal(state.cards, true);
  const task = state.tasks.find(({ id }) => id === saved.id);
  assert.equal(task.title, "Read this");
  assert.equal(task.card, card);
  const script = JSON.stringify({
    ...JSON.parse(card),
    url: "javascript:alert(1)",
  });
  await owner("save", { ...draft, card: script }, 400);
});

async function assertPending(requests, milliseconds) {
  const pending = await Promise.race([
    ...requests.map((request) => request.then(() => false)),
    delay(milliseconds, true),
  ]);
  assert.equal(pending, true, "a wait answered before a change");
}

test("long poll wakes", async () => {
  await register("member");
  const secondSession = client();
  await secondSession("login", { name: "member", password });
  await owner("project", { name: "Shared" });
  const project = (await owner("state")).projects.find(
    ({ name }) => name === "Shared",
  );
  await owner("project", { ...project, members: ["member"] });
  const { cursor } = await owner("wait");
  const waiting = owner("wait", { cursor });
  await assertPending([waiting], 200);
  await secondSession("save", { ...draft, p: project.id });
  // The client times out after 10 s, before the server's 25 s wait ends.
  assert.notEqual((await waiting).cursor, cursor);
});

test("completing someone else's task tells its creator and assignee", async () => {
  const creator = await register("creator");
  const assignee = await register("assignee");
  const helper = await register("helper");
  await creator("project", { name: "Errands" });
  const project = (await creator("state")).projects.find(
    ({ name }) => name === "Errands",
  );
  await creator("project", { ...project, members: ["assignee", "helper"] });
  const assigneeId = (await assignee("state")).me.id;
  const done = async (call) =>
    (await call("state")).notices
      .filter((n) => n.kind === "done")
      .map(({ task, actor, title }) => ({ task, actor, title }));
  const task = await creator("save", {
    ...draft,
    p: project.id,
    title: "Post",
    assigned: assigneeId,
  });
  // Whoever saves it last is not its creator.
  const edited = await helper("save", {
    ...draft,
    ...task,
    p: project.id,
    title: "Post",
    assigned: assigneeId,
  });
  const toggled = await helper("toggle", edited);
  const notice = { task: task.id, actor: "helper", title: "Post" };
  assert.deepEqual(await done(creator), [notice]);
  assert.deepEqual(await done(assignee), [notice]);
  assert.deepEqual(await done(helper), []);
  assert.equal((await creator("mobile")).filter((x) => x.notice).length, 1);

  // Reopening takes the notices back.
  await helper("toggle", { id: task.id, v: toggled.v });
  assert.deepEqual(await done(creator), []);
  assert.deepEqual(await done(assignee), []);

  // Subtasks completed along with their parent count as well.
  const parent = await creator("save", { ...draft, p: project.id });
  const sub = await assignee("save", {
    ...draft,
    p: project.id,
    parent: parent.id,
    title: "Stamps",
  });
  await creator("toggle", parent);
  assert.deepEqual(await done(assignee), [
    { task: sub.id, actor: "creator", title: "Stamps" },
  ]);

  // Nobody hears about their own completion.
  await creator("toggle", await creator("save", { ...draft, p: project.id }));
  assert.deepEqual(await done(creator), []);

  // A repeating task points to the copy it leaves for the finished date.
  const daily = await creator("save", {
    ...draft,
    p: project.id,
    title: "Water",
    due: "2031-02-01",
    repeat: "daily",
    zone: "UTC",
  });
  await assignee("toggle", daily);
  const [{ task: copy }] = await done(creator);
  const left = (await creator("state")).tasks.find((x) => x.id === copy);
  assert.equal(left.done, 1);
  assert.equal(left.title, "Water");
  assert.notEqual(copy, daily.id);
});

// Registered once: the server limits how fast new accounts come in.
let mover;
// A project `owner` shares with a second account, with a subtask assigned to it.
async function sharedFamily(name) {
  mover ??= await register("mover");
  await owner("project", { name });
  const find = async (title) =>
    (await owner("state")).projects.find((x) => x.name === title);
  await owner("project", { ...(await find(name)), members: ["mover"] });
  const p = (await find(name)).id;
  const assigned = (await mover("state")).me.id;
  const parent = await owner("save", { ...draft, p });
  const child = await owner("save", {
    ...draft,
    p,
    parent: parent.id,
    assigned,
  });
  return { find, p, assigned, parent, child };
}

test("moving a task out of a shared project frees subtasks of people who are not in the new one", async () => {
  const { find, parent, child } = await sharedFamily("Leaving");
  await owner("project", { name: "Private" });
  const target = await find("Private");
  await owner("save", { ...draft, ...parent, p: target.id });
  const moved = (await owner("state")).tasks.find((x) => x.id === child.id);
  assert.equal(moved.p, target.id);
  assert.equal(moved.assigned, 0);
  assert.equal(moved.v, 2);
  const seen = await mover("state");
  assert.ok(!seen.tasks.some((x) => [parent.id, child.id].includes(x.id)));
});

test("changing only the section keeps the assignee of subtasks", async () => {
  const { p, assigned, parent, child } = await sharedFamily("Sorting");
  await owner("save", { ...draft, ...parent, p, section: "Later" });
  const kept = (await owner("state")).tasks.find((x) => x.id === child.id);
  assert.equal(kept.assigned, assigned);
  assert.equal(kept.section, "Later");
  assert.equal(kept.v, 2);
});

test(
  "aborted waits free their slot",
  {
    skip:
      process.env.PAIRLIST_TARGET === "cloudflare" &&
      "wrangler dev does not forward client disconnects; checked on a deployed Worker",
  },
  async () => {
    const { cursor } = await owner("wait");
    const controller = new AbortController();
    const wait = (signal) => owner("wait", { cursor }, 200, { signal });
    const first = Array.from({ length: 12 }, () => wait(controller.signal));
    try {
      await assertPending(first, 1000);
      await owner("wait", { cursor }, 429);
    } finally {
      controller.abort();
      const results = await Promise.allSettled(first);
      for (const result of results) {
        assert.equal(result.status, "rejected");
        assert.equal(result.reason.name, "AbortError");
      }
    }

    const again = Array.from({ length: 12 }, () => wait());
    await assertPending(again, 1000);
    await owner("wait", { cursor }, 429);
    await owner("save", draft);
    const replies = await Promise.all(again);
    assert.notEqual(replies[0].cursor, cursor);
    for (const reply of replies) assert.equal(reply.cursor, replies[0].cursor);
  },
);

test("attachments up to 5 MB", async () => {
  const { id } = await owner("save", draft);
  const bytes = randomBytes(5 * 1024 * 1024);
  const options = { headers: { "x-attachment": "1" } };
  await owner(
    "upload",
    { id, name: "fits.bin", data: bytes.toString("base64") },
    200,
    options,
  );
  const { files } = await owner("details", { id });
  assert.equal(files.length, 1);
  assert.equal(files[0].size, bytes.length);
  const download = await owner("download", { id, item: files[0].id });
  assert.equal(download.name, "fits.bin");
  assert.ok(Buffer.from(download.data, "base64").equals(bytes));
  const tooLarge = Buffer.concat([bytes, Buffer.of(0)]).toString("base64");
  await owner("upload", { id, name: "big.bin", data: tooLarge }, 400, options);
  assert.deepEqual((await owner("details", { id })).files, files);
});

async function importPayload() {
  const accountId = (await owner("state")).me.id;
  const files = [
    ["Books", "Read a chapter"],
    ["Travel", "Pack a bag"],
  ].map(([name, title]) => ({
    name: name + ".csv",
    data: Buffer.from(
      "TYPE,CONTENT,PRIORITY,INDENT,RESPONSIBLE,DATE\n" + `task,${title},4,1,,`,
    ).toString("base64"),
  }));
  const { projects } = await owner("todoistPreview", { accountId, files });
  const selected = projects.map(({ name, key }) => ({ name, key }));
  assert.deepEqual(
    selected.map(({ name }) => name),
    ["Books", "Travel"],
  );
  return { accountId, files, selected };
}

test("failed import leaves nothing behind", async () => {
  const { projects, tasks } = await owner("state");
  const payload = await importPayload();
  // The first project and its task are written before the second name is checked.
  payload.selected[1].name = payload.selected[0].name;
  const { error } = await owner("todoistImport", payload, 400);
  assert.equal(error, "Project name taken");
  const after = await owner("state");
  assert.deepEqual(after.projects, projects);
  assert.deepEqual(after.tasks, tasks);
});

test("import and undo", async () => {
  const { projects, tasks } = await owner("state");
  const payload = await importPayload();
  const { batch } = await owner("todoistImport", payload);
  const imported = await owner("state");
  for (const [name, title] of [
    ["Books", "Read a chapter"],
    ["Travel", "Pack a bag"],
  ]) {
    const project = imported.projects.find((project) => project.name === name);
    assert.ok(project, name);
    assert.deepEqual(
      imported.tasks.filter(({ p }) => p === project.id).map((t) => t.title),
      [title],
    );
  }
  await owner("todoistUndo", { batch, accountId: payload.accountId });
  const undone = await owner("state");
  assert.deepEqual(undone.projects, projects);
  assert.deepEqual(undone.tasks, tasks);
});

test("body limits", async () => {
  const pad = (payload, units) => {
    const empty = JSON.stringify({ ...payload, pad: "" });
    return empty.slice(0, -2) + "x".repeat(units - empty.length) + '"}';
  };
  const state = { action: "state" };
  await owner("state", {}, 200, { body: pad(state, 31999) });
  await owner("state", {}, 400, { body: pad(state, 32000) });
  await owner("state", { pad: "ä".repeat(16000) });

  const { id } = await owner("save", draft);
  const upload = { action: "upload", id, name: "test.bin", data: "AA==" };
  const headers = { "x-attachment": "1" };
  await owner("upload", {}, 400, { headers, body: pad(upload, 7010000) });
  const anonymous = client();
  await anonymous("upload", {}, 401, { headers, body: pad(upload, 31999) });
  await anonymous("upload", {}, 400, { headers, body: pad(upload, 32000) });
  assert.deepEqual((await owner("details", { id })).files, []);
});

test("state names the protocol of the server", async () => {
  assert.equal((await owner("state")).protocol, 1);
});

test("only the first account hears about a newer server", async () => {
  const served = await fetch(target.url + "/release-notes.json");
  assert.match(served.headers.get("content-type"), /^application\/json\b/);
  assert.equal(served.headers.get("cache-control"), "no-cache");
  const [{ id }] = await served.json();
  assert.equal((await owner("state")).release, id);
  const { notes, cloudflare } = await owner("updates");
  assert.deepEqual(notes, [{ id: id + 1, en: "Next", de: "Weiter" }]);
  assert.equal(cloudflare, process.env.PAIRLIST_TARGET === "cloudflare");
  const other = await register("updates");
  await other("updates", {}, 403);
  assert.equal((await other("state")).release, id);
});

test("recovery code resets the password", async () => {
  const name = "recovery";
  const account = await register(name);
  const { me } = await account("state");
  const code = await target.recover(name);
  const replacement = randomUUID();
  await client()("reset", { name, code, password: replacement });
  await account("state", {}, 401);
  const signIn = client();
  await signIn("login", { name, password }, 400);
  await signIn("login", { name, password: replacement });
  assert.deepEqual((await signIn("state")).me, me);
});
