import {
  esc,
  day,
  prefs,
  filterTask,
  calendar,
  filters,
  filtering,
  avatar,
  historyList,
  inReport,
  reportFilters,
  reportPrefs,
  reportQuery,
  appearance,
  themePicker,
  installDrag,
  isDragging,
  parentChoices,
  projectTree,
  discussion,
  pastedImages,
  checkSize,
  attach,
  projectPeople,
  isShared,
  memberSuggestions,
  pickMember,
} from "./extras.js";
import { importTodoist } from "./todoist.js";
import { canRecord, holdToSpeak, speak, voiceSettings } from "./voice.js";
import { STARTER, takeStarter, starterTasks } from "./starter.js";
import {
  descendants,
  offlineApi,
  offlineStatus,
  resolveOffline,
  serverIds,
} from "./offline.js";
import { transition, reveal, todayProgress, dueTone } from "./motion.js";
if ("serviceWorker" in navigator)
  navigator.serviceWorker.register("/sw.js").catch(() => {});
import { reconcilePush } from "./push.js";
import { parseTask } from "./input.js";
import { ruleText } from "./repeat.js";
import {
  combo,
  findCommand,
  keysHtml,
  overview,
  startsSequence,
} from "./keys.js";
import { closeMenu, menuOpen, openMenu } from "./menu.js";
import {
  RELEASE,
  updateCommands,
  updateGuide,
  lacking,
  newest,
  notesHtml,
  serverHint,
  updateLine,
} from "./updates.js";
import { openList, openWhen } from "./when.js";
import { lang, languages, L, plural, setLanguage } from "./language.js";
const language = () =>
  "<label>" +
  L("Language") +
  '<select id="language">' +
  Object.entries(languages)
    .map(
      ([code, name]) =>
        `<option value="${code}" lang="${code}" ${code === lang ? "selected" : ""}>${name}</option>`,
    )
    .join("") +
  "</select></label>";
document.addEventListener(
  "change",
  async (/** @type {Targeted<Event, HTMLInputElement>} */ e) => {
    if (e.target.id === "appearance" || e.target.name === "palette") {
      localStorage.setItem(e.target.id || e.target.name, e.target.value);
      applyTheme();
    }
    if (e.target.name === "palette") {
      // Only the account that chose it may send it.
      localStorage.setItem("paletteUnsentFor", String(state?.me.id));
      // Offline the next refresh sends it. This one also drops an answer that is
      // still on its way with the theme before.
      void refresh().catch(() => {});
    }
    if (e.target.dataset.report) {
      const { report: key } = e.target.dataset;
      reportPrefs[key] = e.target.value;
      render();
      $(`[data-report="${key}"]`).focus();
    }
    if (e.target.dataset.filter) {
      prefs[e.target.dataset.filter] = e.target.value;
      $('[data-a="clearFilters"]').hidden = !filtering();
      list();
    }
    if (e.target.id === "live") native.live(e.target.checked);
    if (e.target.id === "language") {
      await setLanguage(e.target.value);
      native?.language?.(lang);
      if (state) {
        render();
        account();
      } else {
        const inputs = [...root.querySelectorAll("input")];
        auth(inputs.some((input) => input.name === "code"));
        for (const input of inputs)
          root.querySelector("input[name=" + input.name + "]").value =
            input.value;
      }
      // The view is new; the focus stays on the language you just chose.
      $("#language")?.focus();
    }
  },
);
const $ = (s) => document.querySelector(s),
  root = $("#root"),
  modal = $("dialog"),
  toast = $("[role=alert]");
const icon = (name) => '<i data-lucide="' + name + '"></i>';
// Three bars for the priority. In a choice as many are filled as it is urgent.
const bars = "chart-no-axes-column-increasing";
// `label` is HTML. Its tags become spaces in the name for screen readers, so
// "Title<small>Assigned by Anna</small>" does not read as "TitleAssigned".
const btn = (a, label, i = "", c = "") =>
  `<button type="button" class="${c}" data-a="${a}" aria-label="${label
    .replace(/<[^>]*>/g, " ")
    .trim()
    .replaceAll('"', "&quot;")}">${i ? icon(i) : ""}${label}</button>`;
// Voice input works once the first account has set up a speech service.
const canSpeak = () => state.voice && canRecord();
const brand =
  '<strong class="brand"><svg viewBox="0 0 48 48" aria-hidden="true"><rect width="48" height="48" rx="12"/><path d="M9 25l6 6 12-15M21 25l6 6 12-15"/></svg>Pairlist</strong>';
// The brand mark as one big check, used on sign-in and in empty views.
const seal = `<svg class="seal" viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="24" r="24"/><path d="M14 24.5l7 7 13-15"/></svg>`;
const tick =
  '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';
/** @type {State | null} What the server sent last, null while signed out. */
let state = null;
/** @type {string | number} A view such as "Inbox", or the id of a project. */
let view = "Inbox";
let renderedOffline,
  lastDay,
  query = "",
  projectQuery = "",
  timer,
  searching,
  revision = 0;
// Keyboard: the selected tasks, the row focused last, steps to undo, the sort
// order per view, tasks with hidden subtasks and the task being moved.
const selected = new Set(),
  undos = [],
  sorts = new Map(),
  folded = new Set(JSON.parse(localStorage.getItem("folded") || "[]")),
  // Projects whose subprojects are hidden.
  foldedProjects = new Set(
    JSON.parse(localStorage.getItem("foldedProjects") || "[]"),
  ),
  // Projects that also list their completed tasks, 0 is the inbox.
  withDone = new Set(JSON.parse(localStorage.getItem("withDone") || "[]"));
let allDone = false,
  cursor = 0,
  carry = null;
const native = window.PairAndroid;
native?.language?.(lang);
let pushWarning = "",
  checkingPush = false;
function showPushStatus() {
  const banner = $("#push-status");
  if (banner) {
    banner.hidden = !pushWarning;
    banner.textContent = L(pushWarning);
  }
}
// The release notes, what the server lacks, when it was asked for that and the
// version the reload was put off for.
/** @type {Note[]} */
let releaseNotes = [],
  /** @type {Note[]} */
  published = [],
  onCloudflare = false,
  askedUpdates = 0,
  laterRelease = 0;
fetch("/release-notes.json")
  .then((response) => (response.ok ? response.json() : []))
  .then((loaded) => {
    releaseNotes = loaded;
    showUpdate();
  })
  .catch(() => {});
// Someone who is new here has not missed anything.
if (!localStorage.getItem("releaseSeen"))
  localStorage.setItem("releaseSeen", String(RELEASE));
const currentLine = () =>
  updateLine({
    own: RELEASE,
    notes: releaseNotes,
    seen: Number(localStorage.getItem("releaseSeen")),
    release: state.release,
    offline: offlineStatus().offline,
    later: laterRelease,
  });
// Only in the sidebar: nobody updates a server from a phone.
function showServerHint() {
  const row = $("#server-hint");
  if (!row) return;
  row.hidden = !serverHint(
    published,
    state.release,
    Number(localStorage.getItem("serverUpdateDismissed")),
  );
  if (row.hidden) return row.replaceChildren();
  if (row.firstChild) return;
  row.innerHTML =
    btn("serverUpdate", L("Update your server"), "arrow-up") +
    btn("dismissServer", L("Dismiss"), "x", "only");
  lucide.createIcons({ root: row });
}
function showUpdate() {
  showServerHint();
  const row = $("#update-line");
  if (!row) return;
  const line = currentLine();
  row.hidden = !line;
  if (!line || row.dataset.kind === line.kind) return;
  row.dataset.kind = line.kind;
  row.innerHTML =
    btn(
      "openUpdate",
      line.kind === "reload"
        ? L("New version of Pairlist: reload")
        : L("New in Pairlist"),
    ) + btn("dismissUpdate", L("Dismiss"), "x", "only");
  lucide.createIcons({ root: row });
}
function dismissUpdate() {
  const line = currentLine();
  if (line?.kind === "reload") laterRelease = state.release;
  if (line?.kind === "news")
    localStorage.setItem("releaseSeen", String(newest(line.notes)));
  showUpdate();
}
// The first account runs the server. The server itself asks at most once a day.
async function askUpdates() {
  if (
    state.me.id !== 1 ||
    offlineStatus().offline ||
    Date.now() - askedUpdates < 3600000
  )
    return;
  askedUpdates = Date.now();
  const { me } = state,
    // Not through the offline queue, where saving would wait for the answer.
    found = await direct("updates");
  if (state?.me.id !== me.id) return;
  published = found.notes;
  onCloudflare = found.cloudflare;
  showUpdate();
}
function serverUpdate() {
  dialog(
    L("New version for your server"),
    notesHtml(lacking(published, state.release), lang) +
      `<p>${
        onCloudflare
          ? L(
              "If you deployed from a clone, run this in its folder. If you used the deploy button, merge the new version into your copy on GitHub.",
            )
          : L(
              "With Docker Compose, run this in the Pairlist folder on your server. The first command saves a snapshot. If you installed with ops/deploy.sh, update with that script instead.",
            )
      }</p><code class="code commands">${esc(updateCommands(onCloudflare))}</code>
 <p><a href="${updateGuide(onCloudflare)}" target="_blank" rel="noopener">${L("Read the instructions")}</a></p>`,
    null,
    btn("copyCommands", L("Copy commands"), "copy", "primary"),
  );
}
async function checkPush(manual = false) {
  if (native || !state || checkingPush || document.hidden) return;
  checkingPush = true;
  const account = state;
  const current = () =>
    state?.me.id === account.me.id && state.pub === account.pub;
  try {
    if (
      manual &&
      window.PushManager &&
      window.Notification &&
      Notification.permission === "default"
    )
      await Notification.requestPermission();
    const result = await reconcilePush({
      account,
      manual,
      current,
      storage: localStorage,
      permission: () =>
        window.PushManager && window.Notification
          ? Notification.permission
          : "unsupported",
      manager: async () => {
        await navigator.serviceWorker.register("/sw.js");
        return (await navigator.serviceWorker.ready).pushManager;
      },
      save: (data) => api("subscribe", data),
    });
    if (!current()) return;
    pushWarning =
      result === "permission"
        ? "Allow notifications in your browser settings, then tap here."
        : "";
    if (manual) message(L(pushWarning || "Reminders enabled"));
  } catch {
    if (!current()) return;
    pushWarning = "Notifications could not be restored. Tap to retry.";
    if (manual) message(L(pushWarning));
  } finally {
    checkingPush = false;
    showPushStatus();
  }
}
modal.onclose = () => document.body.append(toast);
// Shows a finished text. `open` adds a button that opens this task, `back`
// one that undoes this step.
let offered;
function message(s, open, back) {
  // A new message replaces the one on screen, which nods to show it.
  const shown = !toast.hidden;
  (modal.open ? modal : document.body).append(toast);
  toast.hidden = false;
  toast.classList.remove("again");
  if (shown) {
    void toast.offsetWidth;
    toast.classList.add("again");
  }
  toast.textContent = s;
  if (open)
    toast.insertAdjacentHTML(
      "beforeend",
      `<button type="button" data-a="task:${open}">${L("Open")}</button>`,
    );
  offered = back;
  if (back)
    toast.insertAdjacentHTML(
      "beforeend",
      `<button type="button" data-a="undo">${L("Undo")}</button>`,
    );
  // A button gets more time, so there is time to reach it.
  toastTime = open || back ? 7000 : 4500;
  hideToastLater();
}
let toastTime = 4500;
function hideToastLater() {
  clearTimeout(timer);
  timer = setTimeout(() => (toast.hidden = true), toastTime);
}
// The message stays while the pointer or the focus is on it.
const holdToast = () => clearTimeout(timer);
/** @param {Event} e */
const releaseToast = (e) => {
  const next = /** @type {FocusEvent} */ (e).relatedTarget;
  if (toast.matches(":hover") || (next instanceof Node && toast.contains(next)))
    return;
  if (!toast.hidden) hideToastLater();
};
toast.addEventListener("pointerenter", holdToast);
toast.addEventListener("focusin", holdToast);
toast.addEventListener("pointerleave", releaseToast);
toast.addEventListener("focusout", releaseToast);
window.onunhandledrejection = (e) =>
  message(
    e.reason?.name === "QuotaExceededError"
      ? L("Local storage full. Please free some space.")
      : e.reason instanceof TypeError && !navigator.onLine
        ? L("This action requires a connection.")
        : // Not every rejection carries an Error.
          L(e.reason?.message || "Request failed"),
  );
function resetAccount() {
  revision++;
  // The next account starts in its inbox. A link opened while signed out
  // stays, it opens after signing in.
  if (state) history.replaceState(null, "", addressOf("Inbox"));
  state = null;
  query = "";
  view = "Inbox";
  selected.clear();
  sorts.clear();
  undos.length = 0;
  carry = null;
  for (const key of Object.keys(prefs))
    prefs[key] = key === "date" ? day(new Date()) : "";
  projectQuery = "";
  report = null;
  Object.assign(reportPrefs, { p: "", who: "", kind: "done", days: "" });
  pushWarning = "";
  published = [];
  askedUpdates = 0;
  if (modal.open) modal.close();
  closeMenu();
  modal.replaceChildren();
  if (native?.invalidate) native.invalidate();
  else {
    native?.live?.(false);
    native?.sync("[]");
  }
}
// The server no longer knows the session, or it has no accounts yet.
function signedOut(e) {
  resetAccount();
  setup = !!e.setup;
  auth();
}
async function api(action, data = {}) {
  try {
    return await offlineApi(action, data, request);
  } catch (e) {
    if (e.status === 401) signedOut(e);
    throw e;
  }
}
// Voice recognition can take a minute, so it skips the offline queue and
// does not keep saves in other tabs waiting.
async function direct(action, data) {
  try {
    return await request(action, data);
  } catch (e) {
    if (e.status === 401) signedOut(e);
    throw e;
  }
}
async function request(action, data = {}) {
  let r, result;
  try {
    r = await fetch("/api", {
      method: "POST",
      headers: {
        "X-Pairlist": "1",
        ...(["upload", "voice", "todoistPreview", "todoistImport"].includes(
          action,
        )
          ? { "X-Attachment": "1" }
          : {}),
      },
      body: JSON.stringify({ ...data, action }),
      // A hung connection must not block the serialized queue forever. Files
      // and Todoist exports of up to 5 MiB take longer on a slow uplink.
      signal: [
        "upload",
        "download",
        "todoistPreview",
        "todoistImport",
      ].includes(action)
        ? undefined
        : // The server gives the speech service up to 55 seconds.
          AbortSignal.timeout?.(action === "voice" ? 70000 : 20000),
    });
    result = await r.json();
  } catch {
    // Timeouts and non-JSON proxy pages count as "offline", like fetch failures.
    throw new TypeError("Server unreachable");
  }
  // Server errors are temporary: keep queued edits and show the cached state.
  if (r.status >= 500) throw new TypeError("Server unreachable");
  if (!r.ok)
    throw Object.assign(Error(result.error), {
      status: r.status,
      setup: result.setup,
    });
  return result;
}
// While no account exists, a server with a setup password asks for it
// instead of an invitation and creates the first account.
let setup = false;
function auth(register = false) {
  register ||= setup;
  document.title = "Pairlist";
  root.innerHTML = `<section class="welcome" role="main"><header>${brand}${language()}</header><form><div>${seal}<h1>${setup ? L("Set up Pairlist") : register ? L("Create your account") : L("Welcome back")}</h1>
 ${setup ? '<p class="intro">' + L("Create the first account. Enter the setup password you chose when deploying Pairlist, the ADMIN_TOKEN.") + "</p>" : ""}
 <label>${L("Username")}<input name="name" autocomplete="username" required autofocus></label>
 <label>${L("Password")}<input name="password" type="password" minlength="10" autocomplete="${register ? "new" : "current"}-password" required></label>
 ${setup ? "<label>" + L("Setup password") + '<input name="code" type="password" autocomplete="off" required></label>' : register ? "<label>" + L("Invitation code") + '<input name="code" required></label>' : ""}
 ${!register ? btn("reset", L("Forgot password?")) : ""}
 <p class="problem" aria-live="assertive"></p>
 <button class="primary">${register ? L("Create account") : L("Sign in")}</button>
 ${setup ? "" : btn(register ? "login" : "register", register ? L("Already registered? Sign in") : L("Have an invitation? Create account"))}
 ${native ? btn("server", L("Change server"), "server") : ""}</div></form></section>`;
  lucide.createIcons({ root });
  $("form").onsubmit = async (e) => {
    e.preventDefault();
    const problem = e.target.querySelector(".problem");
    problem.textContent = "";
    const fields = Object.fromEntries(new FormData(e.target));
    try {
      await api(register ? "register" : "login", fields);
    } catch (err) {
      // Stays until the next try, unlike a toast.
      problem.textContent = L(err.message);
      return;
    }
    // Kept until the next state load, so a failed load or a reload still
    // adds the starter tasks.
    if (register) localStorage.setItem(STARTER, String(fields.name).trim());
    setup = false;
    await refresh(true);
  };
}
const local = (d) => new Date(d - d.getTimezoneOffset() * 60000).toISOString();
const today = () => local(new Date()).slice(0, 10);
const title = (p) => state.projects.find((x) => x.id === p)?.name || L("Inbox");
// Sidebar views in this order: search first, then the task views, reports last.
const tabs = {
  Search: "search",
  Inbox: "inbox",
  Today: "calendar-check",
  Upcoming: "calendar-days",
  Calendar: "calendar-range",
  Filters: "sliders-horizontal",
  Activity: "history",
};
function matches(t, v, now = today()) {
  if (v === "Search")
    return [
      ...[t.title, t.notes, t.section, t.labels, title(t.p)],
      ...Object.values(cardOf(t) || {}),
    ]
      .join(" ")
      .toLowerCase()
      .includes(query.toLowerCase());
  if (t.done) return false;
  if (v === "Calendar") return t.due === prefs.date;
  if (v === "Filters") return filterTask(t, state.me.id, now);
  if (v === "Today") return t.due && t.due <= now;
  if (v === "Upcoming") return t.due >= now;
  return t.p === (v === "Inbox" ? 0 : v);
}
// The project on screen, 0 in the inbox.
const here = () => (view === "Inbox" ? 0 : view);
// Completed tasks of a project, of the inbox (0) or of "Today".
const finishedIn = (t, id) =>
  t.done && (id === "Today" ? day(new Date(t.doneAt)) === today() : t.p === id);
const nav = (v, label, i, extra = "") => {
  const now = today(),
    count = ["Activity", "Filters", "Search"].includes(v)
      ? ""
      : state.tasks.filter((t) => matches(t, v, now)).length || "";
  return `<button type="button" ${v === view ? 'class="active" aria-current="page"' : ""} data-a="go:${v}" aria-label="${esc(label)}${count && ", " + count}">${icon(i)}<span class="name">${esc(label)}</span>${extra}<small>${count}</small></button>`;
};
const projectDots = (p) =>
  `<button type="button" class="only dots" data-a="projectMenu:${p.id}" aria-haspopup="menu" aria-expanded="false" aria-label="${L("Options for")} ${esc(p.name)}">${icon("ellipsis")}</button>`;
const projectRow = (p) =>
  nav(p.id, p.name, "hash", isShared(p) ? icon("users") : "") + projectDots(p);
