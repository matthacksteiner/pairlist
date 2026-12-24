// The shapes that travel between the server, the web app, the offline queue
// and the Android app. The server builds them from SQLite rows in server/app.js and
// server/service.js; the field names are the column names.

type DbInput = null | number | bigint | string | NodeJS.ArrayBufferView;

/** Synchronous database operations shared by the server adapters. */
interface Db {
  exec(sql: string): void;
  run(
    q: string,
    ...args: DbInput[]
  ): { changes: number; lastInsertRowid: number };
  one<Row extends object = Record<string, unknown>>(
    q: string,
    ...args: DbInput[]
  ): Row | undefined;
  all<Row extends object = Record<string, unknown>>(
    q: string,
    ...args: DbInput[]
  ): Row[];
  transaction<T>(fn: () => T): T;
}

interface AppConfig {
  secure: boolean;
  contact: string;
  /** Lets the first account be created with this password instead of an invitation. */
  setupPassword?: string;
  /** Where newer release notes are published, empty to not look. */
  updateUrl?: string;
  /** Decides which commands the web app shows for an update of the server. */
  cloudflare?: boolean;
}

/** One entry in the release notes of the web app, `public/release-notes.json`. */
interface Note {
  id: number;
  en: string;
  de: string;
}

interface App {
  handle(request: Request, ip: string): Promise<Response>;
  tick(now: number): Promise<void>;
  nextWake(now: number): number;
  invite(): string;
  recover(name: string): string;
  allow(key: string, max: number): boolean;
  release(): void;
}

/**
 * A task as `state` sends it: one row of `tasks` plus its personal position.
 * A task created offline has only what the app saved until the next `state`,
 * so the fields the server fills in itself are optional.
 */
interface Task {
  id: number;
  title: string;
  notes: string;
  /** The project, 0 for the inbox. */
  p: number;
  /** Who saved it last. */
  u: number;
  /** Due date as YYYY-MM-DD, empty without a date. */
  due: string;
  /** Reminder time in ms since the epoch, 0 or null without one. */
  alarm: number | null;
  /** 1 (highest) to 4. */
  priority: number;
  /** The assigned person, 0 for nobody. */
  assigned: number;
  done: number;
  sent?: number;
  /** Version, raised on every write. A save must send the version it read. */
  v: number;
  /** Repetition rule as `public/input.js` writes it, empty for none. */
  repeat: string;
  zone: string;
  anchor?: number;
  interval: number;
  fromDone: number;
  until: string;
  /** The task above, 0 at the top level. */
  parent: number;
  section: string;
  labels: string;
  /** Reminder at a place as JSON {name,lat,lon,radius,leave}, empty without. */
  place: string;
  /** What a shared link leads to as JSON {url,by,text,date}, empty without. */
  card?: string;
  doneAt?: number;
  /** 1 for the finished copy a repeating task leaves behind. */
  past?: number;
  /** Who created it, 0 if unknown. */
  creator?: number;
  pos?: number | null;
  commentCount?: number;
  fileCount?: number;
}

interface Member {
  id: number;
  name: string;
}

/** A project in the order of the sidebar. Parent, order and favorite are personal. */
interface Project {
  id: number;
  name: string;
  owner: number;
  /** The owner's name. */
  creator: string;
  favorite: number;
  /** The project above, 0 at the top level. */
  parent: number;
  members: Member[];
  /** The first member for Android apps that know only one partner. */
  partner: number | null;
  guest: string | null;
  todoistKey: string | null;
  importNotes: string | null;
}

interface Section {
  p: number;
  name: string;
}

/** A task someone else assigned to me, or completed while it is mine. */
interface Notice {
  id: number;
  task: number;
  actor: string;
  kind: "assigned" | "done";
  title: string;
}

interface HistoryEntry {
  id: number;
  u: number;
  p: number;
  actor: string;
  action: string;
  task: number;
  title: string;
  created: number;
}

interface Me {
  id: number;
  name: string;
  theme: string;
}

/** The answer to the `state` action: everything the app shows. */
interface State {
  me: Me;
  pushEnabled: boolean;
  notices: Notice[];
  projects: Project[];
  sections: Section[];
  /** The server's VAPID public key. */
  pub: string;
  tasks: Task[];
  history: HistoryEntry[];
  /** Whether the first account has set up a speech service for voice input. */
  voice: boolean;
  /** The server keeps the card of a link, so the app may send one. */
  cards: boolean;
  /** What the server offers the Android app, see PROTOCOL in `server/app.js`. */
  protocol: number;
  /** The newest entry in the release notes of the server. */
  release: number;
}

/** The answer to `voice`: what was said and one quick-input line per task. */
interface VoiceResult {
  transcript: string;
  tasks: string[];
}

/** The answer to `voiceSettings`. The key itself never leaves the server. */
interface VoiceSettings {
  url: string;
  transcribe: string;
  model: string;
  keySet: boolean;
  /** Suggested model pairs: "best", "cheap" and "direct" (no transcription). */
  presets: { id: string; transcribe: string; model: string }[];
}

/** The server's answer to `save`, `toggle` and `delete`. */
interface WriteResult {
  id?: number;
  v?: number;
  /** The subtasks the write took along. */
  below?: number[];
  /** A completed repeating task: its next due date and reminder. */
  next?: string;
  nextAlarm?: number | null;
  /** Subtasks a repeating task reopened, with their new dates. */
  moved?: { id: number; due: string; alarm: number | null }[];
}

/** Sends one action to the server and resolves with its answer. */
type ApiRequest = (action: string, data?: Record<string, any>) => Promise<any>;

/** The account the offline queue belongs to, in localStorage. */
interface Session {
  id: number;
  /** Changes on every sign-in, so an old tab cannot write to a new session. */
  token: string;
}

/** A write waiting in the offline queue. */
interface QueueEntry {
  action: "save" | "delete" | "toggle";
  /** The task id, negative for a task created offline. */
  target: number;
  /** A completion of a repeating task: only the server knows the next date. */
  repeat: boolean;
  /** The subtasks the server takes along. */
  below: number[];
  created: number;
  /** What goes to the server: the task's fields for `save`, `id` and `v` for the others. */
  data: Partial<Task> & { op: string; accountId: number; below?: number[] };
}

/** What the offline queue stores per account in localStorage. */
interface OfflineRecord {
  /** The last state the server sent. */
  base: State;
  queue: QueueEntry[];
  /** The id for the next task created offline, counting down from -1. */
  next: number;
  conflict?: string | null;
}
