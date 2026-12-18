import { parse } from "csv-parse/sync";
import { unzipSync } from "fflate";
import { randomUUID, createHash } from "node:crypto";
import { parseTask } from "./public/input.js";

const digest = (value) => createHash("sha256").update(value).digest("hex");
function requireValid(value, message = "Invalid Todoist export") {
  if (!value) throw Object.assign(Error(message), { status: 400 });
}

function readFiles(files) {
  requireValid(Array.isArray(files) && files.length && files.length <= 100);
  let size = 0,
    uploaded = 0;
  const entries = new Map();
  function accept(name, bytes) {
    if (!/\.csv$/i.test(name) || name.startsWith("__MACOSX/")) return false;
    size += bytes;
    requireValid(
      size <= 8 * 1024 * 1024 &&
        entries.size < 100 &&
        !entries.has(name) &&
        name.length <= 512,
      "Check file names and sizes",
    );
    entries.set(name, null);
    return true;
  }
  for (const file of files) {
    requireValid(
      typeof file?.name === "string" && typeof file.data === "string",
    );
    const bytes = Buffer.from(file.data, "base64");
    uploaded += bytes.length;
    requireValid(uploaded <= 5 * 1024 * 1024, "Check file names and sizes");
    if (/\.zip$/i.test(file.name)) {
      const zip = unzipSync(bytes, {
        filter: (entry) =>
          accept(entry.name, Math.max(entry.originalSize, entry.size)),
      });
      requireValid(Object.keys(zip).length);
      for (const [name, data] of Object.entries(zip)) entries.set(name, data);
    } else {
      requireValid(accept(file.name, bytes.length));
      entries.set(file.name, bytes);
    }
  }
  return entries;
}

function timing(raw) {
  if (!raw) return { due: "" };
  let due = raw;
  const numeric = /^(\d{1,2})\.(\d{1,2})\.(\d{4})$/.exec(raw);
  if (numeric)
    due = [
      numeric[3],
      numeric[2].padStart(2, "0"),
      numeric[1].padStart(2, "0"),
    ].join("-");
  const written = raw.replace(/^([a-z]+)\.? (\d{1,2}),? (\d{4})$/i, "$2 $1 $3");
  const months = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ");
  const match = /^(\d{1,2})\.?\s+([a-zä]+)\.?\s+(\d{4})$/i.exec(written);
  if (match) {
    const month = match[2]
      .toLowerCase()
      .slice(0, 3)
      .replace("mär", "mar")
      .replace("mai", "may")
      .replace("okt", "oct")
      .replace("dez", "dec");
    due = [
      match[3],
      String(months.indexOf(month) + 1).padStart(2, "0"),
      match[1].padStart(2, "0"),
    ].join("-");
  }
  if (
    /^\d{4}-\d\d-\d\d$/.test(due) &&
    Number.isFinite(Date.parse(due)) &&
    new Date(due).toISOString().startsWith(due)
  )
    return { due };
  const result = { due: "", raw };
  // Real dates are short. A long one stays in the notes unread, since the
  // parser needs about half a second for 30,000 characters.
  if (raw.length > 120) return result;
  // In Todoist "every 3rd day" is the third of the month.
  const { title, repeat, interval, fromDone, until, invalid } = parseTask(
    raw.replace(/(\d(?:\.|st|nd|rd|th))\s+(?:tag|day)$/i, "$1"),
    [],
  );
  if (repeat && !title && !invalid)
    Object.assign(result, { repeat, interval, fromDone, until });
  return result;
}