// The projects as a tree. Holding one moves it, see installProjectDrag().
function projectList(tree, foldable, label = L("Projects")) {
  return `<nav class="projects" aria-label="${label}">${tree
    .filter((x) => !x.hidden)
    .map(({ p, depth }) => {
      const parent =
        foldable && state.projects.some((x) => (x.parent || 0) === p.id);
      return `<div class="project ${parent ? "parent" : ""}" data-project="${p.id}" data-depth="${depth}">${projectRow(p)}${parent ? `<button type="button" class="only fold" data-a="foldProject:${p.id}" aria-expanded="${!foldedProjects.has(p.id)}" aria-label="${L("Subprojects")}: ${esc(p.name)}">${icon("chevron-down")}</button>` : ""}</div>`;
    })
    .join("")}</nav>`;
}
// Favorite projects come first in a group of their own and stay in the full list.
function projectNav() {
  const favorites = state.projects.filter((x) => x.favorite);
  return `${favorites.length ? `<header>${L("Favorites")}</header><nav aria-label="${L("Favorites")}">${favorites.map((x) => `<div class="project">${projectRow(x)}</div>`).join("")}</nav>` : ""}
 <header><button type="button" data-a="go:Projects" ${view === "Projects" ? 'class="heading active" aria-current="page"' : 'class="heading"'}>${L("Projects")}</button>${btn("new", L("New"), "plus", "only")}</header>
 ${projectList(projectTree(state.projects, foldedProjects), true)}`;
}
// All projects on a page of their own, to find, add and arrange them.
function showProjects() {
  const q = projectQuery.trim().toLowerCase(),
    tree = projectTree(state.projects),
    found = q
      ? tree
          .filter((x) => x.p.name.toLowerCase().includes(q))
          .map((x) => ({ ...x, depth: 0 }))
      : tree;
  $("article").innerHTML =
    `<div class="browse">${found.length ? projectList(found, false, L("All projects")) : `<div class="empty">${seal}<h2>${L("No projects")}</h2></div>`}${btn("new", L("Add project"), "plus", "add")}</div>`;
  $(".view-meta").textContent = plural(
    found.length,
    "{n} project",
    "{n} projects",
  );
}
function installProjectDrag() {
  for (const el of document.querySelectorAll(".projects")) {
    const page = view === "Projects" && el.closest("article"),
      off = offlineStatus().offline || (page && projectQuery.trim());
    installDrag(
      el,
      off
        ? []
        : projectTree(state.projects, page ? undefined : foldedProjects).map(
            ({ p, depth, hidden }) => ({
              task: { id: p.id, parent: p.parent || 0, section: "" },
              section: "",
              depth,
              hidden,
            }),
          ),
      moveProject,
      true,
    );
  }
}
function saveFoldedProjects() {
  localStorage.setItem("foldedProjects", JSON.stringify([...foldedProjects]));
}
// Puts a project where it was dropped. Where it lies is personal, so this also
// works for a project of someone else.
async function moveProject({ id, ids, parent }) {
  const place = (ids) => {
    const next = ids[ids.indexOf(id) + 1];
    return next && { above: next };
  };
  const p = state.projects.find((x) => x.id === id),
    before = {
      id,
      parent: p.parent || 0,
      ...place(
        state.projects
          .filter((x) => (x.parent || 0) === (p.parent || 0))
          .map((x) => x.id),
      ),
    },
    spot = { id, parent, ...place(ids) };
  // Discard any state request already in flight with the old order.
  revision++;
  foldedProjects.delete(parent);
  saveFoldedProjects();
  const rest = state.projects.filter((x) => x !== p),
    at = rest.findIndex((x) => x.id === spot.above);
  rest.splice(at < 0 ? rest.length : at, 0, { ...p, parent });
  state.projects = projectTree(rest).map((x) => x.p);
  const saved = api("moveProject", spot);
  render();
  try {
    await saved;
  } catch (err) {
    await refresh(true);
    throw err;
  }
  undos.push(async () => void (await api("moveProject", before)));
}
// The menu of a project opens from its three dots or with a right click.
// Above the open project it is about what is inside, so it adds sections
// instead of projects, and shows the shortcuts that work there.
function projectMenu(p, button, point) {
  if (!p) {
    const id = button.dataset.a === "projectMenu:Today" ? "Today" : 0;
    return openMenu(L(id || "Inbox"), [doneAndHistory(id)], button, point);
  }
  const own = p.owner === state.me.id,
    inside = button.closest(".view-top"),
    add = (spot) => () => project({}, { [spot]: p.id });
  const groups = [
    !inside && [
      [L("Add project above"), "arrow-up", add("above")],
      [L("Add project below"), "arrow-down", add("below")],
    ],
    [
      [L("Edit"), "pencil", () => editProject(p, "name"), "project"],
      p.favorite
        ? [
            L("Remove from favorites"),
            "star-off",
            () => act("favorite:" + p.id),
          ]
        : [L("Add to favorites"), "star", () => act("favorite:" + p.id)],
      inside && [
        L("Add section"),
        "list-plus",
        () => act("section"),
        "section",
      ],
    ],
    [
      own && [
        L("Share"),
        "user-plus",
        () => editProject(p, "members"),
        "share",
      ],
    ],
    [
      [
        L("Copy link to project"),
        "link",
        () => copyHash("project-" + p.id),
        "copyLink",
      ],
    ],
    doneAndHistory(p.id),
    [own && [L("Delete"), "trash-2", () => act("removeProject:" + p.id)]],
  ]
    .filter(Boolean)
    .map((group) =>
      group.filter(Boolean).map((x) => {
        if (!Array.isArray(x)) return x;
        const [name, i, run, command] = x;
        return {
          name,
          icon: icon(i),
          run,
          command: inside && command,
          danger: i === "trash-2",
        };
      }),
    )
    .filter((group) => group.length);
  openMenu(p.name, groups, button, point);
}
document.addEventListener(
  "contextmenu",
  (/** @type {Targeted<MouseEvent>} */ e) => {
    const row = e.target.closest(".project"),
      dots = row?.querySelector(".dots"),
      p = dots && projectOf(dots);
    if (!p) return;
    e.preventDefault();
    // A finger that rests on a project moves it.
    if (!isDragging()) projectMenu(p, dots, { x: e.clientX, y: e.clientY });
  },
);
const projectOf = (dots) =>
  state.projects.find((x) => "projectMenu:" + x.id === dots.dataset.a);
async function toggleDone(id) {
  const show = !withDone.delete(id);
  if (show) withDone.add(id);
  localStorage.setItem("withDone", JSON.stringify([...withDone]));
  if (here() === id) list();
  else await go(id || "Inbox");
  if (show && !state.tasks.some((t) => finishedIn(t, id)))
    message(L("Nothing completed here yet"));
}
const doneAndHistory = (id) => [
  {
    name: withDone.has(id)
      ? L("Hide completed tasks")
      : L("Show completed tasks"),
    icon: icon("circle-check"),
    run: () => toggleDone(id),
  },
  {
    name: L("Show activity"),
    icon: icon("history"),
    run() {
      Object.assign(reportPrefs, {
        p: id === "Today" ? "" : String(id),
        who: "",
        kind: "",
        days: id === "Today" ? "1" : "",
      });
      return go("Activity");
    },
  },
];
// Phones show these four in the bottom bar. Every other view belongs to
// "Lists": it keeps that item active and gets a back arrow.
/** @type {Record<string, [icon: string, name: () => string]>} */
const barViews = {
  Inbox: ["inbox", () => L("Inbox")],
  Today: ["calendar-check", () => L("Today")],
  Upcoming: ["calendar-days", () => L("Upcoming")],
  Lists: ["menu", () => L("Lists")],
};
function tabBar() {
  const current = view in barViews ? view : "Lists";
  return (
    `<nav class="tabbar" aria-label="${L("Main navigation")}">` +
    Object.entries(barViews)
      .map(
        ([v, [i, name]]) =>
          `<button type="button" data-a="go:${v}" ${v === current ? 'aria-current="page"' : ""}><span class="pill">${icon(i)}</span><span>${name()}</span></button>`,
      )
      .join("") +
    "</nav>"
  );
}
function browse() {
  const unread = state.notices.length;
  return `<div class="browse"><div class="browse-top"><button type="button" class="browse-account" data-a="account" aria-label="${esc(state.me.name)}">${avatar(state.me.name, "me")}<strong>${esc(state.me.name)}</strong></button>${btn("notices", L("Notifications") + (unread ? " · " + unread : ""), "bell", "only bell" + (unread ? " unread" : ""))}</div>
 <nav aria-label="${L("Views")}">${["Search", "Calendar", "Filters", "Activity"]
   .map((v) => nav(v, L(v), tabs[v]))
   .join("")}</nav>
 ${projectNav()}${btn("go:Projects", L("Manage projects"), "pencil", "quiet manage")}</div>`;
}
// Redrawing drops the focus. Returns a function that puts it back: on the
// same control, or on the row that moved up into its place.
function holdFocus() {
  // An open menu belongs to a row that is about to be replaced.
  closeMenu();
  const el = /** @type {HTMLElement} */ (document.activeElement),
    row = el.closest(".row");
  if (!root.contains(el) || !el.matches(":focus-visible")) return () => {};
  const at = rows().indexOf(row),
    part = [".check", ".dots"].find((x) => el.matches(x)),
    action = el.dataset.a,
    // A favorite project has two links, the open one also has a menu in the
    // header. Stay on the one in use.
    inHeader = (x) => !!x.closest(".view-actions"),
    header = inHeader(el),
    twins = () =>
      [...document.querySelectorAll(`[data-a="${action}"]`)].filter(
        (x) => inHeader(x) === header,
      ),
    twin = action ? twins().indexOf(el) : 0;
  return () => {
    if (root.contains(document.activeElement)) return;
    const same = row && $(`article [data-task="${row.dataset.task}"]`),
      next =
        same?.querySelector(part || ".body") ||
        (row
          ? rows()
              .at(Math.min(at, rows().length - 1))
              ?.querySelector(".body")
          : action && (twins()[twin] || twins().at(-1)));
    next?.focus({ preventScroll: true });
  };
}
const rows = () => [...document.querySelectorAll("article .row")];
function render() {
  const restoreFocus = holdFocus();
  renderedOffline = offlineStatus().offline;
  if (
    prefs.scope &&
    prefs.scope !== "0" &&
    !state.projects.some((p) => p.id === +prefs.scope)
  )
    prefs.scope = "";
  if (
    prefs.tag &&
    !state.tasks.some((t) => (t.labels || "").split(" ").includes(prefs.tag))
  )
    prefs.tag = "";
  if (typeof view === "number" && !state.projects.some((p) => p.id === view)) {
    view = "Inbox";
    history.replaceState(null, "", addressOf(view));
  }
  if (+reportPrefs.p && !state.projects.some((p) => p.id === +reportPrefs.p))
    reportPrefs.p = "";
  if (
    ![
      state.me.id,
      ...state.projects.flatMap((x) => projectPeople(x).map((y) => y.id)),
    ]
      .map(String)
      .includes(reportPrefs.who)
  )
    reportPrefs.who = "";
  const p = state.projects.find((x) => x.id === view);
  const people = isShared(p)
    ? '<span class="avatars">' +
      avatar(state.me.name, "me") +
      projectPeople(p)
        .filter((x) => x.id !== state.me.id)
        .map((x) => avatar(x.name, "partner"))
        .join("") +
      "</span>"
    : "";
  const unread = state.notices.length;
  document.title = (p ? p.name : L(String(view))) + " · Pairlist";
  root.innerHTML = `<aside><div class="top">${brand}${btn("notices", L("Notifications") + (unread ? " · " + unread : ""), "bell", "only bell" + (unread ? " unread" : ""))}</div>
 ${btn("add", L("Add task"), "plus", "add")}
 <nav aria-label="${L("Views")}">${Object.entries(tabs)
   .map(([v, i]) => nav(v, L(v), i))
   .join("")}</nav>
 ${projectNav()}
 <div class="foot"><div id="server-hint" hidden></div>${btn("account", esc(state.me.name), "circle-user-round", "account")}</div></aside>
 <main><header class="view-head"><div class="view-top">${view in barViews ? "" : btn("go:Lists", L("Back"), "arrow-left", "only mobile")}<h1>${esc(p ? p.name : L(String(view)))}</h1>
 ${p ? `<div class="view-actions">${people}<button type="button" class="only favorite" data-a="favorite:${p.id}" aria-pressed="${!!p.favorite}" aria-label="${L("Favorite")}" title="${p.favorite ? L("Remove from favorites") : L("Add to favorites")}">${icon("star")}</button>${p.owner === state.me.id ? btn("editProject", isShared(p) ? L("Manage") : L("Share"), "users") : ""}${projectDots(p)}</div>` : view === "Inbox" || view === "Today" ? `<div class="view-actions">${projectDots({ id: here(), name: L(view) })}</div>` : ""}</div><p class="view-meta"></p><button type="button" class="sorted" data-a="unsort" hidden></button><div class="progress" hidden><i></i></div></header>
 ${view === "Search" ? '<input id="query" aria-label="' + L("Search") + '" placeholder="' + L("Search tasks, notes and projects") + '"  type="search" value="' + esc(query) + '">' : view === "Projects" ? `<input id="project-query" type="search" aria-label="${L("Search projects")}" placeholder="${L("Search projects")}" value="${esc(projectQuery)}">` : ""}
 <button id="sync-status" data-a="sync" hidden></button>
 <div id="update-line" hidden></div>
 ${view === "Calendar" ? calendar(state.tasks, today()) : view === "Filters" ? filters(state) : view === "Activity" ? reportFilters(state) : ""}
 <button id="push-status" type="button" data-a="notify" hidden></button>
 <article></article>${!["Search", "Activity", "Projects"].includes(String(view)) ? btn("add", L("Add task"), "plus", "add") + btn("add", L("Add task"), "plus", "fab only") : ""}</main>${tabBar()}${selectionBar()}`;
  lucide.createIcons({ root });
  const fab = $(".fab");
  if (fab && canSpeak()) holdToSpeak(fab, () => act("voice"));
  showPushStatus();
  syncStatus();
  showUpdate();
  if ($("#query"))
    $("#query").oninput = (e) => {
      query = e.target.value;
      clearTimeout(searching);
      searching = setTimeout(() => view === "Search" && state && list(), 120);
    };
  if ($("#project-query"))
    $("#project-query").oninput = (e) => {
      projectQuery = e.target.value;
      list();
    };
  list();
  installProjectDrag();
  restoreFocus();
}
function syncStatus() {
  const banner = $("#sync-status");
  if (!banner) return;
  const { offline, pending, conflict } = offlineStatus();
  banner.hidden = !(offline || pending || conflict);
  banner.textContent = conflict
    ? L("Review conflict") + " · " + L(conflict)
    : (offline ? "Offline" : L("Sync")) +
      " · " +
      plural(pending, "{n} pending", "{n} pending");
}
// Inbox and projects have an order of their own.
const sortable = () => view === "Inbox" || typeof view === "number";
const movable = () =>
  sortable() && !sorts.has(view) && !offlineStatus().offline;
const byPosition = (a, b) =>
  (a.pos ?? Number.MAX_SAFE_INTEGER) - (b.pos ?? Number.MAX_SAFE_INTEGER) ||
  byUrgency(a, b);
const byUrgency = (a, b) =>
  (a.due || "z").localeCompare(b.due || "z") || a.priority - b.priority;
// Nobody in particular: both of two people, or everyone in a larger project.
const anyone = (p) => L(projectPeople(p).length > 2 ? "Everyone" : "Both");
const personName = (t) => {
  const p = state.projects.find((x) => x.id === t.p);
  return !t.assigned
    ? "\uffff"
    : projectPeople(p).find((x) => x.id === t.assigned)?.name || state.me.name;
};
const sortings = {
  due: ["Sorted by date", byUrgency],
  priority: ["Sorted by priority", (a, b) => a.priority - b.priority],
  name: ["Sorted by name", (a, b) => a.title.localeCompare(b.title, lang)],
  person: [
    "Sorted by assignee",
    (a, b) => personName(a).localeCompare(personName(b), lang),
  ],
};
// The loaded events for the filters of the report. Until the server answers,
// and offline, the newest ones that came with the state stand in.
let report = null;
async function loadReport(before) {
  const current = report,
    query = reportQuery(reportPrefs);
  let page;
  try {
    page = await api("activity", { ...query, before });
  } catch (e) {
    // The next redraw tries again.
    current.latest = null;
    if (e instanceof TypeError && !before) return;
    throw e;
  }
  if (report !== current) return;
  const last = page.at(-1)?.id,
    full = page.length === 50;
  if (before) {
    // The button may have been pressed twice.
    current.items.push(
      ...page.filter((h) => h.id < (current.items.at(-1)?.id ?? before)),
    );
    current.more = full;
  } else {
    const older = full ? current.items.filter((h) => h.id < last) : [];
    current.items = [...page, ...older];
    current.more = full && (current.more ?? true);
  }
  if (view === "Activity") list();
}
function showReport() {
  const query = reportQuery(reportPrefs),
    // Events of a project that is gone, or no longer shared, go with it.
    key = JSON.stringify([query, state.projects.map((p) => p.id)]),
    latest = state.history?.[0]?.id ?? 0;
  if (report?.key !== key)
    report = {
      key,
      items: (state.history || []).filter((h) => inReport(h, query)),
    };
  const { items, more } = report;
  $("article").innerHTML =
    historyList(items, state, more) +
      (more ? btn("older", L("Load more"), "", "older") : "") ||
    `<div class="empty">${seal}<h2>${L("No activity")}</h2></div>`;
  if (report.latest === latest) return;
  report.latest = latest;
  void loadReport();
}
function list() {
  const restoreFocus = holdFocus(),
    article = $("article");
  redrawTask?.();
  if (view === "Lists") {
    article.innerHTML = browse();
    viewMeta();
    $(".view-meta").textContent = "";
    lucide.createIcons({ root: article });
    installProjectDrag();
    return;
  }
  if (view === "Projects") {
    viewMeta();
    showProjects();
    lucide.createIcons({ root: article });
    installProjectDrag();
    restoreFocus();
    return;
  }
  if (view === "Activity") {
    showReport();
    viewMeta();
    lucide.createIcons({ root: article });
    restoreFocus();
    return;
  }
  const sorting = sortable() && sortings[sorts.get(view)];
  const order = sorting?.[1] || (sortable() ? byPosition : byUrgency);
  const now = today();
  const items = state.tasks
    .filter(
      (t) =>
        matches(t, view, now) ||
        (withDone.has(here()) && finishedIn(t, here())),
    )
    .sort(
      (a, b) =>
        a.done - b.done ||
        (a.done && b.doneAt - a.doneAt) ||
        order(a, b) ||
        byPosition(a, b),
    );
  const sorted = $(".sorted");
  sorted.hidden = !sorting;
  if (sorting) {
    sorted.innerHTML = icon("arrow-down-up") + L(sorting[0]) + icon("x");
    lucide.createIcons({ root: sorted });
  }
  if (view === "Filters" || view === "Search") {
    const count = $('[data-a="go:' + view + '"] small');
    // Like "open" in the subtitle: completed matches do not count.
    const open = items.filter((t) => !t.done).length;
    if (count) count.textContent = open || "";
  }
  const entries = renderRows(items);
  viewMeta(items);
  installDrag(
    article,
    movable() ? entries : [],
    (target) => place(target, { dragged: true }),
    false,
    sidebarTarget,
  );
  paintSelection();
  lucide.createIcons({ root: article });
  restoreFocus();
}
// A task held over the sidebar goes into the inbox or the project below the
// pointer, or gets today's date. Anywhere else in the sidebar it goes back.
function sidebarTarget(x, y, { id }) {
  const hit = document.elementFromPoint(x, y);
  if (!hit?.closest("aside")) return;
  // A project row also counts over its menu and fold buttons.
  const el =
      hit.closest(".project")?.querySelector('[data-a^="go:"]') ||
      hit.closest('[data-a^="go:"]'),
    to = el?.dataset.a.slice(3),
    p = to === "Inbox" ? 0 : +to,
    t = byId(id);
  if (to === "Today" && t.due !== today())
    return { el, drop: () => edit([t], () => ({ due: today() })) };
  if ((to === "Inbox" || state.projects.some((x) => x.id === p)) && t.p !== p)
    return { el, drop: () => move([t], p, "") };
  return {};
}
// Everything the server expects when a task is saved.
function fields(t) {
  const { id, v, title, notes, p, due, alarm, priority, assigned } = t;
  const { repeat, zone, interval, fromDone, parent, labels, section } = t;
  const { place = "", card = "", until } = t;
  return {
    ...{ id, v, title, notes, p, due, alarm, priority, assigned },
    ...{ repeat, zone, interval, fromDone, until, parent, labels },
    ...{ section, place, card },
  };
}
// The open tasks next to `t`, in their own order.
const siblings = (t) =>
  state.tasks
    .filter(
      (x) =>
        !x.done &&
        x.p === t.p &&
        x.parent === t.parent &&
        x.section === t.section,
    )
    .sort(byPosition)
    .map((x) => x.id);
