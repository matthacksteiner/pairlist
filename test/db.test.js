import assert from "node:assert/strict";
import test from "node:test";
import { openDatabase } from "../server/db.js";

function openTestDatabase(t) {
  const db = openDatabase(":memory:");
  t.after(() => db.close());
  db.exec("CREATE TABLE items (id INTEGER PRIMARY KEY, data BLOB)");
  return db;
}

test("transaction rolls back", (t) => {
  const db = openTestDatabase(t);
  const error = new Error("cancel insert");
  assert.throws(
    () =>
      db.transaction(() => {
        db.run("INSERT INTO items DEFAULT VALUES");
        throw error;
      }),
    (caught) => caught === error,
  );
  assert.equal(db.one("SELECT count(*) AS count FROM items").count, 0);
});

test("nested transaction joins the outer one", (t) => {
  const db = openTestDatabase(t);
  const insert = () =>
    db.transaction(
      () => db.run("INSERT INTO items DEFAULT VALUES").lastInsertRowid,
    );
  assert.throws(
    () =>
      db.transaction(() => {
        assert.ok(insert() > 0);
        assert.equal(db.one("SELECT count(*) AS count FROM items").count, 1);
        throw new Error("cancel outer transaction");
      }),
    /cancel outer transaction/,
  );
  assert.equal(db.one("SELECT count(*) AS count FROM items").count, 0);
  const id = db.transaction(insert);
  assert.equal(db.one("SELECT id FROM items").id, id);
});

test("async callback is refused", (t) => {
  const db = openTestDatabase(t);
  for (const callback of [
    () => Promise.resolve(),
    async () => {
      throw new Error("async failure");
    },
    () => ({ then() {} }),
  ]) {
    assert.throws(
      () =>
        db.transaction(() => {
          db.run("INSERT INTO items DEFAULT VALUES");
          return callback();
        }),
      { name: "TypeError", message: "transaction callback returned a promise" },
    );
    assert.equal(db.one("SELECT count(*) AS count FROM items").count, 0);
  }
});

test("blob comes back as Uint8Array", (t) => {
  const db = openTestDatabase(t);
  const bytes = new Uint8Array([0, 7, 255]);
  db.run("INSERT INTO items (data) VALUES (?)", bytes);
  const { data } = db.one("SELECT data FROM items");
  assert.ok(data instanceof Uint8Array);
  assert.deepEqual(data, bytes);
});

test("run reports changes and ids", (t) => {
  const db = openTestDatabase(t);
  const inserted = db.run("INSERT INTO items DEFAULT VALUES");
  assert.equal(inserted.changes, 1);
  assert.equal(inserted.lastInsertRowid, db.one("SELECT id FROM items").id);
  assert.equal(
    db.run("UPDATE items SET data = NULL WHERE id = ?", -1).changes,
    0,
  );
});
