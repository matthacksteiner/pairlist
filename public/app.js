import {
  tr,
  label,
  day,
  prefs,
  filterTask,
  calendar,
  filters,
  historyList,
  appearance,
  setTheme,
  installDrag,
  discussion,
} from "./extras.js";
import { importTodoist } from "./todoist.js";
import { offlineApi, offlineStatus, resolveOffline } from "./offline.js";
import { transition, nameRows, todayProgress } from "./motion.js";
if ("serviceWorker" in navigator)
  navigator.serviceWorker.register("/sw.js").catch(() => {});
function applyTheme() {
  const mode = localStorage.getItem("appearance") || "system";
  document.documentElement.dataset.theme =
    mode === "system"
      ? matchMedia("(prefers-color-scheme: dark)").matches
        ? "dark"
        : "light"
      : mode;
}
applyTheme();
matchMedia("(prefers-color-scheme: dark)").addEventListener(
  "change",
  applyTheme,
);
import { reconcilePush } from "./push.js";
import { parseTask } from "./input.js";
import { lang, L, setLanguage } from "./language.js";
const language = () =>
  "<label>" +
  L("Language") +
  '<select id="language"><option value="de" ' +
  (lang === "de" ? "selected" : "") +
  '>Deutsch</option><option value="en" ' +
  (lang === "en" ? "selected" : "") +
  ">English</option></select></label>";
document.addEventListener("change", (e) => {
  if (e.target.id === "theme") {
    setTheme(e.target.value);
    applyTheme();
  }
  if (e.target.dataset.filter) {
    prefs[e.target.dataset.filter] = e.target.value;
    list();
  }
  if (e.target.id === "live") native.live(e.target.checked);
  if (e.target.id === "language") {
    setLanguage(e.target.value);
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
  }
});
const $ = (s) => document.querySelector(s),
  root = $("#root"),
  modal = $("dialog"),
  toast = $("[role=alert]");
const esc = (v) =>
  String(v ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
const icon = (name) => '<i data-lucide="' + name + '"></i>';
const btn = (a, label, i = "", c = "") =>
  `<button type="button" class="${c}" data-a="${a}" aria-label="${label.replace(/<[^>]*>/g, "").replaceAll('"', "&quot;")}">${i ? icon(i) : ""}${label}</button>`;
const brand =
  '<strong class="brand"><img src="/icon.svg" alt="">Pairlist</strong>';
// The brand mark as one big check, used on sign-in and in empty views.
const seal = `<svg class="seal" viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="24" r="24"/><path d="M14 24.5l7 7 13-15"/></svg>`;
const tick =
  '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';
const avatar = (name, who, size = "") =>
  `<span class="avatar ${who} ${size}" role="img" title="${esc(name)}" aria-label="${esc(name)}">${esc([...(name || "?")][0])}</span>`;
let renderedOffline,
  lastDay,
  state,
  view = "Inbox",
  query = "",
  timer,
  revision = 0;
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
    if (manual) message(pushWarning || "Reminders enabled");
  } catch {
    if (!current()) return;
    pushWarning = "Notifications could not be restored. Tap to retry.";
    if (manual) message(pushWarning);
  } finally {
    checkingPush = false;
    showPushStatus();
  }
}
modal.onclose = () => document.body.append(toast);
function message(s) {
  (modal.open ? modal : document.body).append(toast);
  toast.hidden = false;
  toast.textContent = L(s);
  clearTimeout(timer);
  timer = setTimeout(() => (toast.hidden = true), 4500);
}
window.onunhandledrejection = (e) =>
  message(
    e.reason?.name === "QuotaExceededError"
      ? tr(
          "Gerätespeicher voll. Bitte Speicher freigeben.",
          "Local storage full. Please free some space.",
        )
      : e.reason instanceof TypeError && !navigator.onLine
        ? tr(
            "Für diese Aktion brauchst du eine Verbindung.",
            "This action requires a connection.",
          )
        : e.reason.message,
  );