// Puts the task `id` where `ids` says, after dragging or moving it with the
// keys. Dragging can also give it another parent.
// A place is stored as text: { name, lat, lon, radius, leave }.
const placeOf = (t) => (t.place ? JSON.parse(t.place) : null);
async function place({ ids, id, section, parent }, { dragged = false } = {}) {
  if (ids.some((id) => id < 0)) return message(L("Sync first"));
  // Discard any state request already in flight with the old order.
  revision++;
  const owner = state.me.id;
  const order = new Map(ids.map((id, i) => [id, i]));
  const task = byId(id);
  section ??= task.section;
  parent ??= task.parent;
  const before = {
    section: task.section,
    parent: task.parent,
    ids: siblings(task),
  };
  // Requests run one after another, so the order sees the new place.
  let replaced = null;
  if (section !== task.section || parent !== task.parent) {
    replaced = api("save", { ...fields(task), section, parent });
    task.parent = parent;
    folded.delete(parent);
    // Subtasks follow their parent into the new section.
    for (const row of [task, ...descendants(state.tasks, id)])
      row.section = section;
  }
  for (const row of state.tasks)
    if (order.has(row.id)) row.pos = order.get(row.id);
  // Queue the order before anything waits, so a poll cannot undo it.
  const saved = api("order", { ids, accountId: owner });
  // A dragged task is already in its place, only the keys need an animation.
  void transition(
    () => {
      // A failed request may have signed the user out meanwhile.
      if (state) list();
    },
    { animate: !dragged },
  );
  if (!dragged)
    message(
      L("Position {n} / {count}", {
        n: order.get(id) + 1,
        count: ids.length,
      }),
    );
  try {
    await replaced;
    await saved;
    // Pull the versions the server bumped on the moved subtree.
    if (replaced) await refresh();
  } catch (err) {
    await refresh(true);
    throw err;
  }
  undos.push(async () => {
    const now = byId(id),
      { section, parent, ids } = before;
    if (!now) return;
    if (now.section !== section || now.parent !== parent)
      await api("save", { ...fields(now), section, parent });
    await api("order", { ids, accountId: state.me.id });
    return id;
  });
}
let lastRatio = null,
  growBar = false;
// The tasks being completed or reopened. The value says whether the check
// shows as ticked, which ends once the server has answered.
const toggling = new Map();
// Date line under the heading; in "Today" also the progress bar.
function viewMeta(items) {
  const meta = $(".view-meta"),
    bar = $(".progress");
  if (!meta) return;
  let text = new Date().toLocaleDateString(lang, {
    weekday: "long",
    day: "numeric",
    month: "long",
  });
  let progress = null;
  if (view === "Today") {
    // A reopened task counts as open, not as done.
    const open = new Set(items.filter((t) => !t.done).map((t) => t.id));
    progress = todayProgress(
      (state.history || []).filter((h) => !open.has(h.task)),
      open.size,
      today(),
    );
  }
  if (progress)
    text +=
      " · " +
      plural(progress.done, "{n} done", "{n} done") +
      ", " +
      plural(progress.open, "{n} open", "{n} open");
  else if (items)
    text +=
      " · " +
      plural(items.filter((t) => !t.done).length, "{n} open", "{n} open");
  meta.textContent = text;
  bar.hidden = !progress;
  const fill = bar.firstElementChild;
  if (progress) {
    // Start from the last width so the bar grows instead of jumping.
    // Only after the user's own action; polling redraws it in place.
    if (growBar && lastRatio !== null) {
      fill.style.width = lastRatio * 100 + "%";
      fill.getBoundingClientRect();
    }
    fill.style.width = progress.ratio * 100 + "%";
  }
  lastRatio = progress?.ratio ?? null;
}
// Only refreshes after the user's own action animate; polling never does.
// The theme belongs to the account and follows it to every device. Light or
// dark stays with the device. Servers before this feature send no theme.
async function syncTheme({ id, theme }) {
  const chosen = localStorage.getItem("palette"),
    unsent = localStorage.getItem("paletteUnsentFor") === String(id);
  if (theme === undefined || offlineStatus().offline) return;
  if (unsent || (!theme && chosen)) {
    await api("theme", { theme: chosen });
    if (localStorage.getItem("palette") === chosen)
      localStorage.removeItem("paletteUnsentFor");
  } else if (theme && theme !== chosen) {
    localStorage.setItem("palette", theme);
    localStorage.removeItem("paletteUnsentFor");
    applyTheme();
  }
}
async function refresh(force = false, animate = false) {
  const id = ++revision,
    next = await api("state");
  if (id !== revision) return;
  void syncTheme(next.me).catch(() => {});
  if (
    force ||
    JSON.stringify(next) !== JSON.stringify(state) ||
    renderedOffline !== offlineStatus().offline ||
    lastDay !== today()
  ) {
    if (state && state.me.id !== next.me.id) resetAccount();
    lastDay = today();
    const verifyPush =
        force ||
        state?.me.id !== next.me.id ||
        state?.pushEnabled !== next.pushEnabled,
      first = !state;
    state = next;
    // A reload or a link starts right in its view.
    if (first) view = viewOf(linkedHash()) ?? view;
    native?.sync(
      JSON.stringify(
        state.tasks
          .filter(
            (t) =>
              !t.done &&
              t.alarm > Date.now() &&
              (!t.assigned || t.assigned === state.me.id),
          )
          .map(({ id, title, alarm }) => ({ id, title, alarm }))
          .concat(
            state.notices.map((n) => ({
              id: -n.id,
              title: n.actor + " → " + n.title,
              alarm: 0,
              notice: true,
            })),
          ),
      ),
    );
    await transition(
      () => {
        // A redrawn search field starts with its cursor in front of the text.
        const { id, selectionStart, selectionEnd, selectionDirection } =
          /** @type {HTMLInputElement} */ (document.activeElement);
        growBar = animate;
        render();
        growBar = false;
        const field = ["query", "project-query"].includes(id) && $("#" + id);
        if (!field) return;
        field.focus();
        field.setSelectionRange(
          selectionStart,
          selectionEnd,
          selectionDirection,
        );
      },
      { animate },
    );
    if (verifyPush) void checkPush();
    openLink();
    void seedStarter();
  } else syncStatus();
  void askUpdates().catch(() => {});
}
// After a registration in this browser, the inbox starts with a few tasks
// that explain the basics.
async function seedStarter() {
  if (
    !takeStarter(
      localStorage,
      state.me.name,
      state.tasks.length,
      offlineStatus().pending,
    )
  )
    return;
  const tasks = starterTasks(L, {
    voice: !!state.voice && canRecord(),
    first: state.me.id === 1,
    push: !!(
      window.PushManager &&
      window.Notification &&
      navigator.serviceWorker
    ),
  });
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  try {
    // The inbox lists the newest first, so the first task is saved last.
    for (const { title, notes } of tasks.reverse())
      await api("save", {
        title,
        notes,
        p: 0,
        parent: 0,
        section: "",
        due: "",
        alarm: 0,
        priority: 4,
        assigned: 0,
        labels: "",
        repeat: "",
        interval: 1,
        fromDone: 0,
        until: "",
        zone,
      });
  } catch {
    // The marker is gone: missing starter tasks are better than doubled ones.
  }
  await refresh().catch(() => {});
}
// Closes the dialog like Escape, so a sheet with text in it can ask first.
function closeDialog() {
  if (modal.requestClose) return modal.requestClose();
  if (modal.dispatchEvent(new Event("cancel", { cancelable: true })))
    modal.close();
}
// Set while a task is open, to follow changes of its subtasks.
let redrawTask = null;
function dialog(title, html, save, extra = "") {
  // The quick-add sheet sets these for its own session only.
  modal.oncancel = modal.onclick = modal.onpointerdown = redrawTask = null;
  modal.innerHTML = `<form><header><h2>${title}</h2>${btn("close", L("Close"), "x", "only")}</header>${html}<footer>${extra}${save ? '<button class="primary">' + L("Save") + "</button>" : ""}</footer></form>`;
  // Screen readers announce the dialog by its heading. The quick-add sheet and
  // an open task name it themselves.
  const heading = modal.querySelector("h2").textContent.trim();
  if (heading) modal.ariaLabel = heading;
  else modal.removeAttribute("aria-label");
  modal.showModal();
  modal.scrollTop = 0;
  lucide.createIcons({ root: modal });
  modal.querySelector("form").onsubmit = async (e) => {
    e.preventDefault();
    if (!save) return;
    const submit = modal.querySelector(".primary");
    submit.disabled = true;
    try {
      // A save may return what to do once the list is up to date.
      const after = await save(Object.fromEntries(new FormData(e.target)));
      if (modal.open) modal.close();
      await refresh();
      if (typeof after === "function") await after();
    } finally {
      submit.disabled = false;
    }
  };
}
// `spot` puts a new project { above: id } or { below: id } another one.
function project(p = {}, spot = {}) {
  const own = !p.id || p.owner === state.me.id,
    before = (p.members ?? []).map((x) => x.name),
    next = state.projects.find((x) => x.id === (spot.above ?? spot.below)),
    parent = (p.id ? p.parent : next?.parent) || 0,
    parents = parentChoices(state.projects, p.id);
  dialog(
    p.id ? L("Project settings") : L("New project"),
    `<label>${L("Project name")}<input name="name" required maxlength="100" value="${esc(p.name)}" ${own ? "autofocus" : "readonly"}></label>
 <label>${L("Parent project")}<select name="parent">${opt(0, L("No parent"), parent) + parents.map((x) => opt(x.p.id, "\u2003".repeat(x.depth) + x.p.name, parent)).join("")}</select></label>
 ${p.importNotes ? '<details class="import-notes"><summary>' + L("Todoist project comments") + "</summary><p>" + esc(p.importNotes) + "</p></details>" : ""}
 ${p.id && own ? "<label>" + L("Share with") + '<input name="members" autocomplete="off" placeholder="' + L("Usernames, separated by commas") + '"  value="' + esc(before.join(", ")) + '"></label><div class="chips member-suggestions" role="group" aria-label="' + L("Suggestions") + '"></div><small>' + L("They can edit all tasks. Remove a name to revoke access.") + "</small>" : ""}`,
    async ({ members, ...data }) => {
      const to = +data.parent,
        moved = to !== parent;
      // Sent only when changed, so renaming keeps whoever joined meanwhile.
      let names;
      if (own && p.id) {
        const typed = [
            ...new Map(
              members
                .split(",")
                .map((x) => x.trim())
                .filter(Boolean)
                .map((x) => [x.toLowerCase(), x]),
            ).values(),
          ],
          has = (list, name) =>
            list.some((x) => x.toLowerCase() === name.toLowerCase()),
          added = typed.filter((x) => !has(before, x)),
          removed = before.filter((x) => !has(typed, x));
        if (added.length || removed.length) {
          if (
            !confirm(
              [
                added.length &&
                  L("Share all project tasks with {names}?", {
                    names: added.join(", "),
                  }),
                removed.length &&
                  L("Remove access for {names}?", {
                    names: removed.join(", "),
                  }),
              ]
                .filter(Boolean)
                .join("\n"),
            )
          )
            throw Error("No changes made");
          names = typed;
        }
      }
      if (own)
        await api("project", {
          id: p.id,
          ...data,
          members: names,
          // Left alone it stays out: it may have moved on another device.
          parent: !p.id || moved ? to : undefined,
          // In another project the place next to the sibling means nothing.
          ...(!moved && spot),
        });
      else if (moved) await api("moveProject", { id: p.id, parent: to });
      // Show where it went.
      for (
        let at = to;
        at;
        at = state.projects.find((x) => x.id === at)?.parent
      )
        foldedProjects.delete(at);
      saveFoldedProjects();
    },
    p.id && own
      ? btn("removeProject:" + p.id, L("Delete"), "trash-2", "danger")
      : "",
  );
  const members = /** @type {HTMLInputElement | null} */ (
      modal.querySelector('[name="members"]')
    ),
    offered = /** @type {HTMLElement} */ (
      modal.querySelector(".member-suggestions")
    );
  if (!members) return;
  // People from the other projects, as buttons below the field.
  const offer = () => {
    const names = memberSuggestions(state.projects, state.me.id, members.value);
    offered.innerHTML = names
      .map((x) => `<button type="button" class="chip">${esc(x)}</button>`)
      .join("");
    for (const [i, el] of [...offered.children].entries())
      /** @type {HTMLElement} */ (el).onclick = () => {
        members.value = pickMember(members.value, names[i]);
        members.focus();
        offer();
      };
  };
  // Keep the focus, and with it the keyboard, in the field.
  offered.onpointerdown = offered.onmousedown = (e) => e.preventDefault();
  members.oninput = offer;
  offer();
}
const opt = (n, s, v) =>
  `<option value="${esc(n)}" ${n === v ? "selected" : ""}>${esc(s)}</option>`;
