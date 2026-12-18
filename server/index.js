import { todoist } from "./todoist.js";
import { setup } from "./service.js";
import { INBOX, languageOf, voiceSetup } from "./voice.js";
import { promisify } from "node:util";
import { isIP } from "node:net";
import { nextOccurrence, shifted } from "./recurrence.js";
import { validRule } from "../public/input.js";
import { DatabaseSync } from "node:sqlite";
import { randomBytes, createHash, scrypt, timingSafeEqual } from "node:crypto";
import { createServer } from "node:http";
import { mkdirSync, readFileSync } from "node:fs";
import { gzipSync } from "node:zlib";
import * as push from "web-push";
// promisify picks the overload without options, so the type says which one.
/** @type {(password: string, salt: string, keylen: number, options: import("node:crypto").ScryptOptions) => Promise<Buffer>} */
const derive = promisify(scrypt);
const stretch = (password, salt, logN) =>
  derive(password, salt, 64, {
    N: 2 ** logN,
    r: 8,
    p: 1,
    maxmem: 192 * 1024 * 1024,
  });
// A wrong setting stops the start with one line instead of a stack trace.
function fail(message) {
  console.error("pairlist: " + message);
  process.exit(1);
}
const env = process.env;
const port = Number(env.PORT || 3847),
  host = env.HOST || "127.0.0.1";
if (!/^\d{1,5}$/.test(env.PORT || "3847") || port > 65535)
  fail("PORT must be a whole number from 0 to 65535, not " + env.PORT);
for (const name of ["INSECURE", "TRUST_PROXY"])
  if (![undefined, "", "0", "1"].includes(env[name]))
    fail(name + " must be 0 or 1, not " + env[name]);
const secure = env.INSECURE !== "1" || host !== "127.0.0.1";
if (env.INSECURE === "1" && secure)
  console.warn("pairlist: INSECURE=1 only applies when HOST is 127.0.0.1");
const cost = 17;
const dir = env.DATA || "data";
/** @type {import("node:sqlite").DatabaseSync} */
let db;
try {
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  db = new DatabaseSync(dir + "/pair.db");
  // Sorts stay in memory: the container's file system is read-only, and
  // SQLite would otherwise want a temporary file for a large one.
  db.exec(
    "PRAGMA busy_timeout=5000; PRAGMA foreign_keys=ON; PRAGMA temp_store=MEMORY;",
  );
  // Switching a new database to WAL does not wait for a second process that
  // starts at the same moment, such as `invite` right after the first start.
  for (let tries = 50; ; tries--) {
    try {
      db.exec("PRAGMA journal_mode=WAL");
      break;
    } catch (e) {
      if ((e.errcode & 0xff) !== 5 || !tries) throw e;
      Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 100);
    }
  }
} catch (e) {
  fail("cannot open the database in DATA=" + dir + ": " + e.message);
}
// Rows come back as `any`: the query decides their shape, so the code that
// hands them on says which type they have (see types/data.d.ts).
/** @typedef {import("node:sqlite").SQLInputValue} Input */
const run = (/** @type {string} */ q, /** @type {Input[]} */ ...a) =>
    db.prepare(q).run(...a),
  /** @type {(q: string, ...a: Input[]) => any} */
  one = (q, ...a) => db.prepare(q).get(...a),
  /** @type {(q: string, ...a: Input[]) => any[]} */
  all = (q, ...a) => db.prepare(q).all(...a);
const token = () => randomBytes(24).toString("hex"),
  hash = (s) => createHash("sha256").update(s).digest("hex");
// All migrations in one transaction: an upgrade that stops halfway leaves the
// database as it was, and a second process (such as `invite`) waits for it.
db.exec("BEGIN IMMEDIATE");
db.exec(`
CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE COLLATE NOCASE,salt TEXT,pw BLOB);
CREATE TABLE IF NOT EXISTS sessions(key TEXT PRIMARY KEY,u INTEGER,expires INTEGER);
CREATE TABLE IF NOT EXISTS invites(key TEXT PRIMARY KEY,expires INTEGER);
CREATE TABLE IF NOT EXISTS projects(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT,owner INTEGER);
CREATE TABLE IF NOT EXISTS tasks(id INTEGER PRIMARY KEY AUTOINCREMENT,title TEXT,notes TEXT,p INTEGER,u INTEGER,due TEXT,alarm INTEGER,priority INTEGER,assigned INTEGER,done INTEGER DEFAULT 0,sent INTEGER DEFAULT 0,v INTEGER DEFAULT 1);
CREATE TABLE IF NOT EXISTS devices(endpoint TEXT PRIMARY KEY,u INTEGER,sub TEXT,s TEXT);
CREATE TABLE IF NOT EXISTS keys(pub TEXT,priv TEXT);`);
// Tasks completed before this column existed get their time from the history.
const undated = !one(
  "SELECT name FROM pragma_table_info('tasks') WHERE name='doneAt'",
);
// Finished occurrences from before this column existed are marked below.
const unmarked = !one(
  "SELECT name FROM pragma_table_info('tasks') WHERE name='past'",
);
for (const [field, type] of Object.entries({
  repeat: "TEXT DEFAULT ''",
  zone: "TEXT DEFAULT 'UTC'",
  anchor: "INTEGER DEFAULT 1",
  interval: "INTEGER DEFAULT 1",
  fromDone: "INTEGER DEFAULT 0",
  // Last day of a repetition, empty when it never ends
  until: "TEXT DEFAULT ''",
  parent: "INTEGER DEFAULT 0",
  section: "TEXT DEFAULT ''",
  labels: "TEXT DEFAULT ''",
  // Reminder at a place: {name,lat,lon,radius,leave} as JSON
  place: "TEXT DEFAULT ''",
  // When the task was completed, 0 while it is open or if unknown
  doneAt: "INTEGER DEFAULT 0",
  // 1 for the copy that a repeating task leaves behind for each finished date
  past: "INTEGER DEFAULT 0",
})) {
  if (
    !one("SELECT name FROM pragma_table_info(?) WHERE name=?", "tasks", field)
  )
    db.exec("ALTER TABLE tasks ADD COLUMN " + field + " " + type);
}
db.exec(
  "CREATE TABLE IF NOT EXISTS sections(p INTEGER,name TEXT COLLATE NOCASE,UNIQUE(p,name))",
);
db.exec(
  "CREATE TABLE IF NOT EXISTS notices(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER UNIQUE,u INTEGER,actor TEXT)",
);
if (!one("SELECT name FROM pragma_table_info('users') WHERE name='logN'"))
  db.exec("ALTER TABLE users ADD COLUMN logN INTEGER DEFAULT 14");
