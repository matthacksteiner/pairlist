/** @param {DbInput} value @returns {SqlStorageValue} */
function bind(value) {
  if (ArrayBuffer.isView(value))
    return new Uint8Array(
      value.buffer,
      value.byteOffset,
      value.byteLength,
    ).slice().buffer;
  if (typeof value === "bigint") {
    const number = Number(value);
    if (!Number.isSafeInteger(number))
      throw new RangeError("SQLite binding is outside the safe integer range");
    return number;
  }
  return value;
}

/**
 * @param {SqlStorage} sql
 * @param {DurableObjectStorage} storage
 * @returns {Db}
 */
export function cloudDb(sql, storage) {
  let inTransaction = false;
  /** @type {Db["transaction"]} */
  function transaction(fn) {
    const execute = () => {
      const result = fn();
      if (
        result != null &&
        typeof (/** @type {{ then?: unknown }} */ (result).then) === "function"
      ) {
        if (result instanceof Promise) void result.catch(() => {});
        throw new TypeError("transaction callback returned a promise");
      }
      return result;
    };
    if (inTransaction) return execute();
    inTransaction = true;
    try {
      return storage.transactionSync(execute);
    } finally {
      inTransaction = false;
    }
  }

  /** @template {object} Row @param {string} q @param {...DbInput} args @returns {Row[]} */
  function all(q, ...args) {
    /** @type {Record<string, SqlStorageValue | Uint8Array>[]} */
    const rows = sql.exec(q, ...args.map(bind)).toArray();
    for (const row of rows)
      for (const [key, value] of Object.entries(row))
        if (value instanceof ArrayBuffer) row[key] = new Uint8Array(value);
    // The query at each call site determines which columns come back.
    return /** @type {Row[]} */ (rows);
  }

  return {
    exec: (q) => {
      sql.exec(q);
    },
    run(q, ...args) {
      sql.exec(q, ...args.map(bind)).toArray();
      const [{ c, id }] = sql
        .exec("SELECT changes() c, last_insert_rowid() id")
        .toArray();
      return { changes: Number(c), lastInsertRowid: Number(id) };
    },
    /** @template {object} Row @returns {Row | undefined} */
    one(q, ...args) {
      return /** @type {Row[]} */ (all(q, ...args))[0];
    },
    all,
    transaction,
  };
}
