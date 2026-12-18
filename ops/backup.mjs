import { randomUUID } from "node:crypto";
import { DatabaseSync, backup } from "node:sqlite";
import {
  chmodSync,
  copyFileSync,
  existsSync,
  linkSync,
  mkdtempSync,
  readdirSync,
  renameSync,
  rmSync,
  statSync,
} from "node:fs";
import { setTimeout as sleep } from "node:timers/promises";

process.umask(0o077);
const file = "/data/pair.db";
const root = "/backups/";
const pattern = /^pair-\d{4}-\d\d-\d\dT\d\d-\d\d-\d\d\.\d{3}Z\.db$/;
const list = () =>
  readdirSync(root)
    .filter((name) => pattern.test(name))
    .sort()
    .reverse();
const keep = Number(process.env.KEEP ?? 14);
const hours = Number(process.env.HOURS ?? 24);
const interval = hours * 3600000;
const age = () => {
  const name = list()[0];
  return name ? Date.now() - statSync(root + name).mtimeMs : Infinity;
};

function verify(path) {
  const db = new DatabaseSync(path, { readOnly: true });
  try {
    const rows = db.prepare("PRAGMA integrity_check").all();
    if (
      rows.length !== 1 ||
      rows[0].integrity_check !== "ok" ||
      db.prepare("PRAGMA foreign_key_check").get()
    )
      throw Error();
    db.prepare("SELECT id FROM tasks LIMIT 0").get();
    db.prepare("SELECT id FROM users LIMIT 0").get();
  } finally {
    db.close();
  }
}

async function snapshot() {
  const dest =
    root + "pair-" + new Date().toISOString().replaceAll(":", "-") + ".db";
  const temp = dest + "." + randomUUID() + ".partial";
  const db = new DatabaseSync(file, { readOnly: true, timeout: 5000 });
  try {
    await backup(db, temp);
    // Keep each finished snapshot self-contained even on read-only media.
    const copy = new DatabaseSync(temp);
    try {
      copy.exec("PRAGMA journal_mode=DELETE");
    } finally {
      copy.close();
    }
    verify(temp);
    renameSync(temp, dest);
    console.log("Verified", dest);
    for (const old of list().slice(keep)) rmSync(root + old, { force: true });
  } finally {
    db.close();
    rmSync(temp, { force: true });
  }
}

async function main(mode, name) {
  if (mode === "restore") {
    name ??= list()[0];
    if (
      !pattern.test(name) ||
      ["", "-wal", "-shm", "-journal"].some((ext) => existsSync(file + ext))
    )
      throw Error();
    const staging = mkdtempSync("/data/.restore-");
    try {
      const restored = staging + "/pair.db";
      copyFileSync(root + name, restored);
      chmodSync(restored, 0o600);
      verify(restored);
      linkSync(restored, file);
    } finally {
      rmSync(staging, { recursive: true, force: true });
    }
    console.log("Restored and verified", name);
    return;
  }
  if (
    !Number.isInteger(keep) ||
    keep < 1 ||
    !Number.isInteger(hours) ||
    hours < 1 ||
    hours > 168
  )
    throw Error();
  if (mode === "once") return snapshot();
  if (mode === "health") {
    const elapsed = age();
    if (elapsed > interval + 600000 || elapsed < 0) throw Error();
    return;
  }
  if (mode !== "schedule") throw Error();
  while (true) {
    try {
      const elapsed = age();
      if (elapsed >= interval || elapsed < 0) await snapshot();
    } catch (error) {
      console.error(
        "Snapshot failed. Retrying in one minute.",
        error?.message ?? "",
      );
    }
    await sleep(60000);
  }
}
main(...process.argv.slice(2)).catch(() => {
  console.error(
    "Backup operation failed. Check arguments, volume access, free space, integrity and restore destination.",
  );
  process.exitCode = 1;
});
