import test from "node:test";
import assert from "node:assert/strict";
import { spawn, execFileSync } from "node:child_process";
import { createServer } from "node:http";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { randomUUID } from "node:crypto";
import { readReply, taskLines, voicePrompt } from "../server/voice.js";
import { parseTask } from "../public/input.js";

globalThis.localStorage ??= { getItem: () => null, setItem() {} };
const { speak } = await import("../public/voice.js");

const home = { name: "Home", sections: ["Kitchen"], people: ["one", "two"] };
const context = {
  now: "2026-12-18T14:05",
  lang: "de",
  projects: [home, { name: "Work", sections: [], people: [] }],
  labels: ["errand"],
  spoken: false,
};

test("replies are read even inside a code fence", () => {
  assert.deepEqual(readReply('```json\n{"tasks":[]}\n```'), { tasks: [] });
  assert.equal(readReply("Sorry, I cannot help."), null);
  assert.equal(readReply('{"tasks": "none"}'), null);
});

test("the prompt names the day and leaves out the transcript when it is known", () => {
  const prompt = voicePrompt(context);
  assert.match(prompt, /Now: Friday, 2026-12-18, 14:05/);
  assert.doesNotMatch(prompt, /"transcript"/);
  assert.match(voicePrompt({ ...context, spoken: true }), /"transcript"/);
});

test("tasks become quick-input lines with known names only", () => {
  const lines = taskLines(
    [
      {
        title: "Wasserkocher entkalken",
        when: "morgen um 9 Uhr",
        project: "home",
        section: "kitchen",
        person: "TWO",
        priority: 2,
        labels: ["errand", "@errand", "unknown"],
      },
      { title: "Report #1 @draft", project: "Garden", person: "two" },
      { title: "  ", when: "today" },
      "not a task",
    ],
    context,
  );
  assert.deepEqual(lines, [
    "Wasserkocher entkalken morgen um 9 Uhr p2 #Home /Kitchen +two @errand",
    "Report 1 draft",
  ]);
  // A section and a person of the open project need no project name.
  assert.deepEqual(
    taskLines([{ title: "Spülen", section: "Kitchen", person: "one" }], {
      ...context,
      current: home,
    }),
    ["Spülen /Kitchen +one"],
  );
  assert.equal(taskLines(Array(80).fill({ title: "x" }), context).length, 50);
});

test("a line reads back as the task that was spoken", () => {
  const [line] = taskLines(
    [
      {
        title: "Zahnarzt anrufen",
        when: "morgen um 9 Uhr",
        project: "Work",
        priority: 1,
      },
    ],
    context,
  );
  const now = new Date(2026, 11, 18, 14, 5);
  const x = parseTask(line, [{ id: 7, name: "Work" }], now);
  assert.equal(x.title, "Zahnarzt anrufen");
  assert.equal(x.project.id, 7);
  assert.equal(x.priority, 1);
  assert.equal(x.due, "2026-12-19");
  assert.equal(x.alarm, "2026-12-19T09:00");
});

test("a recorder that does not start frees the microphone and opens no dialog", async (t) => {
  t.mock.timers.enable({ apis: ["setInterval", "setTimeout"] });
  let stopped = 0;
  navigator.mediaDevices = {
    getUserMedia: async () => ({
      getTracks: () => [{ stop: () => stopped++ }],
    }),
  };
  globalThis.MediaRecorder = class {
    static isTypeSupported = () => true;
    start() {
      throw new DOMException("No live track", "NotSupportedError");
    }
  };
  t.after(() => {
    delete navigator.mediaDevices;
    delete globalThis.MediaRecorder;
  });
  let dialogs = 0;
  const element = { focus() {} };
  await assert.rejects(
    speak({
      dialog: () => dialogs++,
      modal: { querySelector: () => element, addEventListener() {} },
    }),
    { name: "NotSupportedError" },
  );
  assert.equal(stopped, 1);
  assert.equal(dialogs, 0);
});

