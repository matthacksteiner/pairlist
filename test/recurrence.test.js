import assert from "node:assert/strict";
import test from "node:test";
import { nextOccurrence } from "../server/recurrence.js";

test("a due date long ago does not hold up the server", () => {
  const now = Date.parse("2026-12-23T12:00Z");
  const started = performance.now();
  for (const [repeat, interval, due] of [
    ["weekly:1", 1, "2026-12-28"],
    // Every second week, counted from the week of the due date.
    ["weekly:1,3", 2, "2027-01-04"],
    ["monthly:3#1", 5, "2027-04-19"],
    ["yearly:2/29", 3, "2029-02-28"],
  ])
    assert.equal(
      nextOccurrence(
        { repeat, interval, due: "0001-01-01", zone: "UTC", alarm: 0 },
        now,
      ).due,
      due,
      repeat,
    );
  // It takes a few milliseconds. Day by day it was over six seconds for one.
  assert.ok(performance.now() - started < 2000);
});
