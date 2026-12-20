import { DatabaseSync } from "node:sqlite";
import { scryptSync } from "node:crypto";
import test from "node:test";
import assert from "node:assert/strict";
import { spawn, execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { randomUUID, randomBytes, createECDH } from "node:crypto";

test("private inbox, partner editing, conflicts and revocation", async (t) => {
  const DATA = mkdtempSync(tmpdir() + "/pair-"),
    PORT = "0",
    env = { ...process.env, PORT, DATA, HOST: "127.0.0.1", INSECURE: "0" };
  const code = execFileSync(process.execPath, ["server/index.js", "invite"], {
    env,
    encoding: "utf8",
  }).trim();
  const legacy = randomUUID();
  const db = new DatabaseSync(DATA + "/pair.db");
  db.prepare("INSERT INTO users(id,name,salt,pw) VALUES(0,?,?,?)").run(
    "legacy",
    "test-salt",
    scryptSync(legacy, "test-salt", 64),
  );
  db.exec(
    "INSERT INTO sessions VALUES('expired',0,1);INSERT INTO invites VALUES('expired',1);INSERT INTO devices VALUES('obsolete',0,'{}','expired');DROP TABLE notices;CREATE TABLE notices(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER UNIQUE,u INTEGER,actor TEXT);INSERT INTO notices(id,task,u,actor) VALUES(50,98,0,'read');DELETE FROM notices;INSERT INTO notices(id,task,u,actor) VALUES(10,99,0,'old')",
  );
  const server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "ignore", "pipe", "ipc"],
  });
  t.after(() => {
    db.close();
    server.kill();
    rmSync(DATA, { recursive: true, force: true });
  });
  let stderr = "";
  server.stderr.on("data", (data) => (stderr += data));
  const port = await new Promise((resolve, reject) => {
    const timer = setTimeout(
      () => reject(Error("Startup timeout " + stderr)),
      10000,
    );
    server.once("exit", () => {
      clearTimeout(timer);
      reject(Error("Startup failed " + stderr));
    });
    server.once("message", (m) => {
      clearTimeout(timer);
      resolve(m.port);
    });
  });
  const url = "http://127.0.0.1:" + port;
  const missing = await fetch(url + "/missing");
  assert.equal(missing.status, 404);
  assert.match(missing.headers.get("content-type"), /application\/json/);
  assert.equal(missing.headers.get("x-content-type-options"), "nosniff");
  assert.ok(missing.headers.has("strict-transport-security"));
  // The app shell is kept by the browser, checked each time and sent compressed.
  const script = await fetch(url + "/app.js"),
    etag = script.headers.get("etag");
  assert.equal(script.headers.get("cache-control"), "no-cache");
  assert.equal(script.headers.get("content-encoding"), "gzip");
  assert.equal(await script.text(), readFileSync("public/app.js", "utf8"));
  const cached = await fetch(url + "/app.js", {
    headers: { "if-none-match": etag },
  });
  assert.equal(cached.status, 304);
  assert.equal(await cached.text(), "");
  const plain = await fetch(url + "/style.css", {
    headers: { "accept-encoding": "identity" },
  });
  assert.equal(plain.headers.get("content-encoding"), null);
  assert.equal(await plain.text(), readFileSync("public/style.css", "utf8"));
  const font = await fetch(url + "/fonts/outfit.5.3.1.woff2");
  assert.match(font.headers.get("cache-control"), /immutable/);
  assert.equal(font.headers.get("content-encoding"), null);
  const anonymousUpload = await fetch(url + "/api", {
    method: "POST",
    headers: { "x-pairlist": "1", "x-attachment": "1" },
    body: JSON.stringify({ action: "upload", data: "a".repeat(40000) }),
  });
  assert.equal(anonymousUpload.status, 400);
  function client() {
    let cookie = "";
    return async (action, data = {}, status = 200) => {
      const res = await fetch(url + "/api", {
        method: "POST",
        headers: { cookie, "x-pairlist": "1" },
        body: JSON.stringify({ action, ...data }),
      });
      if (res.headers.has("set-cookie"))
        assert.match(res.headers.get("set-cookie"), /; Secure/);
      if (res.headers.has("set-cookie"))
        cookie = res.headers.get("set-cookie").split(";")[0];
      const body = await res.json();
      assert.equal(res.status, status, body.error);
      return body;
    };
  }
  for (const table of ["sessions", "devices", "notices"])
    assert.equal(db.prepare("SELECT count(*) n FROM " + table).get().n, 0);
  // The notices of an older version learn their kind and keep the trigger.
  assert.ok(
    db
      .prepare("SELECT 1 FROM pragma_table_info('notices') WHERE name='kind'")
      .get(),
  );
  assert.ok(
    db.prepare("SELECT 1 FROM sqlite_master WHERE name='remove_notice'").get(),
  );
  assert.equal(db.prepare("SELECT count(*) n FROM invites").get().n, 1);
  await client()("login", { name: "legacy", password: legacy });
  assert.equal(db.prepare("SELECT logN FROM users WHERE id=0").get().logN, 17);
  await client()("login", { name: "legacy", password: legacy });
  const a = client(),
    b = client(),
    password = randomUUID();
  await a("register", { code, name: "one", password });
  await b("register", { code, name: "two", password }, 400);
  await b("register", {
    code: (await a("invite")).code,
    name: "two",
    password,
  });
  const raceCode = (await a("invite")).code;
  const race = await Promise.allSettled(
    ["alice", "bob"].map((name) =>
      client()("register", { name, password, code: raceCode }),
    ),
  );
  assert.equal(race.filter((x) => x.status === "fulfilled").length, 1);
  assert.equal(
    db
      .prepare("SELECT count(*) n FROM users WHERE name IN ('alice','bob')")
      .get().n,
    1,
  );
  const previous = "https://fcm.googleapis.com/test-old";
  const keys = {
    p256dh: createECDH("prime256v1").generateKeys("base64url"),
    auth: randomBytes(16).toString("base64url"),
  };
  const sub = { endpoint: "https://fcm.googleapis.com/test-new", keys };
  await a("subscribe", { sub: { endpoint: previous } }, 400);
  await a(
    "subscribe",
    { sub: { endpoint: previous, keys: { ...keys, auth: "a" } } },
    400,
  );
  await a("subscribe", { sub: { endpoint: previous, keys } });
  await b("subscribe", { previous, sub }, 409);
  await a("subscribe", { previous, sub });
  assert.equal(
    db.prepare("SELECT count(*) n FROM devices WHERE endpoint=?").get(previous)
      .n,
    0,
  );
  assert.equal(
    db
      .prepare("SELECT count(*) n FROM devices WHERE endpoint=?")
      .get(sub.endpoint).n,
    1,
  );
  assert.equal((await a("state")).pushEnabled, true);
  assert.equal((await b("state")).pushEnabled, false);
  await b("subscribe", { userId: 1, sub }, 409);
  await a("subscribe", { userId: 1, sub: { endpoint: previous, keys } });
  assert.equal(
    db
      .prepare("SELECT count(*) n FROM devices WHERE endpoint=?")
      .get(sub.endpoint).n,
    0,
  );
  db.exec("DELETE FROM devices");
  assert.equal((await a("state")).pushEnabled, false);
  const other = client();
  for (let i = 0; i < 3; i++)
    await other("login", { name: "ONE", password: randomUUID() }, 400);
  await other("login", { name: "one", password }, 429);
  await other("login", { name: "two", password });
  // The theme follows the account to its other devices, not to the partner.
  const phone = client();
  await phone("login", { name: "two", password });
  assert.equal((await b("state")).me.theme, "");
  await b("theme", { theme: "coral" });
  assert.equal((await phone("state")).me.theme, "coral");
  assert.equal((await a("state")).me.theme, "");
  for (const theme of ["", "Coral", "a b", undefined])
    await b("theme", { theme }, 400);
  await a("project", { name: "Home" });
  const draft = {
    p: 0,
    title: "Bread",
    notes: "",
    due: "2031-02-01",
    assigned: 0,
    priority: 2,
    alarm: Date.now() + 60000,
  };
  const place = {
    name: "Shop",
    lat: 47.26,
    lon: 11.39,
    radius: 250,
    leave: false,
  };
  for (const bad of [
    "x",
    "null",
    JSON.stringify({ ...place, lat: 91 }),
    JSON.stringify({ ...place, lon: "11" }),
    JSON.stringify({ ...place, radius: 5 }),
    JSON.stringify({ ...place, name: "" }),
    JSON.stringify({ ...place, leave: 1 }),
  ])
    await a("save", { ...draft, place: bad }, 400);
  await a("save", draft);
  await a("save", {
    ...draft,
    p: 1,
    place: JSON.stringify({ ...place, extra: 1 }),
  });
  assert.equal((await b("state")).tasks.length, 0);
  await b("toggle", { id: 2, v: 1 }, 403);
  await a("project", { id: 1, name: "Home", guest: "two" });
  const { tasks } = await b("state");
  assert.equal(tasks.length, 1);
  assert.equal(tasks[0].alarm, draft.alarm);
  assert.deepEqual(JSON.parse(tasks[0].place), place);
  // An app that does not know places yet keeps them.
  const { place: kept, ...older } = tasks[0];
  await b("save", { ...older, assigned: 2, title: "Milk" });
  assert.equal((await b("state")).tasks[0].place, kept);
  assert.equal((await b("alarms"))[0].title, "Milk");
  assert.equal((await a("alarms")).length, 1);
  await a("toggle", tasks[0], 409);
  await a("delete", tasks[0], 409);
  await a("toggle", { id: 2, v: 2 });
  assert.equal((await b("state")).tasks[0].done, 1);
  await a("project", { id: 1, name: "Home", guest: "" });
  assert.equal((await b("state")).tasks.length, 0);
  await b("delete", { id: 2, v: 4 }, 403);
  await b("logout");
  await b("state", {}, 401);
  await b("login", { name: "two", password });
  await a("delete", { id: 2, v: 4 });
  await a("deleteProject", { id: 1 });
  await a("project", { name: "Tea" });
  await a("project", { id: 2, name: "Tea", guest: "two" });
  const shared = {
    ...draft,
    p: 2,
    assigned: 2,
    repeat: "daily",
    interval: 3,
    zone: "Europe/Vienna",
    section: "Kitchen",
    labels: "@tea",
    alarm: Date.parse("2031-02-01T07:00Z"),
  };
  await a("save", shared);
  const first = (await b("state")).notices;
  assert.equal(first.length, 1);
  assert.equal(first[0].actor, "one");
  // Ids of notices read before the upgrade are not given out again.
  assert.ok(first[0].id > 50);
  assert.equal((await a("state")).notices.length, 0);
  assert.equal((await b("mobile")).filter((x) => x.notice).length, 1);
  await b("read", { id: first[0].id });
  await a("save", { ...shared, id: 3, v: 1, notes: "updated" });
  assert.equal((await b("state")).notices.length, 0);
  await b("toggle", { id: 3, v: 2 });
  const after = (await a("state")).tasks.filter((t) => t.p === 2);
  assert.equal(after.find((t) => t.done).repeat, "");
  assert.equal(after.find((t) => !t.done).due, "2031-02-04");
  assert.equal(
    after.find((t) => !t.done).alarm,
    Date.parse("2031-02-04T07:00Z"),
  );
  await b("save", { ...draft, p: 2, parent: 3 });
  await a("save", { ...draft, p: 2, parent: 5 });
  await a("save", { ...shared, id: 3, v: 3, parent: 6 }, 400);
  await a("delete", { id: 3, v: 3 }, 400);
  await b("save", { ...draft, p: 2, parent: 1 }, 400);
  await a("save", { ...shared, id: 3, v: 3, section: "Changed" });
  assert.equal(
    (await b("state")).tasks.find((t) => t.id === 6).section,
    "Changed",
  );
  const child = await a("save", {
    ...shared,
    assigned: 0,
    alarm: 0,
    parent: 3,
  });
  await a("toggle", { id: child.id, v: child.v });
  assert.equal(
    (await a("state")).tasks.filter((t) => t.done && t.parent === 3).length,
    1,
  );
  await a("project", { id: 2, name: "Tea", guest: "" });
  assert.equal((await b("state")).tasks.length, 0);
  assert.equal((await b("state")).sections.length, 0);
  assert.equal((await b("mobile")).length, 0);

  // A copy of a monthly task keeps the 31st, even when made in February.
  const copy = await a("save", {
    ...draft,
    p: 0,
    due: "2031-02-28",
    alarm: 0,
    repeat: "monthly",
    anchor: 31,
  });
  assert.equal((await a("toggle", copy)).next, "2031-03-31");

  // Rules with named days, and an end after which the task is done for good.
  const rule = { ...draft, p: 0, alarm: 0, due: "2031-02-03" };
  const ending = await a("save", {
    ...rule,
    repeat: "weekly:1,3",
    until: "2031-02-09",
  });
  const again = await a("toggle", ending);
  assert.equal(again.next, "2031-02-05");
  const last = await a("toggle", { id: ending.id, v: again.v });
  assert.equal(last.next, undefined);
  const ended = (await a("state")).tasks.find((x) => x.id === ending.id);
  assert.equal(ended.done, 1);
  assert.equal(ended.until, "2031-02-09");
  // It can still be edited and reopened.
  const renamed = await a("save", { ...ended, title: "Last one" });
  await a("toggle", { id: ended.id, v: renamed.v });
  const open = (await a("state")).tasks.find((x) => x.id === ending.id);
  assert.equal(open.done, 0);
  assert.equal(open.repeat, "weekly:1,3");
  // Clients that do not know the end keep it, without a repetition it goes.
  const { until, ...unaware } = open;
  const kept2 = await a("save", unaware);
  const find = async () =>
    (await a("state")).tasks.find((x) => x.id === ending.id);
  assert.equal((await find()).until, "2031-02-09");
  await a("save", { ...unaware, v: kept2.v, repeat: "" });
  assert.equal((await find()).until, "");
  for (const repeat of ["weekly:8", "monthly:32", "hourly:1", "weekly:", "x"])
    await a("save", { ...rule, repeat }, 400);
  await a("save", { ...rule, repeat: "daily", until: "tomorrow" }, 400);
  await a("save", { ...rule, repeat: "daily", until: "2031-02-31" }, 400);
  const hourly = await a("save", {
    ...rule,
    repeat: "hourly",
    interval: 3,
    alarm: Date.parse("2031-02-03T22:00Z"),
  });
  const hour = await a("toggle", hourly);
  assert.equal(hour.next, "2031-02-04");
  assert.equal(hour.nextAlarm, Date.parse("2031-02-04T01:00Z"));

  await t.test(
    "Todoist preview, privacy, rollback, duplicate detection and guarded undo",
    async () => {
      const csv = (name, body) => ({
        name: name + ".csv",
        data: Buffer.from(
          "TYPE,CONTENT,PRIORITY,INDENT,RESPONSIBLE,DATE\n" + body,
        ).toString("base64"),
      });
      const files = [
        csv(
          "Books",
          "task,Read,1,1,,3 Jan 2099 18:00\ntask,Old,4,1,,1 Jan 2020 08:00",
        ),
        csv(
          "Travel [abc]",
          "section,Plans,,,,\ntask,Trip,4,1,A (1),alle 2 Monate um 9\ntask,Pack,4,2,,",
        ),
      ];
      const payload = { files, accountId: 1, zone: "Europe/Vienna" };
      const before = (await a("state")).tasks.length;
      await client()("todoistPreview", payload, 401);
      await b("todoistPreview", payload, 409);
      const { projects } = await a("todoistPreview", payload);
      assert.equal((await a("state")).tasks.length, before);
      const selected = projects.map(({ name, key }) => ({ name, key }));
      const data = { ...payload, selected };
      Object.assign(selected[1], {
        guest: "two",
        people: ["guest"],
        dates: { 0: "2027-02-31" },
      });
      await a("todoistImport", data, 400);
      assert.equal((await a("state")).tasks.length, before);
      selected[1].dates[0] = "2027-02-28";
      const { batch } = await a("todoistImport", data);
      const tasks = (await b("state")).tasks;
      assert.equal(tasks.length, 2);
      const trip = tasks.find((t) => t.title === "Trip");
      assert.equal(trip.assigned, 2);
      assert.equal(trip.repeat, "monthly");
      assert.equal(trip.interval, 2);
      assert.equal(trip.anchor, 28);
      // Times become reminders in the zone of the import, unless they passed.
      assert.equal(trip.alarm, Date.UTC(2027, 1, 28, 8));
      const own = (await a("state")).tasks;
      const read = own.find((t) => t.title === "Read");
      assert.equal(read.alarm, Date.UTC(2099, 0, 3, 17));
      const old = own.find((t) => t.title === "Old");
      assert.deepEqual([old.due, old.alarm], ["2020-01-01", 0]);
      assert.match(old.notes, /08:00/);
      assert.equal(tasks.find((t) => t.title === "Pack").parent, trip.id);
      assert.ok(
        (await a("todoistPreview", payload)).projects.every((p) => p.duplicate),
      );
      await a("todoistImport", data, 409);
      await b("todoistUndo", { batch, accountId: 2 }, 409);
      // A reminder that rang is no edit.
      db.prepare("UPDATE tasks SET sent=1 WHERE id=?").run(read.id);
      await a("todoistUndo", { batch, accountId: 1 });
      assert.equal((await a("state")).tasks.length, before);
      const again = await a("todoistImport", data);
      const edited = (await b("state")).tasks[0];
      await b("save", { ...edited, title: "Changed by partner" });
      await a("todoistUndo", { batch: again.batch, accountId: 1 }, 409);
      assert.equal((await a("state")).tasks.length, before + 4);
    },
  );
});
