import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import test from "node:test";
import { openDatabase } from "../server/db.js";
import { SOURCE, setup } from "../server/updates.js";
import {
  RELEASE,
  updateCommands,
  notesHtml,
  serverHint,
  updateLine,
} from "../public/updates.js";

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

test("the web app names the version it belongs to", () => {
  assert.equal(RELEASE, own[0].id);
});

test("the address is the same on both platforms", () => {
  assert.ok(
    readFileSync("wrangler.jsonc", "utf8").includes(
      `"UPDATE_URL": "${SOURCE}"`,
    ),
  );
});

test("no variable for Cloudflare is empty, its setup form requires a value", () => {
  const { vars } = JSON.parse(
    readFileSync("wrangler.jsonc", "utf8")
      .replace(/^\s*\/\/.*$/gm, "")
      .replace(/,(\s*[}\]])/g, "$1"),
  );
  assert.ok(Object.keys(vars).length);
  for (const [name, value] of Object.entries(vars)) assert.ok(value, name);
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

const calm = {
  own: 2,
  notes: [note(2), note(1)],
  seen: 2,
  release: 2,
  offline: false,
  later: 0,
};
const line = (now) => updateLine({ ...calm, ...now });

test("an open page offers to reload once the server is newer", () => {
  assert.equal(line({}), null);
  assert.equal(line({ release: 3 }).kind, "reload");
  assert.equal(line({ release: 3, later: 3 }), null);
  assert.equal(line({ release: 4, later: 3 }).kind, "reload");
  assert.equal(line({ release: 3, offline: true }), null);
  // Also when the notes could not be loaded, or came from the newer server.
  assert.equal(line({ notes: [], release: 3 }).kind, "reload");
  const notes = [note(3), ...calm.notes];
  assert.equal(line({ notes, release: 3 }).kind, "reload");
  assert.equal(line({ notes, release: 3, later: 3 }), null);
  // The server went back to an older version, or does not name one.
  assert.equal(line({ release: 1 }), null);
  assert.equal(line({ release: undefined }), null);
});

test("after an update the page shows what is new", () => {
  assert.deepEqual(line({ seen: 1 }), { kind: "news", notes: [note(2)] });
  assert.equal(line({ seen: 0 }).notes.length, 2);
  // Reloading comes first, it brings more of them.
  assert.equal(line({ seen: 1, release: 3 }).kind, "reload");
});

test("the first account gets a hint while its server lacks something", () => {
  const published = [note(4), note(3)];
  assert.equal(serverHint([], 2, 0), false);
  assert.equal(serverHint(published, 2, 0), true);
  assert.equal(serverHint(published, 2, 4), false);
  assert.equal(serverHint(published, 2, 3), true);
  // Updated after it was asked.
  assert.equal(serverHint(published, 4, 0), false);
});

test("notes are escaped and in the language of the app", () => {
  const notes = [{ id: 1, en: "<b>New</b>", de: "Neu" }];
  assert.equal(
    notesHtml(notes, "fr"),
    '<ul class="news" lang="en"><li>&lt;b&gt;New&lt;/b&gt;</li></ul>',
  );
  assert.match(notesHtml(notes, "de"), /lang="de"><li>Neu</);
});

test("the commands are the ones in the documentation", () => {
  const read = (path) => readFileSync(path, "utf8");
  assert.ok(read("README.md").includes(updateCommands(false)));
  for (const command of updateCommands(true).split(" &&\n"))
    assert.ok(
      read("docs/operations.md").includes("`" + command + "`"),
      command,
    );
});
