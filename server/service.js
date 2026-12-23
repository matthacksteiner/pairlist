import { randomUUID } from "node:crypto";

// Only wake a user's own connections and those of affected project members.
export function setup({ db, run, one, all, transaction, check, str }) {
  db.exec(`
 CREATE TABLE IF NOT EXISTS recoveries(u INTEGER PRIMARY KEY,digest TEXT,expires INTEGER);
 CREATE TABLE IF NOT EXISTS operations(u INTEGER,op TEXT,result TEXT,created INTEGER,PRIMARY KEY(u,op));
 CREATE TABLE IF NOT EXISTS projectFavorites(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,PRIMARY KEY(u,p));
 CREATE TABLE IF NOT EXISTS projectPositions(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,pos INTEGER,PRIMARY KEY(u,p));
 CREATE TABLE IF NOT EXISTS projectParents(u INTEGER,p INTEGER REFERENCES projects(id) ON DELETE CASCADE,parent INTEGER REFERENCES projects(id) ON DELETE CASCADE,PRIMARY KEY(u,p));
 CREATE TABLE IF NOT EXISTS positions(u INTEGER,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,pos INTEGER,PRIMARY KEY(u,task));
 CREATE TABLE IF NOT EXISTS comments(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,u INTEGER,body TEXT,created INTEGER);
 CREATE TABLE IF NOT EXISTS attachments(id INTEGER PRIMARY KEY AUTOINCREMENT,task INTEGER REFERENCES tasks(id) ON DELETE CASCADE,u INTEGER,name TEXT,data BLOB,created INTEGER);
 CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT,u INTEGER,p INTEGER,actor TEXT,action TEXT,task INTEGER,title TEXT,created INTEGER);
 CREATE INDEX IF NOT EXISTS history_project ON history(p,u,id);
 CREATE INDEX IF NOT EXISTS task_comments ON comments(task);
 CREATE INDEX IF NOT EXISTS task_files ON attachments(task);
 CREATE INDEX IF NOT EXISTS project_children ON projectParents(parent);
 CREATE TRIGGER IF NOT EXISTS project_children_up BEFORE DELETE ON projects BEGIN
  UPDATE projectParents SET parent=(SELECT x.parent FROM projectParents x WHERE x.p=OLD.id AND x.u=projectParents.u) WHERE parent=OLD.id;
 END;
 CREATE TRIGGER IF NOT EXISTS member_removed AFTER DELETE ON members BEGIN
  UPDATE projectParents SET parent=(SELECT x.parent FROM projectParents x WHERE x.p=OLD.p AND x.u=OLD.u) WHERE parent=OLD.p AND u=OLD.u;
  DELETE FROM projectParents WHERE p=OLD.p AND u=OLD.u;
 END;
 CREATE TRIGGER IF NOT EXISTS project_cleanup AFTER DELETE ON projects BEGIN DELETE FROM history WHERE p=OLD.id;END;
 `);
  const cursors = new Map(),
    listeners = new Map();
  function cursor(u) {
    if (!cursors.has(u)) cursors.set(u, randomUUID());
    return cursors.get(u);
  }
  function notify(...ids) {
    for (const u of new Set(ids.filter(Boolean))) {
      cursors.set(u, randomUUID());
      for (const finish of listeners.get(u) || []) finish();
    }
  }
  /** @param {AbortSignal} signal */
  function wait(u, previous, signal) {
    if (previous !== cursor(u)) return { cursor: cursor(u) };
    const group = listeners.get(u) || new Set();
    check(group.size < 12, "Try again in a minute", 429);
    listeners.set(u, group);
    return new Promise((resolve) => {
      const timer = setTimeout(finish, 25000);
      function finish() {
        group.delete(finish);
        clearTimeout(timer);
        signal.removeEventListener("abort", finish);
        resolve({ cursor: cursor(u) });
      }
      group.add(finish);
      if (signal.aborted) finish();
      else signal.addEventListener("abort", finish, { once: true });
    });
  }
  // Answers every waiting request at once, so a shutdown need not wait 25 s.
  function release() {
    for (const group of listeners.values())
      for (const finish of group) finish();
  }
  // The projects a user sees, with the user's id twice.
  const mine =
    "SELECT id FROM projects WHERE owner=? UNION SELECT p FROM members WHERE u=?";
  // The owner and the members of a project, nobody for the inbox.
  function people(p) {
    const project = one("SELECT owner FROM projects WHERE id=?", p);
    if (!project) return [];
    return [
      project.owner,
      ...all("SELECT u FROM members WHERE p=? ORDER BY rowid", p).map(
        (x) => x.u,
      ),
    ];
  }
  const visible = "((t.p=0 AND t.u=?) OR t.p IN (" + mine + "))";
  /** @returns {Task[]} */
  function tasks(u) {
    return all(
      `SELECT t.*,r.pos,
 (SELECT count(*) FROM comments WHERE task=t.id) commentCount,
 (SELECT count(*) FROM attachments WHERE task=t.id) fileCount
 FROM tasks t LEFT JOIN positions r ON r.task=t.id AND r.u=?
 WHERE ${visible} ORDER BY t.id DESC`,
      u,
      u,
      u,
      u,
    );
  }
  function widget(u) {
    return all(
      `SELECT id,title,due FROM tasks t WHERE done=0 AND assigned IN (0,?) AND ${visible}
 ORDER BY due='',due,priority,id DESC LIMIT 20`,
      u,
      u,
      u,
      u,
    );
  }
  /** @returns {HistoryEntry[]} */
  function activity(u) {
    // The newest 150 are mostly among the last 1000 entries of the server. +p
    // reads those by id. Only an account with fewer there needs the index on p,
    // which collects and sorts everything it can see.
    const recent = all(
      "SELECT * FROM history WHERE id>(SELECT max(id) FROM history)-1000 AND ((+p=0 AND u=?) OR +p IN (" +
        mine +
        ")) ORDER BY id DESC LIMIT 150",
      u,
      u,
      u,
    );
    if (recent.length === 150) return recent;
    return all(
      "SELECT * FROM history WHERE (p=0 AND u=?) OR p IN (" +
        mine +
        ") ORDER BY id DESC LIMIT 150",
      u,
      u,
      u,
    );
  }
  // One page of the history, newest first, with the filters of the report.
  function report(u, { p, who, actions, since, before }) {
    const where = ["((p=0 AND u=?) OR p IN (" + mine + "))"],
      values = [u, u, u];
    const filter = (sql, value) => {
      if (value === undefined) return;
      check(Number.isSafeInteger(value) && value >= 0);
      where.push(sql);
      values.push(value);
    };
    filter("p=?", p);
    filter("u=?", who);
    filter("created>=?", since);
    filter("id<?", before);
    if (actions !== undefined) {
      check(
        Array.isArray(actions) &&
          actions.length > 0 &&
          actions.length <= 20 &&
          actions.every((x) => typeof x === "string"),
      );
      where.push("action IN (" + actions.map(() => "?").join() + ")");
      values.push(...actions);
    }
    return all(
      "SELECT * FROM history WHERE " +
        where.join(" AND ") +
        " ORDER BY id DESC LIMIT 50",
      ...values,
    );
  }
  function record(me, t, action) {
    run(
      "INSERT INTO history(u,p,actor,action,task,title,created) VALUES(?,?,?,?,?,?,?)",
      me.id,
      t.p,
      me.name,
      action,
      t.id,
      t.title,
      Date.now(),
    );
    notify(me.id, ...people(t.p));
  }
  function handle(me, b) {
    const u = me.id,
      a = b.action;
    const get = (id) => {
      const task = one(
        "SELECT * FROM tasks t WHERE t.id=? AND " + visible,
        id,
        u,
        u,
        u,
      );
      check(task, "Task unavailable", 403);
      return task;
    };
    if (a === "order") {
      check(
        Array.isArray(b.ids) &&
          b.ids.length > 0 &&
          b.ids.length <= 3000 &&
          new Set(b.ids).size === b.ids.length,
      );
      const first = get(b.ids[0]);
      for (const id of b.ids) {
        const t = get(id);
        check(
          t.parent === first.parent &&
            t.p === first.p &&
            t.section === first.section,
        );
      }
      transaction(() => {
        b.ids.forEach((id, pos) =>
          run("INSERT OR REPLACE INTO positions VALUES(?,?,?)", u, id, pos),
        );
      });
      return {};
    }
    const t = get(b.id);
    if (a === "details") {
      return {
        comments: all(
          "SELECT c.*,users.name author FROM comments c JOIN users ON c.u=users.id WHERE task=? ORDER BY c.id",
          t.id,
        ),
        files: all(
          "SELECT a.id,a.u,a.name,a.created,length(a.data) size,users.name author FROM attachments a JOIN users ON a.u=users.id WHERE task=? ORDER BY a.id",
          t.id,
        ),
      };
    }
    if (a === "comment")
      run(
        "INSERT INTO comments(task,u,body,created) VALUES(?,?,?,?)",
        t.id,
        u,
        str(b.body, 4000),
        Date.now(),
      );
    else if (a === "upload") {
      const data = Buffer.from(str(b.data, 7000000), "base64");
      check(data.length && data.length <= 5 * 1024 * 1024);
      // Also drop bidi controls that could disguise the file extension.
      const name = str(b.name, 200).replace(
        /[\\/\x00-\x1f\u202a-\u202e\u2066-\u2069]/g,
        "_",
      );
      run(
        "INSERT INTO attachments(task,u,name,data,created) VALUES(?,?,?,?,?)",
        t.id,
        u,
        name,
        data,
        Date.now(),
      );
    } else if (a === "download") {
      const file = one(
        "SELECT name,data FROM attachments WHERE id=? AND task=?",
        b.item,
        t.id,
      );
      check(file, "File unavailable", 404);
      return {
        name: file.name,
        data: Buffer.from(file.data).toString("base64"),
      };
    } else if (a === "removeFile" || a === "removeComment") {
      const table = a === "removeFile" ? "attachments" : "comments";
      check(
        run(
          "DELETE FROM " + table + " WHERE task=? AND id=? AND u=?",
          t.id,
          b.item,
          u,
        ).changes,
        "Owner only",
        403,
      );
    } else check(false);
    record(me, t, a);
    return {};
  }
  return {
    wait,
    release,
    notify,
    tasks,
    widget,
    activity,
    report,
    record,
    handle,
    mine,
    people,
  };
}