// Empty until the account picks a theme on one of its devices.
if (!one("SELECT name FROM pragma_table_info('users') WHERE name='theme'"))
  db.exec("ALTER TABLE users ADD COLUMN theme TEXT DEFAULT ''");
db.exec(
  "CREATE TRIGGER IF NOT EXISTS remove_notice AFTER DELETE ON tasks BEGIN DELETE FROM notices WHERE task=OLD.id; END;",
);
for (const column of ["todoistKey", "importNotes"]) {
  if (
    !one("SELECT name FROM pragma_table_info('projects') WHERE name=?", column)
  )
    db.exec("ALTER TABLE projects ADD COLUMN " + column + " TEXT");
}
db.exec(
  "CREATE TABLE IF NOT EXISTS todoistUndo(batch TEXT PRIMARY KEY,u INTEGER,expires INTEGER,projects TEXT,snapshot TEXT)",
);
// The people besides the owner who share a project, in the order they joined.
db.exec(
  "CREATE TABLE IF NOT EXISTS members(p INTEGER REFERENCES projects(id) ON DELETE CASCADE,u INTEGER,PRIMARY KEY(p,u))",
);
db.exec("CREATE INDEX IF NOT EXISTS member_projects ON members(u)");
// A project used to have one partner in its own column.
if (
  one("SELECT name FROM pragma_table_info('projects') WHERE name='partner'")
) {
  run(
    "INSERT OR IGNORE INTO members(p,u) SELECT id,partner FROM projects WHERE partner IS NOT NULL",
  );
  db.exec("DROP TRIGGER IF EXISTS project_unshared");
  db.exec("ALTER TABLE projects DROP COLUMN partner");
}
const service = setup({ db, run, one, all, check, str });
const voice = voiceSetup({ db, run, all, check });
if (undated)
  run(
    "UPDATE tasks SET doneAt=COALESCE((SELECT max(created) FROM history WHERE task=tasks.id AND action='complete'),0) WHERE done=1",
  );
// Such a copy stands next to its repeating task. Unlike any other task the
// history knows neither its creation nor its completion.
if (unmarked)
  run(
    `UPDATE tasks SET past=1 WHERE done=1 AND repeat=''
 AND EXISTS (SELECT 1 FROM tasks o WHERE o.repeat<>'' AND o.id<tasks.id AND o.title=tasks.title AND o.p=tasks.p AND o.parent=tasks.parent)
 AND NOT EXISTS (SELECT 1 FROM history WHERE task=tasks.id AND action IN ('create','complete'))`,
  );
