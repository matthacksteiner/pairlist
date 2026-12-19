import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { once } from "node:events";
import { mkdtempSync, readdirSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { Temporal } from "@js-temporal/polyfill";
import { nextOccurrence, shifted } from "../server/recurrence.js";
import { parseExport } from "../server/todoist.js";
import { readReply, taskLines, voicePrompt } from "../server/voice.js";

const casesDir = new URL(
  "../mobile/shared/src/commonTest/resources/cases/",
  import.meta.url,
);
const functions = new Map([
  ["nextOccurrence", nextOccurrence],
  ["shifted", shifted],
  ["parseExport", parseExport],
  ["voicePrompt", voicePrompt],
  ["readReply", readReply],
  ["taskLines", taskLines],
]);
const anyValue = Symbol("$any");

async function start(t) {
  const dataDir = mkdtempSync(join(tmpdir(), "pairlist-cases-"));
  let server, closed;
  t.after(async () => {
    try {
      server?.kill();
      await closed;
    } finally {
      rmSync(dataDir, { recursive: true, force: true });
    }
  });
  const env = { ...process.env, DATA: dataDir, PORT: "0", HOST: "127.0.0.1" };
  const invitation = execFileSync(
    process.execPath,
    ["server/index.js", "invite"],
    { env, encoding: "utf8", timeout: 10000 },
  ).trim();
  server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "ignore", "ignore", "ipc"],
  });
  closed = once(server, "close");
  const [{ port }] = await Promise.race([
    once(server, "message", { signal: AbortSignal.timeout(10000) }),
    closed.then(([code, signal]) => {
      throw new Error(`Test server exited during startup (${code ?? signal})`);
    }),
  ]);
  const url = `http://127.0.0.1:${port}/api`;
  function client() {
    let cookie = "";
    return async (action, data = {}, status = 200) => {
      const response = await fetch(url, {
        method: "POST",
        headers: {
          cookie,
          "x-pairlist": "1",
          ...(action === "upload" ? { "x-attachment": "1" } : {}),
        },
        body: JSON.stringify({ ...data, action }),
        signal: AbortSignal.timeout(5000),
      });
      const body = await response.json();
      assert.equal(
        response.status,
        status,
        `${action}: ${JSON.stringify(body)}`,
      );
      const session = response.headers.get("set-cookie");
      if (session) cookie = session.split(";")[0];
      return body;
    };
  }
  return { invitation, client };
}

function resolve(value, context, expected = false) {
  if (Array.isArray(value))
    return value.map((item) => resolve(item, context, expected));
  if (value !== null && typeof value === "object")
    return Object.fromEntries(
      Object.entries(value).map(([key, item]) => [
        key,
        resolve(item, context, expected),
      ]),
    );
  const { me, today, replies } = context;
  if (value === "$me") return me;
  if (value === "$any") {
    assert.ok(expected, "$any is only valid in an expected value");
    return anyValue;
  }
  if (typeof value !== "string") return value;
  const bytes = /^\$base64:(\d+)$/.exec(value);
  if (bytes) {
    const data = Buffer.alloc(Number(bytes[1]));
    for (let i = 0; i < data.length; i++) data[i] = i % 251;
    return data.toString("base64");
  }
  const date = /^\$today([+-]\d+)?$/.exec(value);
  if (date) return today.add({ days: Number(date[1] ?? 0) }).toString();
  if (/^\$[^.]+(?:\.[^.]+)+$/.test(value)) {
    const [name, ...fields] = value.slice(1).split(".");
    let field = replies.get(name);
    for (const key of fields) {
      assert.ok(
        field != null && Object.hasOwn(field, key),
        `Missing reply field ${value}`,
      );
      field = field[key];
    }
    return field;
  }
  return value;
}

