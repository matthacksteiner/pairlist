import test from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";

globalThis.localStorage ??= { getItem: () => null, setItem() {} };
const { languages, L, plural, ordinal, setLanguage } =
  await import("../public/language.js");
const { groups } = await import("../public/keys.js");

const code = readdirSync("public")
  .filter((name) => name.endsWith(".js"))
  .map((name) => readFileSync("public/" + name, "utf8"))
  .join("\n");
const files = readdirSync("public/lang").map((name) => name.slice(0, -3));
/** @type {Record<string, Record<string, any>>} */
const words = {};
for (const name of files)
  words[name] = (await import(`../public/lang/${name}.js`)).default;
const string = '"((?:[^"\\\\]|\\\\.)*)"';
const literals = (pattern) =>
  [...code.matchAll(new RegExp(pattern, "g"))].map((m) =>
    JSON.parse(`"${m[1]}"`),
  );
const placeholders = (text) =>
  [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]).sort();

test("Every language in the list has its file, and every file is listed", () => {
  assert.deepEqual(Object.keys(languages).sort(), ["en", ...files].sort());
  const server = readFileSync("server/index.js", "utf8");
  const worker = readFileSync("public/sw.js", "utf8");
  for (const name of files) {
    assert.match(
      server,
      new RegExp(`"/lang/${name}\\.js": \\["public/lang/${name}\\.js"`),
    );
    assert.match(worker, new RegExp(`"/lang/${name}\\.js",`));
    // The service worker has the texts of notifications for each language.
    assert.match(worker, new RegExp(`\\n  ${name}: \\{\\n    yesterday:`));
  }
});

test("German has every text the code asks for", () => {
  const de = words.de;
  const keys = [
    ...literals(`\\bL\\(\\s*${string}`),
    ...groups.flatMap(([group, rows]) => [group, ...rows.map((row) => row[2])]),
  ];
  assert.deepEqual(
    keys.filter((key) => typeof de[key] !== "string"),
    [],
  );
  // A plural is found by its English plural, the third argument.
  const plurals = literals(
    `\\bplural\\(\\s*[^,()]+,\\s*"(?:[^"\\\\]|\\\\.)*",\\s*${string}`,
  );
  assert(plurals.length > 3);
  assert.deepEqual(
    plurals.filter((key) => typeof de[key]?.other !== "string"),
    [],
  );
});

test("Every language has the texts of German with the same placeholders", () => {
  for (const name of files) {
    const own = words[name];
    assert.deepEqual(
      Object.keys(own).sort(),
      Object.keys(words.de).sort(),
      name,
    );
    for (const [key, value] of Object.entries(own)) {
      const forms = typeof value === "string" ? [value] : Object.values(value);
      if (typeof value !== "string") assert.equal(typeof value.other, "string");
      // An ordinal or a plural may leave out the number, "Jede Stunde".
      const expected = placeholders(key.slice(key.indexOf("|") + 1)).filter(
        (x) => typeof value === "string" || x !== "n",
      );
      for (const form of forms)
        assert.deepEqual(
          placeholders(form).filter(
            (x) => typeof value === "string" || x !== "n",
          ),
          expected,
          `${name}: ${key}`,
        );
    }
  }
});

test("Texts take their values, plurals and ordinals follow the language", async () => {
  await setLanguage("en");
  assert.equal(L("repeat|Never"), "Never");
  assert.equal(
    L("Added to “{project}”", { project: "Home" }),
    "Added to “Home”",
  );
  assert.equal(plural(1, "{n} subtask", "{n} subtasks"), "1 subtask");
  assert.equal(plural(4, "{n} subtask", "{n} subtasks"), "4 subtasks");
  assert.equal(ordinal(22), "22nd");
  await setLanguage("de");
  assert.equal(L("repeat|Never"), "Keine");
  assert.equal(
    L("Added to “{project}”", { project: "Home" }),
    "Zu „Home“ hinzugefügt",
  );
  assert.equal(plural(1, "{n} subtask", "{n} subtasks"), "1 Unteraufgabe");
  assert.equal(ordinal(22), "22.");
  // A text without a translation shows in English.
  assert.equal(L("Not translated"), "Not translated");
  // Only a key's meaning in lowercase words is cut off, not other text.
  assert.equal(L("Zu „A | B“ hinzugefügt"), "Zu „A | B“ hinzugefügt");
  await setLanguage("xx");
  assert.equal(L("repeat|Never"), "Never");
});

test("The language chosen last wins and is remembered", async () => {
  const saved = [];
  const storage = globalThis.localStorage;
  globalThis.localStorage = {
    getItem: () => null,
    setItem: (k, v) => saved.push(v),
  };
  await Promise.all([setLanguage("de"), setLanguage("en")]);
  globalThis.localStorage = storage;
  assert.equal(L("repeat|Never"), "Never");
  assert.deepEqual(saved, ["en"]);
});

test("The server names the inbox for voice input as each app does", async () => {
  const { INBOX, LANGUAGES } = await import("../server/voice.js");
  assert.deepEqual(Object.keys(INBOX).sort(), Object.keys(languages).sort());
  assert.deepEqual(
    Object.keys(LANGUAGES).sort(),
    Object.keys(languages).sort(),
  );
  for (const name of files) assert.equal(INBOX[name], words[name].Inbox, name);
  for (const name of Object.keys(languages)) {
    const folder = name === "en" ? "values" : "values-" + name;
    const xml = readFileSync(
      `mobile/androidApp/src/main/res/${folder}/strings.xml`,
      "utf8",
    );
    const inbox = /<string name="inbox">([^<]*)<\/string>/.exec(xml)?.[1];
    assert.equal(inbox?.replace(/\\'/g, "'"), INBOX[name], folder);
  }
});
