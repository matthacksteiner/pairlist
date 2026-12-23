import assert from "node:assert/strict";
import { execFileSync, spawn, spawnSync } from "node:child_process";
import { createECDH, randomBytes, randomUUID } from "node:crypto";
import { once } from "node:events";
import { existsSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { connect, createServer } from "node:net";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { setTimeout as delay } from "node:timers/promises";
import { parseExport } from "../server/todoist.js";

// A server on a free port with its own database, stopped after the test.
async function start(t, extra = {}, prepare) {
  const DATA = mkdtempSync(join(tmpdir(), "pairlist-security-"));
  const env = {
    ...process.env,
    DATA,
    PORT: "0",
    HOST: "127.0.0.1",
    INSECURE: "",
    TRUST_PROXY: "",
    ...extra,
  };
  const invite = () =>
    execFileSync(process.execPath, ["server/index.js", "invite"], {
      env,
      encoding: "utf8",
      stdio: ["ignore", "pipe", "ignore"],
    }).trim();
  const code = invite();
  prepare?.(DATA);
  const server = spawn(process.execPath, ["server/index.js"], {
    env,
    stdio: ["ignore", "pipe", "pipe", "ipc"],
  });
  let output = "";
  server.stdout.on("data", (d) => (output += d));
  server.stderr.on("data", (d) => (output += d));
  const closed = once(server, "close");
  t.after(async () => {
    server.kill();
    await closed;
    rmSync(DATA, { recursive: true, force: true });
  });
  const [{ port }] = await Promise.race([
    once(server, "message", { signal: AbortSignal.timeout(10000) }),
    closed.then(() => {
      throw Error("Server exited during startup: " + output);
    }),
  ]);
  const url = "http://127.0.0.1:" + port;
  // Requests of one device; `from` stands for the address the proxy saw.
  function client(from) {
    let cookie = "";
    const call = async (action, data = {}, status = 200) => {
      const headers = { cookie, "x-pairlist": "1" };
      if (action === "upload" || action.startsWith("todoist"))
        headers["x-attachment"] = "1";
      if (from) headers["x-forwarded-for"] = from;
      const res = await fetch(url + "/api", {
        method: "POST",
        headers,
        body: JSON.stringify({ ...data, action }),
      });
      const set = res.headers.get("set-cookie");
      if (set) cookie = set.split(";")[0];
      call.lastCookie = set;
      const body = await res.json();
      assert.equal(res.status, status, action + ": " + JSON.stringify(body));
      return body;
    };
    return call;
  }
  return {
    url,
    server,
    closed,
    client,
    code,
    invite,
    DATA,
    output: () => output,
  };
}

const password = randomUUID();
const draft = {
  p: 0,
  title: "Task",
  notes: "",
  due: "",
  alarm: 0,
  priority: 4,
  assigned: 0,
};

test("a third account reaches nothing of another pair", async (t) => {
  const { client, code } = await start(t);
  const a = client(),
    b = client(),
    c = client();
  await a("register", { code, name: "anna", password });
  // The session cookie cannot be read by scripts or sent from other sites.
  assert.match(a.lastCookie, /^pair=[a-f0-9]{48}; /);
  for (const flag of ["HttpOnly", "SameSite=Strict", "Path=/", "Secure"])
    assert.ok(a.lastCookie.includes("; " + flag), flag);
  await b("register", {
    code: (await a("invite")).code,
    name: "ben",
    password,
  });
  await c("register", {
    code: (await a("invite")).code,
    name: "cleo",
    password,
  });
  await b("invite", {}, 403);
  await c("invite", {}, 403);
  const ids = {};
  for (const [name, call] of Object.entries({ a, b, c }))
    ids[name] = (await call("state")).me.id;

  await a("project", { name: "Home" });
  const [{ id: P }] = (await a("state")).projects;
  await a("project", { id: P, name: "Home", guest: "ben" });
  await a("section", { p: P, name: "Kitchen" });
  const shared = await a("save", { ...draft, p: P, title: "Shared" });
  const assigned = await a("save", {
    ...draft,
    p: P,
    title: "For Ben",
    assigned: ids.b,
  });
  const inbox = await a("save", { ...draft, title: "Anna private" });
  await b("save", { ...draft, title: "Ben private" });
  await a("comment", { id: shared.id, body: "Anna says" });
  await a("upload", { id: shared.id, name: "a.txt", data: "aGVsbG8=" });
  const {
    comments: [comment],
    files: [file],
  } = await a("details", { id: shared.id });
  const [notice] = (await b("state")).notices;
  assert.equal(notice.task, assigned.id);

  // Nobody can assign a task to someone outside the project.
  await a("save", { ...draft, p: P, title: "x", assigned: ids.c }, 400);
  // The partner may work in the project but not rename, share or delete it.
  await b("project", { id: P, name: "Mine", guest: "" }, 403);
  await b("deleteProject", { id: P }, 403);
  await b("removeComment", { id: shared.id, item: comment.id }, 403);
  await b("removeFile", { id: shared.id, item: file.id }, 403);
  await b("details", { id: inbox.id }, 403);

  const before = JSON.stringify(await a("state"));
  const task = { id: shared.id, v: shared.v };
  for (const [action, data, status = 403] of [
    ["details", { id: shared.id }],
    ["details", { id: inbox.id }],
    ["comment", { id: shared.id, body: "hi" }],
    ["upload", { id: shared.id, name: "x.txt", data: "aGk=" }],
    ["download", { id: shared.id, item: file.id }],
    ["removeFile", { id: shared.id, item: file.id }],
    ["removeComment", { id: shared.id, item: comment.id }],
    ["order", { ids: [shared.id] }],
    ["save", { ...draft, ...task, p: P, title: "Hijacked" }],
    ["save", { ...draft, ...task, p: 0, title: "Stolen" }],
    ["save", { ...draft, id: inbox.id, v: inbox.v, title: "Stolen" }],
    ["save", { ...draft, p: P, title: "Planted" }],
    ["save", { ...draft, title: "Child", parent: inbox.id }, 400],
    ["save", { ...draft, title: "Child", parent: shared.id }, 400],
    ["toggle", task],
    ["toggle", { id: inbox.id, v: inbox.v }],
    ["delete", task],
    ["delete", { id: inbox.id, v: inbox.v }],
    ["section", { p: P, name: "Kitchen", remove: true }],
    ["section", { p: P, name: "Planted" }],
    ["project", { id: P, name: "Mine", guest: "cleo" }],
    ["project", { name: "Below", parent: P }],
    ["project", { name: "Next", above: P }],
    ["moveProject", { id: P, parent: 0 }],
    ["favoriteProject", { id: P, enabled: true }],
    ["deleteProject", { id: P }],
    ["projectActivity", { id: P }],
  ])
    await c(action, data, status);
  await c("read", { id: notice.id + 1000 });
  assert.equal(JSON.stringify(await a("state")), before);
  assert.equal((await b("state")).notices.length, 1);

  // What the stranger reads contains nothing of the pair.
  const state = await c("state");
  assert.deepEqual(state.projects, []);
  assert.deepEqual(state.tasks, []);
  assert.deepEqual(state.sections, []);
  assert.deepEqual(state.history, []);
  assert.deepEqual(state.notices, []);
  for (const filter of [{}, { p: P }, { who: ids.a }, { p: 0 }])
    assert.deepEqual(await c("activity", filter), []);
  assert.deepEqual(await c("widget"), []);
  assert.deepEqual(await c("alarms"), []);
  assert.deepEqual(await c("mobile"), []);

  // Push subscriptions: no other account's device, only real push services.
  const keys = {
    p256dh: createECDH("prime256v1").generateKeys("base64url"),
    auth: randomBytes(16).toString("base64url"),
  };
  const endpoint = "https://fcm.googleapis.com/fcm/send/anna";
  await a("subscribe", { sub: { endpoint, keys } });
  await c(
    "subscribe",
    {
      previous: endpoint,
      sub: { endpoint: "https://fcm.googleapis.com/fcm/send/cleo", keys },
    },
    409,
  );
  for (const bad of [
    "http://fcm.googleapis.com/x",
    "https://fcm.googleapis.com:8443/x",
    "https://user:secret@fcm.googleapis.com/x",
    "https://fcm.googleapis.com.example.org/x",
    "https://notify.windows.com/x",
    "https://wns2.notify.windows.com.example.org/x",
    "https://wns2.notify.windows.com:8443/x",
    "https://127.0.0.1/x",
    "https://[::1]/x",
    "https://169.254.169.254/latest/meta-data",
    "file:///etc/passwd",
  ])
    await c("subscribe", { sub: { endpoint: bad, keys } }, 400);
  assert.equal((await a("state")).pushEnabled, true);
  // Edge on Windows uses a regional host.
  await c("subscribe", {
    sub: {
      endpoint: "https://wns2-par02p.notify.windows.com/w/?token=x",
      keys,
    },
  });

  // An import receipt only undoes for the account that imported.
  const csv = Buffer.from(
    "TYPE,CONTENT,PRIORITY,INDENT\ntask,Read,4,1",
  ).toString("base64");
  const files = [{ name: "Books.csv", data: csv }];
  const { projects } = await a("todoistPreview", { files, accountId: ids.a });
  const { batch } = await a("todoistImport", {
    files,
    accountId: ids.a,
    selected: projects.map(({ name, key }) => ({ name, key })),
  });
  await c("todoistUndo", { batch, accountId: ids.c }, 409);
  await c("todoistUndo", { batch }, 400);
  await a("todoistUndo", { batch, accountId: ids.a });

  // Project comments are capped, because every state carries them.
  const noted = [
    {
      name: "Notes.csv",
      data: Buffer.from(
        "TYPE,CONTENT,PRIORITY,INDENT\ntask,Read,4,1\n" +
          Array(30)
            .fill("project_note," + "x".repeat(3000) + ",,")
            .join("\n"),
      ).toString("base64"),
    },
  ];
  const preview = await a("todoistPreview", { files: noted, accountId: ids.a });
  await a("todoistImport", {
    files: noted,
    accountId: ids.a,
    selected: preview.projects.map(({ name, key }) => ({ name, key })),
  });
  const imported = (await a("state")).projects.find((p) => p.name === "Notes");
  assert.equal(imported.importNotes.length, 50000);
});

test("malformed requests get a 4xx, not a server error", async (t) => {
  const { url, client, code } = await start(t);
  const raw = (body, headers = { "x-pairlist": "1" }, method = "POST") =>
    fetch(url + "/api", { method, headers, body });
  // Without the custom header no browser form or cross-site fetch gets in.
  assert.equal((await raw("{}", {})).status, 400);
  assert.equal((await fetch(url + "/api")).status, 400);
  assert.equal((await raw(undefined, {}, "OPTIONS")).status, 400);
  for (const body of ["null", "[]", "1", '"login"', "true", "{", ""]) {
    const res = await raw(body);
    assert.equal(res.status, 400, body);
    assert.match(
      (await res.json()).error,
      /^(Invalid request|Request failed)$/,
    );
  }
  const a = client();
  await a("register", { code, name: "anna", password });
  // Wrong types are refused like any other invalid field.
  await a("save", { ...draft, section: 5 }, 400);
  await a("save", { ...draft, labels: ["@x"] }, 400);
  await a("save", { ...draft, title: { x: 1 } }, 400);
  await a("theme", { theme: " coral " });
  assert.equal((await a("state")).me.theme, "coral");
});

test("a client that hangs up while it sends is not logged as an error", async (t) => {
  const { url, output } = await start(t);
  const socket = connect(new URL(url).port, "127.0.0.1");
  await once(socket, "connect");
  socket.write(
    'POST /api HTTP/1.1\r\nHost: x\r\nX-Pairlist: 1\r\nContent-Length: 100\r\n\r\n{"action":',
  );
  await delay(100);
  socket.destroy();
  // The next request is answered after the server noticed.
  await delay(100);
  assert.equal((await fetch(url + "/api")).status, 400);
  assert.doesNotMatch(output(), /aborted|ECONNRESET/);
});

test("large answers are compressed for clients that accept it", async (t) => {
  const { url, client, code } = await start(t);
  const a = client();
  await a("register", { code, name: "anna", password });
  const [cookie] = a.lastCookie.split(";");
  for (let i = 0; i < 10; i++) await a("save", draft);
  const state = (encoding) =>
    fetch(url + "/api", {
      method: "POST",
      headers: {
        cookie,
        "x-pairlist": "1",
        "accept-encoding": encoding,
      },
      body: JSON.stringify({ action: "state" }),
    });
  const packed = await state("gzip"),
    plain = await state("identity"),
    refused = await state("gzip;q=0, example-gzip");
  assert.equal(packed.headers.get("content-encoding"), "gzip");
  assert.equal(packed.headers.get("vary"), "Accept-Encoding");
  assert.equal(plain.headers.get("content-encoding"), null);
  assert.equal(refused.headers.get("content-encoding"), null);
  const { tasks } = await packed.json();
  assert.equal(tasks.length, 10);
  assert.deepEqual((await plain.json()).tasks, tasks);
});

test("request bodies are limited, larger ones only for signed-in uploads", async (t) => {
  const { url, client, code } = await start(t);
  const post = (body, headers = {}) =>
    fetch(url + "/api", {
      method: "POST",
      headers: { "x-pairlist": "1", ...headers },
      body,
    }).then(
      (res) => res.status,
      // The server may close the connection while the client still sends.
      () => "closed",
    );
  const padded = (action, size, extra = {}) =>
    JSON.stringify({ action, ...extra, pad: "x".repeat(size) });
  assert.equal(await post(padded("login", 33000)), 400);
  assert.equal(
    await post(padded("upload", 40000), { "x-attachment": "1" }),
    400,
  );
  const a = client();
  await a("register", { code, name: "anna", password });
  const { id } = await a("save", draft);
  const cookie = (
    await fetch(url + "/api", {
      method: "POST",
      headers: { "x-pairlist": "1" },
      body: JSON.stringify({ action: "login", name: "anna", password }),
    }).then((res) => res.headers.get("set-cookie"))
  ).split(";")[0];
  const signed = { cookie, "x-attachment": "1" };
  // Only uploads and imports may be large, even with the header.
  assert.equal(await post(padded("save", 40000, draft), signed), 400);
  assert.ok(
    [400, "closed"].includes(await post(padded("upload", 7020000), signed)),
  );
  // Up to 5 MiB once decoded.
  const big = Buffer.alloc(5 * 1024 * 1024 + 1).toString("base64");
  await a("upload", { id, name: "big.bin", data: big }, 400);
  const fits = Buffer.alloc(5 * 1024 * 1024).toString("base64");
  await a("upload", { id, name: "fits.bin", data: fits });
  const { files } = await a("details", { id });
  assert.deepEqual(
    files.map((f) => [f.name, f.size]),
    [["fits.bin", 5 * 1024 * 1024]],
  );
});

test("sign-in limits count the proxy's client address, IPv6 by /64", async (t) => {
  const { client, code, output } = await start(t, { TRUST_PROXY: "1" });
  // Invalid names fail before any hashing but still count for the source.
  const attempt = (from, status) =>
    client(from)("login", { name: "!", password }, status);
  for (let i = 0; i < 30; i++) await attempt("203.0.113.5", 400);
  await attempt("203.0.113.5", 429);
  await attempt("203.0.113.6", 400);
  // Only the entry the proxy appended counts, not what the client claims.
  await attempt("203.0.113.6, 203.0.113.5", 429);
  await attempt("203.0.113.5, 203.0.113.7", 400);
  await attempt("::ffff:203.0.113.5", 429);
  for (let i = 0; i < 30; i++) await attempt("2001:db8:1:2::1", 400);
  await attempt("2001:db8:1:2:ffff:ffff:ffff:9", 429);
  await attempt("2001:0db8:0001:0002::7", 429);
  await attempt("2001:db8:1:3::1", 400);

  // Guessing one account's password from one source is stopped, while the
  // owner can still sign in from elsewhere.
  await client("198.51.100.1")("register", { code, name: "anna", password });
  const guesser = client("198.51.100.2");
  for (let i = 0; i < 3; i++)
    await guesser("login", { name: "anna", password: randomUUID() }, 400);
  await guesser("login", { name: "anna", password }, 429);
  await client("198.51.100.3")("login", { name: "ANNA", password });

  // A proxy that sends no client address is reported once in the log.
  assert.doesNotMatch(output(), /proxy_without_x_forwarded_for/);
  await attempt(undefined, 400);
  await attempt("unknown", 400);
  await delay(100);
  assert.equal(output().match(/proxy_without_x_forwarded_for/g)?.length, 1);
});

test("without TRUST_PROXY the forwarded header is ignored", async (t) => {
  const { client } = await start(t);
  for (let i = 0; i < 30; i++)
    await client("203.0.113." + i)("login", { name: "!", password }, 400);
  await client("203.0.113.99")("login", { name: "!", password }, 429);
});

test("SIGTERM answers long polls and closes the database cleanly", async (t) => {
  const expired = randomUUID();
  const { server, closed, client, code, DATA, output } = await start(
    t,
    {},
    (dir) => {
      const db = new DatabaseSync(join(dir, "pair.db"));
      db.prepare("INSERT INTO todoistUndo VALUES(?,1,1,'[]','')").run(expired);
      db.close();
    },
  );
  const db = new DatabaseSync(join(DATA, "pair.db"));
  // Expired import receipts go at startup and then every hour.
  assert.equal(db.prepare("SELECT count(*) n FROM todoistUndo").get().n, 0);
  db.close();
  const a = client();
  await a("register", { code, name: "anna", password });
  const { cursor } = await a("wait");
  const waiting = a("wait", { cursor });
  await delay(200);
  const started = Date.now();
  server.kill("SIGTERM");
  assert.ok((await waiting).cursor);
  const [exitCode] = await closed;
  assert.equal(exitCode, 0, output());
  assert.ok(Date.now() - started < 3000);
  assert.match(output(), /"event":"shutdown","signal":"SIGTERM"/);
  assert.equal(existsSync(join(DATA, "pair.db-wal")), false);
});

test("bad settings stop the start with a clear message", async () => {
  const DATA = mkdtempSync(join(tmpdir(), "pairlist-config-"));
  const taken = createServer().listen(0, "127.0.0.1");
  await once(taken, "listening");
  try {
    const file = join(DATA, "file");
    writeFileSync(file, "");
    for (const [setting, message] of [
      [
        { PORT: String(taken.address().port) },
        /cannot listen on 127\.0\.0\.1:\d+: .*EADDRINUSE/,
      ],
      [{ PORT: "abc" }, /PORT must be a whole number/],
      [{ PORT: "70000" }, /PORT must be a whole number/],
      [{ TRUST_PROXY: "yes" }, /TRUST_PROXY must be 0 or 1/],
      [{ INSECURE: "true" }, /INSECURE must be 0 or 1/],
      [{ CONTACT: "admin" }, /CONTACT must be an https: URL or a mailto:/],
      [{ CONTACT: "ftp://x.org" }, /CONTACT must be an https: URL/],
      [{ DATA: file }, /cannot open the database in DATA=/],
    ]) {
      const result = spawnSync(process.execPath, ["server/index.js"], {
        env: { ...process.env, DATA, PORT: "0", ...setting },
        encoding: "utf8",
        timeout: 10000,
      });
      assert.equal(result.status, 1, JSON.stringify(setting));
      assert.match(result.stderr, message);
      assert.doesNotMatch(result.stderr, /\n\s+at /, "no stack trace");
    }
  } finally {
    taken.close();
    rmSync(DATA, { recursive: true, force: true });
  }
});

test("long Todoist dates stay in the notes without being parsed", () => {
  const row = (date) => ({
    name: "Books.csv",
    data: Buffer.from(
      "TYPE,CONTENT,PRIORITY,INDENT,DATE\ntask,Read,4,1," + date,
    ).toString("base64"),
  });
  const [short] = parseExport([row("every day")])[0].tasks;
  assert.equal(short.repeat, "daily");
  const long = "every day " + "x".repeat(200);
  const [kept] = parseExport([row(long)])[0].tasks;
  assert.equal(kept.repeat, undefined);
  assert.equal(kept.raw, long);
});