function mismatch(actual, expected, path) {
  if (Object.is(actual, expected)) return;
  if (expected === anyValue) {
    if (actual === undefined) return { actual, expected: "$any", path };
    return;
  }
  if (Array.isArray(expected) && Array.isArray(actual)) {
    if (actual.length !== expected.length)
      return {
        actual: actual.length,
        expected: expected.length,
        path: `${path}.length`,
      };
    for (const [index, item] of expected.entries()) {
      const difference = mismatch(actual[index], item, `${path}[${index}]`);
      if (difference) return difference;
    }
    return;
  }
  if (
    expected !== null &&
    typeof expected === "object" &&
    !Array.isArray(expected)
  ) {
    const keys = Object.keys(expected);
    if (keys.length === 1 && keys[0] === "$includes") {
      if (!Array.isArray(actual))
        return { actual, expected, path: `${path} must be an array` };
      for (const item of expected.$includes) {
        if (!actual.some((element) => !mismatch(element, item, path)))
          return {
            actual,
            expected: item,
            path: `${path} is missing an element`,
          };
      }
      return;
    }
    if (
      actual !== null &&
      typeof actual === "object" &&
      !Array.isArray(actual)
    ) {
      for (const key of keys) {
        const value = Object.hasOwn(actual, key) ? actual[key] : undefined;
        const difference = mismatch(value, expected[key], `${path}.${key}`);
        if (difference) return difference;
      }
      return;
    }
  }
  return { actual, expected, path };
}

function assertMatches(actual, expected, path) {
  const difference = mismatch(actual, expected, path);
  if (difference)
    throw new assert.AssertionError({
      message: difference.path,
      actual: difference.actual,
      expected: difference.expected,
      operator: "deepStrictEqual",
      stackStartFn: assertMatches,
    });
}

async function runCase(api, { zone = "Europe/Vienna", project, steps, state }) {
  const today = Temporal.Instant.fromEpochMilliseconds(Date.now())
    .toZonedDateTimeISO(zone)
    .toPlainDate();
  const { me } = await api("state");
  const context = { me: me.id, today, replies: new Map() };
  if (project !== undefined) {
    await api("project", { name: project });
    const { projects } = await api("state");
    const created = projects.find(({ name }) => name === project);
    assert.ok(created, `Missing project fixture ${project}`);
    context.replies.set("project", { id: created.id });
  }
  for (const [index, { action, data, as, status, reply }] of steps.entries()) {
    const actual = await api(action, resolve(data, context), status);
    if (reply !== undefined)
      assertMatches(
        actual,
        resolve(reply, context, true),
        `step ${index + 1} (${action}) reply`,
      );
    if (as !== undefined) context.replies.set(as, actual);
  }
  if (state !== undefined)
    assertMatches(await api("state"), resolve(state, context, true), "state");
}

for (const file of readdirSync(casesDir).sort()) {
  if (!file.endsWith(".json")) continue;
  const cases = JSON.parse(readFileSync(new URL(file, casesDir), "utf8"));
  if (file.startsWith("fn-")) {
    for (const entry of cases)
      test(entry.name, async () => {
        const fn = functions.get(entry.function);
        assert.ok(fn, `Unknown function ${entry.function} in ${file}`);
        if (entry.error !== undefined) {
          await assert.rejects(async () => fn(...entry.args), entry.error);
          return;
        }
        assertMatches(
          await fn(...entry.args),
          entry.result,
          `${entry.function} result`,
        );
      });
    continue;
  }
  assert.ok(
    cases.length <= 25,
    `Split ${file} into files with at most 25 cases`,
  );
  const onServer = ({ targets }) =>
    targets === undefined || targets.includes("server");
  if (!cases.some(onServer)) continue;
  test(file, async (t) => {
    const { invitation, client } = await start(t);
    const admin = client();
    await admin("register", {
      code: invitation,
      name: "admin",
      password: randomUUID(),
    });
    for (const [index, entry] of cases.entries()) {
      if (!onServer(entry)) continue;
      await t.test(entry.name, async () => {
        const api = client();
        const { code } = await admin("invite");
        await api("register", {
          code,
          name: `c${index}`,
          password: randomUUID(),
        });
        await runCase(api, entry);
      });
    }
  });
}
