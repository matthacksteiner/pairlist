import test from "node:test";
import assert from "node:assert/strict";

globalThis.localStorage = { getItem: () => null, setItem() {} };
globalThis.document = { documentElement: {} };
const { planDrop, blockAt, slotLayout } = await import("./public/extras.js");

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

// Three 50px blocks with a 10px bottom margin each.
const blocks = [0, 60, 120].map((top) => ({ top, bottom: top + 50, mb: 10 }));

test("finds the block under a point, gaps go to the nearer one", () => {
  assert.equal(blockAt(blocks, -20), 0);
  assert.equal(blockAt(blocks, 52), 0);
  assert.equal(blockAt(blocks, 58), 1);
  assert.equal(blockAt(blocks, 400), 2);
});

test("slot layout opens a gap of the block's height", () => {
  assert.deepEqual(slotLayout(blocks, 2, 0), {
    shifts: [60, 60, 0],
    slot: 0,
    height: 50,
  });
  assert.deepEqual(slotLayout(blocks, 0, 3), {
    shifts: [0, -60, -60],
    slot: 120,
    height: 50,
  });
  // Neighbouring slots mean "unchanged": nothing moves, slot stays put.
  for (const j of [1, 2])
    assert.deepEqual(slotLayout(blocks, 1, j), {
      shifts: [0, 0, 0],
      slot: 60,
      height: 50,
    });
});