function account() {
  dialog(
    esc(state.me.name),
    language() +
      themePicker() +
      appearance() +
      (native?.live
        ? '<label class="literal"><input id="live" type="checkbox" ' +
          (native.isLive() ? "checked" : "") +
          ">" +
          L("Live background notifications") +
          "</label>"
        : "") +
      btn("recovery", L("Recovery code"), "key-round") +
      btn("notify", L("Enable reminders"), "bell") +
      btn("help", L("Keyboard shortcuts"), "keyboard", "wide") +
      btn("todoist", L("Import from Todoist"), "list-plus") +
      (releaseNotes.length ? btn("news", L("What’s new"), "history") : "") +
      (lacking(published, state.release).length
        ? btn("serverUpdate", L("Update your server"), "arrow-up")
        : "") +
      (state.me.id === 1
        ? btn("invite", L("Invite partner"), "user-plus") +
          btn("voiceSettings", L("Voice input"), "mic")
        : // The first account sets up the speech service for everyone on the server.
          `<p class="voice-status">${icon("mic")}<span>${L("Voice input")}<small>${
            state.voice
              ? L("Set up on this server")
              : L(
                  "Not set up yet. The first account on this server can turn it on.",
                )
          }</small></span></p>`) +
      (native ? btn("server", L("Change server"), "server") : "") +
      btn("logout", L("Sign out"), "log-out"),
  );
}
// A one-use code shows in full, wrapped if needed, with a button that copies it.
// An invitation can also go to another app; a recovery code stays here.
/** @param {string} title @param {string} text @param {string} label @param {string} code @param {boolean} [share] */
function showCode(title, text, label, code, share = false) {
  dialog(
    title,
    `<p>${text}</p><code class="code" aria-label="${label}">${esc(code)}</code>`,
    null,
    (share && navigator.share ? btn("shareCode", L("Share"), "share-2") : "") +
      btn("copyCode", L("Copy code"), "copy", "primary"),
  );
  /** @type {HTMLButtonElement} */ (
    modal.querySelector('[data-a="copyCode"]')
  ).focus();
}
document.onclick = (/** @type {Targeted<PointerEvent>} */ e) => {
  const button = e.target.closest("[data-a]");
  if (toast.contains(button)) toast.hidden = true;
  if (button) return act(button.dataset.a, button);
};
// Each view is a step in the history of the browser, so Back leads to the one
// before, at the place it was left. `back` says that the browser is already at
// that step. It would scroll before the list is drawn, so this is done here.
history.scrollRestoration = "manual";
async function go(next, { back = false } = {}) {
  selected.clear();
  allDone = false;
  // The new list starts at its top. Focus in the sidebar stays there.
  cursor = 0;
  if (document.activeElement.closest("article"))
    /** @type {HTMLElement} */ (document.activeElement).blur();
  await transition(
    () => {
      const step = !back && next !== view;
      if (step) {
        history.replaceState({ ...history.state, top: scrollY }, "");
        history.pushState({ from: view }, "", addressOf(next));
      }
      view = next;
      render();
      if (step || back)
        scrollTo({ top: history.state?.top || 0, behavior: "instant" });
    },
    { animate: true, type: "switch" },
  );
  $("#query")?.focus();
}
async function act(action, button) {
  const [a, s, version] = action.split(":"),
    id = Number(s),
    t = state?.tasks.find((x) => x.id === id);
  switch (a) {
    case "sync": {
      const status = offlineStatus();
      if (status.conflict) {
        if (
          !confirm(
            L(
              "Discard the conflicting local edit and dependent edits, then load the server version?",
            ),
          )
        )
          return;
        await resolveOffline();
      }
      await refresh(true);
      break;
    }
    case "reset":
      dialog(
        L("Reset password"),
        "<label>" +
          L("Username") +
          '<input name="name" required></label><label>' +
          L("Recovery code") +
          '<input name="code" required autocomplete="off"></label><label>' +
          L("New password") +
          '<input type="password" name="password" required minlength="10" autocomplete="new-password"></label>',
        (d) => api("reset", d),
      );
      break;
    case "recovery": {
      const title = L("Recovery code");
      dialog(
        title,
        "<p>" +
          L(
            "Creates a one-use code valid for one year. This invalidates any previous code.",
          ) +
          "</p><label>" +
          L("Password") +
          '<input type="password" name="password" required autocomplete="current-password"></label>',
        null,
        '<button class="primary">' + L("Create code") + "</button>",
      );
      // The server asks for the current password before issuing a code.
      modal.querySelector("form").onsubmit = async (e) => {
        e.preventDefault();
        const submit = modal.querySelector(".primary");
        submit.disabled = true;
        try {
          const { code } = await api(
            "recovery",
            Object.fromEntries(new FormData(e.target)),
          );
          modal.close();
          showCode(
            title,
            L(
              "Store this one-use code in your password manager. Resetting signs out every device.",
            ),
            title,
            code,
          );
        } finally {
          submit.disabled = false;
        }
      };
      break;
    }
    case "favorite":
      if (offlineStatus().offline)
        return message(L("This action requires a connection."));
      await api("favoriteProject", {
        id,
        enabled: !state.projects.find((x) => x.id === id).favorite,
      });
      await refresh();
      break;
    case "month": {
      const d = new Date(prefs.date + "T12:00");
      d.setMonth(d.getMonth() + id, 1);
      prefs.date = day(d);
      render();
      document.querySelector('[data-a="month:' + id + '"]')?.focus();
      break;
    }
    case "date":
      prefs.date = s;
      render();
      document
        .querySelector('.calendar div [data-a="date:' + s + '"]')
        ?.focus();
      break;
    case "clearFilters":
      for (const k of Object.keys(prefs)) if (k !== "date") prefs[k] = "";
      render();
      // The button is gone, so the focus moves to the first filter.
      $("[data-filter]")?.focus();
      break;
    case "go":
      // The arrow at the top goes the way Back does, instead of adding a step.
      if (s === "Lists" && history.state?.from === s) return history.back();
      await go(id || s);
      break;
    case "command":
      await commands[s]();
      break;
    case "help":
      help();
      break;
    case "unsort":
      sorts.delete(view);
      list();
      break;
    case "fold":
      fold(id);
      break;
    case "foldProject":
      foldedProjects.delete(id) || foldedProjects.add(id);
      saveFoldedProjects();
      render();
      break;
    case "menu":
      taskMenu(t, button.closest(".row"));
      break;
    case "hideDone":
      await toggleDone(here());
      break;
    case "allDone":
      allDone = true;
      list();
      break;
    case "older":
      button.disabled = true;
      await loadReport(report.items.at(-1).id).finally(
        () => (button.disabled = false),
      );
      break;
    case "projectMenu":
      projectMenu(projectOf(button), button);
      break;
    case "notices":
      dialog(
        L("Notifications"),
        state.notices
          .map((n) =>
            btn(
              "task:" + n.task,
              esc(n.title) +
                "<small>" +
                (n.kind === "done" ? L("Completed by") : L("Assigned by")) +
                " " +
                esc(n.actor) +
                "</small>",
              n.kind === "done" ? "check" : "user",
            ),
          )
          .join("") || L("No new notifications"),
        null,
        state.notices.length
          ? btn("read:" + state.notices[0].id, L("Mark as read"), "check")
          : "",
      );
      break;
    case "read":
      await api("read", { id });
      if (modal.open) modal.close();
      await refresh();
      break;
    case "section":
      dialog(
        L("Add section"),
        `<label>${L("Section name")}<input name="name" maxlength="80" required autofocus></label>`,
        (d) => api("section", { ...d, p: view }),
      );
      break;
    case "removeSection":
      if (confirm(L("Remove empty section?"))) {
        await api("section", {
          p: view,
          name: state.sections[id].name,
          remove: true,
        });
        await refresh();
      }
      break;
    case "addSection":
      // Sections only show in a project, where the view is its id.
      task({
        section: state.sections[id].name,
        p: /** @type {number} */ (view),
      });
      break;
    case "add":
      task();
      break;
    case "voice": {
      if (!canSpeak()) break;
      // From the new-task dialog the tasks go into the project chosen there.
      const chosen = modal.open
        ? /** @type {HTMLSelectElement | null} */ (
            modal.querySelector('form [name="p"]')
          )
        : null;
      await speak({
        api,
        // Answered for this account only, even if another tab switched it.
        listen: (data) => direct("voice", { ...data, accountId: state.me.id }),
        dialog,
        modal,
        message,
        reveal: revealTask,
        paintMarks,
        state,
        p: chosen ? +chosen.value : typeof view === "number" ? view : 0,
      });
      break;
    }
    case "voiceSettings":
      await voiceSettings({ api, dialog, modal });
      break;
    case "task": {
      // "Open" on a toast may still name the offline id of a task that synced since.
      const found = t || byId(serverIds.get(id));
      if (!found) return message(L("Task unavailable"));
      task(found);
      break;
    }
    case "new":
      project();
      break;
    case "editProject":
      project(state.projects.find((x) => x.id === view));
      break;
    case "toggle": {
      // One request per task, even if the row was redrawn meanwhile.
      if (toggling.has(id)) return;
      toggling.set(id, true);
      // Completing fills the check at once; the list moves after the tick.
      const row = button?.closest(".row"),
        // Ticking a subtask in an open task keeps that task open.
        inside = modal.contains(row),
        before = t && withSubtasks(t),
        known = new Set(state.tasks.map((x) => x.id)),
        ticked = row && !t?.done,
        tick =
          ticked && !matchMedia("(prefers-reduced-motion: reduce)").matches,
        started = Date.now();
      if (button) button.disabled = true;
      // With reduced motion it still fills at once, only without moving.
      // A redrawn row shows it ticked, without playing it again.
      if (ticked) row.classList.add("ticked");
      if (tick) row.classList.add("ticking");
      try {
        let result;
        try {
          result = await api("toggle", { id, v: t?.v });
        } catch (err) {
          row?.classList.remove("ticked", "ticking");
          if (button) button.disabled = false;
          // The row may have been redrawn meanwhile; redraw it unticked.
          toggling.delete(id);
          if (state) list();
          throw err;
        }
        const back = async () => {
          await latest();
          return untoggle(before, known);
        };
        if (before) undos.push(back);
        if (modal.open && !inside) modal.close();
        if (tick)
          await new Promise((done) =>
            setTimeout(done, 400 - (Date.now() - started)),
          );
        // The message comes up as the row leaves, with the way back.
        if (result.next)
          message(L("Next") + " · " + formatDate(result.next), 0, back);
        else if (before && !t.done) completed(result.below, back);
        toggling.set(id, false);
        await refresh(false, !!row && !inside);
      } finally {
        toggling.delete(id);
      }
      break;
    }
    case "undo":
      toast.hidden = true;
      return undo(offered);
    case "delete": {
      const below = descendants(state.tasks, id).map((x) => x.id);
      if (
        !confirm(
          below.length
            ? L("Delete task with {subtasks} permanently?", {
                subtasks: subtaskCount(below),
              })
            : L("Delete task permanently?"),
        )
      )
        return;
      await api("delete", { id, v: Number(version), below });
      if (modal.open) modal.close();
      await refresh();
      break;
    }
    case "removeProject":
      if (
        !confirm(
          L("Delete project permanently?") +
            (state.projects.some((x) => x.parent === id)
              ? " " + L("Its subprojects move up one level.")
              : ""),
        )
      )
        return;
      await api("deleteProject", { id });
      if (modal.open) modal.close();
      await refresh();
      break;
    case "close":
      modal.close();
      break;
    case "login":
    case "register":
      auth(a === "register");
      break;
    case "todoist":
      importTodoist({ api, dialog, modal, refresh, me: state.me });
      break;
    case "account":
      account();
      break;
    case "server":
      native.changeServer();
      break;
    case "invite":
      showCode(
        L("Invite partner"),
        L(
          "Share this one-use code privately. It expires in 24 hours. Once they register, share a project with their username.",
        ),
        L("Invitation code"),
        (await api("invite")).code,
        true,
      );
      break;
    case "openUpdate": {
      const line = currentLine();
      if (line?.kind === "reload") location.reload();
      if (line?.kind === "news") {
        dismissUpdate();
        dialog(L("New in Pairlist"), notesHtml(line.notes, lang));
      }
      break;
    }
    case "dismissUpdate":
      dismissUpdate();
      break;
    case "dismissServer":
      localStorage.setItem("serverUpdateDismissed", String(newest(published)));
      showServerHint();
      break;
    case "news":
      dialog(L("What’s new"), notesHtml(releaseNotes, lang));
      break;
    case "serverUpdate":
      serverUpdate();
      break;
    case "copyCommands":
      await copyText(updateCommands(onCloudflare), L("Commands copied"));
      break;
    case "copyCode":
      await copyText(
        modal.querySelector(".code").textContent,
        L("Code copied"),
      );
      break;
    case "shareCode":
      // Closing the share sheet without choosing an app is no error.
      await navigator
        .share({ text: modal.querySelector(".code").textContent })
        .catch((e) => {
          if (e.name !== "AbortError") throw e;
        });
      break;
    case "logout":
      if (offlineStatus().pending) {
        message(L("Sync pending changes before signing out."));
        return;
      }
      await api("logout");
      resetAccount();
      localStorage.removeItem("pairlist.push.owner");
      auth();
      break;
    case "notify":
      if (native) return native.enable();
      await checkPush(true);
      break;
  }
}
refresh().catch((e) => {
  if (e.message !== "Sign in again") message(L(e.message));
});
// At most one periodic refresh at a time, so slow responses cannot pile up.
let polling = false;
setInterval(() => {
  // A poll would redraw a check that is still being ticked.
  if (
    !state ||
    document.hidden ||
    polling ||
    toggling.size ||
    isDragging() ||
    carry ||
    menuOpen()
  )
    return;
  polling = true;
  refresh()
    .catch(() => {
      if (state) message(L("Could not sync. Retrying…"));
    })
    .finally(() => (polling = false));
}, 8000);
window.addEventListener("storage", (e) => {
  if (e.key === "pairlist:offline:1:active" && state) {
    resetAccount();
    location.reload();
  }
  // Read or hidden in another tab.
  if (["releaseSeen", "serverUpdateDismissed"].includes(e.key) && state)
    showUpdate();
});
let focusTimer;
function onReturn() {
  if (native?.isLive && $("#live")) $("#live").checked = native.isLive();
  clearTimeout(focusTimer);
  if (!state || document.hidden) return;
  focusTimer = setTimeout(async () => {
    if (carry) return;
    try {
      await refresh();
      await checkPush();
    } catch {
      if (state) message(L("Could not sync. Retrying…"));
    }
  }, 200);
}
document.onvisibilitychange = onReturn;
window.addEventListener("focus", onReturn);
window.addEventListener("online", onReturn);