export function parseExport(files) {
  try {
    const projects = [];
    let count = 0;
    for (const [filename, bytes] of readFiles(files)) {
      const csv = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
      const rows = parse(csv, {
        columns: (header) => {
          requireValid(
            ["TYPE", "CONTENT", "PRIORITY", "INDENT"].every((key) =>
              header.includes(key),
            ),
          );
          requireValid(
            header.length <= 64 &&
              header.every((key) => /^[A-Z_0-9]+$/.test(key)) &&
              new Set(header).size === header.length,
          );
          return header;
        },
        skip_empty_lines: true,
        max_record_size: 32000,
        to: 15001,
      });
      requireValid(rows.length);
      count += rows.length;
      requireValid(count <= 15000, "Too many rows");
      const source = filename
        .split("/")
        .pop()
        .replace(/\.csv$/i, "");
      const id = source.match(/ \[([\w-]+)\]$/);
      const name = source.replace(/ \[[\w-]+\]$/, "").trim();
      const key = digest(id ? "id:" + id[1] : JSON.stringify([name, rows]));
      requireValid(
        name && !projects.some((p) => p.key === key),
        "Duplicate or missing project",
      );
      const personIndex = new Map();
      const comments = [],
        tasks = [],
        sections = [],
        people = [],
        stack = [];
      let section = "",
        last;
      for (const row of rows) {
        const type = row.TYPE.trim(),
          content = row.CONTENT.trim();
        if (type === "meta") continue;
        if (!type) {
          requireValid(!content);
          continue;
        }
        if (type === "section") {
          requireValid(content && content.length <= 80, "Invalid section");
          sections.push((section = content));
          stack.length = 0;
          last = null;
          continue;
        }
        if (type === "note" || type === "reminder") {
          requireValid(last);
          const line =
            type === "note"
              ? [row.AUTHOR?.split(" (")[0], content]
                  .filter(Boolean)
                  .join(" · ")
              : [
                  "Todoist",
                  row.REMINDER_TYPE,
                  row.REMINDER_OFFSET,
                  row.REMINDER_DATE,
                  content,
                ]
                  .filter(Boolean)
                  .join(" ");
          last.notes.push(line);
          continue;
        }
        if (type === "project_note") {
          comments.push(
            [row.AUTHOR?.split(" (")[0], content].filter(Boolean).join(" · "),
          );
          continue;
        }
        requireValid(type === "task", "Unsupported row type");
        const depth = Number(row.INDENT || 1) - 1;
        requireValid(
          Number.isInteger(depth) &&
            depth >= 0 &&
            depth <= stack.length &&
            depth < 32,
          "Invalid subtask",
        );
        const labels = content.match(/(?<!\S)@[\p{L}\p{N}_-]+(?=\s|$)/gu) || [];
        const title =
          content.replace(/(?<!\S)@[\p{L}\p{N}_-]+(?=\s|$)/gu, "").trim() ||
          content;
        const priority = Number(row.PRIORITY || 4);
        requireValid(
          title &&
            title.length <= 300 &&
            labels.join(" ").length <= 500 &&
            [1, 2, 3, 4].includes(priority),
          "Invalid task or field too long",
        );
        const responsible = row.RESPONSIBLE?.trim() || "";
        if (responsible && !personIndex.has(responsible)) {
          requireValid(responsible.length <= 300 && people.length < 500);
          personIndex.set(responsible, people.length);
          people.push(responsible);
        }
        const notes = [
          row.DESCRIPTION,
          row.DEADLINE && "Deadline · " + row.DEADLINE,
          row.DURATION &&
            "Todoist · " + row.DURATION + " " + (row.DURATION_UNIT || ""),
        ].filter(Boolean);
        last = {
          title,
          priority,
          labels: labels.join(" "),
          notes,
          section,
          parent: stack[depth - 1],
          person: personIndex.get(responsible) ?? -1,
          ...timing(row.DATE?.trim()),
        };
        stack.length = depth;
        stack.push(tasks.length);
        tasks.push(last);
      }
      if (
        !tasks.length &&
        !sections.length &&
        !comments.length &&
        /^(inbox|eingang)$/i.test(name)
      )
        continue;
      projects.push({ name, key, tasks, sections, people, comments });
    }
    requireValid(projects.length, "No projects");
    return projects;
  } catch (error) {
    if (error.status === 400) throw error;
    requireValid(false);
  }
}

// Never undo over later edits, including changes by a partner. Only compare
// attachment IDs, since attachment content cannot be updated in place.
function snapshot(all, ids) {
  const params = JSON.stringify(ids);
  const scope = "p IN (SELECT value FROM json_each(?))";
  const link = "task IN (SELECT id FROM tasks WHERE " + scope + ")";
  return digest(
    JSON.stringify([
      all(
        "SELECT * FROM projects WHERE id IN (SELECT value FROM json_each(?)) ORDER BY id",
        params,
      ),
      all("SELECT * FROM tasks WHERE " + scope + " ORDER BY id", params),
      all("SELECT * FROM sections WHERE " + scope + " ORDER BY rowid", params),
      ...["comments", "attachments"].map((table) =>
        all(
          "SELECT rowid FROM " + table + " WHERE " + link + " ORDER BY rowid",
          params,
        ),
      ),
      all("SELECT * FROM positions WHERE " + link + " ORDER BY rowid", params),
    ]),
  );
}

