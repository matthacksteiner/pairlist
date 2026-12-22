import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";

// Sizes come from one grid: 1rem is 16px, lengths are whole steps of 2px
// (0.125rem), font sizes come from a short list. AGENTS.md explains it.
const dir = new URL("../public/", import.meta.url);
const sheets = readdirSync(dir)
  .filter((name) => name.endsWith(".css"))
  .map((name) => [name, readFileSync(new URL(name, dir), "utf8")]);

// A hairline (1px) and the ring of the check (1.5, 3 and 5px, by priority) are
// the only exceptions.
const thin = new Set([0.0625, 0.09375, 0.1875, 0.3125]);
const steps = [0.6875, 0.75, 0.875, 1, 1.125, 1.625, 2.25, 2.75];

test("every length sits on the 2px grid", () => {
  const off = [];
  for (const [name, text] of sheets)
    text.split("\n").forEach((line, i) => {
      // Media queries measure against the browser's 16px, not the grid.
      if (line.trim().startsWith("@media")) return;
      // Font sizes have their own steps, see below.
      if (line.includes("font-size")) return;
      for (const [, value] of line.matchAll(/(?<![\w.-])-?(\d*\.?\d+)rem\b/g)) {
        const rem = Number(value);
        if (rem >= 50 || thin.has(rem) || Number.isInteger(rem * 8)) continue;
        off.push(`${name}:${i + 1} ${line.trim()}`);
      }
    });
  assert.deepEqual(off, []);
});

test("font sizes come from the type steps", () => {
  const off = [];
  for (const [name, text] of sheets)
    for (const [line] of text.matchAll(/font-size:[^;]+;/g))
      for (const [, value] of line.matchAll(/(\d*\.?\d+)rem/g))
        if (!steps.includes(Number(value))) off.push(`${name}: ${line}`);
  assert.deepEqual(off, []);
});
