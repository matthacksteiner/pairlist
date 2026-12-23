import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import test from "node:test";
import { openDatabase } from "../server/db.js";
import { SOURCE, setup } from "../server/updates.js";

const own = JSON.parse(readFileSync("public/release-notes.json", "utf8"));
const note = (id) => ({ id, en: "New " + id, de: "Neu " + id });
const HOUR = 3600000,
  DAY = 24 * HOUR;

// A server in place of GitHub. `answer` is what it sends next.
async function source(t, answer) {
  const origin = { answer, asked: 0 };
  const server = createServer((req, res) => {
    origin.asked++;
    const { status = 200, body } = origin.answer;
    res.statusCode = status;
    res.end(typeof body === "string" ? body : JSON.stringify(body));
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  origin.url = `http://127.0.0.1:${server.address().port}/notes.json`;
  return origin;
}
function open(t) {
  const db = openDatabase(":memory:");
  t.after(() => db.close());
  return db;
}

test("the release notes keep to their format", () => {
  assert.ok(own.length);
  own.forEach((entry, i) => {
    assert.deepEqual(Object.keys(entry), ["id", "en", "de"]);
    assert.equal(entry.id, own.length - i, "ids count up, newest first");
    for (const text of [entry.en, entry.de])
      assert.ok(text.trim() && text.length <= 120, text);
  });
});

test("the address is the same on both platforms", () => {
  assert.ok(
    readFileSync("wrangler.jsonc", "utf8").includes(
      `"UPDATE_URL": "${SOURCE}"`,
    ),
  );
});

test("the server finds the entries it lacks and asks once a day", async (t) => {
  const origin = await source(t, { body: [note(3), note(2), note(1)] });
  const db = open(t);
  const look = setup(db, origin.url, [note(1)]);
  assert.deepEqual(await look(DAY), [note(3), note(2)]);
  origin.answer = { body: [note(4), note(3), note(2), note(1)] };
  assert.deepEqual(await look(2 * DAY - 1), [note(3), note(2)]);
  assert.equal(origin.asked, 1);
  // The answer is kept over a restart. An updated server has the entries.
  assert.deepEqual(await setup(db, origin.url, [note(2)])(DAY + 1), [note(3)]);
  assert.equal(origin.asked, 1);
  assert.equal((await look(2 * DAY)).length, 3);
  assert.equal(origin.asked, 2);
  // A clock that was far ahead does not stop the server from asking.
  assert.equal((await look(DAY / 2)).length, 3);
  assert.equal(origin.asked, 3);
});

test("a failure keeps the last answer and is tried again after an hour", async (t) => {
  const origin = await source(t, { body: [note(2)] });
  const look = setup(open(t), origin.url, [note(1)]);
  await look(DAY);
  origin.answer = { status: 404, body: "404: Not Found" };
  assert.deepEqual(await look(2 * DAY), [note(2)]);
  assert.deepEqual(await look(2 * DAY + HOUR - 1), [note(2)]);
  assert.equal(origin.asked, 2);
  origin.answer = { body: [note(3), note(2)] };
  assert.equal((await look(2 * DAY + HOUR)).length, 2);
});

test("an answer that is no list of entries shows nothing", async (t) => {
  const origin = await source(t, {});
  for (const body of [
    "<!doctype html>",
    {},
    null,
    [null],
    [{ ...note(2), id: "2" }],
    [{ ...note(2), id: 1.5 }],
    [{ id: 2, en: "Only English" }],
    [{ ...note(2), de: { a: 1 } }],
    [{ ...note(2), en: "x".repeat(1000) }],
  ]) {
    origin.answer = { body: body ?? "null" };
    const look = setup(open(t), origin.url, [note(1)]);
    assert.deepEqual(await look(DAY), [], JSON.stringify(body));
  }
  // Fields we do not know are dropped, the order is ours.
  origin.answer = { body: [note(2), { ...note(3), link: "x" }] };
  assert.deepEqual(await setup(open(t), origin.url, [note(1)])(DAY), [
    note(3),
    note(2),
  ]);
});

test("two questions at once ask one time, an empty address none", async (t) => {
  const origin = await source(t, { body: [note(2)] });
  const db = open(t);
  const look = setup(db, origin.url, [note(1)]);
  await Promise.all([look(DAY), look(DAY)]);
  assert.equal(origin.asked, 1);
  assert.deepEqual(await setup(db, "", [note(1)])(3 * DAY), []);
  assert.equal(origin.asked, 1);
});