test("voice input calls the configured service and keeps its key", async (t) => {
  const calls = [];
  let answer = { tasks: [{ title: "Milch kaufen", when: "heute" }] };
  const provider = createServer(async (req, res) => {
    const chunks = [];
    for await (const part of req) chunks.push(part);
    const body = Buffer.concat(chunks).toString();
    calls.push({ url: req.url, auth: req.headers.authorization, body });
    res.setHeader("Content-Type", "application/json");
    if (req.url === "/v1/audio/transcriptions")
      return res.end(JSON.stringify({ text: "Milch kaufen heute" }));
    if (answer === null) {
      res.statusCode = 401;
      return res.end(
        JSON.stringify({ error: { message: "Bad key secret-key" } }),
      );
    }
    res.end(
      JSON.stringify({
        choices: [{ message: { content: JSON.stringify(answer) } }],
      }),
    );
  });
  await new Promise((resolve) => provider.listen(0, "127.0.0.1", resolve));
  const providerUrl =
    "http://127.0.0.1:" +
    /** @type {import("node:net").AddressInfo} */ (provider.address()).port +
    "/v1/";

  const DATA = mkdtempSync(tmpdir() + "/pair-"),
    env = { ...process.env, PORT: "0", DATA, HOST: "127.0.0.1" };
  const code = execFileSync(process.execPath, ["server/index.js", "invite"], {
    env,
    encoding: "utf8",
  }).trim();
  const server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "ignore", "inherit", "ipc"],
  });
  t.after(() => {
    server.kill();
    provider.close();
    rmSync(DATA, { recursive: true, force: true });
  });
  const port = await new Promise((resolve) =>
    server.once("message", (m) => resolve(m.port)),
  );
  function client() {
    let cookie = "";
    return async (action, data = {}, status = 200) => {
      const res = await fetch("http://127.0.0.1:" + port + "/api", {
        method: "POST",
        headers: {
          cookie,
          "x-pairlist": "1",
          ...(action === "voice" && { "x-attachment": "1" }),
        },
        body: JSON.stringify({ action, ...data }),
      });
      if (res.headers.has("set-cookie"))
        cookie = res.headers.get("set-cookie").split(";")[0];
      const body = await res.json();
      assert.equal(res.status, status, body.error);
      return body;
    };
  }
  const first = client(),
    second = client(),
    password = randomUUID();
  await first("register", { code, name: "one", password });
  await second("register", {
    code: (await first("invite")).code,
    name: "two",
    password,
  });
  const recording = {
    audio: Buffer.from("fake audio").toString("base64"),
    format: "webm",
    now: "2026-12-18T14:05",
    lang: "de",
    p: 0,
  };
  assert.equal((await first("state")).voice, false);
  // Before the first save the form starts with OpenRouter and a suggestion.
  const fresh = await first("voiceSettings");
  assert.equal(fresh.url, "https://openrouter.ai/api/v1");
  assert.equal(fresh.model, fresh.presets[0].model);
  assert.equal(fresh.presets.length, 3);
  await first("voice", recording, 409);
  await second("voiceSettings", {}, 403);
  const settings = {
    save: true,
    url: providerUrl,
    key: "secret-key",
    transcribe: "whisper",
    model: "tasks",
  };
  await first("voiceSettings", { ...settings, url: "ftp://x" }, 400);
  const saved = await first("voiceSettings", settings);
  assert.deepEqual(
    { ...saved, presets: undefined },
    {
      url: providerUrl,
      transcribe: "whisper",
      model: "tasks",
      keySet: true,
      presets: undefined,
    },
  );
  // An empty key keeps the stored one.
  await first("voiceSettings", { ...settings, key: "" });
  assert.equal((await second("state")).voice, true);

  // With a transcription model: first the words, then the tasks.
  const heard = await second("voice", recording);
  assert.deepEqual(heard, {
    transcript: "Milch kaufen heute",
    tasks: ["Milch kaufen heute"],
  });
  assert.deepEqual(
    calls.map((x) => [x.url, x.auth]),
    [
      ["/v1/audio/transcriptions", "Bearer secret-key"],
      ["/v1/chat/completions", "Bearer secret-key"],
    ],
  );
  assert.match(calls[0].body, /name="model"\r\n\r\nwhisper/);
  assert.match(calls[1].body, /Milch kaufen heute/);

  // Without one: the audio goes straight to the task model.
  calls.length = 0;
  await first("voiceSettings", { ...settings, transcribe: "", key: "" });
  // The inbox can be named in the language of the app.
  answer = {
    transcript: "Brot",
    tasks: [{ title: "Brot", project: "eingang" }],
  };
  assert.deepEqual(await second("voice", recording), {
    transcript: "Brot",
    tasks: ["Brot #Eingang"],
  });
  assert.equal(calls.length, 1);
  const sent = JSON.parse(calls[0].body);
  assert.equal(sent.model, "tasks");
  assert.deepEqual(sent.messages[1].content[1], {
    type: "input_audio",
    input_audio: { data: recording.audio, format: "webm" },
  });

  // A failing service is reported without the key.
  answer = null;
  const failed = await second("voice", recording, 424);
  assert.match(failed.error, /answered 401/);
  assert.doesNotMatch(failed.error, /secret-key/);
  await second("voice", { ...recording, format: "exe" }, 400);
  // A key is not sent to another service unless it is entered again.
  const moved = await first("voiceSettings", {
    ...settings,
    url: "https://example.org/v1",
    key: "",
  });
  assert.equal(moved.keySet, false);
  await first("voiceSettings", settings);
  await first("voiceSettings", { ...settings, clearKey: true });
  assert.equal((await first("voiceSettings")).keySet, false);
});