function resetAccount() {
  revision++;
  state = null;
  query = "";
  view = "Inbox";
  for (const key of Object.keys(prefs))
    prefs[key] = key === "date" ? day(new Date()) : "";
  pushWarning = "";
  if (modal.open) modal.close();
  modal.replaceChildren();
  if (native?.invalidate) native.invalidate();
  else {
    native?.live?.(false);
    native?.sync("[]");
  }
}
async function api(action, data = {}) {
  try {
    return await offlineApi(action, data, request);
  } catch (e) {
    if (e.status === 401) {
      resetAccount();
      auth();
    }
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
        ...(["upload", "todoistPreview", "todoistImport"].includes(action)
          ? { "X-Attachment": "1" }
          : {}),
      },
      body: JSON.stringify({ ...data, action }),
      // A hung connection must not block the serialized queue forever.
      signal: ["upload", "download"].includes(action)
        ? undefined
        : AbortSignal.timeout?.(20000),
    });
    result = await r.json();
  } catch {
    // Timeouts and non-JSON proxy pages count as "offline", like fetch failures.
    throw new TypeError("Server unreachable");
  }
  // Server errors are temporary: keep queued edits and show the cached state.
  if (r.status >= 500) throw new TypeError("Server unreachable");
  if (!r.ok) throw Object.assign(Error(result.error), { status: r.status });
  return result;
}
function auth(register = false) {
  root.innerHTML = `<section class="welcome"><header>${brand}${language()}</header><form><div>${seal}<h1>${register ? L("Create your account") : L("Welcome back")}</h1>
 <label>${L("Username")}<input name="name" autocomplete="username" required autofocus></label>
 <label>${L("Password")}<input name="password" type="password" minlength="10" autocomplete="${register ? "new" : "current"}-password" required></label>
 ${register ? "<label>" + L("Invitation code") + '<input name="code" required></label>' : ""}
 ${!register ? btn("reset", tr("Passwort vergessen?", "Forgot password?")) : ""}
 <button class="primary">${register ? L("Create account") : L("Sign in")}</button>
 ${btn(register ? "login" : "register", register ? L("Already registered? Sign in") : L("Have an invitation? Create account"))}
 ${native ? btn("server", L("Change server"), "server") : ""}</div></form></section>`;
  lucide.createIcons();
  $("form").onsubmit = async (e) => {
    e.preventDefault();
    await api(
      register ? "register" : "login",
      Object.fromEntries(new FormData(e.target)),
    );
    await refresh(true);
  };
}
const local = (d) => new Date(d - d.getTimezoneOffset() * 60000).toISOString();
const today = () => local(new Date()).slice(0, 10);
const title = (p) => state.projects.find((x) => x.id === p)?.name || L("Inbox");
// Sidebar views in Todoist's order: search first, then the task views, reports last.
// Favorites gets its own group below, like Todoist's favorites.
const tabs = {
  Search: "search",
  Inbox: "inbox",
  Today: "calendar-check",
  Upcoming: "calendar-days",
  Calendar: "calendar-range",
  Filters: "sliders-horizontal",
  Completed: "circle-check",
  Activity: "history",
};
function matches(t, v) {
  if (v === "Completed") return t.done;
  if (v === "Search")
    return [t.title, t.notes, t.section, t.labels, title(t.p)]
      .join(" ")
      .toLowerCase()
      .includes(query.toLowerCase());
  if (t.done) return false;
  if (v === "Calendar") return t.due === prefs.date;
  if (v === "Favorites") return !!t.starred;
  if (v === "Filters") return filterTask(t, state.me.id, today());
  if (v === "Today") return t.due && t.due <= today();
  if (v === "Upcoming") return t.due >= today();
  return t.p === (v === "Inbox" ? 0 : v);
}
function render() {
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
  if (typeof view === "number" && !state.projects.some((p) => p.id === view))
    view = "Inbox";
  const nav = (v, label, i, extra = "") =>
    btn(
      "go:" + v,
      esc(label) +
        extra +
        "<small>" +
        (["Activity", "Filters", "Search"].includes(v)
          ? ""
          : state.tasks.filter((t) => matches(t, v)).length || "") +
        "</small>",
      i,
      v === view ? "active" : "",
    );
  const p = state.projects.find((x) => x.id === view);
  const people = p?.partner
    ? '<span class="avatars">' +
      avatar(state.me.name, "me") +
      avatar(p.owner === state.me.id ? p.guest : p.creator, "partner") +
      "</span>"
    : "";
  const unread = state.notices.length;
  root.innerHTML = `<aside><div class="top">${brand}${btn("notices", L("Notifications") + (unread ? " · " + unread : ""), "bell", "only bell" + (unread ? " unread" : ""))}</div>
 ${btn("add", L("Add task"), "plus", "add")}
 <nav>${Object.entries(tabs)
   .map(([v, i]) => nav(v, label(L(v)), i))
   .join("")}</nav>
 <nav>${nav("Favorites", label(L("Favorites")), "star")}</nav>
 <header>${L("Projects")}${btn("new", L("New"), "plus", "only")}</header>
 <nav>${state.projects.map((x) => nav(x.id, x.name, "hash", x.partner ? icon("users") : "")).join("")}</nav>
 ${btn("account", esc(state.me.name), "circle-user-round", "account")}</aside>
 <main><header class="view-head"><div class="view-top">${btn("menu", L("Menu"), "menu", "only mobile")}<h1>${esc(p ? p.name : label(L(view)))}</h1>
 ${people}${p?.owner === state.me.id ? btn("editProject", p.partner ? L("Manage") : L("Share"), "users") : ""}</div><p class="view-meta"></p><div class="progress" hidden><i></i></div></header>
 ${view === "Search" ? '<input id="query" placeholder="' + L("Search tasks, notes and projects") + '"  type="search" value="' + esc(query) + '">' : ""}
 <button id="sync-status" data-a="sync" hidden></button>
 ${view === "Calendar" ? calendar(state.tasks, today()) : view === "Filters" ? filters(state) : ""}
 <button id="push-status" type="button" data-a="notify" hidden></button>
 ${p ? btn("section", L("Add section"), "list-plus", "inline") : ""}<article></article>${!["Search", "Completed", "Activity"].includes(view) ? btn("add", L("Add task"), "plus", "add") : ""}</main>`;
  showPushStatus();
  syncStatus();
  if ($("#query"))
    $("#query").oninput = (e) => {
      query = e.target.value;
      list();
    };
  list();
}
function syncStatus() {
  const banner = $("#sync-status");
  if (!banner) return;
  const { offline, pending, conflict } = offlineStatus();
  banner.hidden = !(offline || pending || conflict);
  banner.textContent = conflict
    ? tr("Konflikt prüfen", "Review conflict") + " · " + L(conflict)
    : (offline ? "Offline" : tr("Synchronisieren", "Sync")) +
      " · " +
      pending +
      " " +
      tr("ausstehend", "pending");
}
function list() {
  if (view === "Activity") {
    $("article").innerHTML = historyList(state);
    viewMeta();
    lucide.createIcons();
    return;
  }
  const sortable = view === "Inbox" || typeof view === "number";
  const items = state.tasks
    .filter((t) => matches(t, view))
    .sort(
      (a, b) =>
        a.done - b.done ||
        (sortable
          ? (a.pos ?? Number.MAX_SAFE_INTEGER) -
            (b.pos ?? Number.MAX_SAFE_INTEGER)
          : 0) ||
        (a.due || "z").localeCompare(b.due || "z") ||
        a.priority - b.priority,
    );
  if (view === "Filters" || view === "Search") {
    const count = $('[data-a="go:' + view + '"] small');
    if (count) count.textContent = items.length || "";
  }
  renderRows(items);
  nameRows($("article"));
  viewMeta(items);
  if (sortable && !offlineStatus().offline)
    installDrag($("article"), items, async (ids, moved, section) => {
      if (ids.some((id) => id < 0))
        return message(tr("Bitte zuerst synchronisieren", "Sync first"));
      // Discard any state request already in flight with the old order.
      revision++;
      const owner = state.me.id;
      const order = new Map(ids.map((id, i) => [id, i]));
      const task = state.tasks.find((row) => row.id === moved);
      // Requests run one after another, so the order sees the new section.
      let sectioned = null;
      if (section !== undefined && section !== task.section) {
        const { id, v, title, notes, p, due, alarm, priority, assigned } = task;
        const { repeat, zone, interval, fromDone, parent, labels } = task;
        sectioned = api("save", {
          ...{ id, v, title, notes, p, due, alarm, priority, assigned },
          ...{ repeat, zone, interval, fromDone, parent, labels, section },
        });
        // Subtasks follow their parent into the new section.
        const tree = new Set([moved]);
        for (let grown = true; grown;) {
          grown = false;
          for (const row of state.tasks)
            if (tree.has(row.parent) && !tree.has(row.id))
              grown = !!tree.add(row.id);
        }
        for (const row of state.tasks)
          if (tree.has(row.id)) row.section = section;
      }
      for (const row of state.tasks)
        if (order.has(row.id)) row.pos = order.get(row.id);
      // Queue the order before anything waits, so a poll cannot undo it.
      const saved = api("order", { ids, accountId: owner });
      void transition(
        () => {
          // A failed request may have signed the user out meanwhile.
          if (!state) return;
          list();
          focusGrip(moved);
        },
        { animate: true },
      );
      message(
        tr("Position ", "Position ") +
          (order.get(moved) + 1) +
          " / " +
          ids.length,
      );
      try {
        await sectioned;
        await saved;
        // Pull the versions the server bumped on the moved subtree.
        if (sectioned) await refresh();
      } catch (err) {
        await refresh(true);
        throw err;
      }
    });
  lucide.createIcons();
}
let lastRatio = null,
  growBar = false;
