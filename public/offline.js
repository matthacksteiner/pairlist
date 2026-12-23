// One atomic snapshot + outbox per account. Never persist authentication requests.
import { projectPeople } from "./extras.js";

const prefix = "pairlist:offline:1:";
const active = prefix + "active";
const key = (id) => prefix + id;
const read = (name) => JSON.parse(localStorage.getItem(name));
/** @type {() => Session | null} */
const current = () => read(active);
/** @type {Session | null | undefined} Undefined until the first state request. */
let session;
let generation = 0;
let disconnected = false;
// What tasks created offline are called since they were synced.
export const serverIds = new Map();
let tail = Promise.resolve();

function uuid() {
  if (crypto.randomUUID) return crypto.randomUUID();
  // Local HTTP development WebViews expose getRandomValues only.
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 15) | 64;
  bytes[8] = (bytes[8] & 63) | 128;
  return Array.from(
    bytes,
    (b, i) =>
      ([4, 6, 8, 10].includes(i) ? "-" : "") + b.toString(16).padStart(2, "0"),
  ).join("");
}

function outdated() {
  return Object.assign(new Error("Sign in again"), { status: 401 });
}

function checkSession(token) {
  if (current()?.token !== token) throw outdated();
}

function detach() {
  generation++;
  localStorage.removeItem(active);
  session = null;
  disconnected = false;
  serverIds.clear();
}

export function forgetOffline() {
  const account = current();
  if (session !== undefined && session?.token !== account?.token) return;
  if (account) localStorage.removeItem(key(account.id));
  detach();
}

// Every redraw asks for the status several times, so a record is parsed only
// once until its text changes, also when another tab changed it.
/** @type {{ text: string | null, pending: number, conflict: string | null }} */
let counted = { text: null, pending: 0, conflict: null };

export function offlineStatus() {
  const account = current();
  const text =
    account && session?.token === account.token
      ? localStorage.getItem(key(account.id))
      : null;
  if (text !== counted.text) {
    /** @type {OfflineRecord | null} */
    const record = JSON.parse(text);
    counted = {
      text,
      pending: record?.queue.length || 0,
      conflict: record?.conflict || null,
    };
  }
  const { pending, conflict } = counted;
  return { pending, offline: disconnected, conflict };
}

// Web Locks serialize read/modify/write across windows. Also serialize in older WebViews.
function serialize(fn) {
  const run = () =>
    globalThis.navigator?.locks?.request
      ? navigator.locks.request(prefix, fn)
      : fn();
  const result = tail.then(run);
  tail = result.catch(() => {});
  return result;
}

/** @param {OfflineRecord} record */
function persist(record) {
  checkSession(session?.token);
  if (record.base.me.id !== session?.id) throw outdated();
  writeRecord(record);
}

/** @param {OfflineRecord} record */
function writeRecord(record) {
  localStorage.setItem(key(record.base.me.id), JSON.stringify(record));
}

/**
 * @param {QueueEntry[]} queue
 * @returns {QueueEntry[]}
 */
function independentQueue([head, ...remaining]) {
  const blocked = new Set([head.target, ...(head.below || [])]);
  // Subsequent versions of this task and of the subtasks it took along depend
  // on the discarded write. A child referencing a discarded local parent
  // cannot be uploaded independently.
  return remaining.filter(({ target, data, below = [] }) => {
    if (!blocked.has(target) && !(data.parent < 0 && blocked.has(data.parent)))
      return true;
    for (const id of [target, ...below]) blocked.add(id);
    return false;
  });
}
// Every task below this one, on all levels.
/**
 * @param {Task[]} tasks
 * @param {number} id
 */
export function descendants(tasks, id) {
  const ids = new Set([id]);
  for (const above of ids)
    for (const t of tasks) if (t.parent === above) ids.add(t.id);
  ids.delete(id);
  return tasks.filter((t) => ids.has(t.id));
}

/** @param {OfflineRecord} record */
function discard(record) {
  record.queue = independentQueue(record.queue);
  record.conflict = null;
}

export function resolveOffline() {
  return serialize(() => {
    if (!session) return;
    checkSession(session.token);
    const record = read(key(session.id));
    if (record?.conflict) {
      discard(record);
      persist(record);
    }
  });
}

/**
 * Applies a queued write to a state, with the server's answer once it has one.
 * @param {State} state
 * @param {QueueEntry} entry
 * @param {WriteResult} [result]
 */