export function todoist({ db, one, all, run, check, str, service }, me, b) {
  const u = me.id;
  check(b.accountId === u);

  if (b.action === "todoistUndo") {
    const batch = str(b.batch);
    db.exec("BEGIN IMMEDIATE");
    const notify = new Set([u]);
    try {
      const receipt = one(
        "SELECT * FROM todoistUndo WHERE batch=? AND u=? AND expires>?",
        batch,
        u,
        Date.now(),
      );
      check(receipt, "Undo expired", 409);
      const ids = JSON.parse(receipt.projects);
      check(snapshot(all, ids) === receipt.snapshot, "Import changed", 409);
      for (const id of ids) {
        const project = one(
          "SELECT partner FROM projects WHERE id=? AND owner=?",
          id,
          u,
        );
        check(project, "Import changed", 409);
        if (project.partner) notify.add(project.partner);
        run("DELETE FROM tasks WHERE p=?", id);
        run("DELETE FROM sections WHERE p=?", id);
        run("DELETE FROM projects WHERE id=?", id);
      }
      run("DELETE FROM todoistUndo WHERE batch=?", batch);
      db.exec("COMMIT");
    } catch (error) {
      db.exec("ROLLBACK");
      throw error;
    }
    service.notify(...notify);
    return {};
  }
  const projects = parseExport(b.files);
  const existing = (p) =>
    one("SELECT id FROM projects WHERE owner=? AND todoistKey=?", u, p.key);
  if (b.action === "todoistPreview")
    return {
      projects: projects.map((p) => ({
        name: p.name,
        key: p.key,
        duplicate: !!existing(p),
        comments: p.comments.length,
        sections: p.sections.length,
        people: p.people,
        tasks: p.tasks.map(({ title, raw, due, repeat, person, parent }) => ({
          title,
          raw,
          due,
          repeat,
          person,
          parent,
        })),
      })),
    };
  check(
    Array.isArray(b.selected) &&
      b.selected.length > 0 &&
      b.selected.length <= projects.length,
  );
  const batch = randomUUID();
  const zone = b.zone || "UTC";
  check(typeof zone === "string" && zone.length <= 80);
  try {
    new Intl.DateTimeFormat("en", { timeZone: zone });
  } catch {
    check(false);
  }
  const imported = [],
    notify = new Set([u]);
  db.exec("BEGIN IMMEDIATE");
  try {
    for (const choice of b.selected) {
      const project = projects.find((p) => p.key === choice?.key);
      check(project && !existing(project), "Already imported", 409);
      const name = str(choice.name);
      check(
        !one(
          "SELECT id FROM projects WHERE owner=? AND name=? COLLATE NOCASE",
          u,
          name,
        ),
        "Project name taken",
      );
      const guest = choice.guest
        ? one("SELECT id FROM users WHERE name=?", str(choice.guest, 32))
        : null;
      check(!choice.guest || (guest && guest.id !== u), "Check partner name");
      if (guest) notify.add(guest.id);
      const p = run(
        "INSERT INTO projects(name,owner,partner,todoistKey,importNotes) VALUES(?,?,?,?,?)",
        name,
        u,
        guest?.id ?? null,
        project.key,
        // Every state carries these, so a huge export must not bloat it.
        project.comments.join("\n\n").slice(0, 50000),
      ).lastInsertRowid;
      for (const section of project.sections)
        run("INSERT OR IGNORE INTO sections VALUES(?,?)", p, section);
      const ids = [];
      for (const [index, t] of project.tasks.entries()) {
        const mapping = t.person < 0 ? "" : choice.people?.[t.person] || "";
        check(
          ["", "me", "guest"].includes(mapping) &&
            (mapping !== "guest" || guest),
        );
        const assigned =
          mapping === "me" ? u : mapping === "guest" ? guest.id : 0;
        if (t.person >= 0 && !assigned)
          t.notes.push("Todoist · " + project.people[t.person].split(" (")[0]);
        const due = t.due || (t.raw && choice.dates?.[index]) || "";
        check(
          typeof due === "string" &&
            (!due ||
              (/^\d{4}-\d\d-\d\d$/.test(due) &&
                Number.isFinite(Date.parse(due)) &&
                new Date(due).toISOString().startsWith(due))),
        );
        if (t.raw) t.notes.push("Todoist · " + t.raw);
        const notes = t.notes.join("\n\n");
        check(notes.length <= 4000, "Notes exceed 4000 characters");
        const repeat = due ? t.repeat || "" : "";
        const id = run(
          "INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,parent,section,labels,repeat,interval,fromDone,until,anchor,zone) VALUES(?,?,?,?,?,0,?,?,?,?,?,?,?,?,?,?,?)",
          t.title,
          notes,
          p,
          u,
          due,
          t.priority,
          assigned,
          ids[t.parent] || 0,
          t.section,
          t.labels,
          repeat,
          t.interval || 1,
          Number(!!t.fromDone),
          repeat ? t.until || "" : "",
          Number(due.slice(-2)) || 1,
          zone,
        ).lastInsertRowid;
        ids.push(id);
        for (const user of guest ? [u, guest.id] : [u])
          run("INSERT INTO positions VALUES(?,?,?)", user, id, index);
      }
      imported.push({ id: p, count: ids.length });
    }
    const ids = imported.map((item) => item.id);
    run("DELETE FROM todoistUndo WHERE expires<=?", Date.now());
    run(
      "INSERT INTO todoistUndo VALUES(?,?,?,?,?)",
      batch,
      u,
      Date.now() + 900000,
      JSON.stringify(ids),
      snapshot(all, ids),
    );
    db.exec("COMMIT");
  } catch (error) {
    db.exec("ROLLBACK");
    throw error;
  }
  service.notify(...notify);
  return { imported, batch };
}
