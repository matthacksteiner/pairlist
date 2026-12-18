import test from "node:test";
import assert from "node:assert/strict";

globalThis.localStorage = { getItem: () => null, setItem() {} };
globalThis.document = { documentElement: {} };
const { depths, parentChoices, planDrop, projectTree } =
  await import("../public/extras.js");

const task = (id, depth = 0, parent = 0, section = "") => ({
  task: { id, parent, section },
  section,
  depth,
});
const header = (section) => ({ task: null, section, depth: 0 });
const moved = { id: 9, parent: 0, section: "" };

//  0 task 1
//  1   task 2
//  2     task 3
//  3 task 4
//  4 Küche
//  5 task 5
//  6   task 6
//  7 Leer
const list = [
  task(1),
  task(2, 1, 1),
  task(3, 2, 2),
  task(4),
  header("Küche"),
  task(5, 0, 0, "Küche"),
  task(6, 1, 5, "Küche"),
  header("Leer"),
];

test("a task goes at most one level below the one above", () => {
  assert.deepEqual(depths(list, 4), [0, 1]);
  assert.deepEqual(depths(list, 7), [0, 2]);
});

test("a task never cuts off the subtasks below it", () => {
  assert.deepEqual(depths(list, 1), [1, 1]);
  assert.deepEqual(depths(list, 2), [2, 2]);
  assert.deepEqual(depths(list, 3), [0, 3]);
});

test("at the top and below a header there is no parent", () => {
  assert.deepEqual(depths(list, 0), [0, 0]);
  assert.deepEqual(depths(list, 5), [0, 0]);
  assert.deepEqual(depths(list, 8), [0, 0]);
});

test("four levels are the limit", () => {
  const deep = [0, 1, 2, 3, 4].map((depth) => task(depth + 1, depth, depth));
  assert.deepEqual(depths(deep, 5), [0, 4]);
  // Deeper tasks from another client still stay together.
  assert.deepEqual(depths([...deep, task(6, 5, 5)], 5), [5, 5]);
});

test("reorders within a section", () => {
  assert.deepEqual(planDrop(list, moved, 3, 0), {
    id: 9,
    ids: [1, 9, 4],
    section: "",
    parent: 0,
  });
});

test("the depth picks the parent", () => {
  const at = (depth) => planDrop(list, moved, 3, depth);
  assert.deepEqual([at(1).parent, at(1).ids], [1, [2, 9]]);
  assert.deepEqual([at(2).parent, at(2).ids], [2, [3, 9]]);
  assert.deepEqual([at(3).parent, at(3).ids], [3, [9]]);
  const between = planDrop(list, moved, 1, 1);
  assert.deepEqual([between.parent, between.ids], [1, [9, 2]]);
});

test("takes the section of the header above", () => {
  const top = planDrop(list, moved, 5, 0);
  assert.deepEqual([top.section, top.ids], ["Küche", [9, 5]]);
  const below = planDrop(list, moved, 7, 1);
  assert.deepEqual(
    [below.section, below.parent, below.ids],
    ["Küche", 5, [6, 9]],
  );
  const empty = planDrop(list, moved, 8, 0);
  assert.deepEqual([empty.section, empty.ids], ["Leer", [9]]);
});

test("a task whose parent is not listed is no sibling", () => {
  const orphan = [task(1), task(2, 0, 77)];
  assert.deepEqual(planDrop(orphan, moved, 2, 0).ids, [1, 9]);
});

//  1 Work
//  2   Office
//  3     Desk
//  4 Home
const projects = [
  { id: 1, parent: 0 },
  { id: 2, parent: 1 },
  { id: 3, parent: 2 },
  { id: 4, parent: 0 },
];

test("projects become a tree, with folded ones hidden", () => {
  const tree = projectTree(projects, new Set([2]));
  assert.deepEqual(
    tree.map((x) => [x.p.id, x.depth, x.hidden]),
    [
      [1, 0, false],
      [2, 1, false],
      [3, 2, true],
      [4, 0, false],
    ],
  );
  // Servers before this feature send no parent.
  assert.equal(projectTree([{ id: 7 }])[0].depth, 0);
});

test("a project cannot go below itself or past the fourth level", () => {
  const ids = (id) => parentChoices(projects, id).map((x) => x.p.id);
  assert.deepEqual(ids(1), [4]);
  assert.deepEqual(ids(2), [1, 4]);
  assert.deepEqual(ids(4), [1, 2, 3]);
  assert.deepEqual(ids(undefined), [1, 2, 3, 4]);
  const deep = [...projects, { id: 5, parent: 3 }];
  assert.deepEqual(
    parentChoices(deep, 4).map((x) => x.p.id),
    [1, 2, 3],
  );
  assert.deepEqual(depths([task(1), task(2, 1), task(3, 2)], 3, 1), [0, 1]);
});
