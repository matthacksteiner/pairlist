import assert from "node:assert/strict";
import test from "node:test";
import { openDatabase } from "../server/db.js";
import { setup } from "../server/service.js";

test("the newest activity is complete and never reads the whole history", (t) => {
  const db = openDatabase(":memory:");
  t.after(() => db.close());
  db.exec(`
    CREATE TABLE projects(id INTEGER PRIMARY KEY,owner INTEGER);
    CREATE TABLE tasks(id INTEGER PRIMARY KEY);
    CREATE TABLE members(p INTEGER,u INTEGER);
    INSERT INTO projects VALUES(1,1),(2,2),(3,1);
    INSERT INTO members VALUES(2,3);`);
  const queries = new Set();
  const service = setup({
    ...db,
    db,
    all(q, ...a) {
      queries.add(q);
      return db.all(q, ...a);
    },
  });
  assert.deepEqual(service.activity(1), []);

  const entries = [];
  const add = (u, p, count) => {
    for (let i = 0; i < count; i++)
      entries.push({
        id: db.run("INSERT INTO history(u,p) VALUES(?,?)", u, p)
          .lastInsertRowid,
        u,
        p,
      });
  };
  // User 2 and member 3 have most of theirs long ago, user 1 fills the rest.
  add(2, 2, 200);
  add(3, 0, 5);
  add(1, 1, 1500);
  add(2, 0, 3);
  add(1, 0, 40);
  add(1, 3, 40);

  const visible = { 1: [1, 3], 2: [2], 3: [2], 4: [] };
  for (const [user, projects] of Object.entries(visible))
    assert.deepEqual(
      service.activity(+user).map((h) => h.id),
      entries
        .filter((h) => (h.p ? projects.includes(h.p) : h.u === +user))
        .map((h) => h.id)
        .reverse()
        .slice(0, 150),
      "user " + user,
    );
  for (const q of queries)
    for (const { detail } of db.all("EXPLAIN QUERY PLAN " + q, 1, 1, 1))
      assert.doesNotMatch(detail, /^SCAN history/, q);
});