if (!one("SELECT * FROM keys")) {
  const k = push.generateVAPIDKeys();
  run("INSERT INTO keys VALUES(?,?)", k.publicKey, k.privateKey);
}
db.exec("COMMIT");
function sendPush(users, payload) {
  for (const d of all(
    "SELECT endpoint,sub FROM devices JOIN sessions ON s=key WHERE expires>? AND devices.u IN (SELECT value FROM json_each(?))",
    Date.now(),
    JSON.stringify(users.filter(Boolean)),
  )) {
    let sent;
    try {
      // A push service that does not answer must not hold sockets forever.
      sent = push.sendNotification(JSON.parse(d.sub), JSON.stringify(payload), {
        TTL: 3600,
        timeout: 10000,
      });
    } catch (e) {
      sent = Promise.reject(e);
    }
    sent.catch((e) => {
      console.warn(
        JSON.stringify({ event: "push_error", status: e.statusCode || 0 }),
      );
      try {
        if ([404, 410].includes(e.statusCode))
          run("DELETE FROM devices WHERE endpoint=?", d.endpoint);
      } catch (error) {
        // An unhandled rejection would terminate the process.
        console.error(error);
      }
    });
  }
}
function invite() {
  const code = token();
  run("INSERT INTO invites VALUES(?,?)", hash(code), Date.now() + 86400000);
  return code;
}
if (process.argv[2] === "invite") {
  console.log(invite());
  db.close();
  process.exit();
}
if (process.argv[2] === "recover") {
  const user = one(
    "SELECT id FROM users WHERE name=?",
    str(process.argv[3], 32),
  );
  check(user, "User unavailable");
  const code = token();
  run(
    "INSERT OR REPLACE INTO recoveries VALUES(?,?,?)",
    user.id,
    hash(code),
    Date.now() + 900000,
  );
  console.log(code);
  db.close();
  process.exit();
}
const { pub, priv } = one("SELECT * FROM keys");
try {
  push.setVapidDetails(env.CONTACT || "mailto:admin@example.org", pub, priv);
} catch (e) {
  fail("CONTACT must be an https: URL or a mailto: address. " + e.message);
}
function check(ok, message = "Invalid request", status = 400) {
  if (!ok) throw Object.assign(new Error(message), { status });
}
// Stored as it was checked, so every device reads the same five fields.
function checkPlace(json) {
  if (!json) return "";
  let place;
  try {
    place = JSON.parse(str(json, 500));
  } catch {
    check(false, "Invalid place");
  }
  const { name, lat, lon, radius, leave } = place ?? {};
  check(
    Math.abs(lat) <= 90 &&
      Math.abs(lon) <= 180 &&
      [lat, lon].every(Number.isFinite) &&
      Number.isInteger(radius) &&
      radius >= 100 &&
      radius <= 10000 &&
      typeof leave === "boolean",
    "Invalid place",
  );
  return JSON.stringify({ name: str(name, 120), lat, lon, radius, leave });
}
function str(s, max = 100) {
  check(typeof s === "string" && s.trim() && s.length <= max);
  return s.trim();
}
const limits = new Map();
// Every minute, since each source and name tried adds an entry.
setInterval(() => {
  const now = Date.now();
  for (const [key, value] of limits) if (value.until <= now) limits.delete(key);
}, 60000).unref();
function cleanup() {
  const now = Date.now();
  run("DELETE FROM recoveries WHERE expires<=?", now);
  run("DELETE FROM todoistUndo WHERE expires<=?", now);
  run("DELETE FROM history WHERE created<?", now - 180 * 86400000);
  run("DELETE FROM operations WHERE created<?", now - 90 * 86400000);
  run("DELETE FROM sessions WHERE expires<=?", now);
  run("DELETE FROM invites WHERE expires<=?", now);
  run("DELETE FROM devices WHERE s NOT IN (SELECT key FROM sessions)");
  run(
    "DELETE FROM notices WHERE NOT EXISTS (SELECT 1 FROM tasks WHERE tasks.id=notices.task AND tasks.assigned=notices.u)",
  );
}
cleanup();
setInterval(() => {
  try {
    cleanup();
  } catch (e) {
    console.error(e);
  }
}, 3600000).unref();
// One IPv6 subscriber usually gets a whole /64, so that is what is counted.
function network(ip) {
  if (isIP(ip) !== 6) return ip;
  const mapped = /^::ffff:(\d+\.\d+\.\d+\.\d+)$/i.exec(ip);
  if (mapped) return mapped[1];
  const [head, tail] = ip.split("%")[0].split("::"),
    left = head ? head.split(":") : [],
    right = tail ? tail.split(":") : [],
    // An IPv4 tail such as 1.2.3.4 takes the room of two groups.
    used = left.length + right.length + (right.at(-1)?.includes(".") ? 1 : 0),
    groups =
      tail === undefined
        ? left
        : [...left, ...Array(8 - used).fill("0"), ...right];
  return (
    groups
      .slice(0, 4)
      .map((x) => parseInt(x, 16).toString(16))
      .join(":") + "::/64"
  );
}
function bucket(key) {
  let b = limits.get(key);
  if (!b || b.until <= Date.now()) {
    b = { count: 0, until: Date.now() + 60000 };
    limits.set(key, b);
  }
  return b;
}
let hashing = 0;
async function api(b, key, res, ip) {
  const a = b.action,
    now = Date.now();
  if (a === "login" || a === "register" || a === "reset") {
    const source = bucket("ip:" + ip);
    check(++source.count <= 30, "Try again in a minute", 429);
    const name = str(b.name, 32);
    check(
      /^[A-Za-z0-9._-]{2,32}$/.test(name),
      "Use 2–32 letters, numbers, dots, underscores or dashes",
    );
    check(
      typeof b.password === "string" &&
        b.password.length >= 10 &&
        b.password.length <= 200,
      "Use 10–200 characters for your password",
    );
    // Per source and account, so nobody can lock another person out from afar.
    const account = bucket("user:" + ip + ":" + name.toLowerCase());
    check(account.count < 3 && hashing < 2, "Try again in a minute", 429);
    const register = a === "register";
    const code = register ? hash(str(b.code)) : null;
    if (register)
      check(
        one("SELECT key FROM invites WHERE key=? AND expires>?", code, now),
        "Invalid or expired invitation",
      );
    let user = one("SELECT * FROM users WHERE name=?", name);
    if (register) check(!user, "Username taken");
    const reset = a === "reset";
    const digest = reset ? hash(str(b.code)) : null;
    if (reset)
      check(
        user &&
          one(
            "SELECT 1 FROM recoveries WHERE u=? AND digest=? AND expires>?",
            user.id,
            digest,
            now,
          ),
        "Invalid recovery code",
      );
    const salt = reset ? token() : (user?.salt ?? token());
    const compute = (logN) => stretch(b.password, salt, logN);
    hashing++;
    account.count++;
    try {
      const pw = await compute(reset ? cost : (user?.logN ?? cost));
      if (reset) {
        db.exec("BEGIN IMMEDIATE");
        try {
          check(
            run(
              "DELETE FROM recoveries WHERE u=? AND digest=? AND expires>?",
              user.id,
              digest,
              Date.now(),
            ).changes === 1,
            "Invalid recovery code",
          );
          run(
            "UPDATE users SET salt=?,pw=?,logN=? WHERE id=?",
            salt,
            pw,
            cost,
            user.id,
          );
          run("DELETE FROM devices WHERE u=?", user.id);
          run("DELETE FROM sessions WHERE u=?", user.id);
          db.exec("COMMIT");
          service.notify(user.id);
        } catch (e) {
          db.exec("ROLLBACK");
          throw e;
        }
      } else if (register) {
        // Recheck the invitation and username after yielding to the hash worker.
        db.exec("BEGIN IMMEDIATE");
        try {
          check(
            run(
              "DELETE FROM invites WHERE key=? AND expires>?",
              code,
              Date.now(),
            ).changes === 1,
            "Invalid or expired invitation",
          );
          check(
            run(
              "INSERT OR IGNORE INTO users(name,salt,pw,logN) VALUES(?,?,?,?)",
              name,
              salt,
              pw,
              cost,
            ).changes === 1,
            "Username taken",
          );
          user = one("SELECT id FROM users WHERE name=?", name);
          db.exec("COMMIT");
        } catch (e) {
          db.exec("ROLLBACK");
          throw e;
        }
      } else {
        check(
          user?.pw?.length === pw.length && timingSafeEqual(user.pw, pw),
          "Incorrect username or password",
        );
        if (user.logN < cost)
          run(
            "UPDATE users SET pw=?,logN=? WHERE id=? AND salt=?",
            await compute(cost),
            cost,
            user.id,
            user.salt,
          );
        check(
          one("SELECT id FROM users WHERE id=? AND salt=?", user.id, user.salt),
          "Sign in again",
          401,
        );
      }
      account.count = 0;
      source.count = Math.max(0, source.count - 1);
    } finally {
      hashing--;
    }
    const cookie = token();
    run(
      "INSERT INTO sessions VALUES(?,?,?)",
      hash(cookie),
      user.id,
      Date.now() + 7776000000,
    );
    res.setHeader(
      "Set-Cookie",
      "pair=" +
        cookie +
        "; HttpOnly; SameSite=Strict; Path=/; Max-Age=7776000" +
        (secure ? "; Secure" : ""),
    );
    return {};
  }
  const me = one(
    "SELECT id,name,theme FROM users JOIN sessions ON users.id=u WHERE key=? AND expires>?",
    key,
    now,
  );
  check(me, "Sign in again", 401);
  const u = me.id;
  if (b.accountId !== undefined) check(b.accountId === u, "Sign in again", 409);
  if (["todoistPreview", "todoistImport", "todoistUndo"].includes(a)) {
    check(++bucket("todoist:" + u).count <= 20, "Try again in a minute", 429);
    return todoist({ db, one, all, run, check, str, service }, me, b);
  }
  if (a === "voiceSettings") return voice.settings(u, b);
  if (a === "wait") return service.wait(u, b.cursor, res);
  if (a === "widget") return service.widget(u);
  if (a === "recovery") {
    // A stolen session alone must not be enough to take over the account.
    check(
      typeof b.password === "string" && b.password.length <= 200,
      "Incorrect password",
      403,
    );
    const account = bucket("user:" + ip + ":" + me.name.toLowerCase());
    check(account.count < 3 && hashing < 2, "Try again in a minute", 429);
    const user = one("SELECT salt,pw,logN FROM users WHERE id=?", u);
    hashing++;
    account.count++;
    try {
      const pw = await stretch(b.password, user.salt, user.logN);
      check(
        user.pw?.length === pw.length && timingSafeEqual(user.pw, pw),
        "Incorrect password",
        403,
      );
    } finally {
      hashing--;
    }
    account.count = 0;
    // A reset may have changed the password and revoked this session meanwhile.
    check(
      one("SELECT 1 FROM users WHERE id=? AND salt=?", u, user.salt) &&
        one(
          "SELECT 1 FROM sessions WHERE key=? AND expires>?",
          key,
          Date.now(),
        ),
      "Sign in again",
      401,
    );
    const code = token();
    run(
      "INSERT OR REPLACE INTO recoveries VALUES(?,?,?)",
      u,
      hash(code),
      Date.now() + 365 * 86400000,
    );
    return { code };
  }
  if (
    [
      "order",
      "details",
      "comment",
      "upload",
      "download",
      "removeFile",
      "removeComment",
    ].includes(a)
  )
    return service.handle(me, b);
  // In the order of the sidebar, every project right before its subprojects.
  // Both the order and the parent are personal.
  /** @returns {Project[]} */
  const projects = () => {
    /** @type {Project[]} */
    const rows = all(
      "SELECT p.*,a.name creator,EXISTS(SELECT 1 FROM projectFavorites f WHERE f.p=p.id AND f.u=?) favorite,COALESCE(h.parent,0) parent FROM projects p JOIN users a ON owner=a.id LEFT JOIN projectPositions o ON o.p=p.id AND o.u=? LEFT JOIN projectParents h ON h.p=p.id AND h.u=? WHERE p.id IN (" +
        service.mine +
        ") ORDER BY o.pos IS NULL,o.pos,p.id",
      u,
      u,
      u,
      u,
      u,
    );
    const members = Map.groupBy(
      all(
        "SELECT m.p,m.u id,x.name FROM members m JOIN users x ON x.id=m.u WHERE m.p IN (" +
          service.mine +
          ") ORDER BY m.rowid",
        u,
        u,
      ),
      (m) => m.p,
    );
    for (const x of rows) {
      x.members = (members.get(x.id) || []).map(({ id, name }) => ({
        id,
        name,
      }));
      // Older Android apps know a single partner only.
      x.partner = x.members[0]?.id ?? null;
      x.guest = x.members[0]?.name ?? null;
    }
    const below = (parent) =>
      rows
        .filter((x) => x.parent === parent)
        .flatMap((x) => [x, ...below(x.id)]);
    return below(0);
  };
  const project = (id) => {
    const p = projects().find((x) => x.id === id);
    check(p, "Project unavailable", 403);
    return p;
  };
  // Puts a project below `parent`, 0 is the top level: before the project
  // `above`, after the project `below`, or at the end.
  /** @type {(id: number, parent: number, place?: { above?: number, below?: number }) => void} */
  const arrange = (id, parent, { above, below } = {}) => {
    const list = projects(),
      byId = new Map(list.map((x) => [x.id, x])),
      next = above ?? below;
    check(Number.isInteger(parent) && parent >= 0);
    if (parent) project(parent);
    if (next !== undefined)
      check(project(next).parent === parent && next !== id);
    let depth = 0;
    for (let up = byId.get(parent); up; up = byId.get(up.parent), depth++)
      check(up.id !== id, "A project cannot be moved into itself");
    const height = (x) =>
      Math.max(
        0,
        ...list.filter((y) => y.parent === x).map((y) => 1 + height(y.id)),
      );
    check(depth + height(id) < 4, "Projects can only be nested four levels");
    if (parent)
      run("INSERT OR REPLACE INTO projectParents VALUES(?,?,?)", u, id, parent);
    else run("DELETE FROM projectParents WHERE u=? AND p=?", u, id);
    const ids = list.map((x) => x.id).filter((x) => x !== id),
      at =
        next === undefined ? ids.length : ids.indexOf(next) + (above ? 0 : 1),
      save = (ids) =>
        ids.forEach((id, pos) =>
          run(
            "INSERT OR REPLACE INTO projectPositions VALUES(?,?,?)",
            u,
            id,
            pos,
          ),
        );
    save(ids.toSpliced(at, 0, id));
    // Once more with the subprojects right behind their project.
    save(projects().map((x) => x.id));
  };
  const notices = () =>
    all(
      "SELECT n.id,n.task,n.actor,t.title FROM notices n JOIN tasks t ON n.task=t.id JOIN projects p ON t.p=p.id WHERE n.u=? AND t.assigned=n.u AND t.done=0 AND (p.owner=n.u OR EXISTS(SELECT 1 FROM members m WHERE m.p=p.id AND m.u=n.u)) ORDER BY n.id DESC",
      u,
    );
  if (a === "read") {
    check(Number.isSafeInteger(b.id) && b.id > 0);
    run("DELETE FROM notices WHERE u=? AND id<=?", u, b.id);
    return {};
  }
  if (a === "theme") {
    const theme = str(b.theme, 20);
    check(/^[a-z]+$/.test(theme));
    run("UPDATE users SET theme=? WHERE id=?", theme, u);
    service.notify(u);
    return {};
  }
  if (a === "alarms" || a === "mobile") {
    const alarms = all(
      "SELECT id,title,alarm FROM tasks WHERE done=0 AND alarm>? AND assigned IN (0,?) AND ((p=0 AND u=?) OR p IN (" +
        service.mine +
        "))",
      now,
      u,
      u,
      u,
      u,
    );
    if (a === "mobile")
      return alarms.concat(
        notices().map((n) => ({
          id: -n.id,
          title: n.actor + " → " + n.title,
          alarm: 0,
          notice: true,
        })),
      );
    return alarms;
  }
  if (a === "logout") {
    res.setHeader(
      "Set-Cookie",
      "pair=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict" +
        (secure ? "; Secure" : ""),
    );
    run("DELETE FROM devices WHERE s=?", key);
    run("DELETE FROM sessions WHERE key=?", key);
    service.notify(u);
  } else if (a === "invite") {
    check(u === 1, "Only the first account can invite", 403);
    return { code: invite() };
  } else if (a === "subscribe") {
    if (b.userId !== undefined) check(b.userId === u, "Sign in again", 409);
    check(URL.canParse(b.sub?.endpoint));
    const url = new URL(b.sub.endpoint);
    // web-push needs an uncompressed P-256 key and an auth secret of 16+ bytes.
    const keys = b.sub.keys;
    check(
      typeof keys?.p256dh === "string" &&
        typeof keys.auth === "string" &&
        Buffer.from(keys.p256dh, "base64url").length === 65 &&
        Buffer.from(keys.auth, "base64url").length >= 16,
    );
    if (b.previous !== undefined) {
      check(
        typeof b.previous === "string" &&
          one(
            "SELECT 1 FROM devices WHERE endpoint=? AND s=? AND u=?",
            b.previous,
            key,
            u,
          ),
        "Subscription expired",
        409,
      );
    }
    check(
      url.protocol === "https:" &&
        !url.username &&
        !url.password &&
        ([
          "fcm.googleapis.com",
          "updates.push.services.mozilla.com",
          "web.push.apple.com",
        ].includes(url.host) ||
          // Edge on Windows: wns2-<region>.notify.windows.com
          /^[a-z0-9-]+\.notify\.windows\.com$/.test(url.host)),
    );
    const data = JSON.stringify(b.sub);
    if (
      !one(
        "SELECT 1 FROM devices WHERE s=? AND endpoint=? AND sub=?",
        key,
        url.href,
        data,
      )
    ) {
      run(
        "INSERT OR REPLACE INTO devices VALUES(?,?,?,?)",
        url.href,
        u,
        data,
        key,
      );
    }
    run("DELETE FROM devices WHERE s=? AND endpoint<>?", key, url.href);
  } else if (a === "state") {
    /** @type {State} */
    const state = {
      me,
      pushEnabled: !!one("SELECT 1 FROM devices WHERE s=? AND u=?", key, u),
      notices: notices(),
      projects: projects(),
      sections: all(
        "SELECT * FROM sections WHERE p IN (" + service.mine + ")",
        u,
        u,
      ),
      pub,
      tasks: service.tasks(u),
      history: service.activity(u),
      voice: voice.ready(),
    };
    return state;
  } else if (a === "voice") {
    check(++bucket("voice:" + u).count <= 6, "Try again in a minute", 429);
    const sections = all(
      "SELECT * FROM sections WHERE p IN (" + service.mine + ")",
      u,
      u,
    );
    const known = projects().map((x) => ({
      id: x.id,
      name: x.name,
      sections: sections.filter((s) => s.p === x.id).map((s) => s.name),
      people: x.members.length
        ? [x.creator, ...x.members.map((m) => m.name)]
        : [],
    }));
    const labels = new Set(
      service
        .tasks(u)
        .flatMap((t) => (t.labels || "").split(/\s+/))
        .map((x) => x.replace(/^@+/, ""))
        .filter(Boolean),
    );
    // The inbox under the name the client's parser knows it by.
    const inbox = {
      id: 0,
      name: INBOX[languageOf(b.lang)],
      sections: [],
      people: [],
    };
    known.push(inbox);
    return voice.recognize(b, {
      projects: known.map(({ id, ...x }) => x),
      current: known.find((x) => x.id === b.p),
      labels: [...labels].slice(0, 200),
    });
  } else if (a === "section") {
    project(b.p);
    const name = str(b.name, 80);
    if (b.remove) {
      check(
        !one(
          "SELECT id FROM tasks WHERE p=? AND section=? COLLATE NOCASE",
          b.p,
          name,
        ),
        "Section contains tasks",
      );
      run("DELETE FROM sections WHERE p=? AND name=?", b.p, name);
    } else run("INSERT OR IGNORE INTO sections VALUES(?,?)", b.p, name);
  } else if (a === "project") {
    db.exec("BEGIN IMMEDIATE");
    try {
      if (!b.id) {
        const { lastInsertRowid } = run(
          "INSERT INTO projects(name,owner) VALUES(?,?)",
          str(b.name),
          u,
        );
        const next = b.above ?? b.below;
        // Without a place it comes last, also after projects added later.
        if (next !== undefined || b.parent)
          arrange(
            // A number: the database does not read big integers.
            /** @type {number} */ (lastInsertRowid),
            b.parent ?? project(next).parent,
            b,
          );
        service.notify(u);
      } else {
        const p = project(b.id);
        check(p.owner === u, "Owner only", 403);
        const before = p.members.map((x) => x.id);
        // Left out or null, the members stay as they are. Current Android apps
        // send null next to the "guest" that servers from before members read.
        let names;
        if (b.members != null) {
          check(
            Array.isArray(b.members) &&
              b.members.every((x) => typeof x === "string"),
          );
          names = b.members.filter((x) => x.trim());
        } else if (b.members === undefined && b.guest !== undefined) {
          // Older Android apps send the one partner they show on every save.
          check(typeof b.guest === "string");
          const guest = b.guest.trim().toLowerCase(),
            current = p.members.map((x) => x.name.toLowerCase());
          if (guest ? !current.includes(guest) : current.length) {
            check(
              current.length <= 1,
              "Update the app to change several members",
              409,
            );
            names = guest ? [b.guest] : [];
          }
        }
        if (names) {
          const ids = [
            ...new Set(
              names.map((name) => {
                const user = one(
                  "SELECT id FROM users WHERE name=?",
                  str(name, 32),
                );
                check(
                  user && user.id !== u,
                  "Enter registered usernames of other people",
                );
                return user.id;
              }),
            ),
          ];
          const list = JSON.stringify(ids);
          run(
            "DELETE FROM members WHERE p=? AND u NOT IN (SELECT value FROM json_each(?))",
            p.id,
            list,
          );
          for (const id of ids)
            run("INSERT OR IGNORE INTO members(p,u) VALUES(?,?)", p.id, id);
          run(
            "UPDATE tasks SET assigned=0,v=v+1 WHERE p=? AND assigned NOT IN (0,?) AND assigned NOT IN (SELECT value FROM json_each(?))",
            p.id,
            u,
            list,
          );
          // Those who lost access reload as well.
          service.notify(...ids);
        }
        service.notify(u, ...before);
        run("UPDATE projects SET name=? WHERE id=?", str(b.name), p.id);
        if (b.parent !== undefined && b.parent !== p.parent)
          arrange(p.id, b.parent);
      }
      db.exec("COMMIT");
    } catch (e) {
      db.exec("ROLLBACK");
      throw e;
    }
  } else if (a === "moveProject") {
    // Personal as well, so a shared project can be moved by both.
    const { id } = project(b.id);
    db.exec("BEGIN IMMEDIATE");
    try {
      arrange(id, b.parent, b);
      db.exec("COMMIT");
    } catch (e) {
      db.exec("ROLLBACK");
      throw e;
    }
    service.notify(u);
  } else if (a === "activity") {
    return service.report(u, b);
  } else if (a === "projectActivity") {
    return all(
      "SELECT * FROM history WHERE p=? ORDER BY id DESC LIMIT 150",
      project(b.id).id,
    );
  } else if (a === "favoriteProject") {
    // Personal, so the other members of a shared project are not affected.
    const p = project(b.id);
    if (b.enabled)
      run("INSERT OR IGNORE INTO projectFavorites VALUES(?,?)", u, p.id);
    else run("DELETE FROM projectFavorites WHERE u=? AND p=?", u, p.id);
    service.notify(u);
  } else if (a === "deleteProject") {
    const p = project(b.id);
    check(p.owner === u, "Owner only", 403);
    check(
      !one("SELECT id FROM tasks WHERE p=?", b.id),
      "Move or delete all tasks first, including completed tasks",
    );
    run("DELETE FROM sections WHERE p=?", b.id);
    run("DELETE FROM projects WHERE id=?", b.id);
    service.notify(u, ...p.members.map((x) => x.id));
  } else {
    check(["save", "delete", "toggle"].includes(a));
    if (b.op !== undefined) {
      check(typeof b.op === "string" && /^[a-zA-Z0-9_-]{8,100}$/.test(b.op));
      const previous = one(
        "SELECT result FROM operations WHERE u=? AND op=?",
        u,
        b.op,
      );
      if (previous) return JSON.parse(previous.result);
    }
    // Pushes wait for the commit, so none announces a change that was undone.
    const later = [];
    db.exec("BEGIN IMMEDIATE");
    let result;
    try {
      result = mutate();
      if (b.op)
        run(
          "INSERT INTO operations VALUES(?,?,?,?)",
          u,
          b.op,
          JSON.stringify(result),
          now,
        );
      db.exec("COMMIT");
    } catch (e) {
      db.exec("ROLLBACK");
      throw e;
    }
    for (const send of later) send();
    return result;
    // Every task below this one, on all levels.
    function descendants(id) {
      return all(
        "WITH RECURSIVE tree(id) AS (SELECT id FROM tasks WHERE parent=? UNION SELECT tasks.id FROM tasks JOIN tree ON tasks.parent=tree.id) SELECT tasks.* FROM tasks JOIN tree ON tasks.id=tree.id",
        id,
      );
    }
    function mutate() {
      let t;
      // The subtasks the client means, all of them if it does not say.
      check(b.below === undefined || Array.isArray(b.below));
      const named = b.below && new Set(b.below);
      if (b.id) {
        t = one("SELECT * FROM tasks WHERE id=?", b.id);
        check(t && (t.p ? project(t.p) : t.u === u), "Task unavailable", 403);
        check(
          t.v === b.v,
          "Task changed. Reopen it to see the latest version.",
          409,
        );
      }
      if (a === "delete" && t) {
        const tree = descendants(t.id);
        check(named || !tree.length, "Move or delete subtasks first");
        // Someone may have added one since the question was answered.
        check(
          tree.every((x) => named.has(x.id)),
          "Task changed. Reopen it to see the latest version.",
          409,
        );
        for (const x of [t, ...tree]) {
          service.record(me, x, "delete");
          run("DELETE FROM tasks WHERE id=?", x.id);
        }
        return { id: t.id, v: t.v + 1 };
      }
      const next =
        a === "toggle" && t?.repeat && !t.done && nextOccurrence(t, now);
      // After its last day a repeating task is completed like any other.
      if (next && (!t.until || next.due <= t.until)) {
        run(
          "INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,section,labels,place,parent,done,sent,doneAt,past) SELECT title,notes,p,u,due,alarm,priority,assigned,section,labels,place,parent,1,1,?,1 FROM tasks WHERE id=?",
          now,
          t.id,
        );
        run(
          "UPDATE tasks SET due=?,alarm=?,sent=0,v=v+1 WHERE id=?",
          next.due,
          next.alarm,
          t.id,
        );
        service.record(me, t, "repeat");
        // The subtasks are open again for the next date and move along with
        // it. Those that repeat themselves keep their own rhythm.
        const again = descendants(t.id).filter(
          (x) => !x.past && !x.repeat && (!named || named.has(x.id)),
        );
        const moved = [];
        for (const x of again) {
          // Those still open count as done for the date that is over.
          if (!x.done) service.record(me, x, "complete");
          if (!x.done && !x.due && !x.alarm) continue;
          const { due, alarm } = shifted(x, t.due, next.due);
          moved.push({ id: x.id, due, alarm });
          run(
            "UPDATE tasks SET done=0,doneAt=0,due=?,alarm=?,sent=CASE WHEN alarm=? THEN sent ELSE 0 END,v=v+1 WHERE id=?",
            due,
            alarm,
            alarm,
            x.id,
          );
        }
        return {
          next: next.due,
          nextAlarm: next.alarm,
          id: t.id,
          v: t.v + 1,
          below: moved.map((x) => x.id),
          moved,
        };
      } else if (a === "toggle" && t) {
        // Completing takes the open subtasks along, reopening only named ones.
        const along = descendants(t.id).filter(
          (x) => x.done === t.done && (named ? named.has(x.id) : !t.done),
        );
        for (const x of [t, ...along]) {
          run(
            "UPDATE tasks SET done=1-done,doneAt=?,past=0,v=v+1 WHERE id=?",
            t.done ? 0 : now,
            x.id,
          );
          service.record(me, x, t.done ? "reopen" : "complete");
        }
        return { id: t.id, v: t.v + 1, below: along.map((x) => x.id) };
      } else {
        check(a === "save");
        const p = b.p === 0 ? null : project(b.p);
        check(
          [
            0,
            u,
            ...(p ? [p.owner, ...p.members.map((x) => x.id)] : []),
          ].includes(b.assigned),
        );
        check(
          typeof b.notes === "string" &&
            b.notes.length <= 4000 &&
            [1, 2, 3, 4].includes(b.priority),
        );
        const isDate = (day) =>
          /^\d{4}-\d\d-\d\d$/.test(day) &&
          Number.isFinite(Date.parse(day)) &&
          new Date(day).toISOString().slice(0, 10) === day;
        check(b.due === "" || isDate(b.due), "Invalid date");
        check(
          Number.isSafeInteger(b.alarm) &&
            b.alarm >= 0 &&
            b.alarm < 253402300800000,
        );
        const repeat = b.repeat ?? t?.repeat ?? "";
        check(
          typeof repeat === "string" &&
            repeat.length <= 200 &&
            validRule.test(repeat),
        );
        const until = repeat ? (b.until ?? t?.until ?? "") : "";
        check(until === "" || isDate(until), "Invalid date");
        const zone = b.zone ?? t?.zone ?? "UTC";
        check(typeof zone === "string" && zone.length <= 80);
        if (repeat) {
          check(b.due, "Choose a due date for repetition");
          try {
            new Intl.DateTimeFormat("en", { timeZone: zone });
          } catch {
            check(false, "Invalid time zone");
          }
        }
        const anchor =
          t?.repeat === repeat && t.due === b.due
            ? t.anchor
            : Math.max(
                Number(b.due.slice(-2)),
                // A copy made in February still belongs on the 31st.
                !t && Number.isInteger(b.anchor) && b.anchor <= 31
                  ? b.anchor
                  : 0,
              );
        const interval = Number(b.interval ?? t?.interval ?? 1),
          fromDone = (b.fromDone ?? t?.fromDone) ? 1 : 0;
        check(Number.isInteger(interval) && interval >= 1 && interval <= 365);
        const parent = b.parent ?? t?.parent ?? 0;
        check(Number.isSafeInteger(parent) && parent >= 0);
        let section = b.section ?? t?.section ?? "";
        let labels = b.labels ?? t?.labels ?? "";
        check(typeof section === "string" && typeof labels === "string");
        section = section.trim();
        labels = labels.trim();
        check(section.length <= 80 && labels.length <= 500);
        const place = checkPlace(b.place ?? t?.place);
        if (t && t.p !== b.p)
          check(
            !one("SELECT id FROM tasks WHERE parent=?", t.id),
            "Move or delete subtasks first",
          );
        let ancestor = parent;
        while (ancestor) {
          const row = one("SELECT * FROM tasks WHERE id=?", ancestor);
          check(
            row && row.p === b.p && (p || row.u === u) && ancestor !== t?.id,
            "Invalid parent task",
          );
          if (ancestor === parent) section = row.section;
          ancestor = row.parent;
        }
        if (!p) section = "";
        if (section) {
          run("INSERT OR IGNORE INTO sections VALUES(?,?)", b.p, section);
          section = one(
            "SELECT name FROM sections WHERE p=? AND name=?",
            b.p,
            section,
          ).name;
        }
        const args = [
          str(b.title, 300),
          b.notes,
          b.p,
          u,
          b.due,
          b.alarm,
          b.priority,
          b.assigned,
          repeat,
          zone,
          anchor,
          interval,
          fromDone,
          until,
          parent,
          section,
          labels,
          place,
        ];
        if (t)
          run(
            "UPDATE tasks SET title=?,notes=?,p=?,u=?,due=?,alarm=?,priority=?,assigned=?,repeat=?,zone=?,anchor=?,interval=?,fromDone=?,until=?,parent=?,section=?,labels=?,place=?,sent=CASE WHEN alarm=? THEN sent ELSE 0 END,v=v+1 WHERE id=?",
            ...args,
            b.alarm,
            t.id,
          );
        else
          run(
            "INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,repeat,zone,anchor,interval,fromDone,until,parent,section,labels,place) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            ...args,
          );
        const taskId = t?.id ?? one("SELECT last_insert_rowid() AS id").id;
        if (t?.assigned !== b.assigned) {
          run("DELETE FROM notices WHERE task=?", taskId);
          if (b.assigned && b.assigned !== u && !t?.done) {
            run(
              "INSERT INTO notices(task,u,actor) VALUES(?,?,?)",
              taskId,
              b.assigned,
              me.name,
            );
            later.push(() =>
              sendPush([b.assigned], {
                title: args[0],
                id: "assigned-" + taskId,
                task: taskId,
                actor: me.name,
                project: p.name,
              }),
            );
          }
        }
        if (t && section !== t.section)
          run(
            "WITH RECURSIVE tree(id) AS (SELECT id FROM tasks WHERE parent=? UNION SELECT tasks.id FROM tasks JOIN tree ON tasks.parent=tree.id) UPDATE tasks SET section=?,v=v+1 WHERE id IN (SELECT id FROM tree)",
            t.id,
            section,
          );
        if (t && t.p !== b.p) {
          run("DELETE FROM positions WHERE task=?", t.id);
          service.notify(...service.people(t.p));
        }
        const updated = one("SELECT * FROM tasks WHERE id=?", taskId);
        service.record(me, updated, t ? "edit" : "create");
        return { id: taskId, v: updated.v };
      }
    }
  }
  return {};
}
const files = {
  "/": ["public/index.html", "text/html"],
  "/todoist.js": ["public/todoist.js", "text/javascript"],
  "/voice.js": ["public/voice.js", "text/javascript"],
  "/input.js": ["public/input.js", "text/javascript"],
  "/keys.js": ["public/keys.js", "text/javascript"],
  "/menu.js": ["public/menu.js", "text/javascript"],
  "/when.js": ["public/when.js", "text/javascript"],
  "/repeat.js": ["public/repeat.js", "text/javascript"],
  "/language.js": ["public/language.js", "text/javascript"],
  "/lang/de.js": ["public/lang/de.js", "text/javascript"],
  "/lang/fr.js": ["public/lang/fr.js", "text/javascript"],
  "/lang/es.js": ["public/lang/es.js", "text/javascript"],
  "/lang/it.js": ["public/lang/it.js", "text/javascript"],
  "/lang/nl.js": ["public/lang/nl.js", "text/javascript"],
  "/push.js": ["public/push.js", "text/javascript"],
  "/offline.js": ["public/offline.js", "text/javascript"],
  "/extras.js": ["public/extras.js", "text/javascript"],
  "/motion.js": ["public/motion.js", "text/javascript"],
  "/fonts/outfit.5.3.1.woff2": ["public/fonts/outfit.woff2", "font/woff2"],
  "/fonts/geist.1.8.woff2": ["public/fonts/geist.woff2", "font/woff2"],
  "/fonts/overused.0.6.woff2": ["public/fonts/overused.woff2", "font/woff2"],
  "/fonts/haskoy.2.1.woff2": ["public/fonts/haskoy.woff2", "font/woff2"],
  "/fonts/instrument.1.0.woff2": [
    "public/fonts/instrument.woff2",
    "font/woff2",
  ],
  "/fonts/uncut.1.304.woff2": ["public/fonts/uncut.woff2", "font/woff2"],
  "/fonts/inclusive.2.004.woff2": [
    "public/fonts/inclusive.woff2",
    "font/woff2",
  ],
  "/fonts/OFL.txt": ["public/fonts/OFL.txt", "text/plain"],
  "/theme.js": ["public/theme.js", "text/javascript"],
  "/themes.css": ["public/themes.css", "text/css"],
  "/extras.css": ["public/extras.css", "text/css"],
  "/compose.css": ["public/compose.css", "text/css"],
  "/keys.css": ["public/keys.css", "text/css"],
  "/menu.css": ["public/menu.css", "text/css"],
  "/when.css": ["public/when.css", "text/css"],
  "/voice.css": ["public/voice.css", "text/css"],
  "/app.js": ["public/app.js", "text/javascript"],
  "/manifest.webmanifest": [
    "public/manifest.webmanifest",
    "application/manifest+json",
  ],
  "/icon.svg": ["public/icon.svg", "image/svg+xml"],
  "/style.css": ["public/style.css", "text/css"],
  "/sw.js": ["public/sw.js", "text/javascript"],
  "/icons.1.91.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.2.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.3.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.5.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.6.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.7.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.8.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons.1.9.0.js": ["public/icons.min.js", "text/javascript"],
  "/icons-license.txt": ["public/icons-license.txt", "text/plain"],
};
let warned = false;
// The compressed files, each with the version it was made from.
const packed = new Map();
function gzip(file, etag, body) {
  if (packed.get(file)?.etag !== etag)
    packed.set(file, { etag, body: gzipSync(body) });
  return packed.get(file).body;
}
const server = createServer(async (req, res) => {
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "no-referrer");
  if (secure) res.setHeader("Strict-Transport-Security", "max-age=31536000");

  res.setHeader("Cache-Control", "no-store");
  res.setHeader(
    "Content-Security-Policy",
    "default-src 'self'; frame-ancestors 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'self'",
  );
  try {
    if (req.method === "GET" && Object.hasOwn(files, req.url)) {
      const [file, type] = files[req.url],
        font = type === "font/woff2",
        body = readFileSync(file),
        etag = `W/"${hash(body).slice(0, 32)}"`;
      // The browser keeps the other files too, but asks each time if they changed.
      res.setHeader(
        "Cache-Control",
        font || req.url.startsWith("/icons.")
          ? "public,max-age=31536000,immutable"
          : "no-cache",
      );
      res.setHeader("ETag", etag);
      res.setHeader("Vary", "Accept-Encoding");
      if (req.headers["if-none-match"]?.includes(etag)) {
        res.removeHeader("Content-Type");
        res.statusCode = 304;
        return res.end();
      }
      res.setHeader("Content-Type", type + "; charset=utf-8");
      // Fonts are compressed already.
      if (font || !/\bgzip\b/.test(req.headers["accept-encoding"] || ""))
        return res.end(body);
      res.setHeader("Content-Encoding", "gzip");
      return res.end(gzip(file, etag, body));
    }
    check(req.url === "/api", "Not found", 404);
    check(req.method === "POST" && req.headers["x-pairlist"] === "1");
    const key = hash(
      req.headers.cookie?.match(/(?:^|; )pair=([a-f0-9]+)/)?.[1] || "",
    );
    // Only a signed-in session may send a large upload body.
    const upload =
      req.headers["x-attachment"] === "1" &&
      one("SELECT 1 FROM sessions WHERE key=? AND expires>?", key, Date.now());
    let body = "";
    req.setEncoding("utf8");
    for await (const part of req) {
      body += part;
      check(body.length < (upload ? 7010000 : 32000));
    }
    res.setHeader("Content-Type", "application/json");
    const forwarded = String(req.headers["x-forwarded-for"] || "")
      .split(",")
      .at(-1)
      .trim();
    // Otherwise every visitor shares the proxy's address and its sign-in limit.
    if (env.TRUST_PROXY === "1" && !isIP(forwarded) && !warned) {
      warned = true;
      console.warn(JSON.stringify({ event: "proxy_without_x_forwarded_for" }));
    }
    const ip = network(
      env.TRUST_PROXY === "1" && isIP(forwarded)
        ? forwarded
        : req.socket.remoteAddress,
    );
    const payload = JSON.parse(body);
    check(
      typeof payload === "object" &&
        payload !== null &&
        !Array.isArray(payload) &&
        (body.length < 32000 ||
          ["upload", "voice", "todoistPreview", "todoistImport"].includes(
            payload.action,
          )),
    );
    res.end(JSON.stringify(await api(payload, key, res, ip)));
  } catch (e) {
    // Unexpected failures (busy database, I/O) are temporary: clients retry 5xx.
    const status = e.status || (e instanceof SyntaxError ? 400 : 500);
    if (status === 500) console.error(e);
    res.statusCode = status;
    res.end(JSON.stringify({ error: e.status ? e.message : "Request failed" }));
  }
});
server.on("error", (e) =>
  fail(
    (server.listening
      ? "server error: "
      : `cannot listen on ${host}:${port}: `) + e.message,
  ),
);
server.listen(port, host, () =>
  process.send?.({
    port: /** @type {import("node:net").AddressInfo} */ (server.address()).port,
  }),
);
// On SIGTERM (docker stop) and SIGINT: stop accepting, answer waiting long
// polls, let running requests finish, then close the database cleanly.
let stopping = false;
function stop(signal) {
  if (stopping) return;
  stopping = true;
  console.log(JSON.stringify({ event: "shutdown", signal }));
  clearInterval(alarms);
  server.close(() => {
    try {
      db.close();
    } catch (e) {
      console.error(e);
    }
    process.exit(0);
  });
  service.release();
  server.closeIdleConnections();
  // Answered keep-alive connections go once they are idle, the rest after 5 s.
  const idle = setInterval(() => server.closeIdleConnections(), 100).unref();
  setTimeout(() => {
    clearInterval(idle);
    server.closeAllConnections();
  }, 5000).unref();
}
process.once("SIGTERM", stop);
process.once("SIGINT", stop);
const alarms = setInterval(() => {
  try {
    for (const t of all(
      "SELECT * FROM tasks WHERE done=0 AND sent=0 AND alarm>0 AND alarm<=?",
      Date.now(),
    )) {
      const users = t.assigned
        ? [t.assigned]
        : t.p
          ? service.people(t.p)
          : [t.u];
      // Read recipients first: if that fails, the next tick retries the alarm.
      sendPush(users, {
        title: t.title,
        id: t.id,
        task: t.id,
        due: t.due,
        alarm: t.alarm,
      });
      run("UPDATE tasks SET sent=1 WHERE id=?", t.id);
    }
  } catch (e) {
    // A busy database must not crash the server; the next tick retries.
    console.error(e);
  }
}, 10000);
