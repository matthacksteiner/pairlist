import assert from "node:assert/strict";
import { createHash, randomUUID } from "node:crypto";
import { execFileSync, spawn } from "node:child_process";
import { once } from "node:events";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

async function start(t, dataDir) {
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
  const server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "ignore", "ignore", "ipc"],
  });
  const closed = once(server, "close");
  t.after(async () => {
    try {
      server.kill();
      await closed;
    } finally {
      rmSync(dataDir, { recursive: true, force: true });
    }
  });
  const [{ port }] = await Promise.race([
    once(server, "message", { signal: AbortSignal.timeout(10000) }),
    closed.then(([code, signal]) => {
      throw new Error(`Test server exited during startup (${code ?? signal})`);
    }),
  ]);
  const url = `http://127.0.0.1:${port}/api`;
  function client(cookie = "") {
    return async (action, data = {}, status = 200) => {
      const response = await fetch(url, {
        method: "POST",
        headers: { cookie, "x-pairlist": "1" },
        body: JSON.stringify({ ...data, action }),
        signal: AbortSignal.timeout(5000),
      });
      const body = await response.json();
      assert.equal(
        response.status,
        status,
        action + " " + JSON.stringify(body),
      );
      const session = response.headers.get("set-cookie");
      if (session) cookie = session.split(";")[0];
      return body;
    };
  }
  return { invitation, client };
}

test("a project shared with several members", async (t) => {
  const { invitation, client } = await start(
    t,
    mkdtempSync(join(tmpdir(), "pairlist-members-")),
  );
  const owner = client(),
    anna = client(),
    ben = client(),
    cleo = client();
  await owner("register", {
    code: invitation,
    name: "owner",
    password: randomUUID(),
  });
  for (const [person, name] of [
    [anna, "anna"],
    [ben, "ben"],
    [cleo, "cleo"],
  ]) {
    const { code } = await owner("invite");
    await person("register", { code, name, password: randomUUID() });
  }
  const id = async (person) => (await person("state")).me.id;
  const annaId = await id(anna),
    benId = await id(ben);
  const shared = async (person) =>
    (await person("state")).projects.find((p) => p.name === "Trip");
  const names = async (person) =>
    (await shared(person))?.members.map((x) => x.name);

  await owner("project", { name: "Trip" });
  const { id: p } = await shared(owner);
  await owner("project", {
    id: p,
    name: "Trip",
    members: ["anna", "Ben", "anna", " "],
  });
  assert.deepEqual(await names(owner), ["anna", "ben"]);
  assert.deepEqual(await names(anna), ["anna", "ben"]);
  assert.deepEqual(await names(ben), ["anna", "ben"]);
  assert.equal(await shared(cleo), undefined);
  // Older Android apps read the first member as the partner.
  const seen = await shared(ben);
  assert.equal(seen.partner, annaId);
  assert.equal(seen.guest, "anna");

  await anna("project", { id: p, name: "Trip", members: ["anna"] }, 403);
  await owner("project", { id: p, name: "Trip", members: ["nobody"] }, 400);
  await owner("project", { id: p, name: "Trip", members: ["owner"] }, 400);
  assert.deepEqual(await names(owner), ["anna", "ben"]);

  const draft = { p, notes: "", due: "", alarm: 0, priority: 4 };
  const task = await anna("save", {
    ...draft,
    title: "Tickets",
    assigned: benId,
  });
  await ben("save", {
    ...draft,
    id: task.id,
    v: task.v,
    title: "Tickets!",
    assigned: benId,
  });
  assert.deepEqual(
    (await ben("state")).notices.map((n) => n.title),
    ["Tickets!"],
  );
  await owner("save", { ...draft, title: "Nope", assigned: 999 }, 400);
  // Without "assigned" an inbox task is invalid as well.
  await owner("save", { ...draft, p: 0, title: "Nope" }, 400);

  // Renaming without the field leaves the members alone.
  await owner("project", { id: p, name: "Trip" });
  assert.deepEqual(await names(anna), ["anna", "ben"]);

  await owner("project", { id: p, name: "Trip", members: ["anna"] });
  assert.equal(await shared(ben), undefined);
  assert.deepEqual((await ben("state")).notices, []);
  await ben("details", { id: task.id }, 403);
  const after = (await anna("state")).tasks.find((x) => x.id === task.id);
  assert.equal(after.assigned, 0);
});

