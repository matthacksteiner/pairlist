import { DatabaseSync } from "node:sqlite";

/** @param {string} file @returns {Db & { close(): void }} */
export function openDatabase(file) {
  const db = new DatabaseSync(file);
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

  /** @type {Db["transaction"]} */
  function transaction(fn) {
    const outermost = !db.isTransaction;
    if (outermost) db.exec("BEGIN IMMEDIATE");
    try {
      const result = fn();
      if (
        result != null &&
        typeof (/** @type {{ then?: unknown }} */ (result).then) === "function"
      ) {
        // The caller gets the synchronous TypeError. A rejected promise
        // should not also surface as an unhandled rejection.
        if (result instanceof Promise) void result.catch(() => {});
        throw new TypeError("transaction callback returned a promise");
      }
      if (outermost) db.exec("COMMIT");
      return result;
    } catch (e) {
      if (outermost && db.isTransaction) db.exec("ROLLBACK");
      throw e;
    }
  }

  return {
    exec: (sql) => db.exec(sql),
    // Prepared statements read integers as numbers with the default settings.
    run: (q, ...a) =>
      /** @type {ReturnType<Db["run"]>} */ (db.prepare(q).run(...a)),
    // The query at each call site determines which columns come back.
    /** @template {object} Row @returns {Row | undefined} */
    one(q, ...a) {
      return /** @type {Row | undefined} */ (db.prepare(q).get(...a));
    },
    /** @template {object} Row @returns {Row[]} */
    all(q, ...a) {
      return /** @type {Row[]} */ (db.prepare(q).all(...a));
    },
    transaction,
    close: () => db.close(),
  };
}
