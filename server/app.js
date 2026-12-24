import { todoist } from "./todoist.js";
import { setup } from "./service.js";
import { INBOX, languageOf, voiceSetup } from "./voice.js";
import { RELEASE, setup as updateSetup } from "./updates.js";
import { promisify } from "node:util";
import { nextOccurrence, shifted } from "./recurrence.js";
import { validRule } from "../public/input.js";
import { randomBytes, createHash, scrypt, timingSafeEqual } from "node:crypto";
import { Buffer } from "node:buffer";
import { generateKeys, sendPush as sendWebPush } from "./push.js";
import { baseHeaders, notFound } from "./files.js";

// What the Android app can rely on. It goes up together with PROTOCOL in Version.kt when the app starts to need something
// new from the server; the app does not offer an update that needs more than its server has.
const PROTOCOL = 1;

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

// One IPv6 subscriber usually gets a whole /64, so that is what is counted.
/** @param {string} ip */
export function network(ip) {
  if (!ip?.includes(":")) return ip;
  const [address, zone, extra] = ip.split("%");
  if (
    !/^[0-9a-f:.]+$/i.test(address) ||
    !URL.canParse(`http://[${address}]/`) ||
    extra !== undefined ||
    (zone !== undefined && !/^[0-9a-z.:-]+$/i.test(zone))
  )
    return ip;
  const mapped = /^::ffff:(\d+\.\d+\.\d+\.\d+)$/i.exec(ip);
  if (mapped) return mapped[1];
  const [head, tail] = address.split("::"),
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

/**
 * @param {Db} db
 * @param {AppConfig} config
 * @returns {Promise<App>}
 */
export async function createApp(
  db,
  { secure, contact, setupPassword = "", updateUrl = "", cloudflare = false },
) {
  const cost = 17;
  const { run, one, all, transaction } = db;
  const token = () => randomBytes(24).toString("hex"),
    hash = (s) => createHash("sha256").update(s).digest("hex");
  // Until the first account exists, the setup password (ADMIN_TOKEN on
  // Cloudflare) works as its invitation, so it can be created in the browser.
  const setupOpen = () =>
    !!setupPassword && !one("SELECT 1 FROM users LIMIT 1");
  // All migrations in one transaction: an upgrade that stops halfway leaves the
  // database as it was, and a second process (such as `invite`) waits for it.
  const { service, voice, updates } = db.transaction(() => {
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
    // Tasks created before this column existed get their creator from the history.
    const uncredited = !one(
      "SELECT name FROM pragma_table_info('tasks') WHERE name='creator'",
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
      // What a shared link leads to: {url,by,text,date} as JSON
      card: "TEXT DEFAULT ''",
      // When the task was completed, 0 while it is open or if unknown
      doneAt: "INTEGER DEFAULT 0",
      // 1 for the copy that a repeating task leaves behind for each finished date
      past: "INTEGER DEFAULT 0",
      // Who created the task; `u` is whoever saved it last. 0 if unknown.
      creator: "INTEGER DEFAULT 0",
    })) {
      if (
        !one(
          "SELECT name FROM pragma_table_info(?) WHERE name=?",
          "tasks",
          field,
        )
      )
        db.exec("ALTER TABLE tasks ADD COLUMN " + field + " " + type);
    }
    // On Cloudflare the next reminder is looked up after every request, and
    // each row read counts towards the daily limit.
    db.exec(
      "CREATE INDEX IF NOT EXISTS pending_alarms ON tasks(alarm) WHERE done=0 AND sent=0 AND alarm>0",
    );
    db.exec(
      "CREATE TABLE IF NOT EXISTS sections(p INTEGER,name TEXT COLLATE NOCASE,UNIQUE(p,name))",
    );
    // A notice tells someone that another person assigned them a task or
    // completed one they created or were assigned.
    db.exec(
      "CREATE TABLE IF NOT EXISTS notices(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER,u INTEGER,actor TEXT,kind TEXT DEFAULT 'assigned',UNIQUE(task,u,kind))",
    );
    // It used to know only assignments, one per task.
    if (
      !one("SELECT name FROM pragma_table_info('notices') WHERE name='kind'")
    ) {
      // Renaming checks the triggers, and this one names the old table.
      db.exec(`DROP TRIGGER IF EXISTS remove_notice;
CREATE TABLE notices_new(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER,u INTEGER,actor TEXT,kind TEXT DEFAULT 'assigned',UNIQUE(task,u,kind));
INSERT INTO notices_new(id,task,u,actor) SELECT id,task,u,actor FROM notices;
-- A placeholder carries the highest id ever used over, so no id comes back.
INSERT INTO notices_new(id) SELECT seq FROM sqlite_sequence WHERE name='notices' AND seq>(SELECT coalesce(max(id),0) FROM notices_new);
DELETE FROM notices_new WHERE task IS NULL;
DROP TABLE notices;
ALTER TABLE notices_new RENAME TO notices;`);
    }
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
        !one(
          "SELECT name FROM pragma_table_info('projects') WHERE name=?",
          column,
        )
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
    const service = setup({ db, run, one, all, transaction, check, str });
    const voice = voiceSetup({ db, run, all, check });
    const updates = updateSetup(db, updateUrl);
    if (undated)
      run(
        "UPDATE tasks SET doneAt=COALESCE((SELECT max(created) FROM history WHERE task=tasks.id AND action='complete'),0) WHERE done=1",
      );
    if (uncredited)
      run(
        "UPDATE tasks SET creator=COALESCE((SELECT u FROM history WHERE task=tasks.id AND action='create' ORDER BY id LIMIT 1),0)",
      );
    // Such a copy stands next to its repeating task. Unlike any other task the
    // history knows neither its creation nor its completion.
    if (unmarked)
      run(
        `UPDATE tasks SET past=1 WHERE done=1 AND repeat=''
 AND EXISTS (SELECT 1 FROM tasks o WHERE o.repeat<>'' AND o.id<tasks.id AND o.title=tasks.title AND o.p=tasks.p AND o.parent=tasks.parent)
 AND NOT EXISTS (SELECT 1 FROM history WHERE task=tasks.id AND action IN ('create','complete'))`,
      );
    return { service, voice, updates };
  });
  if (!one("SELECT * FROM keys")) {
    const keys = await generateKeys();
    run(
      "INSERT INTO keys SELECT ?,? WHERE NOT EXISTS (SELECT 1 FROM keys)",
      keys.publicKey,
      keys.privateKey,
    );
  }
  /** @type {{ pub: string, priv: string }} */
  const { pub: publicKey, priv: privateKey } = one("SELECT * FROM keys");
  /** @type {{ value: string } | undefined} */
  const savedContact = contact
    ? undefined
    : one("SELECT value FROM settings WHERE key='contact'");
  const vapid = {
    publicKey,
    privateKey,
    subject: contact || savedContact?.value || "",
  };
  function sendPush(users, payload) {
    /** @type {{ endpoint: string, sub: string }[]} */
    const devices = all(
      "SELECT endpoint,sub FROM devices JOIN sessions ON s=key WHERE expires>? AND devices.u IN (SELECT value FROM json_each(?))",
      Date.now(),
      JSON.stringify(users.filter(Boolean)),
    );
    return devices.map((d) => {
      let sent;
      try {
        // A push service that does not answer must not hold sockets forever.
        sent = sendWebPush(JSON.parse(d.sub), JSON.stringify(payload), vapid, {
          ttl: 3600,
          timeout: 10000,
        });
      } catch (e) {
        sent = Promise.reject(e);
      }
      return sent.catch((e) => {
        console.warn(
          JSON.stringify({ event: "push_error", status: e.statusCode || 0 }),
        );
        try {
          if ([404, 410].includes(e.statusCode))
            run("DELETE FROM devices WHERE endpoint=?", d.endpoint);
        } catch (error) {
          // An unhandled rejection would stop the server.
          console.error(error);
        }
      });
    });
  }
  function invite() {
    const code = token();
    run("INSERT INTO invites VALUES(?,?)", hash(code), Date.now() + 86400000);
    return code;
  }
  /** @param {string} name */
  function recover(name) {
    /** @type {{ id: number }} */
    const user = one("SELECT id FROM users WHERE name=?", str(name, 32));
    check(user, "User unavailable");
    const code = token();
    run(
      "INSERT OR REPLACE INTO recoveries VALUES(?,?,?)",
      user.id,
      hash(code),
      Date.now() + 900000,
    );
    return code;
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
  /** @param {unknown} json */
  function checkCard(json) {
    if (!json) return "";
    let card;
    try {
      card = JSON.parse(str(json, 5000));
    } catch {
      check(false);
    }
    const { url, by, text, date } = card ?? {};
    check(
      [url, by, text, date].every((x) => typeof x === "string") &&
        // It becomes a link, so nothing but a web address may pass.
        /^https?:\/\/[^\s/]\S*$/i.test(url) &&
        url.length <= 2000 &&
        by.length <= 120 &&
        text.length <= 1000,
    );
    check(date === "" || isDate(date), "Invalid date");
    return JSON.stringify({ url, by, text, date });
  }
  function isDate(day) {
    return (
      /^\d{4}-\d\d-\d\d$/.test(day) &&
      Number.isFinite(Date.parse(day)) &&
      new Date(day).toISOString().slice(0, 10) === day
    );
  }
  function str(s, max = 100) {
    check(typeof s === "string" && s.trim() && s.length <= max);
    return s.trim();
  }
  const limits = new Map();
  // Every minute, since each source and name tried adds an entry.
  /** @param {number} now */
  function prune(now) {
    for (const [key, value] of limits)
      if (value.until <= now) limits.delete(key);
  }
  let pruneAt = Date.now() + 60000;
  function cleanup(now) {
    run("DELETE FROM recoveries WHERE expires<=?", now);
    run("DELETE FROM todoistUndo WHERE expires<=?", now);
    run("DELETE FROM history WHERE created<?", now - 180 * 86400000);
    run("DELETE FROM operations WHERE created<?", now - 90 * 86400000);
    run("DELETE FROM sessions WHERE expires<=?", now);
    run("DELETE FROM invites WHERE expires<=?", now);
    run("DELETE FROM devices WHERE s NOT IN (SELECT key FROM sessions)");
    run(
      "DELETE FROM notices WHERE NOT EXISTS (SELECT 1 FROM tasks WHERE tasks.id=notices.task AND (notices.kind='done' AND tasks.done=1 OR notices.kind='assigned' AND tasks.assigned=notices.u))",
    );
  }
  cleanup(Date.now());
  let cleanupAt = Date.now() + 3600000;
  function bucket(key) {
    let b = limits.get(key);
    if (!b || b.until <= Date.now()) {
      b = { count: 0, until: Date.now() + 60000 };
      limits.set(key, b);
    }
    return b;
  }
  /** @type {App["allow"]} */
  function allow(key, max) {
    return ++bucket(key).count <= max;
  }
  let hashing = 0;
  /** @param {{ ip: string, signal: AbortSignal, cookies: string[] }} context */
  async function api(b, key, context) {
    const { ip, signal, cookies } = context;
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
      // Compared as typed: the setup password is not trimmed or length-limited.
      const first =
        register &&
        setupOpen() &&
        typeof b.code === "string" &&
        timingSafeEqual(
          Buffer.from(hash(b.code), "hex"),
          Buffer.from(hash(setupPassword), "hex"),
        );
      const code = register && !first ? hash(str(b.code)) : null;
      if (register && !first)
        check(
          one("SELECT key FROM invites WHERE key=? AND expires>?", code, now),
          setupOpen()
            ? "Incorrect setup password"
            : "Invalid or expired invitation",
        );
      /** @type {{ id: number, salt?: string, pw?: Uint8Array, logN?: number }} */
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
          db.transaction(() => {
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
          });
          service.notify(user.id);
        } else if (register) {
          // Recheck the invitation and username after yielding to the hash worker.
          db.transaction(() => {
            check(
              first
                ? setupOpen()
                : run(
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
          });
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
            one(
              "SELECT id FROM users WHERE id=? AND salt=?",
              user.id,
              user.salt,
            ),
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
      cookies.push(
        "pair=" +
          cookie +
          "; HttpOnly; SameSite=Strict; Path=/; Max-Age=7776000" +
          (secure ? "; Secure" : ""),
      );
      return {};
    }
    /** @type {Me} */
    const me = one(
      "SELECT id,name,theme FROM users JOIN sessions ON users.id=u WHERE key=? AND expires>?",
      key,
      now,
    );
    if (!me)
      throw Object.assign(new Error("Sign in again"), {
        status: 401,
        setup: setupOpen(),
      });
    const u = me.id;
    if (b.accountId !== undefined)
      check(b.accountId === u, "Sign in again", 409);
    if (["todoistPreview", "todoistImport", "todoistUndo"].includes(a)) {
      check(++bucket("todoist:" + u).count <= 20, "Try again in a minute", 429);
      return todoist(
        { one, all, run, transaction, check, str, service },
        me,
        b,
      );
    }
    if (a === "voiceSettings") return voice.settings(u, b);
    if (a === "wait") return service.wait(u, b.cursor, signal);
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
      /** @type {{ salt: string, pw: Uint8Array, logN: number }} */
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
      /** @type {(Member & { p: number })[]} */
      const projectMembers = all(
        "SELECT m.p,m.u id,x.name FROM members m JOIN users x ON x.id=m.u WHERE m.p IN (" +
          service.mine +
          ") ORDER BY m.rowid",
        u,
        u,
      );
      const members = Map.groupBy(projectMembers, (m) => m.p);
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
        run(
          "INSERT OR REPLACE INTO projectParents VALUES(?,?,?)",
          u,
          id,
          parent,
        );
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
    /** @returns {Notice[]} */
    const notices = () =>
      all(
        "SELECT n.id,n.task,n.actor,n.kind,t.title FROM notices n JOIN tasks t ON n.task=t.id JOIN projects p ON t.p=p.id WHERE n.u=? AND (n.kind='done' AND t.done=1 OR n.kind='assigned' AND t.assigned=n.u AND t.done=0) AND (p.owner=n.u OR EXISTS(SELECT 1 FROM members m WHERE m.p=p.id AND m.u=n.u)) ORDER BY n.id DESC",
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
      /** @type {{ id: number, title: string, alarm: number }[]} */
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
      cookies.push(
        "pair=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict" +
          (secure ? "; Secure" : ""),
      );
      run("DELETE FROM devices WHERE s=?", key);
      run("DELETE FROM sessions WHERE key=?", key);
      service.notify(u);
    } else if (a === "invite") {
      check(u === 1, "Only the first account can invite", 403);
      return { code: invite() };
    } else if (a === "updates") {
      // Who runs the server can update it. For the others there is nothing to do.
      check(u === 1, "Only the first account can update the server", 403);
      return { notes: await updates(now), cloudflare };
    } else if (a === "subscribe") {
      if (b.userId !== undefined) check(b.userId === u, "Sign in again", 409);
      check(URL.canParse(b.sub?.endpoint));
      const url = new URL(b.sub.endpoint);
      // Push encryption uses an uncompressed P-256 key and an auth secret.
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
        pub: publicKey,
        tasks: service.tasks(u),
        history: service.activity(u),
        voice: voice.ready(),
        cards: true,
        protocol: PROTOCOL,
        release: RELEASE,
      };
      return state;
    } else if (a === "voice") {
      check(++bucket("voice:" + u).count <= 6, "Try again in a minute", 429);
      /** @type {Section[]} */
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
      db.transaction(() => {
        if (!b.id) {
          const { lastInsertRowid } = run(
            "INSERT INTO projects(name,owner) VALUES(?,?)",
            str(b.name),
            u,
          );
          const next = b.above ?? b.below;
          // Without a place it comes last, also after projects added later.
          if (next !== undefined || b.parent)
            arrange(lastInsertRowid, b.parent ?? project(next).parent, b);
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
                  /** @type {{ id: number }} */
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
      });
    } else if (a === "moveProject") {
      // Personal as well, so a shared project can be moved by both.
      const { id } = project(b.id);
      db.transaction(() => {
        arrange(id, b.parent, b);
      });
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
        /** @type {{ result: string }} */
        const previous = one(
          "SELECT result FROM operations WHERE u=? AND op=?",
          u,
          b.op,
        );
        if (previous) return JSON.parse(previous.result);
      }
      // Pushes wait for the commit, so none announces a change that was undone.
      const later = [];
      const result = db.transaction(() => {
        const result = mutate();
        if (b.op)
          run(
            "INSERT INTO operations VALUES(?,?,?,?)",
            u,
            b.op,
            JSON.stringify(result),
            now,
          );
        return result;
      });
      for (const send of later) send();
      return result;
      // Tells whoever created the task or has it assigned that someone else
      // completed it. `id` is the completed task, for a repeating one its copy.
      /** @param {Task} task @param {number} id */
      function completed(task, id) {
        if (!task.p) return;
        const p = project(task.p);
        const people = [p.owner, ...p.members.map((x) => x.id)];
        const creator = task.creator || task.u;
        const users = [...new Set([creator, task.assigned])].filter(
          (x) => x !== u && people.includes(x),
        );
        for (const x of users)
          run(
            "INSERT OR REPLACE INTO notices(task,u,actor,kind) VALUES(?,?,?,'done')",
            id,
            x,
            me.name,
          );
        if (users.length)
          later.push(() =>
            sendPush(users, {
              title: task.title,
              id: "done-" + id,
              task: id,
              actor: me.name,
              project: p.name,
              kind: "done",
            }),
          );
      }
      // Every task below this one, on all levels.
      /** @returns {Task[]} */
      function descendants(id) {
        return all(
          "WITH RECURSIVE tree(id) AS (SELECT id FROM tasks WHERE parent=? UNION SELECT tasks.id FROM tasks JOIN tree ON tasks.parent=tree.id) SELECT tasks.* FROM tasks JOIN tree ON tasks.id=tree.id",
          id,
        );
      }
      function mutate() {
        /** @type {Task | undefined} */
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
          const copy = run(
            "INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,section,labels,place,card,parent,creator,done,sent,doneAt,past) SELECT title,notes,p,u,due,alarm,priority,assigned,section,labels,place,card,parent,creator,1,1,?,1 FROM tasks WHERE id=?",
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
          completed(t, copy.lastInsertRowid);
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
            if (t.done)
              run("DELETE FROM notices WHERE task=? AND kind='done'", x.id);
          }
          if (!t.done) for (const x of [t, ...along]) completed(x, x.id);
          return { id: t.id, v: t.v + 1, below: along.map((x) => x.id) };
        } else {
          check(a === "save");
          const p = b.p === 0 ? null : project(b.p);
          const assignable = [
            0,
            u,
            ...(p ? [p.owner, ...p.members.map((x) => x.id)] : []),
          ];
          check(assignable.includes(b.assigned));
          check(
            typeof b.notes === "string" &&
              b.notes.length <= 4000 &&
              [1, 2, 3, 4].includes(b.priority),
          );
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
          const card = checkCard(b.card ?? t?.card);
          let ancestor = parent;
          while (ancestor) {
            /** @type {Task} */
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
            /** @type {{ name: string }} */
            const row = one(
              "SELECT name FROM sections WHERE p=? AND name=?",
              b.p,
              section,
            );
            section = row.name;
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
            card,
          ];
          let taskId = t?.id;
          if (t)
            run(
              "UPDATE tasks SET title=?,notes=?,p=?,u=?,due=?,alarm=?,priority=?,assigned=?,repeat=?,zone=?,anchor=?,interval=?,fromDone=?,until=?,parent=?,section=?,labels=?,place=?,card=?,sent=CASE WHEN alarm=? THEN sent ELSE 0 END,v=v+1 WHERE id=?",
              ...args,
              b.alarm,
              t.id,
            );
          else
            taskId = run(
              "INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,repeat,zone,anchor,interval,fromDone,until,parent,section,labels,place,card,creator) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              ...args,
              u,
            ).lastInsertRowid;
          if (t?.assigned !== b.assigned) {
            run("DELETE FROM notices WHERE task=? AND kind='assigned'", taskId);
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
          const tree =
            "WITH RECURSIVE tree(id) AS (SELECT id FROM tasks WHERE parent=? UNION SELECT tasks.id FROM tasks JOIN tree ON tasks.parent=tree.id)";
          if (t && t.p !== b.p) {
            // Subtasks go along. Only people of the new project stay assigned.
            run(
              `${tree} UPDATE tasks SET p=?,u=?,section=?,assigned=CASE WHEN assigned IN (SELECT value FROM json_each(?)) THEN assigned ELSE 0 END,v=v+1 WHERE id IN (SELECT id FROM tree)`,
              t.id,
              b.p,
              u,
              section,
              JSON.stringify(assignable),
            );
            run(
              `${tree} DELETE FROM notices WHERE kind='assigned' AND task IN (SELECT id FROM tasks WHERE assigned=0 AND id IN (SELECT id FROM tree))`,
              t.id,
            );
            run("DELETE FROM positions WHERE task=?", t.id);
            service.notify(...service.people(t.p));
          } else if (t && section !== t.section)
            run(
              `${tree} UPDATE tasks SET section=?,v=v+1 WHERE id IN (SELECT id FROM tree)`,
              t.id,
              section,
            );
          /** @type {Task} */
          const updated = one("SELECT * FROM tasks WHERE id=?", taskId);
          service.record(me, updated, t ? "edit" : "create");
          return { id: taskId, v: updated.v };
        }
      }
    }
    return {};
  }
  /** @type {App["handle"]} */
  async function handle(request, ip) {
    // Pruned here as well, so no wake-up is needed just for this.
    const now = Date.now();
    if (now >= pruneAt) {
      pruneAt = now + 60000;
      prune(now);
    }
    const url = new URL(request.url);
    if (url.href !== url.origin + "/api") return notFound(secure);
    const headers = new Headers(baseHeaders(secure));
    const cookies = [];
    let status = 200;
    let result;
    try {
      check(
        request.method === "POST" && request.headers.get("x-pairlist") === "1",
      );
      // Without a configured contact, the first HTTPS origin the app is used on
      // becomes the push contact and stays, so other hostnames do not flip it.
      if (!contact && !vapid.subject && url.protocol === "https:") {
        run("INSERT OR REPLACE INTO settings VALUES('contact',?)", url.origin);
        vapid.subject = url.origin;
      }
      const key = hash(
        request.headers.get("cookie")?.match(/(?:^|; )pair=([a-f0-9]+)/)?.[1] ||
          "",
      );
      // Only a signed-in session may send a large upload body.
      const upload =
        request.headers.get("x-attachment") === "1" &&
        one(
          "SELECT 1 FROM sessions WHERE key=? AND expires>?",
          key,
          Date.now(),
        );
      let body = "";
      if (request.body) {
        // Preserve a leading BOM, as the Node UTF-8 stream decoder did.
        const decoder = new TextDecoder("utf-8", { ignoreBOM: true });
        const limit = upload ? 7010000 : 32000;
        const reader = request.body.getReader();
        try {
          for (;;) {
            const { value, done } = await reader.read();
            if (done) break;
            body += decoder.decode(value, { stream: true });
            check(body.length < limit);
          }
          body += decoder.decode();
          check(body.length < limit);
        } finally {
          reader.releaseLock();
        }
      }
      headers.set("Content-Type", "application/json");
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
      result = JSON.stringify(
        await api(payload, key, {
          ip: network(ip),
          signal: request.signal,
          cookies,
        }),
      );
    } catch (e) {
      // Unexpected failures (busy database, I/O) are temporary: clients retry 5xx.
      status = e.status || (e instanceof SyntaxError ? 400 : 500);
      // A client that hangs up while it sends is no failure of the server.
      if (status === 500 && !request.signal.aborted) console.error(e);
      result = JSON.stringify({
        error: e.status ? e.message : "Request failed",
        // Tells the app to show the setup page instead of the sign-in.
        ...(e.setup && { setup: true }),
      });
    }
    for (const cookie of cookies) headers.append("Set-Cookie", cookie);
    return new Response(result, { status, headers });
  }
  /** @param {number} now @param {Promise<void>[]} pending */
  function alarms(now, pending) {
    try {
      /** @type {Task[]} */
      const due = all(
        "SELECT * FROM tasks WHERE done=0 AND sent=0 AND alarm>0 AND alarm<=?",
        now,
      );
      for (const t of due) {
        const users = t.assigned
          ? [t.assigned]
          : t.p
            ? service.people(t.p)
            : [t.u];
        // Read recipients first: if that fails, the next tick retries the alarm.
        const pushes = sendPush(users, {
          title: t.title,
          id: t.id,
          task: t.id,
          due: t.due,
          alarm: t.alarm,
        });
        for (const sent of pushes) pending.push(sent);
        run("UPDATE tasks SET sent=1 WHERE id=?", t.id);
      }
    } catch (e) {
      // A busy database must not crash the server; the next tick retries.
      console.error(e);
    }
  }

  /** @type {App["tick"]} */
  async function tick(now) {
    if (now >= pruneAt) {
      pruneAt = now + 60000;
      prune(now);
    }
    if (now >= cleanupAt) {
      cleanupAt = now + 3600000;
      try {
        cleanup(now);
      } catch (e) {
        console.error(e);
      }
    }
    const pending = [];
    alarms(now, pending);
    await Promise.all(pending);
  }
  /** @type {App["nextWake"]} */
  function nextWake(now) {
    /** @type {{ alarm: number | null }} */
    const { alarm } = one(
      "SELECT min(alarm) AS alarm FROM tasks WHERE done=0 AND sent=0 AND alarm>0",
    );
    return Math.max(now, Math.min(alarm ?? cleanupAt, cleanupAt));
  }
  return {
    handle,
    tick,
    nextWake,
    invite,
    recover,
    allow,
    release: service.release,
  };
}