test("older Android apps change members only of a project with one", async (t) => {
  const { invitation, client } = await start(
    t,
    mkdtempSync(join(tmpdir(), "pairlist-members-")),
  );
  const owner = client();
  await owner("register", {
    code: invitation,
    name: "owner",
    password: randomUUID(),
  });
  for (const name of ["anna", "ben"]) {
    const { code } = await owner("invite");
    await client()("register", { code, name, password: randomUUID() });
  }
  await owner("project", { name: "Home" });
  const { id: p } = (await owner("state")).projects[0];
  const names = async () =>
    (await owner("state")).projects[0].members.map((x) => x.name);

  await owner("project", { id: p, name: "Home", guest: "" });
  assert.deepEqual(await names(), []);
  await owner("project", { id: p, name: "Home", guest: "anna" });
  assert.deepEqual(await names(), ["anna"]);
  await owner("project", { id: p, name: "Home", guest: "ben" });
  assert.deepEqual(await names(), ["ben"]);

  // Ben stays first, Anna joins after him.
  await owner("project", { id: p, name: "Home", members: ["anna", "ben"] });
  // It shows one of them and sends that name back with a rename.
  await owner("project", { id: p, name: "House", guest: "Anna" });
  await owner("project", { id: p, name: "House", guest: "ben" });
  assert.deepEqual(await names(), ["ben", "anna"]);
  await owner("project", { id: p, name: "House", guest: "" }, 409);
  await owner("project", { id: p, name: "House", guest: "owner" }, 409);
  assert.deepEqual(await names(), ["ben", "anna"]);
  assert.equal((await owner("state")).projects[0].name, "House");

  // Current apps send null with the partner a server from before members reads.
  await owner("project", { id: p, name: "House", members: null, guest: "x" });
  assert.deepEqual(await names(), ["ben", "anna"]);

  await owner("project", { id: p, name: "House", members: ["ben"] });
  await owner("project", { id: p, name: "House", guest: "" });
  assert.deepEqual(await names(), []);
});

test("the partner of a project becomes its member", async (t) => {
  const dataDir = mkdtempSync(join(tmpdir(), "pairlist-members-"));
  const db = new DatabaseSync(join(dataDir, "pair.db"));
  db.exec(`
CREATE TABLE users(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE COLLATE NOCASE,salt TEXT,pw BLOB);
CREATE TABLE sessions(key TEXT PRIMARY KEY,u INTEGER,expires INTEGER);
CREATE TABLE projects(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT,owner INTEGER,partner INTEGER);
INSERT INTO users(name) VALUES('owner'),('anna'),('ben');
INSERT INTO projects(name,owner,partner) VALUES('Shared',1,2),('Private',1,NULL);`);
  const token = "ab".repeat(24),
    hash = createHash("sha256").update(token).digest("hex");
  db.prepare("INSERT INTO sessions VALUES(?,?,?)").run(
    hash,
    2,
    Date.now() + 60000,
  );
  db.close();

  const { client } = await start(t, dataDir);
  const anna = client("pair=" + token);
  const state = await anna("state");
  assert.deepEqual(
    state.projects.map((p) => [p.name, p.members]),
    [["Shared", [{ id: 2, name: "anna" }]]],
  );
});

test("the share field offers people from the other projects", async () => {
  globalThis.localStorage ??= { getItem: () => null, setItem() {} };
  globalThis.document ??= { documentElement: {} };
  const { memberSuggestions, pickMember } = await import("../public/extras.js");
  const projects = [
    {
      owner: 1,
      creator: "me",
      members: [
        { id: 2, name: "Karin" },
        { id: 3, name: "anna" },
      ],
    },
    { owner: 4, creator: "Markus", members: [{ id: 1, name: "me" }] },
    // Saved before projects had members.
    { owner: 1, creator: "me", partner: 5, guest: "Arin" },
  ];
  const offer = (typed) => memberSuggestions(projects, 1, typed);
  assert.deepEqual(offer(""), ["anna", "Arin", "Karin", "Markus"]);
  assert.deepEqual(offer("ar"), ["Arin", "Karin", "Markus"]);
  assert.deepEqual(offer("KAR"), ["Karin"]);
  assert.deepEqual(offer("karin"), []);
  assert.deepEqual(offer("Karin, an"), ["anna"]);
  assert.deepEqual(offer("me"), []);
  assert.equal(pickMember("Karin, an", "anna"), "Karin, anna");
  assert.equal(pickMember("kar", "Karin"), "Karin");
  assert.equal(pickMember(" ,kar", "Karin"), "Karin");
});
