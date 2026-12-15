import test from "node:test";
import assert from "node:assert/strict";

globalThis.localStorage = { getItem: () => null, setItem() {} };
globalThis.document = { documentElement: {} };
const { planDrop } = await import("./public/extras.js");

const task = (id, section = "", parent = 0, p = 1) => ({
  id,
  p,
  parent,
  section,
});
const a = task(1),
  b = task(2),
  c = task(3, "Küche"),
  d = task(4, "Küche"),
  child = task(5, "Küche", 3);
const items = [a, b, c, d, child];

test("reorders within a section", () => {
  assert.deepEqual(planDrop(items, a, b, true), { ids: [2, 1], section: "" });
  assert.equal(planDrop(items, a, b, false), null);
});

test("moves a task onto a row in another section", () => {
  assert.deepEqual(planDrop(items, a, c, true), {
    ids: [3, 1, 4],
    section: "Küche",
  });
  assert.deepEqual(planDrop(items, d, a, false), {
    ids: [4, 1, 2],
    section: "",
  });
});

test("drops on a section header at the top", () => {
  assert.deepEqual(planDrop(items, a, { p: 1, section: "Küche" }, true), {
    ids: [1, 3, 4],
    section: "Küche",
  });
  assert.equal(planDrop(items, c, { p: 1, section: "Küche" }, true), null);
  assert.deepEqual(planDrop(items, d, { p: 1, section: "Küche" }, true), {
    ids: [4, 3],
    section: "Küche",
  });
});

test("subtasks and inbox tasks stay in their group", () => {
  assert.equal(planDrop(items, child, a, true), null);
  assert.equal(planDrop(items, child, { p: 1, section: "" }, true), null);
  const inbox = [task(6, "", 0, 0), task(7, "x", 0, 0)];
  assert.equal(planDrop(inbox, inbox[0], { p: 0, section: "x" }, true), null);
  assert.equal(planDrop(inbox, inbox[0], inbox[1], true), null);
  assert.equal(
    planDrop([...items, task(8, "", 0, 2)], a, task(8, "", 0, 2), true),
    null,
  );
});