function apply(state, { action, target, data, created, below }, result = {}) {
  const t = state.tasks.find((x) => x.id === target);
  // What the server took along, or what it is expected to.
  const along = new Set(result.below ?? below);
  if (action === "delete") {
    const gone = (id) => id === target || along.has(id);
    state.tasks = state.tasks.filter((x) => !gone(x.id));
    if (state.notices)
      state.notices = state.notices.filter((n) => !gone(n.task));
  } else if (action === "toggle") {
    if (!t) return;
    const done = result.next ? 0 : Number(!t.done);
    const moved = new Map(result.moved?.map((x) => [x.id, x]));
    for (const x of state.tasks) {
      if (!along.has(x.id)) continue;
      x.done = done;
      x.doneAt = done ? created : 0;
      if (x.past) x.past = 0;
      Object.assign(x, moved.get(x.id));
      x.v++;
    }
    if (result.next) {
      t.due = result.next;
      t.done = 0;
      if (result.nextAlarm !== undefined) t.alarm = result.nextAlarm;
    } else {
      t.done = done;
      t.doneAt = done ? created : 0;
      if (t.past) t.past = 0;
    }
    t.v = result.v ?? t.v + 1;
  } else {
    const { op, accountId, ...fields } = data;
    // A new task gets the rest of its fields from the saved data below.
    const task =
      t ||
      /** @type {Task} */ ({
        done: 0,
        parent: 0,
        section: "",
        labels: "",
        place: "",
        repeat: "",
        until: "",
        notes: "",
      });
    const { p: oldP, section: oldSection } = task;
    Object.assign(task, fields, {
      id: result.id ?? target,
      v: result.v ?? (t?.v ?? 0) + 1,
      u: state.me.id,
    });
    if (task.p === 0) task.section = "";
    if (task.parent) {
      const parent = state.tasks.find((x) => x.id === task.parent);
      if (parent) task.section = parent.section;
    }
    // Match SQLite NOCASE, which folds only ASCII letters.
    if (task.section && state.sections) {
      const fold = (s) => s.replace(/[A-Z]/g, (c) => c.toLowerCase());
      const existing = state.sections.find(
        (s) => s.p === task.p && fold(s.name) === fold(task.section),
      );
      if (existing) task.section = existing.name;
    }
    if (!t) state.tasks.unshift(task);
    else if (oldP !== task.p || oldSection !== task.section) {
      // The server increments every descendant version in the same write.
      const project = state.projects?.find((x) => x.id === task.p);
      const assignable = new Set([
        0,
        state.me.id,
        ...projectPeople(project).map((x) => x.id),
      ]);
      for (const child of descendants(state.tasks, task.id)) {
        child.section = task.section;
        child.v++;
        if (oldP === task.p) continue;
        child.p = task.p;
        child.u = state.me.id;
        if (!assignable.has(child.assigned)) child.assigned = 0;
      }
    }
    if (
      task.section &&
      task.p &&
      state.sections &&
      !state.sections.some((s) => s.p === task.p && s.name === task.section)
    )
      state.sections.push({ p: task.p, name: task.section });
  }
}

/**
 * The last state of the server with the queued writes applied. Without any it
 * is the base itself, which is safe: `enqueue` only reads the state, and
 * `refresh` hands it out when it is done with the record.
 * @param {OfflineRecord} record
 * @returns {State}
 */
function preview(record) {
  const queue = record.conflict ? independentQueue(record.queue) : record.queue;
  if (!queue.length) return record.base;
  const state = structuredClone(record.base);
  for (const entry of queue) apply(state, entry);
  return state;
}

/**
 * @param {OfflineRecord} record
 * @param {QueueEntry["action"]} action
 * @param {Record<string, any>} data
 * @returns {WriteResult}
 */
function enqueue(record, action, data) {
  if (record.conflict) throw Error(record.conflict);
  const state = preview(record);
  const create = action === "save" && !data.id;
  const task = state.tasks.find((x) => x.id === data.id);
  // Deleted, or the project is no longer shared with this account. A task
  // made offline instead loses its negative id once it has synced.
  if (!create && !task && data.id > 0)
    throw Object.assign(Error("Task unavailable"), { status: 403 });
  if (!create && (!task || task.v !== data.v))
    throw Object.assign(
      Error("Task changed. Reopen it to see the latest version."),
      { status: 409 },
    );
  const tree = create ? [] : descendants(state.tasks, data.id);
  const named = data.below && new Set(data.below);
  if (action === "delete" && !tree.every((x) => named?.has(x.id)))
    throw Error("Move or delete subtasks first");
  // Only the server computes the next occurrence. Later edits to a recurring
  // task must wait until its completion has synced.
  const repeat = action === "toggle" && !!task.repeat && !task.done;
  // The same goes for its subtasks, which it may reopen, and for deleting a
  // task above it, which has to name the finished copy it leaves behind.
  if (
    record.queue.some(
      (e) =>
        e.repeat &&
        (e.target === data.id ||
          (action === "delete" && tree.some((x) => x.id === e.target)) ||
          descendants(state.tasks, e.target).some((x) => x.id === data.id)),
    )
  )
    throw Error("Sync first");
  // Which subtasks the server will take along, by the same rule.
  let below = [];
  if (action === "delete" || (task && "p" in data && data.p !== task.p))
    below = tree;
  else if (action === "toggle" && !repeat)
    below = tree.filter(
      (x) => x.done === task.done && (named ? named.has(x.id) : !task.done),
    );
  below = below.map((x) => x.id);
  const target = create ? record.next-- : data.id;
  const entry = {
    action,
    target,
    repeat,
    below,
    created: Date.now(),
    data: { ...data, op: uuid(), accountId: state.me.id },
  };
  record.queue.push(entry);
  persist(record);
  return {
    id: target,
    v: (task?.v ?? 0) + 1,
    ...(action === "toggle" && { below }),
  };
}