const toggling = new Set();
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
    const open = new Set(items.map((t) => t.id));
    progress = todayProgress(
      (state.history || []).filter((h) => !open.has(h.task)),
      items.length,
      today(),
    );
  }
  if (progress)
    text +=
      " · " +
      progress.done +
      " " +
      L("done") +
      ", " +
      progress.open +
      " " +
      L("open");
  else if (items && view !== "Completed")
    text += " · " + items.filter((t) => !t.done).length + " " + L("open");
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
function focusGrip(id) {
  document
    .querySelector('[data-task="' + Number(id) + '"] .grip')
    ?.focus({ preventScroll: true });
}
// Only refreshes after the user's own action animate; polling never does.
async function refresh(force = false, animate = false) {
  const id = ++revision,
    next = await api("state");
  if (id !== revision) return;
  if (
    force ||
    JSON.stringify(next) !== JSON.stringify(state) ||
    renderedOffline !== offlineStatus().offline ||
    lastDay !== today()
  ) {
    if (state && state.me.id !== next.me.id) resetAccount();
    lastDay = today();
    const focus = document.activeElement.id === "query";
    const grip = document.activeElement.closest(".grip")?.closest(".row")
      ?.dataset.task;
    const verifyPush =
      force ||
      state?.me.id !== next.me.id ||
      state?.pushEnabled !== next.pushEnabled;
    state = next;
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
        growBar = animate;
        render();
        growBar = false;
        if (focus) $("#query")?.focus();
        if (grip) focusGrip(grip);
      },
      { animate },
    );
    if (verifyPush) void checkPush();
  } else syncStatus();
}
function dialog(title, html, save, extra = "") {
  modal.innerHTML = `<form><header><h2>${title}</h2>${btn("close", L("Close"), "x", "only")}</header>${html}<footer>${extra}${save ? '<button class="primary">' + L("Save") + "</button>" : ""}</footer></form>`;
  modal.showModal();
  modal.scrollTop = 0;
  lucide.createIcons();
  modal.querySelector("form").onsubmit = async (e) => {
    e.preventDefault();
    if (!save) return;
    const submit = modal.querySelector(".primary");
    submit.disabled = true;
    try {
      await save(Object.fromEntries(new FormData(e.target)));
      if (modal.open) modal.close();
      await refresh();
    } finally {
      submit.disabled = false;
    }
  };
}
function project(p = {}) {
  dialog(
    p.id ? L("Project settings") : L("New project"),
    `<label>${L("Project name")}<input name="name" required maxlength="100" value="${esc(p.name)}" autofocus></label>
 ${p.importNotes ? '<details class="import-notes"><summary>' + tr("Todoist-Projektkommentare", "Todoist project comments") + "</summary><p>" + esc(p.importNotes) + "</p></details>" : ""}
 ${p.id ? "<label>" + L("Share with") + '<input name="guest" placeholder="' + L("Partner’s username") + '"  value="' + esc(p.guest) + '"></label><small>' + L("They can edit all tasks. Clear the username to revoke access.") + "</small>" : ""}`,
    async (data) => {
      if (
        data.guest !== p.guest &&
        p.id &&
        !confirm(
          data.guest
            ? L("Share all project tasks with ") + data.guest + "?"
            : L("Remove access?"),
        )
      )
        throw Error("No changes made");
      await api("project", { id: p.id, ...data });
    },
    p.id ? btn("removeProject:" + p.id, L("Delete"), "trash-2", "danger") : "",
  );
}
const opt = (n, s, v) =>
  `<option value="${esc(n)}" ${n === v ? "selected" : ""}>${esc(s)}</option>`;
