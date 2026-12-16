import test from "node:test";
import assert from "node:assert/strict";
import { zipSync } from "fflate";
import { parseExport } from "./todoist.js";

const header = "\ufeffTYPE,CONTENT,PRIORITY,INDENT,DATE,DESCRIPTION\r\n";
const file = (name, text) => ({
  name,
  data: Buffer.from(text).toString("base64"),
});

test("Todoist ZIP and standalone CSV preserve hierarchy, Unicode, comments, multiline notes and dates", () => {
  const csv =
    header +
    [
      "meta,view_style=list,,,,",
      "project_note,Link,,,,",
      "section,Sommer,,,,",
      'task,"Öl, Tee @shop",1,1,1 März 2027,"Line 1\r\nLine 2"',
      "note,Comment,,,,",
      "task,Tea,4,2,every 3 weeks,",
      "task,Other,4,1,18 Sept.,",
    ].join("\r\n");
  const zip = zipSync({
    "☀️ Urlaub [abc].csv": Buffer.from(csv),
    "Inbox.csv": Buffer.from(header + "meta,view_style=list,,,,"),
  });
  const [p] = parseExport([file("Backup.zip", zip)]);
  assert.deepEqual([p], parseExport([file("☀️ Urlaub [abc].csv", csv)]));
  assert.equal(p.name, "☀️ Urlaub");
  assert.deepEqual(p.sections, ["Sommer"]);
  assert.deepEqual(p.comments, ["Link"]);
  assert.equal(p.tasks[0].title, "Öl, Tee");
  assert.equal(p.tasks[0].labels, "@shop");
  assert.deepEqual(p.tasks[0].notes, ["Line 1\r\nLine 2", "Comment"]);
  assert.equal(p.tasks[0].due, "2027-03-01");
  assert.equal(p.tasks[1].parent, 0);
  assert.equal(p.tasks[1].repeat, "weekly");
  assert.equal(p.tasks[1].interval, 3);
  assert.equal(p.tasks[2].raw, "18 Sept.");
  assert.equal(p.tasks[2].due, "");
});
test("Todoist repetitions keep their days and their end", () => {
  const rows = [
    "every 3rd monday",
    '"jeden Mo, Mi bis 31.12.2030"',
    "every! 2 months",
    "jeden 3. Tag",
    "every blue moon",
  ].map((date) => "task,Tea,4,1," + date + ",");
  const [p] = parseExport([file("Tea.csv", header + rows.join("\r\n"))]);
  assert.deepEqual(
    p.tasks.map((t) => [t.repeat, t.interval, t.until, t.fromDone]),
    [
      ["monthly:3#1", 1, "", false],
      ["weekly:1,3", 1, "2030-12-31", false],
      ["monthly", 2, "", true],
      // Todoist means the third of the month.
      ["monthly", 1, "", false],
      [undefined, undefined, undefined, undefined],
    ],
  );
});
test("reject malformed, oversized and unrelated exports", () => {
  for (const bad of [
    file("x.zip", "bad"),
    file("x.csv", "name,value\na,b"),
    file("x.csv", header + "task,orphan,1,2,,"),
    file("x.zip", zipSync({ "big.csv": new Uint8Array(9 * 1024 * 1024) })),
  ])
    assert.throws(() => parseExport([bad]), { status: 400 });
});