/**
 * @param {OfflineRecord} record
 * @param {ApiRequest} request
 * @returns {Promise<WriteResult | undefined>}
 */
async function flush(record, request, direct = false) {
  const token = session.token;
  /** @type {WriteResult | undefined} */
  let result;
  while (record.queue.length && !record.conflict) {
    const entry = record.queue[0];
    // The server trims operation receipts after 90 days. Never automatically
    // retry beyond that window, even if the previous response was lost.
    if (Date.now() - entry.created >= 89 * 86400000) {
      record.conflict =
        "Retry expired. Check the server copy before recreating this task.";
      persist(record);
      return;
    }
    try {
      result = await request(entry.action, { ...entry.data });
    } catch (error) {
      checkSession(token);
      const status = error.status;
      if (status === 409 && error.message === "Sign in again") throw outdated();
      if (status === 401 || error instanceof TypeError) throw error;
      if (status >= 400 && status < 500 && ![408, 425, 429].includes(status)) {
        disconnected = false;
        if (direct) {
          discard(record);
          persist(record);
          throw error;
        }
        record.conflict = error.message || "Sync conflict";
        persist(record);
        return;
      }
      // Ambiguous failures keep the same UUID for the next refresh.
      disconnected = true;
      return;
    }
    checkSession(token);
    disconnected = false;
    record.queue.shift();
    apply(record.base, entry, result);
    if (entry.action === "save" && !entry.data.id) {
      serverIds.set(entry.target, result.id);
      for (const next of record.queue) {
        if (next.target === entry.target)
          next.target = next.data.id = result.id;
        if (next.data.parent === entry.target) next.data.parent = result.id;
        for (const holder of [next, next.data])
          if (holder.below)
            holder.below = holder.below.map((id) =>
              id === entry.target ? result.id : id,
            );
      }
    }
    persist(record);
  }
  return result;
}

/**
 * @param {Record<string, any>} data
 * @param {ApiRequest} request
 * @returns {Promise<State>}
 */
async function refresh(data, request) {
  const version = generation;
  const before = current();
  if (session === undefined && before) session = before;
  let record = before && read(key(before.id));
  if (session && session.token !== before?.token) throw outdated();
  try {
    /** @type {State} */
    let state = await request("state", data);
    if (version !== generation) throw outdated();
    checkSession(before?.token);
    disconnected = false;
    const id = state.me.id;
    if (before?.id !== id) {
      // Only a successful state response can unlock another account's queue.
      record = read(key(id));
      const nextSession = { id, token: uuid() };
      if (!record) writeRecord({ base: state, queue: [], next: -1 });
      localStorage.setItem(active, JSON.stringify(nextSession));
      session = nextSession;
      if (!record) return state;
    } else session = before;
    record ??= { base: state, queue: [], next: -1 };
    if (record.queue.length && !record.conflict) {
      await flush(record, request);
      if (version !== generation) throw outdated();
      checkSession(session.token);
      if (disconnected && !record.conflict) return preview(record);
      state = await request("state", data);
      if (version !== generation) throw outdated();
      checkSession(session.token);
      if (state.me.id !== id) throw outdated();
    }
    record.base = state;
    persist(record);
    return preview(record);
  } catch (error) {
    if (!(error instanceof TypeError)) throw error;
    disconnected = true;
    if (version !== generation) throw outdated();
    if (!record || !session) throw error;
    checkSession(session.token);
    return preview(record);
  }
}

/**
 * Sends a request through the offline queue: writes to tasks wait there while
 * the server is out of reach, `state` comes with them applied.
 * @param {string} action
 * @param {Record<string, any>} [data]
 * @param {ApiRequest} [request]
 */
export async function offlineApi(action, data = {}, request) {
  const caller = session;
  const version = generation;
  const auth = ["login", "register", "reset"].includes(action);
  const authToken = auth ? current()?.token : undefined;
  return serialize(async () => {
    if (version !== generation || (caller && caller.token !== session?.token))
      throw outdated();
    if (auth) {
      const token = current()?.token;
      if (
        token !== authToken ||
        (token && caller !== undefined && caller?.token !== token)
      )
        throw outdated();
      detach();
      return request(action, data);
    }
    if (session !== undefined && session?.token !== current()?.token)
      throw outdated();
    try {
      if (action === "state") return await refresh(data, request);
      if (["save", "delete", "toggle"].includes(action)) {
        if (!session) throw outdated();
        /** @type {OfflineRecord} */
        const record = read(key(session.id));
        const pending = record.queue.length;
        const local = enqueue(
          record,
          /** @type {QueueEntry["action"]} */ (action),
          data,
        );
        if (pending) return local;
        try {
          return (await flush(record, request, true)) ?? local;
        } catch (error) {
          if (!(error instanceof TypeError)) throw error;
          if (!session) throw outdated();
          checkSession(session.token);
          disconnected = true;
          return local;
        }
      }
      const result = await request(action, data);
      if (action === "logout") forgetOffline();
      return result;
    } catch (error) {
      if (error.status === 401 && session?.token === current()?.token) detach();
      throw error;
    }
  });
}