function account() {
  dialog(
    esc(state.me.name),
    language() +
      appearance() +
      (native?.live
        ? '<label class="literal"><input id="live" type="checkbox" ' +
          (native.isLive() ? "checked" : "") +
          ">" +
          tr(
            "Live-Benachrichtigungen im Hintergrund",
            "Live background notifications",
          ) +
          "</label>"
        : "") +
      btn(
        "recovery",
        tr("Wiederherstellungscode", "Recovery code"),
        "key-round",
      ) +
      btn("notify", L("Enable reminders"), "bell") +
      btn(
        "todoist",
        tr("Aus Todoist importieren", "Import from Todoist"),
        "list-plus",
      ) +
      (state.me.id === 1
        ? btn("invite", L("Invite partner"), "user-plus")
        : "") +
      (native ? btn("server", L("Change server"), "server") : "") +
      btn("logout", L("Sign out"), "log-out"),
  );
}
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !modal.open && $("aside.open")) {
    $("aside").classList.remove("open");
    $('[data-a="menu"]').focus();
  }
});
document.onclick = async (e) => {
  if (
    $("aside.open") &&
    e.target.closest("main") &&
    matchMedia("(max-width: 46.25rem)").matches
  ) {
    $("aside").classList.remove("open");
    return;
  }
  const button = e.target.closest("[data-a]");
  if (!button) return;
  const [a, s, version] = button.dataset.a.split(":"),
    id = Number(s),
    t = state?.tasks.find((x) => x.id === id);
  switch (a) {
    case "sync": {
      const status = offlineStatus();
      if (status.conflict) {
        if (
          !confirm(
            tr(
              "Lokale Änderung und davon abhängige Änderungen verwerfen und Serverversion laden?",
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
        tr("Passwort zurücksetzen", "Reset password"),
        "<label>" +
          L("Username") +
          '<input name="name" required></label><label>' +
          tr("Wiederherstellungscode", "Recovery code") +
          '<input name="code" required autocomplete="off"></label><label>' +
          tr("Neues Passwort", "New password") +
          '<input type="password" name="password" required minlength="10" autocomplete="new-password"></label>',
        (d) => api("reset", d),
      );
      break;
    case "recovery": {
      const title = tr("Wiederherstellungscode", "Recovery code");
      dialog(
        title,
        "<p>" +
          tr(
            "Erstellt einen Einmalcode für ein Jahr. Der bisherige Code wird ungültig.",
            "Creates a one-use code valid for one year. This invalidates any previous code.",
          ) +
          "</p><label>" +
          L("Password") +
          '<input type="password" name="password" required autocomplete="current-password"></label>',
        null,
        '<button class="primary">' +
          tr("Code erstellen", "Create code") +
          "</button>",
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
          dialog(
            title,
            "<p>" +
              tr(
                "Speichere diesen Einmalcode in deinem Passwortmanager. Beim Zurücksetzen werden alle Geräte abgemeldet.",
                "Store this one-use code in your password manager. Resetting signs out every device.",
              ) +
              '</p><input readonly value="' +
              esc(code) +
              '">',
          );
          modal.querySelector("input").select();
        } finally {
          submit.disabled = false;
        }
      };
      break;
    }
    case "favorite":
      if (id < 0 || offlineStatus().offline)
        return message(tr("Bitte zuerst synchronisieren", "Sync first"));
      await api("favorite", { id, enabled: !t.starred });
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
      break;
    case "menu":
      $("aside").classList.add("open");
      $("aside .active")?.focus();
      break;
    case "go":
      await transition(
        () => {
          view = id || s;
          render();
        },
        { animate: true, type: "switch" },
      );
      $("#query")?.focus();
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
                L("Assigned by") +
                " " +
                esc(n.actor) +
                "</small>",
              "user",
            ),
          )
          .join("") || L("No new assignments"),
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
        '<input name="name" maxlength="80" required autofocus>',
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
      task({ section: state.sections[id].name, p: view });
      break;
    case "child":
      task({ p: t.p, parent: t.id, section: t.section });
      break;
    case "add":
      task();
      break;
    case "task":
      if (!t) return message(L("Task unavailable"));
      task(t);
      break;
    case "new":
      project();
      break;
    case "editProject":
      project(state.projects.find((x) => x.id === view));
      break;
    case "toggle": {
      // One request per task, even if the row was redrawn meanwhile.
      if (toggling.has(id)) return;
      toggling.add(id);
      // Completing fills the check at once; the list moves after the tick.
      const row = button.closest(".row"),
        tick =
          row &&
          !t?.done &&
          !matchMedia("(prefers-reduced-motion: reduce)").matches,
        started = Date.now();
      button.disabled = true;
      if (tick) row.classList.add("ticked");
      try {
        let result;
        try {
          result = await api("toggle", { id, v: t?.v });
        } catch (err) {
          row?.classList.remove("ticked");
          button.disabled = false;
          // The row may have been redrawn meanwhile; redraw it unticked.
          toggling.delete(id);
          if (state) list();
          throw err;
        }
        if (result.next) message(L("Next") + " · " + formatDate(result.next));
        if (modal.open) modal.close();
        if (tick)
          await new Promise((done) =>
            setTimeout(done, 300 - (Date.now() - started)),
          );
        await refresh(false, !!row);
      } finally {
        toggling.delete(id);
      }
      break;
    }
    case "delete":
    case "removeProject":
      if (
        !confirm(
          L(
            a === "delete"
              ? "Delete task permanently?"
              : "Delete project permanently?",
          ),
        )
      )
        return;
      await api(a === "removeProject" ? "deleteProject" : a, {
        id,
        v: a === "delete" ? Number(version) : undefined,
      });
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
      dialog(
        L("Invite partner"),
        "<p>" +
          L(
            "Share this one-use code privately. It expires in 24 hours. Once they register, share a project with their username.",
          ) +
          '</p><input readonly value="' +
          (await api("invite")).code +
          '">',
      );
      modal.querySelector("input").select();
      break;
    case "logout":
      if (offlineStatus().pending) {
        message(
          tr(
            "Bitte synchronisiere zuerst die offenen Änderungen.",
            "Sync pending changes before signing out.",
          ),
        );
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
};
refresh().catch((e) => {
  if (e.message !== "Sign in again") message(e.message);
});
// At most one periodic refresh at a time, so slow responses cannot pile up.
let polling = false;
setInterval(() => {
  // A poll would redraw a check that is still being ticked.
  if (!state || document.hidden || polling || toggling.size) return;
  polling = true;
  refresh()
    .catch(() => {
      if (state) message("Could not sync. Retrying…");
    })
    .finally(() => (polling = false));
}, 8000);
window.addEventListener("storage", (e) => {
  if (e.key === "pairlist:offline:1:active" && state) {
    resetAccount();
    location.reload();
  }
});
let focusTimer;
function onReturn() {
  if (native?.isLive && $("#live")) $("#live").checked = native.isLive();
  clearTimeout(focusTimer);
  if (!state || document.hidden) return;
  focusTimer = setTimeout(async () => {
    try {
      await refresh();
      await checkPush();
    } catch {
      if (state) message("Could not sync. Retrying…");
    }
  }, 200);
}
document.onvisibilitychange = onReturn;
window.addEventListener("focus", onReturn);
window.addEventListener("online", onReturn);

const repeats = {
  "": "None",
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
function lastDayLabel(due) {
  const name = new Date((due || today()) + "T12:00").toLocaleDateString(lang, {
    weekday: "long",
  });
  return (lang === "de" ? "Letzter " : "Last ") + name;
}
function repeatText(t) {
  if (!t.repeat) return "";
  const units =
    lang === "de"
      ? {
          daily: "Tage",
          weekly: "Wochen",
          monthly: "Monate",
          yearly: "Jahre",
          weekdays: "Werktage",
          last: "Monate",
        }
      : {
          daily: "days",
          weekly: "weeks",
          monthly: "months",
          yearly: "years",
          weekdays: "weekdays",
          last: "months",
        };
  const base =
    t.interval > 1
      ? (lang === "de" ? "Alle " : "Every ") +
        t.interval +
        " " +
        units[t.repeat]
      : t.repeat === "last"
        ? lastDayLabel(t.due)
        : L(repeats[t.repeat]);
  return base + (t.fromDone ? " · " + L("From completion") : "");
}
function renderRows(items) {
  const offline = offlineStatus().offline;
  const groups = new Map(),
    byId = new Map(items.map((t) => [t.id, t]));
  for (const t of items) {
    const parent = byId.has(t.parent) ? t.parent : 0;
    if (!groups.has(parent)) groups.set(parent, []);
    groups.get(parent).push(t);
  }
  function row(t) {
    const p = state.projects.find((x) => x.id === t.p);
    const owner =
      t.assigned === state.me.id
        ? L("Me")
        : p?.owner === t.assigned
          ? p.creator
          : p?.guest;
    const children = groups.get(t.id) || [];
    const date =
      t.due === today() ? L("Today") : t.due ? formatDate(t.due) : "";
    const reminder = t.alarm
      ? new Date(t.alarm).toLocaleString(lang, {
          dateStyle:
            local(new Date(t.alarm)).slice(0, 10) === t.due
              ? undefined
              : "short",
          timeStyle: "short",
        })
      : "";
    return `<section data-task="${t.id}" class="row pr${t.priority} ${t.done ? "done" : toggling.has(t.id) ? "ticked" : ""}">${(view === "Inbox" || typeof view === "number") && t.id > 0 && !offline ? '<button class="grip" aria-label="' + tr("Verschieben", "Reorder") + '">' + icon("grip-vertical") + "</button>" : ""}<button type="button" class="check" data-a="toggle:${t.id}" aria-label="${L(t.done ? "Reopen" : "Complete")}">${tick}</button>
 ${btn("favorite:" + t.id, tr("Favorit", "Favorite"), "star", "only favorite " + (t.starred ? "starred" : ""))}
 <button class="body" data-a="task:${t.id}"><span>${esc(t.title)}</span><small>
 ${t.priority < 4 ? '<b class="flag">P' + t.priority + "</b>" : ""}
 ${date ? '<em class="' + (t.due < today() ? "late" : "") + '">' + icon("calendar") + date + "</em>" : ""}
 ${reminder ? icon("bell") + reminder : ""}
 ${t.repeat ? icon("repeat") + repeatText(t) : ""}
  ${t.notes ? icon("align-left") : ""}
 ${view !== t.p && t.p ? " #" + esc(title(t.p)) + (t.section ? " /" + esc(t.section) : "") : ""}
 ${t.commentCount ? icon("message-circle") + t.commentCount : ""}${t.fileCount ? icon("paperclip") + t.fileCount : ""}
 ${esc(t.labels)}</small></button>${t.assigned ? (t.assigned === state.me.id ? avatar(state.me.name, "me", "small") : avatar(owner, "partner", "small")) : ""}</section>
 ${children.length ? '<div class="children">' + children.map(row).join("") + "</div>" : ""}`;
  }
  const roots = groups.get(0) || [];
  let html = "";
  if (typeof view === "number") {
    html = roots
      .filter((t) => !t.section)
      .map(row)
      .join("");
    state.sections.forEach((s, i) => {
      if (s.p !== view) return;
      html +=
        '<header class="section" data-section="' +
        esc(s.name) +
        '"><strong>' +
        esc(s.name) +
        "</strong>" +
        btn("addSection:" + i, L("Add task"), "plus", "only") +
        btn("removeSection:" + i, L("Delete"), "trash-2", "only") +
        "</header>" +
        roots
          .filter((t) => t.section === s.name)
          .map(row)
          .join("");
    });
  } else html = roots.map(row).join("");
  $("article").innerHTML =
    html.replace(/<small>\s*<\/small>/g, "") ||
    `<div class="empty">${seal}<h3>${L(view === "Search" ? "No matching tasks" : view === "Completed" ? "No completed tasks yet" : "All clear")}</h3></div>`;
}
function task(t = {}) {
  const p = t.p ?? (typeof view === "number" ? view : 0);
  const due =
    t.due ??
    (view === "Calendar"
      ? prefs.date
      : ["Today", "Upcoming"].includes(view)
        ? today()
        : "");
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const initialAlarm = t.alarm ? local(new Date(t.alarm)).slice(0, 16) : "";
  let parsed;
  // Only title and description are always visible. Every other field sits
  // behind a chip and opens on demand, so a quick task stays one line.
  const chip = (name, i, label) =>
    `<button type="button" class="chip" data-panel="${name}" aria-expanded="false" aria-controls="panel-${name}" aria-label="${label}">${icon(i)}<span></span></button>`;
  const flags = ["Urgent", "High", "Medium", "Normal"]
    .map(
      (s, i) =>
        `<label class="pr${i + 1}"><input type="radio" name="priority" value="${i + 1}" ${(t.priority || 4) === i + 1 ? "checked" : ""}>${icon("flag")}P${i + 1}<span>${L(s)}</span></label>`,
    )
    .join("");
  dialog(
    L(t.id ? "Edit task" : t.parent ? "Add subtask" : "New task"),
    `
 <input class="title" aria-label="${L("Task name")}" name="title" placeholder="${L("Tomorrow 8am Make tea")}" value="${esc(t.title)}" maxlength="300" required autofocus autocomplete="off">
 <textarea class="description" name="notes" rows="1" aria-label="${L("Notes")}" placeholder="${L("Description")}" maxlength="4000">${esc(t.notes)}</textarea>
 <div id="preview" hidden></div>
 <label class="literal" hidden><input type="checkbox" id="literal" ${t.id ? "checked" : ""}>${L("Use exact title")}</label>
 <div id="suggestions"></div>
 <div class="chips">
 ${chip("due", "calendar", L("Due date"))}
 ${chip("priority", "flag", L("Priority"))}
 ${chip("alarm", "alarm-clock", L("Remind at"))}
 ${t.done ? "" : chip("repeat", "repeat", L("Repeat"))}
 ${chip("assigned", "user", L("Assigned to"))}
 ${chip("more", "ellipsis", L("More"))}
 </div>
 <div class="panel" id="panel-due" hidden>
 <div class="quick">${[
   ["Today", 0],
   ["Tomorrow", 1],
   ["Next week", "week"],
   ["No date", ""],
 ]
   .map(([s, v]) => `<button type="button" data-due="${v}">${L(s)}</button>`)
   .join("")}</div>
 <input name="due" type="date" aria-label="${L("Due date")}" value="${due}">
 </div>
 <div class="panel flags" id="panel-priority" role="radiogroup" aria-label="${L("Priority")}" hidden>${flags}</div>
 <div class="panel" id="panel-alarm" hidden><input name="alarm" type="datetime-local" aria-label="${L("Remind at")}" value="${initialAlarm}"></div>
 <div class="panel repeat" id="panel-repeat" hidden>
 <select name="repeat" aria-label="${L("Repeat")}">${Object.entries(repeats)
   .map(([v, s]) => opt(v, L(s), t.repeat || ""))
   .join("")}</select>
 <label class="every">${L("Every")}<input type="number" min="1" max="365" name="interval" aria-label="${L("Interval")}" value="${t.interval || 1}"></label>
 <select name="basis" aria-label="${lang === "de" ? "Berechnungsgrundlage" : "Repeat from"}">${opt(0, L("From due date"), t.fromDone || 0) + opt(1, L("From completion"), t.fromDone || 0)}</select>
 </div>
 <div class="panel" id="panel-assigned" hidden><select name="assigned" aria-label="${L("Assigned to")}"></select></div>
 <div class="panel more" id="panel-more" hidden>
 <label>${L("Labels")}<input name="labels" maxlength="500" placeholder="@…" value="${esc(t.labels)}"></label>
 <label>${L("Parent task")}<select name="parent"></select></label>
 <small class="syntax">${lang === "de" ? "Im Titel: #Projekt · /Abschnitt · @Etikett · p1–p4 · morgen 8 Uhr" : "In the title: #project · /section · @label · p1–p4 · tomorrow 8am"}</small>
 </div>
 ${btn("notify", L("Enable reminders"), "bell", "inline")}
 ${t.id ? btn("child:" + t.id, L("Add subtask"), "list-plus", "inline") : ""}
 ${t.id > 0 ? '<section id="discussion"></section>' : ""}`,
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
          tr(
            "Aufgabe inklusive Kommentaren und Dateien verschieben und Sichtbarkeit ändern?",
            "Move the task, comments and files and change who can see them?",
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
      const labels = [
        ...new Set(
          d.labels
            .split(/[\s,]+/)
            .filter(Boolean)
            .map((s) => "@" + s.replace(/^@+/, "")),
        ),
      ].join(" ");
      await api("save", {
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
      });
      if (alarm && !native && window.Notification?.permission !== "granted")
        message(L("Enable reminders"));
    },
    `<div class="where">${icon("hash")}<select name="p" aria-label="${L("Project")}">${opt(0, L("Inbox"), p) + state.projects.map((x) => opt(x.id, x.name, p)).join("")}</select>
 <input name="section" list="sections" maxlength="80" aria-label="${L("Section")}" placeholder="/${L("Section")}" value="${esc(t.section)}"><datalist id="sections"></datalist></div>` +
      (t.id
        ? btn(
            "delete:" + t.id + ":" + t.v,
            L("Delete"),
            "trash-2",
            "danger only",
          )
        : ""),
  );
  if (t.id > 0) void discussion(t, state.me.id, api, refresh, native);
  const form = modal.querySelector("form"),
    f = form.elements;
  form.classList.add("compose");
  const chips = Object.fromEntries(
    [...form.querySelectorAll("[data-panel]")].map((el) => [
      el.dataset.panel,
      el,
    ]),
  );
  function toggle(name, open) {
    for (const [key, el] of Object.entries(chips)) {
      const show = key === name && (open ?? el.ariaExpanded !== "true");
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
  for (const el of form.querySelectorAll("[data-due]"))
    el.onclick = () => {
      const day = new Date(),
        v = el.dataset.due;
      if (v === "week")
        day.setDate(day.getDate() + ((8 - day.getDay()) % 7 || 7));
      else day.setDate(day.getDate() + +v);
      f.due.value = v === "" ? "" : local(day).slice(0, 10);
      if (!f.due.value) f.repeat.value = "";
      update();
      toggle("due", false);
      f.title.focus();
    };
  form.querySelector(".flags").onchange = () => {
    update();
    toggle("priority", false);
    f.title.focus();
  };
  function members() {
    const project = state.projects.find((x) => x.id === +f.p.value);
    const chosen = f.assigned.options.length
      ? Number(f.assigned.value)
      : t.assigned;
    f.assigned.innerHTML = project?.partner
      ? opt(0, L("Both"), chosen) +
        opt(project.owner, project.creator, chosen) +
        opt(project.partner, project.guest, chosen)
      : opt(0, L("Me"), 0);
    const excluded = new Set(t.id ? [t.id] : []);
    for (let size = -1; size !== excluded.size;) {
      size = excluded.size;
      for (const x of state.tasks)
        if (excluded.has(x.parent)) excluded.add(x.id);
    }
    f.parent.innerHTML =
      opt(0, L("None"), t.parent || 0) +
      state.tasks
        .filter(
          (x) =>
            x.p === +f.p.value &&
            !excluded.has(x.id) &&
            (!x.done || x.id === t.parent),
        )
        .map((x) => opt(x.id, x.title, t.parent))
        .join("");
    $("#sections").innerHTML = state.sections
      .filter((x) => x.p === +f.p.value)
      .map((x) => opt(x.name, x.name))
      .join("");
    f.section.disabled = f.section.hidden = !project;
    chips.assigned.hidden = !project?.partner;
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
    due,
    alarm: initialAlarm,
  };
  let previous = {};
  function preview() {
    const raw = f.title.value;
    const candidate = parseTask(
      raw,
      state.projects,
      new Date(),
      state.sections,
      defaults.p,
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
      for (const key of [
        "priority",
        "section",
        "labels",
        "repeat",
        "due",
        "alarm",
      ])
        if (parsed[key]) values[key] = parsed[key];
      if (parsed.repeat) {
        values.interval = parsed.interval;
        values.basis = +parsed.fromDone;
      }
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
    box.hidden = !(parsed && detected);
    box.innerHTML = box.hidden
      ? ""
      : parsed.invalid
        ? `<span class="late">${L("Check date, time or interval")}</span>`
        : `${L("Title")}: <strong>${esc(parsed.title)}</strong>`;
    const tag = /(?:^|\s)([#/@])([^#/@]*)$/.exec(raw);
    const options =
      tag?.[1] === "#"
        ? state.projects.map((x) => x.name)
        : tag?.[1] === "/"
          ? state.sections.filter((x) => x.p === +f.p.value).map((x) => x.name)
          : [
              ...new Set(
                state.tasks.flatMap((x) =>
                  x.labels.split(" ").map((y) => y.slice(1)),
                ),
              ),
            ];
    const suggestions = $("#suggestions");
    suggestions.replaceChildren();
    if (tag && parsed)
      for (const name of options
        .filter(
          (x) =>
            x &&
            x.toLowerCase().startsWith(tag[2].toLowerCase()) &&
            x !== tag[2],
        )
        .slice(0, 5)) {
        const el = document.createElement("button");
        el.type = "button";
        el.textContent = tag[1] + name;
        el.onclick = () => {
          f.title.value = raw.slice(0, raw.length - tag[2].length) + name + " ";
          preview();
          f.title.focus();
        };
        suggestions.append(el);
      }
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
  }
  function update() {
    f.repeat.querySelector('[value="last"]').textContent = lastDayLabel(
      f.due.value,
    );
    const repeating = !!f.repeat.value;
    f.basis.hidden = f.interval.parentElement.hidden = !repeating;
    f.interval.disabled = !repeating;
    const due = f.due.value,
      alarm = f.alarm.value,
      priority = +f.priority.value || 4;
    show("due", due && shortDate(due), L("Date"));
    chips.due.classList.toggle("late", !!due && due < today());
    show("priority", priority < 4 && "P" + priority, L("Priority"));
    for (let i = 1; i < 5; i++)
      chips.priority.classList.toggle("pr" + i, i === priority);
    show(
      "alarm",
      alarm &&
        (alarm.slice(0, 10) === due
          ? ""
          : shortDate(alarm.slice(0, 10)) + " ") + alarm.slice(11, 16),
      L("Reminder"),
    );
    show(
      "repeat",
      repeating &&
        repeatText({
          repeat: f.repeat.value,
          interval: +f.interval.value || 1,
          fromDone: +f.basis.value,
          due,
        }),
      L("Repeat"),
    );
    show(
      "assigned",
      +f.assigned.value && f.assigned.selectedOptions[0]?.textContent,
      L("Assign"),
    );
    show("more", f.labels.value.trim(), "");
    chips.more.classList.toggle(
      "set",
      !!(f.labels.value.trim() || +f.parent.value),
    );
    form.querySelector('[data-a="notify"]').hidden = !(
      alarm &&
      (native || window.Notification?.permission !== "granted")
    );
    for (const el of form.querySelectorAll("[data-due='']")) el.hidden = !due;
  }
  f.title.oninput = preview;
  $("#literal").onchange = preview;
  f.repeat.onchange = () => {
    if (f.repeat.value && !f.due.value) f.due.value = today();
    update();
  };
  f.alarm.onchange = () => {
    if (!f.due.value && f.alarm.value) f.due.value = f.alarm.value.slice(0, 10);
    update();
  };
  f.due.onchange = update;
  f.interval.oninput = f.basis.onchange = f.assigned.onchange = update;
  f.labels.oninput = update;
  f.parent.onchange = () => {
    parentChanged();
    update();
  };
  update();
}