const repeats = {
  "": "None",
  hourly: "Hourly",
  daily: "Daily",
  weekdays: "Weekdays",
  weekly: "Weekly",
  monthly: "Monthly",
  yearly: "Yearly",
  last: "Last matching weekday of the month",
};
function formatDate(value) {
  return new Date(value + "T12:00").toLocaleDateString(lang, {
    weekday: "short",
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}
// The due date on a task row: today and tomorrow by name, otherwise weekday,
// day and month, with the year only outside the current one.
function rowDate(value) {
  const now = today(),
    next = new Date(now + "T12:00");
  next.setDate(next.getDate() + 1);
  if (value === now) return L("Today");
  if (value === day(next)) return L("Tomorrow");
  return new Date(value + "T12:00").toLocaleDateString(lang, {
    weekday: "short",
    day: "numeric",
    month: "short",
    year: value.slice(0, 4) === now.slice(0, 4) ? undefined : "numeric",
  });
}
// The day above its tasks, written like the title in the Calendar view.
function dayTitle(value) {
  const date = new Date(value + "T12:00");
  if (isNaN(date.getTime())) return esc(value);
  const title = date.toLocaleDateString(lang, {
      weekday: "long",
      day: "numeric",
      month: "long",
      year:
        date.getFullYear() === new Date().getFullYear() ? undefined : "numeric",
    }),
    tone = dueTone(value, "", local(new Date()).slice(0, 16));
  return tone === "today"
    ? L("Today") + " · " + title
    : tone === "tomorrow"
      ? L("Tomorrow") + " · " + title
      : title;
}
const mediumDate = (value) =>
  new Date(value + "T12:00").toLocaleDateString(lang, { dateStyle: "medium" });
// What a shared link leads to, stored as text: { url, by, text, date }.
/** @returns {{ url: string, by: string, text: string, date: string } | null} */
const cardOf = (t) => (t.card ? JSON.parse(t.card) : null);
const hostOf = (url) =>
  url
    .split("://")[1]
    .split(/[/?#]/)[0]
    .split("@")
    .pop()
    .toLowerCase()
    .replace(/^www\./, "");
function linkCard(t) {
  const card = cardOf(t);
  if (!card) return "";
  const host = hostOf(card.url),
    source = [host !== card.by && host, card.date && mediumDate(card.date)]
      .filter(Boolean)
      .join(" · ");
  return `<a class="link-card" href="${esc(card.url)}" target="_blank" rel="noopener noreferrer"><b>${esc(card.by)}${icon("link")}</b>${card.text ? "<span>" + esc(card.text) + "</span>" : ""}${source ? "<small>" + esc(source) + "</small>" : ""}</a>`;
}
function lastDayLabel(due) {
  const name = new Date((due || today()) + "T12:00").toLocaleDateString(lang, {
    weekday: "long",
  });
  return L("Last {weekday}", { weekday: name });
}
function repeatText(t) {
  if (!t.repeat) return "";
  /** @type {Record<string, [one: string, other: string]>} */
  const every = {
    hourly: ["Every hour", "Every {n} hours"],
    daily: ["Every day", "Every {n} days"],
    weekly: ["Every week", "Every {n} weeks"],
    monthly: ["Every month", "Every {n} months"],
    yearly: ["Every year", "Every {n} years"],
    weekdays: ["Every weekday", "Every {n} weekdays"],
    last: ["Every month", "Every {n} months"],
  };
  // "weekly:1,3" names the days after its unit.
  const [unit, days] = t.repeat.split(":");
  const base =
    t.interval > 1
      ? plural(t.interval, ...every[unit])
      : unit === "last"
        ? lastDayLabel(t.due)
        : L(repeats[unit]);
  return [
    base + (days ? ": " + ruleText(t.repeat) : ""),
    t.fromDone && L("From completion"),
    t.until && L("until {date}", { date: mediumDate(t.until) }),
  ]
    .filter(Boolean)
    .join(" · ");
}
const subtaskCount = ({ length }) =>
  plural(length, "{n} subtask", "{n} subtasks");
// How many of these subtasks are done. The finished dates of one that repeats
// do not count, they would only ever add up.
function progress(children) {
  const own = children.filter((t) => !t.past);
  return own.length && own.filter((t) => t.done).length + "/" + own.length;
}
// Draws the tasks and returns what it drew as a flat list, for dragging:
// tasks with their depth, section headers without a task.
function renderRows(items) {
  const groups = new Map(),
    byId = new Map(items.map((t) => [t.id, t]));
  for (const t of items) {
    const above = byId.get(t.parent),
      // An open task never hangs below a completed one.
      parent = above && (t.done || !above.done) ? t.parent : 0;
    if (!groups.has(parent)) groups.set(parent, []);
    groups.get(parent).push(t);
  }
  // Also the subtasks that this view does not list.
  const all = new Map();
  for (const t of state.tasks) {
    if (!all.has(t.parent)) all.set(t.parent, []);
    all.get(t.parent).push(t);
  }
  // Writing out a date is slow, and a long list repeats the same few days.
  const now = local(new Date()).slice(0, 16),
    dates = new Map(),
    time = new Intl.DateTimeFormat(lang, { timeStyle: "short" }),
    dateAndTime = new Intl.DateTimeFormat(lang, {
      dateStyle: "short",
      timeStyle: "short",
    });
  function dueDate(due) {
    if (!dates.has(due)) dates.set(due, rowDate(due));
    return dates.get(due);
  }
  const entries = [];
  function row(t, depth = 0, hidden = false) {
    const p = state.projects.find((x) => x.id === t.p);
    const owner =
      t.assigned === state.me.id
        ? L("Me")
        : projectPeople(p).find((x) => x.id === t.assigned)?.name;
    const children = groups.get(t.id) || [],
      count = progress(all.get(t.id) || []) || "";
    entries.push({ task: t, section: t.section, depth, hidden });
    const below = children
      .map((x) => row(x, depth + 1, hidden || folded.has(t.id)))
      .join("");
    const date = t.due ? dueDate(t.due) : "";
    const alarm = t.alarm ? local(new Date(t.alarm)).slice(0, 16) : "";
    const reminder =
      alarm &&
      (alarm.slice(0, 10) === t.due ? time : dateAndTime).format(t.alarm);
    const spot = placeOf(t);
    if (hidden) return "";
    return `<div role="listitem" ${depth ? `aria-level="${depth + 1}"` : ""} data-task="${t.id}" data-depth="${Math.min(depth, 4)}" class="row pr${t.priority} ${t.done ? "done" : toggling.get(t.id) ? "ticked" : ""} ${carry?.id === t.id ? "carried" : ""}"><button type="button" class="check" data-a="toggle:${t.id}" aria-label="${L(t.done ? "Reopen" : "Complete")}: ${esc(t.title)}">${tick}</button>
 <button class="body" data-a="task:${t.id}"><span>${esc(t.title)}</span><small>
 ${t.done && t.doneAt ? "<span>" + icon("check") + L("Completed {date}", { date: mediumDate(day(new Date(t.doneAt))) }) + "</span>" : ""}
 ${t.priority < 4 ? '<b class="rank">p' + t.priority + "</b>" : ""}
 ${date ? '<em class="' + (t.done ? "" : dueTone(t.due, alarm, now)) + '">' + date + "</em>" : ""}
 ${reminder ? "<span>!" + reminder + "</span>" : ""}
 ${spot ? "<span>" + icon("map-pin") + esc(spot.name.split(",")[0]) + "</span>" : ""}
 ${t.repeat ? "<span>" + icon("repeat") + repeatText(t) + "</span>" : ""}
 ${t.card ? "<span>" + icon("link") + esc(hostOf(cardOf(t).url)) + "</span>" : ""}
  ${t.notes ? icon("align-left") : ""}
 ${count && !children.length ? "<span>" + icon("list-plus") + count + "</span>" : ""}
 ${view !== t.p && t.p && !depth ? "<span>#" + esc(title(t.p)) + (t.section ? " /" + esc(t.section) : "") + "</span>" : t.done && !depth && t.section ? "<span>/" + esc(t.section) + "</span>" : ""}
 ${t.commentCount ? "<span>" + icon("message-circle") + t.commentCount + "</span>" : ""}${t.fileCount ? "<span>" + icon("paperclip") + t.fileCount + "</span>" : ""}
 ${t.labels ? "<span>" + esc(t.labels) + "</span>" : ""}</small></button>${t.assigned ? (t.assigned === state.me.id ? avatar(state.me.name, "me", "small") : avatar(owner, "partner", "small")) : ""}
 ${children.length ? `<button type="button" class="fold" data-a="fold:${t.id}" aria-expanded="${!folded.has(t.id)}" aria-label="${L("Subtasks")} (${count}): ${esc(t.title)}">${count}${icon("chevron-down")}</button>` : ""}
 <button type="button" class="dots" data-a="menu:${t.id}" aria-haspopup="menu" aria-expanded="false" aria-label="${L("More actions")}: ${esc(t.title)}">${icon("ellipsis")}</button></div>${below}`;
  }
  // Screen readers announce how many tasks a list has.
  const taskList = (tasks) =>
    tasks.length
      ? `<div role="list">${tasks.map((t) => row(t)).join("")}</div>`
      : "";
  // Completed tasks of a project, the inbox or Today follow below all open ones.
  // A completed subtask stays with its open parent.
  const top = groups.get(0) || [],
    split = sortable() || view === "Today",
    finished = split ? top.filter((t) => t.done) : [],
    roots = split ? top.filter((t) => !t.done) : top;
  let html = "";
  if (typeof view === "number") {
    html = taskList(roots.filter((t) => !t.section));
    state.sections.forEach((s, i) => {
      if (s.p !== view) return;
      entries.push({ task: null, section: s.name, depth: 0 });
      html +=
        '<header class="section" data-section="' +
        esc(s.name) +
        '"><h2>' +
        esc(s.name) +
        "</h2>" +
        btn("addSection:" + i, L("Add task"), "plus", "only") +
        btn("removeSection:" + i, L("Delete"), "trash-2", "only") +
        "</header>" +
        taskList(roots.filter((t) => t.section === s.name));
    });
  } else if (view === "Upcoming") {
    // One heading per due day. The tasks arrive sorted by due date already.
    html = [...Map.groupBy(roots, (t) => t.due)]
      .map(
        ([due, tasks]) =>
          `<h2 class="day">${dayTitle(due)}</h2>` + taskList(tasks),
      )
      .join("");
  } else html = taskList(roots);
  if (finished.length) {
    const shown = allDone ? finished : finished.slice(0, 50);
    html +=
      `<header class="section finished"><h2>${L("Completed")} <small>${finished.length}</small></h2>${btn("hideDone", L("Hide"), "", "quiet")}</header>` +
      taskList(shown) +
      (shown.length < finished.length
        ? btn("allDone", L("Show all"), "", "older")
        : "");
  }
  $("article").innerHTML =
    html.replace(/<small>\s*<\/small>/g, "") ||
    `<div class="empty">${seal}<h2>${L(view === "Search" ? "No matching tasks" : "All clear")}</h2></div>`;
  return entries;
}
// Phones get a compact bottom sheet for new tasks (CSS does the layout).
// Here: the send button, and closing safely: Escape, the Android back
// gesture and a tap on the scrim all end up in the cancel event.
function quickAdd(form) {
  const send = form.querySelector(".primary"),
    phone = matchMedia("(max-width: 46.25rem)"),
    typed = () =>
      form.elements.title.value.trim() ||
      form.elements.notes.value.trim() ||
      form.querySelector(".held button");
  form.classList.add("sheet");
  form.elements.title.enterKeyHint = "send";
  modal.ariaLabel = form.querySelector("h2").textContent;
  send.ariaLabel = send.textContent;
  send.innerHTML =
    "<span>" + esc(send.textContent) + "</span>" + icon("arrow-up");
  lucide.createIcons({ root: send });
  modal.oncancel = (e) => {
    if (phone.matches && typed() && !confirm(L("Discard this task?")))
      e.preventDefault();
  };
  // A drag that starts in a field and ends on the scrim must not close it.
  let pressed;
  modal.onpointerdown = (e) => (pressed = e.target);
  modal.onclick = (e) => {
    if (phone.matches && e.target === modal && pressed === modal) closeDialog();
  };
  // Browsers that do not resize the page for the keyboard: lift the sheet.
  const view = window.visualViewport;
  if (!view) return;
  const lift = () =>
    modal.style.setProperty(
      "--keyboard",
      Math.max(0, innerHeight - view.height - view.offsetTop) + "px",
    );
  view.addEventListener("resize", lift);
  view.addEventListener("scroll", lift);
  modal.addEventListener(
    "close",
    () => {
      view.removeEventListener("resize", lift);
      view.removeEventListener("scroll", lift);
      modal.style.removeProperty("--keyboard");
    },
    { once: true },
  );
}
// A field cannot style parts of its text, so the marks sit on a copy of it
// right behind. Without `marks` only the scroll position is followed.
// The copy also gives a title that wraps its height, see .grows in compose.css.
function paintMarks(input, marks) {
  const copy = input.parentElement.querySelector(".marks span"),
    raw = input.value || input.placeholder;
  if (marks) {
    let html = "",
      from = 0;
    for (const { start, end } of marks) {
      html +=
        esc(raw.slice(from, start)) +
        "<mark>" +
        esc(raw.slice(start, end)) +
        "</mark>";
      from = end;
    }
    copy.innerHTML = html + esc(raw.slice(from));
  }
  copy.style.translate = -input.scrollLeft + "px";
}
const oneLine = (text) => text.replace(/\s*[\r\n]+\s*/g, " ");
// The list for # / @ + ! in the title. `options(symbol)` returns the choices.
// A choice with `run` sets a field instead of completing the title.
// Returns the function to call after typing.
function suggestions(input, options) {
  const list = $("#suggestions");
  let active = 0,
    query = "";
  const isOpen = () => list.matches(":popover-open");
  function close() {
    if (!isOpen()) return;
    list.hidePopover();
    input.removeAttribute("aria-activedescendant");
    window.visualViewport?.removeEventListener("resize", place);
  }
  // Below the title, or above it where the keyboard leaves more room there.
  function place() {
    const view = window.visualViewport,
      box = input.getBoundingClientRect(),
      top = view?.offsetTop || 0,
      below = top + (view?.height || innerHeight) - box.bottom,
      above = box.top - top,
      up = below < list.scrollHeight + 16 && above > below;
    list.classList.toggle("up", up);
    list.style.setProperty("--x", box.left + "px");
    list.style.setProperty(
      "--y",
      (up ? innerHeight - box.top : box.bottom) + "px",
    );
    list.style.setProperty("--w", box.width + "px");
    list.style.setProperty("--room", (up ? above : below) - 16 + "px");
  }
  function mark(i) {
    active = (i + list.children.length) % list.children.length;
    for (const [n, el] of [...list.children].entries())
      el.ariaSelected = String(n === active);
    list.children[active].scrollIntoView({ block: "nearest" });
    input.setAttribute("aria-activedescendant", list.children[active].id);
  }
  function pick({ name, run }) {
    const caret = input.selectionStart,
      rest = /^\S*\s?/.exec(input.value.slice(caret))[0].length;
    input.setRangeText(
      run ? "" : name + " ",
      caret - query.length - (run ? 1 : 0),
      caret + rest,
      "end",
    );
    close();
    input.focus();
    input.dispatchEvent(new Event("input"));
    run?.();
  }
  function show() {
    const token = /(?:^|\s)([#/@+!])((?:[^#/@+!\s][^#/@+!]*)?)$/.exec(
      input.value.slice(0, input.selectionStart),
    );
    query = token?.[2] || "";
    const q = query.toLowerCase();
    // Exact name first, then names starting with the query, then the rest.
    const rank = ({ name }) => {
      const at = name.toLowerCase().indexOf(q);
      return at < 0 ? -1 : name.length === q.length ? 0 : at ? 2 : 1;
    };
    const found = token
      ? options(token[1])
          .filter((x) => rank(x) >= 0)
          .sort((a, b) => (q ? rank(a) - rank(b) : 0))
      : [];
    // Nothing left to complete once the only match is typed out.
    if (!found.length || (found.length === 1 && q && !rank(found[0])))
      return close();
    list.innerHTML = found
      .map(
        (x, i) =>
          `<div role="option" id="suggestion-${i}" data-depth="${(!q && x.depth) || 0}">${icon(x.icon)}<span>${esc(x.name)}</span>${x.shared ? icon("users") : ""}</div>`,
      )
      .join("");
    lucide.createIcons({ root: list });
    for (const [i, el] of [...list.children].entries())
      el.onclick = () => pick(found[i]);
    if (!isOpen()) {
      list.showPopover();
      window.visualViewport?.addEventListener("resize", place);
    }
    place();
    mark(0);
  }
  // Keep the focus, and with it the keyboard, in the title.
  list.onpointerdown = list.onmousedown = (e) => e.preventDefault();
  input.onblur = input.onpointerdown = close;
  input.onkeydown = (e) => {
    if (!isOpen() || e.isComposing) return;
    if (e.key === "ArrowDown") mark(active + 1);
    else if (e.key === "ArrowUp") mark(active - 1);
    else if (e.key === "Enter" || (e.key === "Tab" && !e.shiftKey))
      list.children[active].click();
    else if (e.key === "Escape") close();
    else {
      if (["ArrowLeft", "ArrowRight", "Home", "End"].includes(e.key)) close();
      return;
    }
    e.preventDefault();
    e.stopPropagation();
  };
  return show;
}
// `spot` places a new task: { after: id }, { before: id },
// { first: true } or { last: true }.
// With `chain`, Enter saves and opens the next one. `comment` starts there,
// `panel` opens the field behind that chip.
/**
 * @param {Partial<Task>} [t]
 * @param {{ spot?: { after?: number, before?: number, first?: boolean, last?: boolean }, chain?: boolean, comment?: boolean, panel?: string }} [options]
 */
function task(t = {}, { spot, chain, comment, panel } = {}) {
  let then = "",
    untouched;
  const held = [];
  const open = rows().map((row) => row.dataset.task);
  const p = t.p ?? (typeof view === "number" ? view : 0);
  const due =
    t.due ??
    (view === "Calendar"
      ? prefs.date
      : ["Today", "Upcoming"].includes(String(view))
        ? today()
        : "");
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const initialAlarm = t.alarm ? local(new Date(t.alarm)).slice(0, 16) : "";
  // Places come from the Android app, here any place already in use can be chosen.
  const at = placeOf(t);
  const spotKey = ({ leave, ...rest }) => JSON.stringify(rest);
  const spots = new Map(
    [at, ...state.tasks.map(placeOf)]
      .filter(Boolean)
      .map((x) => [spotKey(x), x.name]),
  );
  let parsed;
  // Only title and description are always visible. Every other field sits
  // behind a chip and opens on demand, so a quick task stays one line. The
  // chips read as they are typed: the sign of the field, then its value.
  // The date and the priority open a popup instead, see when.js.
  const popups = { due: "dialog", priority: "menu" };
  /** @type {Record<string, string>} */
  const signs = { alarm: "!", assigned: "+", labels: "@" };
  const chip = (name, i, label) =>
    `<button type="button" class="chip" data-panel="${name}" aria-expanded="false" ${popups[name] ? `aria-haspopup="${popups[name]}"` : `aria-controls="panel-${name}"`} aria-label="${label}">${icon(i)}${signs[name] ? `<b aria-hidden="true">${signs[name]}</b>` : ""}<span></span></button>`;
  // What the popups set and the title can change.
  const hidden = Object.entries({
    due,
    priority: t.priority || 4,
    repeat: t.repeat || "",
    interval: t.interval || 1,
    basis: t.fromDone || 0,
    until: t.until || "",
  })
    .map(
      ([name, v]) => `<input type="hidden" name="${name}" value="${esc(v)}">`,
    )
    .join("");
  const panels = {
    alarm: `<div class="panel" id="panel-alarm" hidden><input name="alarm" type="datetime-local" aria-label="${L("Remind at")}" value="${initialAlarm}">
 <select name="place" aria-label="${L("Place")}" ${spots.size ? "" : "hidden"}>${opt("", L("No place"), "") + [...spots].map(([key, name]) => opt(key, name, at ? spotKey(at) : "")).join("")}</select>
 <select name="leaving" aria-label="${L("When at the place")}" hidden>${opt("", L("Arriving"), at?.leave ? "1" : "") + opt("1", L("Leaving"), at?.leave ? "1" : "")}</select>
 <small>${L("Add new places in the Android app. It also sends the reminder.")}</small></div>`,
    assigned: `<div class="panel" id="panel-assigned" hidden><select name="assigned" aria-label="${L("Assigned to")}"></select></div>`,
  };
  const labelsField = `<input name="labels" maxlength="500" placeholder="${t.id ? L("Labels") : "@…"}" aria-label="${L("Labels")}" value="${esc(t.labels)}">`,
    parentField = t.id
      ? `<select name="parent" aria-label="${L("Parent task")}"></select>`
      : `<input type="hidden" name="parent">`,
    // In an open task project, section and labels are edited right in place.
    token = (sign, field, c = "") =>
      `<label class="token ${c}"><b aria-hidden="true">${sign}</b>${field}</label>`,
    projectField = `<select name="p" aria-label="${L("Project")}">${opt(0, L("Inbox"), p) + state.projects.map((x) => opt(x.id, x.name, p)).join("")}</select>`,
    sectionField = `<input name="section" list="sections" maxlength="80" aria-label="${L("Section")}" placeholder="${t.id ? "" : "/"}${L("Section")}" value="${esc(t.section)}">`,
    sectionList = `<datalist id="sections"></datalist>`,
    where = `<div class="where">${icon("hash")}${projectField}
 ${sectionField}${sectionList}</div>`,
    // With a mouse the title is ready to edit. On a phone that would open
    // the keyboard over the task.
    ready = !t.id || matchMedia("(pointer: fine)").matches;
  const basics = `
 <div class="title-field grows"><div class="marks" aria-hidden="true"><span></span></div><textarea class="title" aria-label="${L("Task name")}" name="title" rows="1" placeholder="${L("Tomorrow 8am Make tea")}" maxlength="300" required ${ready ? "autofocus" : ""} autocomplete="off" enterkeyhint="done" aria-autocomplete="list" aria-haspopup="listbox" aria-controls="suggestions">${esc(oneLine(t.title || ""))}</textarea></div>
 <div id="suggestions" role="listbox" popover="manual" aria-label="${L("Suggestions")}"></div>
 ${linkCard(t)}
 <textarea class="description" name="notes" rows="1" aria-label="${L("Notes")}" placeholder="${L("Description")}" maxlength="4000">${esc(t.notes)}</textarea>
 <div id="preview" hidden></div>
 <label class="literal" hidden><input type="checkbox" id="literal" ${t.id ? "checked" : ""}>${L("Use exact title")}</label>
 <div class="held" hidden></div>${hidden}`;
  const reminders = btn("notify", L("Enable reminders"), "bell", "inline");
  // "phone, @home" becomes "@phone @home".
  /** @param {string} text */
  const labelled = (text) =>
    [
      ...new Set(
        text
          .split(/[\s,]+/)
          .filter(Boolean)
          .map((s) => "@" + s.replace(/^@+/, "")),
      ),
    ].join(" ");
  const fresh = () => `${basics}
 <div class="chips">
 ${chip("due", "calendar", L("Due date"))}
 ${chip("priority", bars, L("Priority"))}
 ${chip("alarm", "alarm-clock", L("Remind at"))}
 ${chip("assigned", "user", L("Assigned to"))}
 ${chip("labels", "tag", L("Labels"))}
 </div>
 ${Object.values(panels).join("")}
 <div class="panel labelling" id="panel-labels" hidden>
 <label>${L("Labels")}${labelsField}</label>
 <small class="syntax">${
   // The examples must stay in a language the title is read in, see input.js.
   L(
     "In the title: #project · /section · @label · p1–p4 · tomorrow 8am · in 3 months · every 1st monday",
   )
 }</small>
 </div>
 ${parentField}${reminders}`;
  // An open task: what it is, its fields in one line of text, its subtasks.
  const prop = (name, i, label, panel = panels[name] || "") =>
    chip(name, i, label) + panel;
  const parent = byId(t.parent);
  const opened = () => `
 <div class="about ${t.done ? "done" : ""}">
 <button type="button" class="check" data-leave="toggle:${t.id}" aria-label="${L(t.done ? "Reopen" : "Complete")}: ${esc(t.title)}">${tick}</button>
 <div>${parent ? `<button type="button" class="up" data-leave="task:${parent.id}" title="${L("Parent task")}">${icon("arrow-up")}<span>${esc(parent.title)}</span></button>` : ""}${basics}</div>
 </div>
 <div class="props">
 ${token("#", projectField)}
 ${token("/", sectionField)}${sectionList}
 ${prop("due", "calendar", L("Date"))}
 ${prop("priority", bars, L("Priority"))}
 ${token("@", labelsField, "labels")}
 ${prop("alarm", "alarm-clock", L("Reminder"), panels.alarm + reminders)}
 ${prop("assigned", "user", L("Assigned to"))}
 ${prop("parent", "arrow-up", L("Parent task"), `<div class="panel" id="panel-parent" hidden>${parentField}</div>`)}
 </div>
 <div class="inner">
 <section class="subtasks"><h3 hidden>${L("Subtasks")} <small></small></h3>
 <div class="list" role="list"></div>
 <button type="button" class="sub-add">${icon("plus")}${L("Add subtask")}</button>
 <div class="sub-new" hidden><div class="title-field"><div class="marks" aria-hidden="true"><span></span></div><input class="title" aria-label="${L("Add subtask")}" placeholder="${L("Subtask name")}" maxlength="300" autocomplete="off" enterkeyhint="done"></div><button type="button">${L("Add")}</button></div>
 <label class="literal" hidden><input type="checkbox">${L("Use exact title")}</label>
 </section>
 ${t.id > 0 ? '<section id="discussion"></section>' : ""}
 </div>`;
  dialog(
    t.id
      ? '<span class="crumbs"></span>'
      : L(t.parent ? "Add subtask" : "New task"),
    t.id ? opened() : fresh(),
    async (d) => {
      if (parsed?.section && !+d.p)
        throw Error(L("Select a project for this section"));

      if (parsed?.invalid) throw Error(L("Check date, time or interval"));
      const name = (parsed?.title ?? d.title).trim();
      if (!name) throw Error(L("Enter a task name"));
      if (d.repeat && !d.due)
        throw Error(L("Choose a due date for repetition"));
      if (
        t.id &&
        t.p !== +d.p &&
        !confirm(
          L(
            "Move the task with its subtasks, comments and files and change who can see them?",
          ),
        )
      )
        throw Error(L("Move cancelled"));
      const alarm =
        d.alarm === initialAlarm
          ? t.alarm || 0
          : d.alarm
            ? Date.parse(d.alarm)
            : 0;
      if (alarm && alarm !== t.alarm && alarm <= Date.now())
        throw Error(L("Choose a future reminder"));
      const labels = labelled(d.labels);
      const before = t.id && fields(t);
      const unassigned = before ? losingAssignees([t], +d.p) : [];
      // Checked before the task is created, so nothing gets lost on the way.
      if (held.length && offlineStatus().offline)
        throw Error(
          L("Images need a connection. Remove them or try again later."),
        );
      const sent = {
        ...d,
        title: name,
        labels,
        id: t.id,
        v: t.v,
        p: +d.p,
        parent: +d.parent,
        interval: +d.interval || 1,
        fromDone: +d.basis,
        priority: +d.priority,
        assigned: +d.assigned,
        zone: t.repeat && d.alarm === initialAlarm ? t.zone : zone,
        alarm,
        place: d.place
          ? JSON.stringify({ ...JSON.parse(d.place), leave: !!d.leaving })
          : "",
      };
      const saved = await api("save", sent);
      const silent =
        alarm && !native && window.Notification?.permission !== "granted";
      if (before)
        undos.push(async () => {
          const id = await restore([before]);
          await reassign(unassigned);
          return id;
        });
      const next = then;
      if (silent && (t.id || next)) message(L("Enable reminders"));
      then = "";
      return async () => {
        if (t.id) return next && act(next);
        let lost = false,
          shown = matches(sent, view);
        // A folded task above hides it, if the view lists that one too.
        for (
          let up = byId(sent.parent);
          shown && up && !up.done && matches(up, view);
          up = byId(up.parent)
        )
          shown = !folded.has(up.id);
        for (const file of held)
          await attach(api, saved.id, file).catch(() => (lost = true));
        if (held.length) await refresh();
        if (lost) message(L("Task added, but not all images."), saved.id);
        else if (!next && shown) {
          // A task the list shows needs no message.
          if (silent) message(L("Enable reminders"));
        } else if (!next)
          message(
            L("Added to “{project}”", { project: title(+d.p) }) +
              (silent ? " · " + L("Enable reminders") : ""),
            saved.id,
          );
        if (next)
          task(
            { p: +d.p, section: d.section, parent: +d.parent },
            {
              chain: true,
              spot:
                next === "above" ? { before: saved.id } : { after: saved.id },
            },
          );
        if (spot) await arrange(saved.id, spot);
        if (shown) revealTask(saved.id);
      };
    },
    t.id
      ? btn("close", L("Discard"))
      : where +
          (!t.parent && canSpeak()
            ? btn("voice", L("Speak tasks"), "mic", "only voice-start")
            : ""),
  );
  if (t.id > 0)
    void discussion(t, state.me, api, refresh, native).then(() => {
      if (comment) $("#discussion textarea")?.focus();
    });
  const form = modal.querySelector("form"),
    f = form.elements;
  form.classList.add("compose");
  if (!t.id) quickAdd(form);
  // A new task keeps its pasted images until it is saved.
  const heldRow = form.querySelector(".held");
  // Voice input replaces the dialog, so it is offered only while nothing is typed or attached.
  function offerVoice() {
    const mic = form.querySelector(".voice-start");
    if (mic)
      mic.hidden =
        !!f.title.value.trim() || !!f.notes.value.trim() || held.length > 0;
  }
  function hold() {
    heldRow.hidden = !held.length;
    offerVoice();
    heldRow.innerHTML = held
      .map(
        (file, i) =>
          `<button type="button" aria-label="${esc(L("Remove: {name}", { name: file.name }))}" data-held="${i}">${icon("paperclip")}<span>${esc(file.name)}</span>${icon("x")}</button>`,
      )
      .join("");
    lucide.createIcons({ root: heldRow });
  }
  heldRow.onclick = (e) => {
    const button = e.target.closest("[data-held]");
    if (!button) return;
    held.splice(+button.dataset.held, 1);
    hold();
    f.title.focus();
  };
  if (!t.id)
    form.onpaste = (e) => {
      const files = pastedImages(e);
      files.forEach(checkSize);
      held.push(...files);
      hold();
    };
  else if (t.id < 0)
    form.onpaste = (e) => {
      if (pastedImages(e).length) offlineHint();
    };
  const chips = Object.fromEntries(
    [...form.querySelectorAll("[data-panel]")].map((el) => [
      el.dataset.panel,
      el,
    ]),
  );
  function toggle(name, open) {
    // An open task has its labels in place.
    if (!chips[name]) return f.labels.focus();
    for (const [key, el] of Object.entries(chips)) {
      const show = key === name && (open ?? el.ariaExpanded !== "true");
      if (popups[key]) continue;
      el.ariaExpanded = String(show);
      $("#panel-" + key).hidden = !show;
      if (show)
        $("#panel-" + key)
          .querySelector("input:not([type=radio]), select, :checked")
          ?.focus({ preventScroll: true });
    }
  }
  for (const el of Object.values(chips))
    el.onclick = () => toggle(el.dataset.panel);
  chips.due.onclick = () => {
    const due = f.due.value,
      alarm = f.alarm.value;
    openWhen(
      modal,
      chips.due,
      {
        due,
        // Only a reminder on the day itself is the time of the task.
        time: due && alarm.slice(0, 10) === due ? alarm.slice(11, 16) : "",
        repeat: f.repeat.value,
        interval: +f.interval.value || 1,
        fromDone: +f.basis.value,
        until: f.until.value,
      },
      {
        repeats: !t.done,
        text: whenText,
        apply(next) {
          const own = f.due.value && f.alarm.value.startsWith(f.due.value);
          f.alarm.value = next.time
            ? next.due + "T" + next.time
            : own
              ? ""
              : f.alarm.value;
          f.due.value = next.due;
          f.repeat.value = next.repeat;
          f.interval.value = next.interval;
          f.basis.value = next.fromDone;
          f.until.value = next.until;
          update();
        },
        done: () => chosen("due"),
      },
    );
  };
  chips.priority.onclick = () =>
    openList(
      modal,
      chips.priority,
      L("Priority"),
      ["Urgent", "High", "Medium", "Normal"].map((name, i) => ({
        name: L(name),
        detail: "p" + (i + 1),
        icon: bars,
        tone: "pr" + (i + 1),
        on: +f.priority.value === i + 1,
        run() {
          f.priority.value = i + 1;
          chosen("priority");
        },
      })),
    );
  // "Tomorrow, 08:00 · Weekly"
  /** @param {{ due: string, time?: string, [rule: string]: any }} when */
  function whenText({ due, time, ...rule }) {
    const day = due && shortDate(due) + (time ? ", " + time : "");
    return [day, repeatText({ ...rule, due })].filter(Boolean).join(" · ");
  }
  // After a choice a new task goes on with its title, an open one stays at
  // the field.
  function chosen(name) {
    update();
    toggle(name, false);
    (t.id ? chips[name] : f.title).focus();
  }
  function members() {
    const project = state.projects.find((x) => x.id === +f.p.value);
    const chosen = f.assigned.options.length
      ? Number(f.assigned.value)
      : t.assigned;
    f.assigned.innerHTML = isShared(project)
      ? opt(0, anyone(project), chosen) +
        projectPeople(project)
          .map((x) => opt(x.id, x.name, chosen))
          .join("")
      : opt(0, L("Me"), 0);
    if (t.id) {
      const below = new Set(descendants(state.tasks, t.id));
      f.parent.innerHTML =
        opt(0, L("None"), t.parent || 0) +
        state.tasks
          .filter(
            (x) =>
              x.p === +f.p.value &&
              x.id !== t.id &&
              !below.has(x) &&
              (!x.done || x.id === t.parent),
          )
          .map((x) => opt(x.id, x.title, t.parent))
          .join("");
      // A new subtask stays one only in the project of the task above it.
    } else f.parent.value = byId(t.parent)?.p === +f.p.value ? t.parent : 0;
    $("#sections").innerHTML = state.sections
      .filter((x) => x.p === +f.p.value)
      .map((x) => opt(x.name, x.name))
      .join("");
    f.section.disabled = f.section.hidden = !project;
    chips.assigned.hidden = !isShared(project);
    if (chips.assigned.hidden) toggle("assigned", false);
    parentChanged();
    update();
  }
  function parentChanged() {
    const parent = state.tasks.find((x) => x.id === +f.parent.value);
    f.section.readOnly = !!parent;
    if (parent) f.section.value = parent.section;
  }
  members();
  f.p.onchange = () => {
    defaults.p = +f.p.value;
    defaults.section = "";
    f.section.value = "";
    members();
    if (!$("#literal").checked) preview();
  };
  const defaults = {
    p,
    priority: t.priority || 4,
    section: t.section || "",
    labels: t.labels || "",
    repeat: t.repeat || "",
    interval: t.interval || 1,
    basis: t.fromDone || 0,
    until: t.until || "",
    due,
    alarm: initialAlarm,
    assigned: t.assigned || 0,
  };
  const people = () =>
    state.projects.flatMap((x) =>
      isShared(x)
        ? projectPeople(x).map(({ id, name }) => ({ p: x.id, id, name }))
        : [],
    );
  let previous = {};
  function preview() {
    const raw = f.title.value;
    const candidate = parseTask(
      raw,
      [...state.projects, { id: 0, name: L("Inbox") }],
      new Date(),
      state.sections,
      defaults.p,
      people(),
    );
    parsed = $("#literal").checked ? null : candidate;
    // The literal switch only matters once the title contains something the
    // parser would pick up, so it stays hidden until then.
    const detected =
      !!raw.trim() &&
      (candidate.invalid ||
        candidate.title !== raw.trim().replace(/\s+/g, " "));
    form.querySelector(".literal").hidden = !detected;
    const values = {};
    if (parsed) {
      if (parsed.project) values.p = parsed.project.id;
      // A section belongs to its project, so naming another one leaves it behind.
      if (parsed.project && parsed.project.id !== defaults.p)
        values.section = "";
      for (const key of [
        "priority",
        "section",
        "labels",
        "repeat",
        "due",
        "alarm",
        "assigned",
      ])
        if (parsed[key]) values[key] = parsed[key];
      if (parsed.repeat) {
        values.interval = parsed.interval;
        values.basis = +parsed.fromDone;
        values.until = parsed.until;
      }
      if (parsed.noDate)
        Object.assign(values, { due: "", alarm: "", repeat: "", until: "" });
    }
    for (const key of Object.keys(defaults)) {
      if (!(key in values) && !(key in previous)) continue;
      const val = String(values[key] ?? defaults[key]);
      if (f[key].value !== val) {
        f[key].value = val;
        if (key === "p") members();
      }
    }
    previous = values;
    parentChanged();
    const box = $("#preview");
    box.hidden = !parsed?.invalid;
    box.textContent = box.hidden ? "" : L("Check date, time or interval");
    paintMarks(f.title, parsed?.marks || []);
    offerVoice();
    update();
  }
  function shortDate(value) {
    const offset = Math.round(
      (Date.parse(value) - Date.parse(today())) / 864e5,
    );
    if (offset === 0) return L("Today");
    if (offset === 1) return L("Tomorrow");
    return new Date(value + "T12:00").toLocaleDateString(lang, {
      weekday: "short",
      day: "numeric",
      month: "short",
      ...(value.slice(0, 4) !== today().slice(0, 4) && { year: "numeric" }),
    });
  }
  // Show each chip's current value, or its plain name while it is empty.
  function show(name, value, empty) {
    const el = chips[name];
    if (!el) return;
    el.classList.toggle("set", !!value);
    el.querySelector("span").textContent = value || empty;
    if (empty) el.ariaLabel = empty + (value ? ": " + value : "");
  }
  function update() {
    const due = f.due.value,
      alarm = f.alarm.value,
      priority = +f.priority.value || 4;
    show(
      "due",
      due &&
        whenText({
          due,
          repeat: f.repeat.value,
          interval: +f.interval.value || 1,
          fromDone: +f.basis.value,
          until: f.until.value,
        }),
      L("Date"),
    );
    const tone = dueTone(due, alarm, local(new Date()).slice(0, 16));
    for (const x of ["late", "today", "tomorrow", "week"])
      chips.due.classList.toggle(x, x === tone);
    show("priority", priority < 4 && "p" + priority, L("Priority"));
    // The ring of the check circle shows it too.
    for (let i = 1; i < 5; i++) form.classList.toggle("pr" + i, i === priority);
    const when =
      alarm &&
      (alarm.slice(0, 10) === due ? "" : shortDate(alarm.slice(0, 10)) + " ") +
        alarm.slice(11, 16);
    const where = f.place.value && JSON.parse(f.place.value).name.split(",")[0];
    show("alarm", [when, where].filter(Boolean).join(" · "), L("Reminder"));
    f.leaving.hidden = !where;
    show(
      "assigned",
      +f.assigned.value && f.assigned.selectedOptions[0]?.textContent,
      L("Assign"),
    );
    if (t.id)
      show(
        "parent",
        +f.parent.value && f.parent.selectedOptions[0]?.textContent,
        L("Parent task"),
      );
    show("labels", f.labels.value.trim(), L("Labels"));
    form.classList.toggle("untitled", !f.title.value.trim());
    form.querySelector('[data-a="notify"]').hidden = !(
      alarm &&
      (native || window.Notification?.permission !== "granted")
    );
    changed();
  }
  f.title.onscroll = () => paintMarks(f.title);
  f.notes.addEventListener("input", offerVoice);
  const suggest = suggestions(f.title, (symbol) => {
    if (!parsed) return [];
    if (symbol === "#")
      return [
        { name: L("Inbox"), icon: "inbox" },
        ...projectTree(state.projects).map(({ p, depth }) => ({
          name: p.name,
          icon: "hash",
          shared: isShared(p),
          depth,
        })),
      ];
    if (symbol === "/")
      return state.sections
        .filter((x) => x.p === +f.p.value)
        .map((x) => ({ name: x.name, icon: "gallery-vertical" }));
    if (symbol === "+") {
      const x = state.projects.find((x) => x.id === +f.p.value);
      return isShared(x)
        ? projectPeople(x).map(({ name }) => ({ name, icon: "user" }))
        : [];
    }
    if (symbol === "!") return reminderChoices();
    return allLabels().map((x) => ({ name: x.slice(1), icon: "tag" }));
  });
  const reminderChoices = () => [
    ...reminderTimes().map(({ name, when }) => ({
      name,
      icon: "bell",
      run() {
        f.alarm.value = local(when).slice(0, 16);
        f.alarm.onchange();
      },
    })),
    {
      name: anotherTime(),
      icon: "alarm-clock",
      run: () => toggle("alarm", true),
    },
  ];
  f.title.oninput = () => {
    // Pasted text can bring line breaks along.
    if (/[\r\n]/.test(f.title.value)) {
      const { value, selectionEnd } = f.title,
        rest = value.length - selectionEnd;
      f.title.value = oneLine(value);
      const caret = Math.max(0, f.title.value.length - rest);
      f.title.setSelectionRange(caret, caret);
    }
    preview();
    suggest();
  };
  // The title wraps, but stays one line of text: Enter saves. Keyboards on
  // phones do not always send a key for it, so this looks at the line break.
  f.title.addEventListener("beforeinput", (/** @type {InputEvent} */ e) => {
    if (!["insertLineBreak", "insertParagraph"].includes(e.inputType)) return;
    e.preventDefault();
    const save = form.querySelector(".primary");
    if (!save.disabled) form.requestSubmit();
  });
  paintMarks(f.title, []);
  $("#literal").onchange = preview;
  f.alarm.onchange = () => {
    if (!f.due.value && f.alarm.value) f.due.value = f.alarm.value.slice(0, 10);
    update();
  };
  f.place.onchange = f.assigned.onchange = update;
  f.labels.oninput = update;
  f.labels.onchange = () => {
    f.labels.value = labelled(f.labels.value);
    update();
  };
  f.parent.onchange = () => {
    parentChanged();
    update();
  };
  update();
  if (panel) toggle(panel, true);
  if (t.id) openedTask();
  untouched = values();
  form.addEventListener("input", changed);
  form.addEventListener("change", changed);
  changed();
  form.onkeydown = (e) => {
    if (e.defaultPrevented || e.isComposing) return;
    const press = combo(e),
      inTitle = e.target === f.title,
      step = { "mod+ArrowDown": 1, "mod+ArrowUp": -1 }[press];
    then = "";
    if (inTitle && press === "ArrowDown") {
      // Within a title of several lines the arrow moves the cursor.
      const { value, selectionEnd, clientHeight } = f.title,
        line = parseFloat(getComputedStyle(f.title).lineHeight);
      if (clientHeight > line * 2 && selectionEnd < value.length) return;
      f.notes.focus();
    } else if (inTitle && press === "shift+ArrowDown") toggle("labels", true);
    else if (press === "mod+Enter") {
      if (chain) then = "above";
      form.requestSubmit();
    } else if (!t.id && inTitle && press === "shift+Enter") {
      then = "below";
      form.requestSubmit();
    } else if (chain && inTitle && press === "Enter") {
      // The line break of the title submits the form, see above.
      then = "below";
      return;
    } else if (t.id && step) {
      const next = neighbour(step);
      if (!next) return;
      leave("task:" + next);
    } else return;
    e.preventDefault();
  };
  function values() {
    return JSON.stringify([...new FormData(form)]);
  }
  // The buttons to save only show once there is something to save.
  function changed() {
    if (!t.id || untouched === undefined) return;
    const section = f.section.value.trim();
    form.querySelector(".crumbs").textContent =
      title(+f.p.value) + (section ? " / " + section : "");
    form.querySelector("footer").hidden = values() === untouched;
  }
  function neighbour(by) {
    const at = open.indexOf(String(t.id));
    return at < 0 ? undefined : open[at + by];
  }
  // Goes on to another task or completes this one, after saving the changes.
  function leave(action) {
    if (values() === untouched) {
      modal.close();
      return act(action);
    }
    then = action;
    form.requestSubmit();
  }
  function openedTask() {
    form.classList.add("opened");
    modal.ariaLabel = L("Edit task");
    const go = (by, label, c) =>
      `<button type="button" class="only ${c}" data-leave="task:${neighbour(by)}" aria-label="${label}" title="${label}" ${neighbour(by) ? "" : "disabled"}>${icon("chevron-down")}</button>`;
    form
      .querySelector("header .only")
      .insertAdjacentHTML(
        "beforebegin",
        `<span class="tools">${go(-1, L("Previous task"), "previous")}${go(1, L("Next task"), "")}${btn("delete:" + t.id + ":" + t.v, L("Delete"), "trash-2", "only")}</span>`,
      );
    lucide.createIcons({ root: form.querySelector(".tools") });
    form.addEventListener("click", (e) => {
      const button = e.target.closest("[data-leave]");
      then = "";
      if (button) return leave(button.dataset.leave);
    });
    subtasks(t, form, people);
  }
}
// The subtasks of an open task. They are saved on their own, right away.
function subtasks(t, form, people) {
  const area = form.querySelector(".subtasks"),
    list = area.querySelector(".list"),
    add = area.querySelector(".sub-add"),
    line = area.querySelector(".sub-new"),
    input = line.querySelector("input"),
    literal = area.querySelector(".literal"),
    exact = literal.querySelector("input");
  let drawn;
  function draw() {
    // A closed editor keeps its form until the next dialog replaces it.
    if (!form.isConnected || !modal.open) return;
    // Deleted elsewhere, or the project is no longer shared with this account.
    if (t.id > 0 && !byId(t.id)) {
      modal.close();
      return message(L("Task unavailable"));
    }
    const children = (id) => state.tasks.filter((x) => x.parent === id),
      all = children(t.id).sort(
        (a, b) =>
          a.done - b.done ||
          (a.done && b.doneAt - a.doneAt) ||
          byPosition(a, b),
      );
    const html = all
      .map((x) => {
        const below = progress(children(x.id)),
          project = state.projects.find((y) => y.id === x.p),
          own = x.assigned === state.me.id,
          name = projectPeople(project).find((y) => y.id === x.assigned)?.name;
        const about = [
          x.priority < 4 && `<b class="rank">p${x.priority}</b>`,
          x.due &&
            `<em class="${x.done ? "" : dueTone(x.due, x.alarm ? local(new Date(x.alarm)).slice(0, 16) : "", local(new Date()).slice(0, 16))}">${rowDate(x.due)}</em>`,
          x.repeat && `<span>${icon("repeat")}${repeatText(x)}</span>`,
          below && `<span>${icon("list-plus")}${below}</span>`,
          x.commentCount &&
            `<span>${icon("message-circle")}${x.commentCount}</span>`,
        ]
          .filter(Boolean)
          .join(" ");
        return `<div role="listitem" class="row pr${x.priority} ${x.done ? "done" : toggling.get(x.id) ? "ticked" : ""}"><button type="button" class="check" data-a="toggle:${x.id}" aria-label="${L(x.done ? "Reopen" : "Complete")}: ${esc(x.title)}">${tick}</button><button type="button" class="body" data-leave="task:${x.id}"><span>${esc(x.title)}</span>${about && `<small>${about}</small>`}</button>${x.assigned ? avatar(own ? state.me.name : name, own ? "me" : "partner", "small") : ""}</div>`;
      })
      .join("");
    if (html === drawn) return;
    const { a, leave } = /** @type {HTMLElement} */ (document.activeElement)
        .dataset,
      focused = list.contains(document.activeElement);
    drawn = html;
    list.innerHTML = html;
    area.querySelector("h3").hidden = !all.length;
    area.querySelector("h3 small").textContent = progress(all) || "";
    lucide.createIcons({ root: list });
    if (focused)
      list
        .querySelector(a ? `[data-a="${a}"]` : `[data-leave="${leave}"]`)
        ?.focus({ preventScroll: true });
  }
  // Dates, priorities, labels and people count here as in a new task. The
  // project and the section are those of the task above.
  function read() {
    const title = input.value.trim(),
      x = parseTask(input.value, [], new Date(), [], t.p, people());
    // Like in a new task the switch only shows once something is recognized.
    literal.hidden =
      !title || (!x.invalid && x.title === title.replace(/\s+/g, " "));
    return exact.checked && !literal.hidden ? { title } : x;
  }
  const paint = () => paintMarks(input, read().marks || []);
  function clear() {
    input.value = "";
    exact.checked = false;
    paint();
  }
  function show(open) {
    add.hidden = open;
    line.hidden = !open;
    (open ? input : add).focus();
  }
  let saving = false;
  async function save() {
    if (saving || !input.value.trim()) return;
    const x = read(),
      typed = input.value;
    if (x.invalid) throw Error(L("Check date, time or interval"));
    if (!x.title) throw Error(L("Enter a task name"));
    const alarm = x.alarm ? Date.parse(x.alarm) : 0;
    if (alarm && alarm <= Date.now())
      throw Error(L("Choose a future reminder"));
    saving = true;
    try {
      const { id } = await api("save", {
        title: x.title,
        notes: "",
        p: t.p,
        parent: t.id,
        section: t.section,
        due: x.due || "",
        alarm,
        priority: x.priority || 4,
        assigned: x.assigned || 0,
        labels: x.labels || "",
        repeat: x.repeat || "",
        interval: x.interval || 1,
        fromDone: +!!x.fromDone,
        until: x.until || "",
        zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      });
      // The next one may already be in the field.
      if (input.value === typed) clear();
      await refresh();
      // New ones go to the end, in the order they were typed.
      await arrange(id, { last: true });
    } finally {
      saving = false;
    }
  }
  add.onclick = () => show(true);
  line.querySelector("button").onclick = () =>
    save().finally(() => input.focus());
  input.oninput = exact.onchange = paint;
  input.onscroll = () => paintMarks(input);
  input.onkeydown = (e) => {
    if (e.isComposing) return;
    if (e.key === "Enter") {
      e.preventDefault();
      // The task itself stays open and unsaved.
      e.stopPropagation();
      return save();
    }
    if (e.key === "Escape") {
      e.preventDefault();
      clear();
      show(false);
    }
  };
  redrawTask = draw;
  draw();
}

// Keyboard shortcuts. keys.js lists them, `commands` below runs them.
const offlineHint = () => message(L("Sync first"));
const byId = (id) => state.tasks.find((t) => t.id === Number(id));
const allLabels = () =>
  [...new Set(state.tasks.flatMap((t) => t.labels.split(" ")))]
    .filter(Boolean)
    .sort();
// The row with the focus, otherwise the one under the mouse.
const focusedRow = () => document.activeElement.closest("article .row");
const activeRow = () => focusedRow() || $("article .row:hover");
const activeTask = () => byId(activeRow()?.dataset.task);
const targets = () =>
  selected.size
    ? rows()
        .map((row) => byId(row.dataset.task))
        .filter((t) => selected.has(t?.id))
    : [activeTask()].filter(Boolean);

function focusOn(el) {
  if (!el) return;
  el.focus({ preventScroll: true });
  el.scrollIntoView({ block: "nearest" });
}
const revealTask = (id) =>
  reveal($('article .row[data-task="' + Number(id) + '"]'));
const focusTask = (id) =>
  focusOn($('article [data-task="' + Number(id) + '"] .body'));
document.addEventListener(
  "focusin",
  (/** @type {Targeted<FocusEvent>} */ e) => {
    const row = e.target.closest("article .row");
    if (row) cursor = +row.dataset.task;
  },
);
// Moves within the sidebar, the selection bar or the list. Returns false at
// the end, so the arrow key scrolls the page there.
function step(by) {
  const active = /** @type {HTMLElement} */ (document.activeElement),
    bar = active.closest("aside, .bulk"),
    all = [
      ...(bar
        ? bar.querySelectorAll("button:not(.dots, .fold)")
        : document.querySelectorAll(
            "article .row .body, article .event:enabled, article .browse button:not(.dots, .fold)",
          )),
    ],
    at = all.indexOf(
      active.closest(".row")?.querySelector(".body") ||
        active.closest(".project")?.querySelector("button") ||
        active,
    );
  const next =
    at < 0
      ? all.find((el) => +el.closest(".row")?.dataset.task === cursor) || all[0]
      : all[at + by];
  if (!next) return false;
  focusOn(next);
}
function focusSidebar() {
  document.body.classList.remove("no-sidebar");
  focusOn($("aside .active") || $("aside nav button"));
}
function focusList() {
  /** @type {HTMLElement} */ (document.activeElement).blur();
  return step(1);
}

function selectionBar() {
  const tool = (name, label, i) => btn("command:" + name, label, i);
  return `<div class="bulk" role="toolbar" aria-label="${L("Selection")}" hidden><strong></strong>${
    tool("complete", L("Complete"), "check") +
    tool("date", L("Date"), "calendar") +
    tool("priority", L("Priority"), bars) +
    tool("labels", L("Labels"), "tag") +
    tool("move", L("Move"), "hash") +
    tool("remove", L("Delete"), "trash-2") +
    btn("command:cancel", L("Clear"), "x", "only")
  }</div>`;
}
function paintSelection() {
  const bar = $(".bulk");
  if (!bar) return;
  const shown = new Set(rows().map((row) => +row.dataset.task));
  for (const id of selected) if (!shown.has(id)) selected.delete(id);
  for (const row of rows()) {
    const on = selected.has(+row.dataset.task);
    row.classList.toggle("selected", on);
    row.querySelector(".body").ariaPressed = on ? "true" : null;
  }
  if (!selected.size && bar.contains(document.activeElement)) focusTask(cursor);
  bar.hidden = !selected.size;
  bar.firstElementChild.textContent = plural(
    selected.size,
    "{n} selected",
    "{n} selected",
  );
}
function extend(by) {
  const all = rows(),
    row = focusedRow();
  if (!row) return step(by);
  const id = +row.dataset.task,
    next = all[all.indexOf(row) + by],
    nextId = +next?.dataset.task;
  // Going back over selected rows takes the last one out again.
  if (selected.has(id) && selected.has(nextId)) selected.delete(id);
  else {
    selected.add(id);
    if (next) selected.add(nextId);
  }
  focusOn(next?.querySelector(".body"));
  paintSelection();
}

// Saves the same change on several tasks, as one step for undo. Returns
// that step, so a toast can undo exactly this one.
async function edit(tasks, change, restored) {
  const before = tasks.map(fields),
    saved = [],
    back = async () => {
      const id = await restore(saved);
      await restored?.();
      return id;
    };
  try {
    for (const old of before) {
      await api("save", { ...old, ...change(old) });
      saved.push(old);
    }
  } finally {
    if (saved.length) undos.push(back);
    if (state) await refresh(false, true);
  }
  return back;
}
async function restore(before) {
  // A task made offline got another id when it was synced.
  const synced = (id) => serverIds.get(id) ?? id;
  for (const old of before) {
    const now = byId(synced(old.id));
    if (now)
      await api("save", {
        ...old,
        id: now.id,
        v: now.v,
        parent: synced(old.parent),
      });
  }
  return synced(before[0].id);
}
// The task and its subtasks as they are now, for undoing.
const withSubtasks = (t) =>
  [t, ...descendants(state.tasks, t.id)].map((x) => ({ ...x }));
// Waits until the list shows the last completion, also when another refresh
// takes over from this one.
async function latest() {
  let mine;
  do {
    mine = revision + 1;
    await refresh(true);
  } while (revision !== mine);
}
/** @param {Task[]} tasks The task and its subtasks, as they were before. */
async function untoggle([before, ...subtasks], known) {
  // A task made offline got another id when it was synced.
  const current = ({ id }) => byId(serverIds.get(id) ?? id);
  const now = current(before);
  // Another tab may have synced it.
  if (!now && before.id < 0)
    throw Error(L("The task has synced already. Please reopen it yourself."));
  if (!now) return;
  if (now.done !== before.done) {
    // Those completed along carry the same time.
    const below = descendants(state.tasks, now.id)
      .filter((x) => now.done && x.done && x.doneAt === now.doneAt)
      .map((x) => x.id);
    await api("toggle", { id: now.id, v: now.v, below });
    return now.id;
  }
  if (!before.repeat) return now.id;
  // It went on to its next date, and its subtasks with it.
  const values = (old, { id, parent, v }) => ({
    ...fields(old),
    id,
    parent,
    v,
  });
  await api("save", values(before, now));
  for (const old of subtasks) {
    const x = current(old);
    if (!x || old.past || old.repeat) continue;
    if (["done", "due", "alarm"].every((key) => x[key] === old[key])) continue;
    const { v } = await api("save", values(old, x));
    if (old.done && !x.done) await api("toggle", { id: x.id, v, below: [] });
  }
  // Completing a recurring task leaves a finished copy behind.
  const copy = state.tasks.find(
    (t) => t.done && !known.has(t.id) && t.title === before.title,
  );
  if (copy) await api("delete", { id: copy.id, v: copy.v });
  return now.id;
}
// Confirms a completion, names the subtasks that went along and offers to
// undo it.
function completed(below, back) {
  message(
    below?.length
      ? L("Completed with {subtasks}", { subtasks: subtaskCount(below) })
      : L("Completed"),
    0,
    back,
  );
}
async function undo(last = undos.at(-1)) {
  const at = undos.indexOf(last);
  if (at >= 0) undos.splice(at, 1);
  else return message(L("Nothing to undo"));
  let id;
  try {
    id = await last();
  } finally {
    if (state) await refresh(true, true);
  }
  focusTask(id);
  message(L("Undone"));
}
/**
 * @param {number} id
 * @param {{ after?: number, before?: number, first?: boolean, last?: boolean }} place
 */
async function arrange(id, { after, before, first }) {
  const t = byId(id);
  if (!t || offlineStatus().offline) return;
  const ids = siblings(t).filter((x) => x !== id),
    at = after
      ? ids.indexOf(after) + 1
      : before
        ? ids.indexOf(before)
        : first
          ? 0
          : ids.length;
  ids.splice(Math.max(at, 0), 0, id);
  if (ids.some((x) => x < 0)) return;
  revision++;
  await api("order", { ids, accountId: state.me.id });
  await refresh();
}

// A searchable list for one choice. `options(query)` returns the choices;
// those made from the query itself are marked with `typed`.
function choose(title, options) {
  dialog(
    title,
    `<input role="combobox" aria-label="${title}" aria-autocomplete="list" aria-expanded="true" aria-controls="choices" autocomplete="off" autofocus><div id="choices" role="listbox" aria-label="${title}"></div>`,
  );
  const form = modal.querySelector("form"),
    input = form.querySelector("input"),
    list = $("#choices");
  form.classList.add("chooser");
  let active = 0,
    found = [];
  function mark(i) {
    if (!found.length) return input.removeAttribute("aria-activedescendant");
    active = (i + found.length) % found.length;
    for (const [n, el] of [...list.children].entries())
      el.ariaSelected = String(n === active);
    list.children[active].scrollIntoView({ block: "nearest" });
    input.setAttribute("aria-activedescendant", "choice-" + active);
  }
  function pick(choice) {
    if (!choice) return;
    modal.close();
    return choice.run();
  }
  function show() {
    const q = input.value.trim().toLowerCase();
    found = options(input.value.trim()).filter(
      (x) => x.typed || x.name.toLowerCase().includes(q),
    );
    list.innerHTML =
      found
        .map(
          (x, i) =>
            `<div role="option" id="choice-${i}" class="${x.tone || ""}" data-depth="${(!q && x.depth) || 0}">${x.icon ? icon(x.icon) : ""}<span>${esc(x.name)}</span>${x.on ? icon("check") : ""}${x.keys ? "<small>" + keysHtml(x.keys) + "</small>" : ""}</div>`,
        )
        .join("") || `<p>${L("Nothing found")}</p>`;
    lucide.createIcons({ root: list });
    for (const [i, x] of found.entries())
      list.children[i].onclick = () => pick(x);
    mark(0);
  }
  input.oninput = show;
  input.onkeydown = (e) => {
    const by = { ArrowDown: 1, ArrowUp: -1 }[e.key];
    if (!by || e.isComposing) return;
    e.preventDefault();
    mark(active + by);
  };
  form.onsubmit = (e) => {
    e.preventDefault();
    return pick(found[active]);
  };
  show();
}

const inDays = (days) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return local(d).slice(0, 10);
};
// The next Monday (1) or Saturday (6), never today.
const nextWeekday = (n) => inDays((n + 7 - new Date().getDay()) % 7 || 7);
function chooseDate(tasks) {
  const set = (name, due, more) => ({
    name: name + (due ? " · " + formatDate(due) : ""),
    icon: due ? "calendar" : "x",
    run: () => edit(tasks, () => ({ due, ...more })),
  });
  choose(L("Date"), (q) => {
    const typed = q && parseTask(q, []),
      alarm = typed?.alarm ? Date.parse(typed.alarm) : 0,
      none = set(L("No date"), "", { repeat: "" }),
      rest = [
        set(L("Today"), today()),
        set(L("Tomorrow"), inDays(1)),
        set(L("Next week"), nextWeekday(1)),
        none,
      ];
    if (typed?.noDate && !typed.title) return [{ ...none, typed: true }];
    if (!typed?.due || typed.invalid || typed.title) return rest;
    const { repeat, interval, fromDone, until, due } = typed;
    const choice = set(q, due, {
      ...(alarm > Date.now() && { alarm }),
      ...(repeat && { repeat, interval, fromDone: +fromDone, until }),
      zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
    });
    return [{ ...choice, typed: true }];
  });
}
// The reminders offered by name, without those already past.
function reminderTimes() {
  const at = (name, days, hour) => {
    const when = new Date();
    when.setDate(when.getDate() + days);
    when.setHours(hour, 0, 0, 0);
    return { name, when };
  };
  return [
    {
      name: L("In one hour"),
      when: new Date(Date.now() + 36e5),
    },
    at(L("Today 18:00"), 0, 18),
    at(L("Tomorrow 9:00"), 1, 9),
  ].filter((x) => x.when > new Date());
}
const anotherTime = () => L("Another time…");
function chooseReminder(tasks) {
  const remind = async (when) => {
    await edit(tasks, (old) => ({
      alarm: +when,
      due: old.due || local(when).slice(0, 10),
      zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
    }));
    if (!native && window.Notification?.permission !== "granted")
      message(L("Enable reminders"));
  };
  choose(L("Reminder"), () => [
    ...reminderTimes().map(({ name, when }) => ({
      name,
      icon: "bell",
      run: () => remind(when),
    })),
    ...(tasks.length === 1
      ? [
          {
            name: anotherTime(),
            icon: "alarm-clock",
            run: () => task(tasks[0], { panel: "alarm" }),
          },
        ]
      : []),
    ...(tasks.some((t) => t.alarm)
      ? [
          {
            name: L("No reminder"),
            icon: "x",
            run: () => edit(tasks, () => ({ alarm: 0 })),
          },
        ]
      : []),
  ]);
}
const setPriority = (priority) => edit(targets(), () => ({ priority }));
function choosePriority(tasks) {
  choose(L("Priority"), () =>
    ["Urgent", "High", "Medium", "Normal"].map((name, i) => ({
      name: "p" + (i + 1) + " · " + L(name),
      icon: bars,
      tone: "pr" + (i + 1),
      keys: String(i + 1),
      on: tasks.every((t) => t.priority === i + 1),
      run: () => edit(tasks, () => ({ priority: i + 1 })),
    })),
  );
}
function chooseLabels(tasks) {
  const has = (t, name) => t.labels.split(" ").includes(name);
  choose(L("Labels"), (q) => {
    const name = "@" + q.replace(/^@/, ""),
      known = allLabels(),
      option = (x) => {
        const on = tasks.every((t) => has(t, x));
        return {
          name: x,
          icon: "tag",
          on,
          run: () =>
            edit(tasks, ({ labels }) => ({
              labels: [
                ...labels.split(" ").filter((y) => y && y !== x),
                ...(on ? [] : [x]),
              ].join(" "),
            })),
        };
      };
    const fresh = /^@[\p{L}\p{M}\d_-]+$/u.test(name) && !known.includes(name);
    return [
      ...known.map(option),
      ...(fresh ? [{ ...option(name), icon: "plus", typed: true }] : []),
    ];
  });
}
function choosePerson(tasks) {
  const p = state.projects.find((x) => x.id === tasks[0].p);
  if (!isShared(p) || tasks.some((t) => t.p !== p.id))
    return message(L("Assigning needs a shared project"));
  choose(L("Assign"), () =>
    [
      [0, anyone(p), "users"],
      ...projectPeople(p).map((x) => [x.id, x.name, "user"]),
    ].map(([assigned, name, i]) => ({
      name,
      icon: i,
      on: tasks.every((t) => t.assigned === assigned),
      run: () => edit(tasks, () => ({ assigned })),
    })),
  );
}
function chooseTarget(tasks) {
  choose(L("Move to"), () =>
    [
      { p: { id: 0, name: L("Inbox") }, depth: 0 },
      ...projectTree(state.projects),
    ].flatMap(({ p, depth }) => [
      {
        depth,
        name: p.name,
        icon: p.id ? "hash" : "inbox",
        run: () => move(tasks, p.id, ""),
      },
      ...state.sections
        .filter((s) => s.p === p.id)
        .map((s) => ({
          depth,
          name: p.name + " / " + s.name,
          icon: "gallery-vertical",
          run: () => move(tasks, p.id, s.name),
        })),
    ]),
  );
}
// The given tasks without those whose parent is among them.
function topmost(tasks) {
  const ids = new Set(tasks.map((t) => t.id));
  const inside = (t) => t && (ids.has(t.parent) || inside(byId(t.parent)));
  return tasks.filter((t) => !inside(t));
}
// The subtasks that lose their assignee when `tasks` move to the project `p`,
// because that person is not in it.
function losingAssignees(tasks, p) {
  const project = state.projects.find((x) => x.id === p),
    people = [state.me.id, ...projectPeople(project).map((x) => x.id)];
  return tasks
    .filter((t) => t.p !== p)
    .flatMap((t) => descendants(state.tasks, t.id))
    .filter((x) => x.assigned && !people.includes(x.assigned))
    .map(({ id, assigned, p }) => ({ id, assigned, p }));
}
// Gives them back once the move is undone, unless someone was assigned since.
async function reassign(lost) {
  if (!lost.length) return;
  // Moving the tasks back changed the versions of their subtasks.
  await latest();
  for (const { id, assigned, p } of lost) {
    // A subtask made offline got another id when it was synced.
    const now = byId(serverIds.get(id) ?? id);
    // Where its task did not come back, the assignee still cannot see it.
    if (now && now.p === p && !now.assigned)
      await api("save", { ...fields(now), assigned });
  }
}
async function move(tasks, p, section) {
  // Subtasks come along with their parent.
  const roots = topmost(tasks);
  const project = state.projects.find((x) => x.id === p),
    people = projectPeople(project).map((x) => x.id);
  const unassigned = losingAssignees(roots, p);
  const change = (old) => ({
    p,
    section,
    parent: 0,
    assigned: people.includes(old.assigned) ? old.assigned : 0,
  });
  const back = await edit(roots, change, () => reassign(unassigned));
  // No question beforehand, the toast offers to undo it.
  const where =
      (project ? project.name : L("Inbox")) + (section && " / " + section),
    many = roots.length > 1;
  message(
    plural(
      roots.length,
      "Task moved to {place}",
      "{n} tasks moved to {place}",
      {
        place: where,
      },
    ),
    0,
    back,
  );
}
// Copies tasks with their open subtasks. Comments and files stay with
// the original.
async function duplicate(tasks) {
  const roots = topmost(tasks),
    made = [],
    placed = [];
  const copy = async (t, parent) => {
    const children = state.tasks
      .filter((x) => x.parent === t.id && !x.done)
      .sort(byPosition);
    const { id } = await api("save", {
      ...fields(t),
      id: undefined,
      v: undefined,
      parent,
      anchor: t.anchor,
      // A reminder in the past would go off at once.
      alarm: t.alarm > Date.now() ? t.alarm : 0,
    });
    made.push(id);
    const ids = [];
    for (const child of children) ids.push(await copy(child, id));
    if (ids.length > 1 && ids.every((x) => x > 0))
      await api("order", { ids, accountId: state.me.id });
    return id;
  };
  try {
    for (const t of roots) placed.push([await copy(t, t.parent), t.id]);
  } finally {
    if (made.length)
      undos.push(async () => {
        // The list may not show the copies yet.
        await refresh(true);
        // Copies made offline got another id when they were synced.
        if (made.some((id) => id < 0 && !byId(id)))
          throw Error(
            L("The copy has synced already. Please delete it yourself."),
          );
        for (const id of made.toReversed()) {
          const t = byId(id);
          if (t) await api("delete", { id, v: t.v });
        }
        return roots[0].id;
      });
    if (state) await refresh(false, true);
  }
  for (const [id, after] of placed) await arrange(id, { after });
  message(L("Duplicated"));
}
async function completeAll(tasks) {
  // Open subtasks come along with their parent.
  const open = topmost(tasks.filter((t) => !t.done));
  if (tasks.length === 1) {
    const [{ id }] = tasks;
    return act(
      "toggle:" + id,
      $('article [data-task="' + id + '"] .check') || undefined,
    );
  }
  const known = new Set(state.tasks.map((t) => t.id)),
    steps = [],
    along = [];
  const back = async () => {
    await latest();
    let id;
    for (const step of steps) id = await step();
    return id;
  };
  try {
    for (const t of open) {
      const before = withSubtasks(t),
        { next, below } = await api("toggle", { id: t.id, v: t.v });
      steps.push(() => untoggle(before, known));
      if (!next && below) along.push(...below);
    }
  } finally {
    if (steps.length) undos.push(back);
    selected.clear();
    if (state) await refresh(true, true);
  }
  if (steps.length) completed(along, back);
}
async function removeAll(tasks) {
  if (tasks.length === 1)
    return act("delete:" + tasks[0].id + ":" + tasks[0].v);
  // Subtasks go along with their parent, also those not selected.
  const trees = topmost(tasks).map((t) => ({
    id: t.id,
    v: t.v,
    below: descendants(state.tasks, t.id).map((x) => x.id),
  }));
  const count = trees.length,
    below = trees.flatMap((tree) => tree.below),
    subtasks = subtaskCount(below);
  if (
    !confirm(
      below.length
        ? plural(
            count,
            "Delete task with {subtasks} permanently?",
            "Delete {n} tasks with {subtasks} permanently?",
            { subtasks },
          )
        : plural(
            count,
            "Delete task permanently?",
            "Delete {n} tasks permanently?",
          ),
    )
  )
    return;
  try {
    for (const tree of trees) await api("delete", tree);
  } finally {
    if (state) await refresh(true, true);
  }
}

function saveFolded() {
  localStorage.setItem("folded", JSON.stringify([...folded]));
  list();
}
function fold(id) {
  folded.delete(id) || folded.add(id);
  saveFolded();
}
async function indent() {
  const t = activeTask(),
    row = activeRow();
  // The task above on the same level, past the subtasks of that task.
  let above = row.previousElementSibling;
  // Day headings in Upcoming sit between tasks and are not tasks.
  while (
    above?.dataset.depth > row.dataset.depth ||
    above?.matches(".done, .day")
  )
    above = above.previousElementSibling;
  const parent =
    above?.dataset.depth === row.dataset.depth && byId(above.dataset.task);
  if (!parent || parent.p !== t.p)
    return message(L("There is no task above to indent under"));
  folded.delete(parent.id);
  await edit([t], () => ({ parent: parent.id, section: parent.section }));
}
async function outdent() {
  const t = activeTask(),
    parent = byId(t.parent);
  if (!parent) return message(L("This is not a subtask"));
  await edit([t], () => ({ parent: parent.parent, section: parent.section }));
  if (sortable()) await arrange(t.id, { after: parent.id });
}

// Moving a task with the arrow keys. The list shows every step, nothing is
// saved before it is dropped.
function pickUp() {
  const t = activeTask();
  if (t.done) return message(L("Completed tasks have no order of their own"));
  if (!movable() || t.id < 0)
    return message(
      L("Moving works in the inbox and in projects while nothing is sorted"),
    );
  selected.clear();
  // A state request in flight must not replace the list meanwhile.
  revision++;
  const names =
    t.parent || !t.p
      ? [t.section]
      : ["", ...state.sections.filter((s) => s.p === t.p).map((s) => s.name)];
  carry = {
    id: t.id,
    before: new Map(
      state.tasks.map((x) => [x.id, { pos: x.pos, section: x.section }]),
    ),
    groups: names.map((section) => ({
      section,
      ids: siblings({ ...t, section }),
    })),
  };
  carry.start = carryIndex().join();
  showCarry();
  message(L("Arrow keys move, Space drops, Esc cancels"));
}
function carryIndex() {
  const g = carry.groups.findIndex((x) => x.ids.includes(carry.id));
  return [g, carry.groups[g].ids.indexOf(carry.id)];
}
function showCarry() {
  for (const { section, ids } of carry.groups)
    for (const [pos, id] of ids.entries())
      Object.assign(byId(id), { pos, section });
  list();
  focusTask(carry.id);
}
function moveCarry(by) {
  const [g, i] = carryIndex(),
    { ids } = carry.groups[g],
    next = carry.groups[g + by];
  if (ids[i + by] !== undefined) [ids[i], ids[i + by]] = [ids[i + by], ids[i]];
  else if (next) {
    ids.splice(i, 1);
    if (by > 0) next.ids.unshift(carry.id);
    else next.ids.push(carry.id);
  } else return;
  showCarry();
  const [now, at] = carryIndex(),
    { section, ids: all } = carry.groups[now];
  message(
    (section ? section + " · " : "") +
      L("Position {n} / {count}", { n: at + 1, count: all.length }),
  );
}
// Ends the move. Returns where the task was headed, or null if unchanged.
function endCarry() {
  const { id, before, groups, start } = carry,
    moved = carryIndex().join() !== start,
    [g] = carryIndex();
  for (const t of state.tasks) Object.assign(t, before.get(t.id));
  carry = null;
  toast.hidden = true;
  list();
  focusTask(id);
  return moved ? { id, ...groups[g] } : null;
}
function carryKey(press) {
  const button = document.activeElement.closest("aside [data-a]");
  if (press === "F6") return button ? focusTask(carry.id) : focusSidebar();
  if (press === "ArrowUp" || press === "ArrowDown") {
    const by = press === "ArrowUp" ? -1 : 1;
    return button ? step(by) : moveCarry(by);
  }
  if (press === "Escape") return void endCarry();
  if (press !== "Space" && press !== "Enter") return;
  if (!button) {
    const target = endCarry();
    if (target) return place(target);
    return;
  }
  const to = button.dataset.a.replace("go:", "");
  if (to !== "Inbox" && !Number(to)) return message(L("Choose a project"));
  const t = byId(carry.id);
  endCarry();
  return move([t], Number(to) || 0, "");
}
document.addEventListener("pointerdown", () => carry && endCarry(), true);

// Without a clipboard, as on a plain http address, the text shows instead.
const copyText = (text, done) =>
  (navigator.clipboard?.writeText(text) ?? Promise.reject()).then(
    () => message(done),
    () => message(text),
  );
// Links to a view or a task: /#today, /#project-3, /#task-12.
function copyLink(t = byId(focusedRow()?.dataset.task)) {
  const hash = t ? "task-" + t.id : hashOf(view);
  if (t?.id < 0) return offlineHint();
  return copyHash(hash);
}
function copyHash(hash) {
  return copyText(
    location.origin + location.pathname + "#" + hash,
    L("Link copied"),
  );
}
const hashOf = (view) =>
  typeof view === "number" ? "project-" + view : view.toLowerCase();
// The inbox is the plain address.
const addressOf = (view) =>
  location.pathname + (view === "Inbox" ? "" : "#" + hashOf(view));
function linkedHash() {
  try {
    return decodeURIComponent(location.hash.slice(1)) || "inbox";
  } catch {
    // A broken link like "#%E0" is no view.
    return "";
  }
}
// The view behind a hash, undefined if there is none or it is gone.
function viewOf(hash) {
  const [, id] = /^project-(\d+)$/.exec(hash) || [];
  if (id) return state.projects.find((p) => p.id === +id)?.id;
  return [...Object.keys(tabs), "Projects", "Lists"].find(
    (v) => hashOf(v) === hash,
  );
}
// Runs after each redraw and when the address changes, by a link or by going
// back and forward.
function openLink() {
  if (!state) return;
  const hash = linkedHash(),
    next = viewOf(hash);
  if (next === view) return;
  // Everything but a view opens over the current one, which keeps its address.
  if (next === undefined) {
    history.replaceState(null, "", addressOf(view));
    const [, kind, id] = /^(task|project)-(\d+)$/.exec(hash) || [];
    if (kind === "task") return act("task:" + id);
    return message(L(kind ? "Project unavailable" : "Invalid request"));
  }
  // With a dialog open, Back closes it like Escape does and stays in the view.
  if (modal.open) {
    history.pushState(null, "", addressOf(view));
    return closeDialog();
  }
  return go(next, { back: true });
}
window.addEventListener("hashchange", openLink);

// The menu behind the three dots, a right click and ".". On a selected row it
// acts on the whole selection, with the entries that make sense for several.
function taskMenu(t, row, at) {
  const tasks = selected.has(t.id) ? targets() : [t],
    one = tasks.length === 1,
    open = tasks.every((x) => !x.done);
  const badged = (name, badge) =>
    `<span class="badged">${icon(name)}${icon(badge)}</span>`;
  const day = (tone, name, due, i) => ({
    tone,
    name: name + " · " + formatDate(due),
    icon: i,
    run: () => edit(tasks, () => ({ due })),
  });
  const weekend = [0, 6].includes(new Date().getDay())
    ? L("Next weekend")
    : L("This weekend");
  openMenu(
    one ? t.title : plural(tasks.length, "{n} selected", "{n} selected"),
    [
      one && [
        {
          name: L("Edit"),
          icon: icon("pencil"),
          command: "edit",
          run: () => task(t),
        },
        // Projects list open tasks only.
        open && {
          name: L("Go to project"),
          icon: badged("hash", "arrow-up-right"),
          command: "showInProject",
          run: () => showInProject(t),
        },
      ],
      [
        {
          name: L("Date"),
          command: "date",
          run: () => chooseDate(tasks),
          choices: [
            day(
              "today",
              L("Today"),
              today(),
              `<span class="day">${new Date().getDate()}</span>`,
            ),
            day("tomorrow", L("Tomorrow"), inDays(1), icon("sun")),
            day("weekend", weekend, nextWeekday(6), icon("sofa")),
            day(
              "next",
              L("Next week"),
              nextWeekday(1),
              badged("calendar", "arrow-right"),
            ),
            {
              name: L("No date"),
              icon: icon("ban"),
              command: "noDate",
              run: () => edit(tasks, () => ({ due: "", repeat: "" })),
            },
            {
              name: L("Another date…"),
              icon: icon("ellipsis"),
              run: () => chooseDate(tasks),
            },
          ],
        },
        {
          name: L("Priority"),
          command: "priority",
          run: () => choosePriority(tasks),
          choices: ["Urgent", "High", "Medium", "Normal"].map((name, i) => ({
            name: "p" + (i + 1) + " · " + L(name),
            icon: `<span class="ranked pr${i + 1}">${icon(bars)}</span>`,
            command: "p" + (i + 1),
            checked: tasks.every((x) => x.priority === i + 1),
            run: () => edit(tasks, () => ({ priority: i + 1 })),
          })),
        },
      ],
      open && [
        {
          name: L("Reminders"),
          icon: icon("alarm-clock"),
          run: () => chooseReminder(tasks),
        },
      ],
      [
        {
          name: L("Move to…"),
          icon: badged("hash", "arrow-right"),
          command: "move",
          run: () => chooseTarget(tasks),
        },
        {
          name: L("Duplicate"),
          icon: icon("copy-plus"),
          run: () => duplicate(tasks),
        },
        one && {
          name: L("Copy"),
          icon: icon("copy"),
          items: [
            {
              name: L("Link to task"),
              icon: icon("hash"),
              command: "copyLink",
              run: () => copyLink(t),
            },
            {
              name: L("Task name"),
              icon: icon("align-left"),
              run: () => copyText(t.title, L("Name copied")),
            },
          ],
        },
      ],
      [
        {
          name: L("Delete"),
          icon: icon("trash-2"),
          command: "remove",
          danger: true,
          run: () => removeAll(tasks),
        },
      ],
    ]
      .filter(Boolean)
      .map((group) => group.filter(Boolean)),
    row.querySelector(".dots"),
    at,
  );
}
document.addEventListener(
  "contextmenu",
  (/** @type {Targeted<MouseEvent>} */ e) => {
    const row = e.target.closest("article .row");
    if (!row) return;
    e.preventDefault();
    // A finger that rests on a task moves it.
    if (!isDragging() && !carry)
      taskMenu(byId(row.dataset.task), row, { x: e.clientX, y: e.clientY });
  },
);

function help() {
  dialog(L("Keyboard shortcuts"), '<div class="keys">' + overview() + "</div>");
}
async function showInProject(t) {
  for (let up = byId(t.parent); up; up = byId(up.parent)) folded.delete(up.id);
  await go(t.p || "Inbox");
  focusTask(t.id);
}
function addHere(spot) {
  const t = byId(focusedRow()?.dataset.task);
  task(sortable() ? { section: t?.section } : {}, {
    chain: true,
    spot: sortable() ? spot : undefined,
  });
}
function sortBy(key) {
  if (sorts.get(view) === key) sorts.delete(view);
  else sorts.set(view, key);
  list();
}
function manageProject(field) {
  const p = state.projects.find((x) => x.id === view);
  if (field === "members" && p.owner !== state.me.id)
    return message(L("Owner only"));
  editProject(p, field);
}
function editProject(p, field) {
  project(p);
  modal.querySelector("[name=" + field + "]").focus();
}
const commands = {
  up: () => step(-1),
  down: () => step(1),
  left: () =>
    document.activeElement.closest(".bulk")
      ? step(-1)
      : document.activeElement.closest("aside, .calendar")
        ? false
        : focusSidebar(),
  right: () =>
    document.activeElement.closest(".bulk")
      ? step(1)
      : document.activeElement.closest("aside")
        ? focusList()
        : false,
  swap: () =>
    document.activeElement.closest("aside") ? focusList() : focusSidebar(),
  select() {
    const { id } = activeTask() || {};
    if (!id) return;
    selected.delete(id) || selected.add(id);
    paintSelection();
  },
  extendUp: () => extend(-1),
  extendDown: () => extend(1),
  selectAll() {
    for (const row of rows()) selected.add(+row.dataset.task);
    paintSelection();
  },
  bulk: () => focusOn($(".bulk:not([hidden]) button")),
  cancel() {
    if (!selected.size) return false;
    selected.clear();
    paintSelection();
  },
  undo,
  search: () => go("Search"),
  help,
  sidebar() {
    const hidden = document.body.classList.toggle("no-sidebar");
    toast.hidden = true;
    if (hidden) message(L("Sidebar hidden. Press M to show it again."));
  },
  foldAll() {
    const parents = state.tasks
      .filter((t) => byId(t.parent))
      .map((t) => t.parent);
    const open = parents.some((id) => !folded.has(id));
    folded.clear();
    if (open) for (const id of parents) folded.add(id);
    saveFolded();
  },
  copyLink,

  home: () => go("Inbox"),
  inbox: () => go("Inbox"),
  today: () => go("Today"),
  upcoming: () => go("Upcoming"),
  filters: () => go("Filters"),
  activity: () => go("Activity"),
  openProject: () =>
    choose(L("Open project"), () =>
      projectTree(state.projects).map(({ p, depth }) => ({
        depth,
        name: p.name,
        icon: "hash",
        run: () => go(p.id),
      })),
    ),
  openSection: () =>
    choose(L("Open section"), () =>
      state.sections
        .toSorted((a, b) => Number(b.p === view) - Number(a.p === view))
        .map((s) => ({
          name: title(s.p) + " / " + s.name,
          icon: "gallery-vertical",
          async run() {
            await go(s.p);
            const header = [
              ...document.querySelectorAll("header.section"),
            ].find((el) => el.dataset.section === s.name);
            const first = header?.nextElementSibling;
            header?.scrollIntoView({ block: "start" });
            (first?.role === "list"
              ? first.querySelector(".body")
              : header?.querySelector("button")
            )?.focus({ preventScroll: true });
          },
        })),
    ),
  openLabel: () =>
    choose(L("Open label"), () =>
      allLabels().map((name) => ({
        name,
        icon: "tag",
        run() {
          for (const k of Object.keys(prefs)) if (k !== "date") prefs[k] = "";
          prefs.tag = name;
          return go("Filters");
        },
      })),
    ),
  showInProject: () => showInProject(targets()[0]),
  notices: () => act("notices"),
  account,
  theme() {
    account();
    $(".themes :checked")?.focus();
  },

  add: () => task(),
  voice: () => act("voice"),
  addLast: () => addHere({ last: true }),
  addFirst: () => addHere({ first: true }),

  edit: () => task(targets()[0]),
  complete: () => completeAll(targets()),
  comment: () => task(targets()[0], { comment: true }),
  date: () => chooseDate(targets()),
  noDate: () => edit(targets(), () => ({ due: "", repeat: "" })),
  priority: () => choosePriority(targets()),
  p1: () => setPriority(1),
  p2: () => setPriority(2),
  p3: () => setPriority(3),
  p4: () => setPriority(4),
  assign: () => choosePerson(targets()),
  labels: () => chooseLabels(targets()),
  move: () => chooseTarget(targets()),
  indent,
  outdent,
  fold() {
    const t = activeTask();
    if (!t) return;
    const has = activeRow().querySelector(".fold");
    if (!has && !byId(t.parent)) return;
    fold(has ? t.id : t.parent);
    if (!has) focusTask(t.parent);
  },
  remove: () => removeAll(targets()),
  more() {
    const [t] = targets(),
      row = $(`article [data-task="${t.id}"]`);
    focusOn(row.querySelector(".body"));
    taskMenu(t, row);
  },
  pickUp,

  newProject: () => project(),
  section: () => act("section"),
  share: () => manageProject("members"),
  project: () => manageProject("name"),
  sortDue: () => sortBy("due"),
  sortPriority: () => sortBy("priority"),
  sortName: () => sortBy("name"),
  sortPerson: () => sortBy("person"),

  calendarToday: () => act("date:" + today()),
  nextMonth: () => act("month:1"),
  previousMonth: () => act("month:-1"),
};

let sequence = "",
  sequenceTimer;
document.addEventListener(
  "keydown",
  (/** @type {Targeted<KeyboardEvent>} */ e) => {
    if (!state || e.defaultPrevented || e.isComposing || isDragging()) return;
    const press = combo(e);
    if (!press) return;
    if (modal.open) {
      if (press === "?" && modal.querySelector(".keys")) modal.close();
      return;
    }
    if (carry) {
      e.preventDefault();
      return carryKey(press);
    }
    if (e.target.closest("input, textarea, select")) {
      // From the search field down into the results.
      if (e.target.id !== "query" || !["ArrowDown", "Escape"].includes(press))
        return;
      e.target.blur();
      cursor = 0;
      if (press === "ArrowDown") step(1);
      return e.preventDefault();
    }
    const contexts = [
      targets().length && "task",
      view === "Calendar" && "calendar",
      typeof view === "number" && "project",
      sortable() && "list",
    ].filter(Boolean);
    const started = sequence;
    sequence = "";
    clearTimeout(sequenceTimer);
    if (!started && startsSequence(press)) {
      sequence = press;
      sequenceTimer = setTimeout(() => (sequence = ""), 1500);
      return;
    }
    const command = findCommand(
      started ? started + " " + press : press,
      contexts,
    );
    // Holding a key down repeats moving, nothing else.
    if (!command || (e.repeat && !/^(up|down|extend)/.test(command))) return;
    if (commands[command]() !== false) e.preventDefault();
  },
);
