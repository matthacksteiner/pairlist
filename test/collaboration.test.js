import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { once } from "node:events";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { setTimeout as delay } from "node:timers/promises";

test("collaboration API with two accounts", async (t) => {
  const dataDir = mkdtempSync(join(tmpdir(), "pairlist-collaboration-"));
  let server;
  let closed;
  t.after(async () => {
    try {
      server?.kill();
      await closed;
    } finally {
      rmSync(dataDir, { recursive: true, force: true });
    }
  });

  const env = { ...process.env, DATA: dataDir, PORT: "0", HOST: "127.0.0.1" };
  const invitation = execFileSync(
    process.execPath,
    ["server/index.js", "invite"],
    {
      env,
      encoding: "utf8",
      stdio: ["ignore", "pipe", "ignore"],
      timeout: 10000,
    },
  ).trim();
  server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "ignore", "ignore", "ipc"],
  });
  closed = once(server, "close");

  const startup = AbortSignal.timeout(10000);
  const [{ port }] = await Promise.race([
    once(server, "message", { signal: startup }),
    closed.then(([code, signal]) => {
      throw new Error(`Test server exited during startup (${code ?? signal})`);
    }),
  ]);
  assert.ok(Number.isInteger(port) && port > 0);
  const url = `http://127.0.0.1:${port}/api`;

  function client() {
    let cookie = "";
    return async (action, data = {}, status = 200) => {
      const headers = { cookie, "x-pairlist": "1" };
      if (action === "upload") headers["x-attachment"] = "1";
      const response = await fetch(url, {
        method: "POST",
        headers,
        body: JSON.stringify({ ...data, action }),
        signal: AbortSignal.timeout(5000),
      });
      assert.equal(response.status, status, action);
      const session = response.headers.get("set-cookie");
      if (session) cookie = session.split(";")[0];
      return response.json();
    };
  }

  const owner = client();
  const partner = client();
  const ownerPassword = randomUUID();
  const partnerPassword = randomUUID();
  await owner("register", {
    code: invitation,
    name: "owner",
    password: ownerPassword,
  });
  const { code } = await owner("invite");
  await partner("register", {
    code,
    name: "partner",
    password: partnerPassword,
  });
  const ownerId = (await owner("state")).me.id;
  const partnerId = (await partner("state")).me.id;
  assert.notEqual(ownerId, partnerId);

  const name = "Shared project";
  await owner("project", { name });
  const [{ id: projectId }] = (await owner("state")).projects;
  await owner("project", { id: projectId, name, guest: "partner" });

  const draft = {
    p: projectId,
    notes: "",
    due: "",
    alarm: 0,
    priority: 2,
    assigned: 0,
  };
  const shared = await owner("save", {
    ...draft,
    title: "Shared",
    due: "2031-02-02",
  });
  const assigned = await owner("save", {
    ...draft,
    title: "Assigned",
    due: "2031-02-01",
    assigned: partnerId,
  });
  const completed = await owner("save", { ...draft, title: "Completed" });
  await owner("toggle", completed);
  const privateTask = await owner("save", { ...draft, p: 0, title: "Private" });

  let retainedFile;
  await t.test(
    "partners share comments and attachments with author-only removal",
    async () => {
      await partner("details", { id: privateTask.id }, 403);
      await partner("comment", { id: shared.id, body: "Ready to review" });
      const data = Buffer.alloc(25000, 0x79).toString("base64");
      await partner("upload", {
        id: shared.id,
        name: "notes/review.bin",
        data,
      });
      const {
        comments: [comment],
        files: [file],
      } = await owner("details", { id: shared.id });
      assert.equal(comment.author, "partner");
      assert.equal(comment.body, "Ready to review");
      assert.equal(file.author, "partner");
      assert.equal(file.size, 25000);
      assert.equal(Object.hasOwn(file, "data"), false);
      const item = { id: shared.id, item: file.id };
      assert.deepEqual(await owner("download", item), {
        name: "notes_review.bin",
        data,
      });
      await owner("download", { ...item, id: assigned.id }, 404);

      const state = await owner("state");
      const task = state.tasks.find(({ id }) => id === shared.id);
      assert.equal(task.commentCount, 1);
      assert.equal(task.fileCount, 1);
      assert.deepEqual(
        state.history
          .filter(
            ({ task, actor }) => task === shared.id && actor === "partner",
          )
          .map(({ action }) => action),
        ["upload", "comment"],
      );

      const commentItem = { id: shared.id, item: comment.id };
      await owner("removeComment", commentItem, 403);
      await owner("removeFile", item, 403);
      await partner("removeComment", commentItem);
      await partner("removeFile", item);
      await owner("download", item, 404);
      assert.deepEqual(await owner("details", { id: shared.id }), {
        comments: [],
        files: [],
      });

      await owner("upload", {
        id: shared.id,
        name: "retained.txt",
        data: "b2s=",
      });
      const {
        files: [remaining],
      } = await partner("details", { id: shared.id });
      retainedFile = remaining.id;
    },
  );

  await t.test("favorite projects stay personal", async () => {
    const view = async (account) => (await account("state")).projects[0];
    await owner("favoriteProject", { id: projectId, enabled: true });
    await owner("favoriteProject", { id: projectId, enabled: true });
    assert.equal((await view(owner)).favorite, 1);
    assert.equal((await view(partner)).favorite, 0);
    await owner("favoriteProject", { id: projectId, enabled: false });
    assert.equal((await view(owner)).favorite, 0);
    await owner("favoriteProject", { id: projectId + 99, enabled: true }, 403);
  });

  await t.test("new projects can go above or below another one", async () => {
    const names = async (account) =>
      (await account("state")).projects.map((x) => x.name);
    const { cursor } = await owner("wait");
    await owner("project", { name: "Last" });
    // Other devices of the account are waiting for this.
    assert.notEqual((await owner("wait")).cursor, cursor);
    await owner("project", { name: "First", above: projectId });
    await owner("project", { name: "Second", below: projectId });
    assert.deepEqual(await names(owner), ["First", name, "Second", "Last"]);
    assert.deepEqual(await names(partner), [name]);
    const own = (await owner("state")).projects.find((x) => x.name === "First");
    await partner("project", { name: "Nope", above: own.id }, 403);
    assert.deepEqual(await names(partner), [name]);
    // Leave only the shared project for the tests below.
    const before = (await owner("wait")).cursor;
    for (const x of (await owner("state")).projects)
      if (x.id !== projectId) await owner("deleteProject", { id: x.id });
    assert.notEqual((await owner("wait")).cursor, before);
  });

  await t.test("projects nest, separately for each person", async () => {
    const list = async (account) => (await account("state")).projects;
    const id = async (account, name) =>
      (await list(account)).find((x) => x.name === name)?.id;
    // The list as indented names, "A" above "-B" above "--C".
    const tree = async (account) => {
      const all = await list(account);
      const depth = ({ parent }) =>
        parent ? 1 + depth(all.find((x) => x.id === parent)) : 0;
      return all.map((x) => "-".repeat(depth(x)) + x.name);
    };
    await owner("project", { name: "A" });
    const a = await id(owner, "A");
    await owner("project", { name: "B", parent: a });
    const b = await id(owner, "B");
    // Next to a subproject means below the same project.
    await owner("project", { name: "C", below: b });
    const c = await id(owner, "C");
    await owner("project", { name: "D" });
    const d = await id(owner, "D");
    assert.deepEqual(await tree(owner), [name, "A", "-B", "-C", "D"]);

    // Moving takes the subprojects along and places among the new siblings.
    const { cursor } = await owner("wait");
    await owner("moveProject", { id: projectId, parent: a, above: c });
    assert.notEqual((await owner("wait")).cursor, cursor);
    assert.deepEqual(await tree(owner), ["A", "-B", "-" + name, "-C", "D"]);
    assert.deepEqual(await tree(partner), [name]);
    await owner("moveProject", { id: a, parent: d });
    await owner("moveProject", { id: c, parent: b });
    const deep = ["D", "-A", "--B", "---C", "--" + name];
    assert.deepEqual(await tree(owner), deep);

    // Not into itself, not too deep, not next to one from elsewhere.
    await owner("moveProject", { id: a, parent: a }, 400);
    await owner("moveProject", { id: a, parent: c }, 400);
    await owner("moveProject", { id: projectId, parent: c }, 400);
    await owner("moveProject", { id: d, parent: projectId }, 400);
    await owner("moveProject", { id: b, parent: 0, above: c }, 400);
    await owner("moveProject", { id: b }, 400);
    await partner("moveProject", { id: projectId, parent: a }, 403);
    await owner("project", { name: "Lost", parent: 9999 }, 403);
    assert.deepEqual(await tree(owner), deep);

    // Editing can change the parent, and leaves it alone when not asked to.
    await owner("project", { id: b, name: "B2" });
    assert.deepEqual((await tree(owner))[2], "--B2");
    await owner("project", { id: b, name: "B", parent: 0 });
    const last = ["D", "-A", "--" + name, "B", "-C"];
    assert.deepEqual(await tree(owner), last);

    // Deleting a project moves the ones below it up in its place.
    await owner("deleteProject", { id: a });
    assert.deepEqual(await tree(owner), ["D", "-" + name, "B", "-C"]);
    await owner("deleteProject", { id: d });
    assert.deepEqual(await tree(owner), [name, "B", "-C"]);

    // The partner keeps the projects below one that is no longer shared.
    await partner("project", { name: "Own", parent: projectId });
    assert.deepEqual(await tree(partner), [name, "-Own"]);
    await owner("project", { id: b, name: "B", guest: "partner" });
    await partner("moveProject", { id: projectId, parent: b });
    assert.deepEqual(await tree(partner), ["B", "-" + name, "--Own"]);
    await owner("project", { id: b, name: "B", guest: "" });
    assert.deepEqual(await tree(partner), [name, "-Own"]);

    await partner("deleteProject", { id: await id(partner, "Own") });
    for (const x of await list(owner))
      if (x.id !== projectId) await owner("deleteProject", { id: x.id });
    assert.deepEqual(await tree(owner), [name]);
  });

  await t.test("project activity covers one visible project", async () => {
    const history = await partner("projectActivity", { id: projectId });
    assert.ok(history.length);
    assert.ok(history.every((h) => h.p === projectId));
    await partner("projectActivity", { id: projectId + 99 }, 403);
  });

  await t.test("the report filters and pages visible events", async () => {
    const all = await partner("activity");
    assert.ok(all.length && all.length <= 50);
    assert.ok(all.every((h) => h.p === projectId || h.u === partnerId));
    assert.ok(!all.some((h) => h.task === privateTask.id));
    assert.deepEqual(
      (await owner("activity", { p: 0 })).map((h) => h.task),
      [privateTask.id],
    );
    const done = await partner("activity", {
      p: projectId,
      actions: ["complete", "repeat"],
    });
    assert.deepEqual(
      done.map((h) => [h.task, h.action]),
      [[completed.id, "complete"]],
    );
    assert.deepEqual(
      await partner("activity", { before: all[0].id }),
      all.slice(1),
    );
    assert.ok(
      (await owner("activity", { who: partnerId })).every(
        (h) => h.u === partnerId,
      ),
    );
    assert.deepEqual(await owner("activity", { since: Date.now() + 1e6 }), []);
    await owner("activity", { p: "1 OR 1=1" }, 400);
    await owner("activity", { actions: [] }, 400);
  });

  await t.test(
    "a completed task knows when, until it is reopened",
    async () => {
      const read = async () =>
        (await owner("state")).tasks.find((x) => x.id === completed.id);
      const before = await read();
      assert.ok(Math.abs(Date.now() - before.doneAt) < 60000);
      const { v } = await owner("toggle", { id: before.id, v: before.v });
      assert.equal((await read()).doneAt, 0);
      await owner("toggle", { id: before.id, v });
      assert.ok((await read()).doneAt >= before.doneAt);
    },
  );

  await t.test("ordering stays personal", async () => {
    await owner("order", { ids: [assigned.id, shared.id] });
    await partner("order", { ids: [shared.id, assigned.id] });
    await owner("order", { ids: [shared.id, shared.id] }, 400);
    await owner("order", { ids: [shared.id, privateTask.id] }, 400);
    const view = async (account) => {
      const { tasks } = await account("state");
      return [shared.id, assigned.id].map((id) => {
        return tasks.find((task) => task.id === id).pos;
      });
    };
    assert.deepEqual(await view(owner), [1, 0]);
    assert.deepEqual(await view(partner), [0, 1]);
  });

  await t.test(
    "widget filters by completion, assignment and visibility",
    async () => {
      const sharedEntry = { id: shared.id, title: "Shared", due: "2031-02-02" };
      assert.deepEqual(await owner("widget"), [
        sharedEntry,
        { id: privateTask.id, title: "Private", due: "" },
      ]);
      assert.deepEqual(await partner("widget"), [
        { id: assigned.id, title: "Assigned", due: "2031-02-01" },
        sharedEntry,
      ]);
    },
  );

  await t.test(
    "wait stays pending through a private update and wakes for a shared comment",
    async () => {
      const { cursor } = await partner("wait");
      const waiting = partner("wait", { cursor });
      const pending = Symbol("pending");
      const observe = () => Promise.race([waiting, delay(100, pending)]);
      assert.equal(await observe(), pending);
      await owner("comment", { id: privateTask.id, body: "Private update" });
      assert.equal(await observe(), pending);
      await owner("comment", { id: shared.id, body: "Shared update" });
      const { cursor: next } = await waiting;
      assert.ok(next && next !== cursor);
      assert.equal((await partner("wait", { cursor })).cursor, next);
    },
  );

  await t.test(
    "offline retries apply once per account and enforce the queued account",
    async () => {
      const op = randomUUID();
      const save = { ...draft, title: "Offline task", op, accountId: ownerId };
      await partner("save", save, 409);
      const created = await owner("save", save);
      assert.deepEqual(await owner("save", save), created);
      const partnerCreated = await partner("save", {
        ...save,
        accountId: partnerId,
        title: "Partner offline task",
      });
      assert.notEqual(partnerCreated.id, created.id);

      const toggle = { ...created, op: randomUUID(), accountId: ownerId };
      const toggled = await owner("toggle", toggle);
      assert.deepEqual(await owner("toggle", toggle), toggled);
      await owner("toggle", { ...toggle, op: randomUUID() }, 409);

      const { tasks, history } = await partner("state");
      assert.equal(tasks.filter(({ title }) => title === save.title).length, 1);
      const updated = tasks.find(({ id }) => id === created.id);
      assert.equal(updated.done, 1);
      assert.equal(updated.v, created.v + 1);
      assert.equal(toggled.v, updated.v);
      assert.deepEqual(
        history
          .filter(({ task }) => task === created.id)
          .map(({ action }) => action),
        ["complete", "create"],
      );
    },
  );

  await t.test(
    "revoking access removes shared data and blocks new mutations",
    async () => {
      await owner("project", { id: projectId, name, guest: "" });
      const state = await partner("state");
      assert.equal(state.projects.length, 0);
      assert.equal(state.tasks.length, 0);
      assert.equal(state.history.length, 0);
      assert.deepEqual(await partner("widget"), []);
      await partner("details", { id: shared.id }, 403);
      await partner("download", { id: shared.id, item: retainedFile }, 403);
      await partner(
        "comment",
        { id: shared.id, body: "After revocation" },
        403,
      );
      await partner("favoriteProject", { id: projectId, enabled: true }, 403);
      await partner("order", { ids: [shared.id] }, 403);
      await partner(
        "save",
        {
          ...draft,
          title: "Queued after revocation",
          op: randomUUID(),
          accountId: partnerId,
        },
        403,
      );
      const { comments } = await owner("details", { id: shared.id });
      assert.deepEqual(
        comments.map(({ body }) => body),
        ["Shared update"],
      );
    },
  );

  await t.test(
    "password reset consumes its code and invalidates prior sessions",
    async () => {
      // A session alone cannot issue a code: the current password is required.
      await partner("recovery", {}, 403);
      await partner("recovery", { password: randomUUID() }, 403);
      const { code: recoveryCode } = await partner("recovery", {
        password: partnerPassword,
      });
      const resetClient = client();
      const password = randomUUID();
      const reset = { name: "partner", password, code: recoveryCode };
      await resetClient("reset", { ...reset, name: "owner" }, 400);
      await resetClient("reset", reset);
      await partner("state", {}, 401);
      assert.equal((await resetClient("state")).me.id, partnerId);
      await client()("reset", reset, 400);
      await client()(
        "login",
        { name: "partner", password: partnerPassword },
        400,
      );
      const fresh = client();
      await fresh("login", { name: "partner", password });
      assert.equal((await fresh("state")).me.id, partnerId);
      assert.equal((await owner("state")).me.id, ownerId);
    },
  );
});
