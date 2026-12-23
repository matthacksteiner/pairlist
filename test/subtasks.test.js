import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import assert from "node:assert/strict";
import { spawn, execFileSync } from "node:child_process";
import { once } from "node:events";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { randomUUID } from "node:crypto";

const draft = {
  notes: "",
  p: 0,
  due: "",
  alarm: 0,
  priority: 4,
  assigned: 0,
  zone: "Europe/Vienna",
};

test("a task and its subtasks are completed, repeated and deleted together", async (t) => {
  const DATA = mkdtempSync(tmpdir() + "/pair-subtasks-"),
    env = { ...process.env, PORT: "0", DATA, HOST: "127.0.0.1" };
  const code = execFileSync(process.execPath, ["server/index.js", "invite"], {
    env,
    encoding: "utf8",
  }).trim();
  let server, url, cookie;
  async function start() {
    server = spawn(process.execPath, ["server/index.js"], {
      env,
      stdio: ["ignore", "ignore", "ignore", "ipc"],
    });
    const [{ port }] = await once(server, "message", {
      signal: AbortSignal.timeout(10000),
    });
    url = `http://127.0.0.1:${port}/api`;
  }
  async function stop() {
    const closed = once(server, "close");
    server.kill();
    await closed;
  }
  t.after(async () => {
    await stop();
    rmSync(DATA, { recursive: true, force: true });
  });
  async function api(action, data = {}, status = 200) {
    const res = await fetch(url, {
      method: "POST",
      headers: { cookie, "x-pairlist": "1" },
      body: JSON.stringify({ action, ...data }),
    });
    if (res.headers.has("set-cookie"))
      cookie = res.headers.get("set-cookie").split(";")[0];
    const body = await res.json();
    assert.equal(res.status, status, body.error);
    return body;
  }
  const add = async (title, more = {}) =>
    (await api("save", { ...draft, title, ...more })).id;
  const find = async (id) =>
    (await api("state")).tasks.find((x) => x.id === id);
  const toggle = async (id, more) =>
    api("toggle", { id, v: (await find(id)).v, ...more });
  const done = async (...ids) => {
    const { tasks } = await api("state");
    return ids.map((id) => tasks.find((x) => x.id === id).done);
  };
  await start();
  await api("register", { code, name: "one", password: randomUUID() });

  await t.test("completing takes the open ones on every level", async () => {
    const trip = await add("Trip"),
      hotel = await add("Hotel", { parent: trip }),
      pay = await add("Pay", { parent: hotel }),
      train = await add("Train", { parent: trip });
    await toggle(train);
    const { below } = await toggle(trip);
    assert.deepEqual(below.toSorted(), [hotel, pay]);
    assert.deepEqual(await done(trip, hotel, pay, train), [1, 1, 1, 1]);
    const { history } = await api("state");
    for (const id of [trip, hotel, pay, train])
      assert.equal(
        history.filter((h) => h.task === id && h.action === "complete").length,
        1,
      );
    // Undo names what came along, so the train stays completed.
    assert.deepEqual((await toggle(trip, { below })).below.toSorted(), below);
    assert.deepEqual(await done(trip, hotel, pay, train), [0, 0, 0, 1]);
    // On its own a task is reopened alone, and an empty list takes none along.
    await toggle(trip);
    assert.deepEqual((await toggle(trip)).below, []);
    assert.deepEqual(await done(trip, hotel, pay), [0, 1, 1]);
    await toggle(hotel);
    assert.deepEqual((await toggle(trip, { below: [] })).below, []);
    assert.deepEqual(await done(trip, hotel), [1, 0]);
    await api("toggle", { id: trip, v: 99, below: [] }, 409);
    const { v } = await find(trip);
    await api("toggle", { id: trip, v, below: "all" }, 400);
    await api("toggle", { id: trip, v, below: 5 }, 400);
  });

  await t.test("the next date finds them open again", async () => {
    const repeat = { repeat: "weekly", due: "2031-03-27" };
    const clean = await add("Clean", repeat),
      floor = await add("Floor", {
        parent: clean,
        due: "2031-03-28",
        // Ten in the morning, across the change to summer time.
        alarm: Date.parse("2031-03-28T09:00Z"),
      }),
      corner = await add("Corner", { parent: floor }),
      windows = await add("Windows", { parent: clean, due: "2031-03-27" }),
      plants = await add("Plants", { parent: clean, ...repeat });
    await toggle(plants);
    await toggle(floor);
    const copies = async () =>
      (await api("state")).tasks.filter((x) => x.past && x.parent === clean);
    assert.equal((await copies()).length, 1);
    const result = await toggle(clean);
    assert.equal(result.next, "2031-04-03");
    assert.deepEqual(result.below.toSorted(), [floor, corner, windows]);
    assert.deepEqual(await done(clean, floor, corner, windows), [0, 0, 0, 0]);
    assert.equal((await find(floor)).due, "2031-04-04");
    assert.equal((await find(floor)).alarm, Date.parse("2031-04-04T08:00Z"));
    assert.equal((await find(windows)).due, "2031-04-03");
    assert.deepEqual(
      result.moved.find((x) => x.id === windows),
      { id: windows, due: "2031-04-03", alarm: 0 },
    );
    // Open until now, it counts as done for the date that is over.
    const { history } = await api("state");
    for (const id of [floor, windows])
      assert.equal(
        history.filter((h) => h.task === id && h.action === "complete").length,
        1,
      );
    // Its own rhythm, and the finished date stays finished.
    assert.equal((await find(plants)).due, "2031-04-03");
    const [copy] = await copies();
    assert.equal(copy.done, 1);
    // Reopened by hand it is a task like any other.
    await toggle(copy.id);
    assert.equal((await find(copy.id)).past, 0);
  });

  await t.test("deleting needs to know all of them", async () => {
    const list = await add("List"),
      first = await add("First", { parent: list }),
      second = await add("Second", { parent: first });
    const { v } = await find(list);
    await api("delete", { id: list, v }, 400);
    await api("delete", { id: list, v, below: [first] }, 409);
    assert.deepEqual(await done(list, first, second), [0, 0, 0]);
    await api("delete", { id: list, v, below: [first, second] });
    const { tasks } = await api("state");
    assert.ok(!tasks.some((x) => [list, first, second].includes(x.id)));
  });

  await t.test("a move drops the notices of lost assignees", async () => {
    const owner = cookie;
    const { code } = await api("invite");
    cookie = "";
    await api("register", { code, name: "two", password: randomUUID() });
    const assigned = (await api("state")).me.id;
    cookie = owner;
    await api("project", { name: "Shared" });
    const project = (await api("state")).projects.find(
      (x) => x.name === "Shared",
    );
    await api("project", { ...project, members: ["two"] });
    const p = project.id,
      trip = await add("Trip", { p }),
      hotel = await add("Hotel", { p, parent: trip, assigned });
    // Read from the file: `state` hides a notice without its assignee anyway.
    const notices = () => {
      const db = new DatabaseSync(DATA + "/pair.db");
      const { n } = db
        .prepare("SELECT COUNT(*) AS n FROM notices WHERE task=?")
        .get(hotel);
      db.close();
      return n;
    };
    assert.equal(notices(), 1);
    await api("save", { ...draft, title: "Trip", id: trip, v: 1 });
    assert.equal(notices(), 0);
  });

  await t.test("an update marks the finished dates it finds", async () => {
    const repeat = { repeat: "daily", due: "2031-05-01" };
    const water = await add("Water", repeat),
      same = await add("Water");
    await toggle(water);
    await toggle(same);
    await stop();
    const db = new DatabaseSync(DATA + "/pair.db");
    db.exec("ALTER TABLE tasks DROP COLUMN past");
    db.close();
    await start();
    const { tasks } = await api("state");
    assert.deepEqual(
      tasks
        .filter((x) => x.title === "Water" && x.done)
        .map((x) => [x.id === same, x.past])
        .toSorted(),
      [
        [false, 1],
        [true, 0],
      ],
    );
  });
});
