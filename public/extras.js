import { lang, L, plural } from "./language.js";
export const esc = (v) =>
  String(v ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
export const avatar = (name, who, size = "") =>
  `<span class="avatar ${who} ${size}" role="img" title="${esc(name)}" aria-label="${esc(name)}">${esc([...(name || "?")][0])}</span>`;

export const day = (d) =>
  [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
export const prefs = {
  date: day(new Date()),
  priority: "",
  person: "",
  tag: "",
  scope: "",
  due: "",
};
export function filterTask(t, user, today) {
  return (
    (!prefs.priority || t.priority === +prefs.priority) &&
    (!prefs.person ||
      (prefs.person === "me"
        ? t.assigned === user
        : prefs.person === "other"
          ? t.assigned && t.assigned !== user
          : !t.assigned)) &&
    (!prefs.tag || t.labels.split(" ").includes(prefs.tag)) &&
    (!prefs.scope || t.p === +prefs.scope) &&
    (!prefs.due || (prefs.due === "late" ? t.due && t.due < today : !t.due))
  );
}
/** @param {Record<string, string>} [values] */
function options(key, items, values = prefs, name = "filter") {
  return (
    '<select aria-label="' +
    esc(items[0][1]) +
    '" data-' +
    name +
    '="' +
    key +
    (values[key] && name === "report" ? '" class="set' : "") +
    '">' +
    items
      .map(
        ([v, s]) =>
          '<option value="' +
          esc(v) +
          '" ' +
          (values[key] === v ? "selected" : "") +
          ">" +
          esc(s) +
          "</option>",
      )
      .join("") +
    "</select>"
  );
}
// Whether any filter narrows the list.
export const filtering = () =>
  ["scope", "priority", "person", "tag", "due"].some((k) => prefs[k]);
export function filters(state) {
  const labels = [
    ...new Set(state.tasks.flatMap((t) => t.labels.split(" ")).filter(Boolean)),
  ].sort();
  return (
    '<div class="filters">' +
    options("scope", [
      ["", L("All projects")],
      ["0", L("Inbox")],
      ...state.projects.map((p) => [String(p.id), p.name]),
    ]) +
    options("priority", [
      ["", L("Any priority")],
      ...["1", "2", "3", "4"].map((x) => [x, "p" + x]),
    ]) +
    options("person", [
      ["", L("Anyone")],
      ["me", L("Assigned to me")],
      ["other", L("Assigned to others")],
      ["none", L("Unassigned")],
    ]) +
    options("tag", [["", L("All labels")], ...labels.map((x) => [x, x])]) +
    options("due", [
      ["", L("due filter|Any date")],
      ["late", L("Overdue")],
      ["none", L("due filter|No date")],
    ]) +
    // Reset only shows while a filter is set.
    `<button type="button" data-a="clearFilters" ${filtering() ? "" : "hidden"}>${L("Reset")}</button></div>`
  );
}
export function calendar(tasks, today) {
  const d = new Date(prefs.date + "T12:00");
  const first = new Date(d.getFullYear(), d.getMonth(), 1, 12);
  const start = 1 - ((first.getDay() + 6) % 7);
  const counts = new Map();
  for (const task of tasks)
    if (!task.done && task.due)
      counts.set(task.due, (counts.get(task.due) || 0) + 1);
  const caption = d.toLocaleDateString(lang, {
    month: "long",
    year: "numeric",
  });
  const days = Array.from({ length: 42 }, (_, i) => {
    const date = new Date(d.getFullYear(), d.getMonth(), start + i, 12);
    const key = day(date),
      n = counts.get(key) || 0;
    const selected = key === prefs.date;
    return (
      '<button data-a="date:' +
      key +
      '" class="' +
      [
        date.getMonth() !== d.getMonth() ? "outside" : "",
        key === today ? "now" : "",
        selected ? "picked" : "",
      ].join(" ") +
      '" aria-pressed="' +
      selected +
      (key === today ? '" aria-current="date' : "") +
      '" aria-label="' +
      date.toLocaleDateString(lang, { dateStyle: "full" }) +
      (n ? ", " + plural(n, "{n} task", "{n} tasks") : "") +
      '">' +
      date.getDate() +
      (n ? "<i></i>" : "") +
      "</button>"
    );
  }).join("");
  return `<section class="calendar"><header><strong>${caption}</strong><button data-a="date:${today}">${L("Today")}</button><button data-a="month:-1" aria-label="${L("Previous")}">‹</button><button data-a="month:1" aria-label="${L("month|Next")}">›</button></header><div>${L(
    "Mo Tu We Th Fr Sa Su",
  )
    .split(" ")
    .map((x) => "<small>" + x + "</small>")
    .join(
      "",
    )}${days}</div></section><h2>${d.toLocaleDateString(lang, { weekday: "long", day: "numeric", month: "long" })}</h2>`;
}
// The sentence around the task name, and the icon on the avatar.
const events = {
  create: ["You created {task}", "{actor} created {task}", "plus"],
  edit: ["You edited {task}", "{actor} edited {task}", "pencil"],
  complete: ["You completed {task}", "{actor} completed {task}", "check"],
  repeat: ["You completed {task}", "{actor} completed {task}", "repeat"],
  delete: ["You deleted {task}", "{actor} deleted {task}", "trash-2"],
  reopen: ["You reopened {task}", "{actor} reopened {task}", "circle"],
  comment: [
    "You commented on {task}",
    "{actor} commented on {task}",
    "message-circle",
  ],
  upload: [
    "You attached a file to {task}",
    "{actor} attached a file to {task}",
    "paperclip",
  ],
  removeFile: [
    "You removed a file from {task}",
    "{actor} removed a file from {task}",
    "paperclip",
  ],
  removeComment: [
    "You removed a comment on {task}",
    "{actor} removed a comment on {task}",
    "message-circle",
  ],
};
// What the report can be narrowed down to, with the events behind each choice.
/** @type {Record<string, [actions: string[], name: string]>} */
const kinds = {
  done: [["complete", "repeat"], "Completed tasks"],
  create: [["create"], "Created tasks"],
  edit: [["edit"], "Edited tasks"],
  reopen: [["reopen"], "Reopened tasks"],
  delete: [["delete"], "Deleted tasks"],
  talk: [
    ["comment", "upload", "removeFile", "removeComment"],
    "Comments and files",
  ],
};
// The report starts with the completed tasks of everyone.
export const reportPrefs = { p: "", who: "", kind: "done", days: "" };
// The same filters for the server and for the events already on the device.
export function reportQuery({ p, who, kind, days }) {
  const since = new Date();
  since.setHours(0, 0, 0, 0);
  since.setDate(since.getDate() - days + 1);
  return {
    ...(p !== "" && { p: +p }),
    ...(who !== "" && { who: +who }),
    ...(kind && { actions: kinds[kind][0] }),
    ...(days && { since: +since }),
  };
}
export const inReport = (h, { p, who, actions, since }) =>
  (p === undefined || h.p === p) &&
  (who === undefined || h.u === who) &&
  (!actions || actions.includes(h.action)) &&
  (!since || h.created >= since);
// The owner first, then the members, each as { id, name }. A state saved
// before projects had members knows the one partner only.
export function projectPeople(p) {
  if (!p) return [];
  const members =
    p.members ?? (p.partner ? [{ id: p.partner, name: p.guest }] : []);
  return [{ id: p.owner, name: p.creator }, ...members];
}
export const isShared = (p) => projectPeople(p).length > 1;
// The people from the user's projects to offer for the name being typed in a
// comma-separated list: not the user, not a name already in the list.
// Names starting with what is typed come first.
/** @type {(projects: Project[], me: number, typed: string) => string[]} */
export function memberSuggestions(projects, me, typed) {
  const parts = typed.split(","),
    query = parts.pop().trim().toLowerCase(),
    listed = new Set(parts.map((x) => x.trim().toLowerCase()));
  const known = new Map(
    projects
      .flatMap(projectPeople)
      .filter((x) => x.id !== me && x.name)
      .map((x) => [x.name.toLowerCase(), x.name]),
  );
  return [...known]
    .filter(([key]) => !listed.has(key) && key !== query && key.includes(query))
    .sort(
      ([a], [b]) =>
        +!a.startsWith(query) - +!b.startsWith(query) || a.localeCompare(b),
    )
    .map(([, name]) => name);
}
// The list with the name being typed replaced by `name`.
/** @type {(typed: string, name: string) => string} */
export const pickMember = (typed, name) =>
  [
    ...typed
      .split(",")
      .slice(0, -1)
      .map((x) => x.trim())
      .filter(Boolean),
    name,
  ].join(", ");
export function reportFilters(state) {
  const people = new Map();
  for (const x of state.projects)
    if (isShared(x))
      for (const { id, name } of projectPeople(x)) people.set(id, name);
  people.delete(state.me.id);
  const pick = (key, items) => options(key, items, reportPrefs, "report");
  return (
    '<div class="filters">' +
    pick("p", [
      ["", L("All projects")],
      ["0", L("Inbox")],
      ...state.projects.map((x) => [String(x.id), x.name]),
    ]) +
    (people.size
      ? pick("who", [
          ["", L("person filter|Everyone")],
          [String(state.me.id), L("Me")],
          ...[...people].map(([id, name]) => [String(id), name]),
        ])
      : "") +
    pick("kind", [
      ["", L("All activity")],
      ...Object.entries(kinds).map(([key, [, name]]) => [key, L(name)]),
    ]) +
    pick("days", [
      ["", L("Any date")],
      ["1", L("Today")],
      ["7", L("Last 7 days")],
      ["30", L("Last 30 days")],
    ]) +
    "</div>"
  );
}
const stamp = (ms) =>
  new Date(ms).toLocaleString(lang, {
    dateStyle: "medium",
    timeStyle: "short",
  });
const dayHeading = (ms) => {
  const date = new Date(ms),
    yesterday = new Date();
  yesterday.setDate(yesterday.getDate() - 1);
  const key = day(date),
    near =
      key === day(new Date())
        ? L("Today")
        : key === day(yesterday)
          ? L("Yesterday")
          : "";
  return [
    date.toLocaleDateString(lang, {
      day: "numeric",
      month: "short",
      ...(date.getFullYear() !== new Date().getFullYear() && {
        year: "numeric",
      }),
    }),
    near,
    date.toLocaleDateString(lang, { weekday: "long" }),
  ]
    .filter(Boolean)
    .join(" · ");
};
// The events grouped by day. With `more` the last day may go on, so it shows
// no number yet.
export function historyList(items, state, more) {
  const days = new Map();
  for (const h of items) {
    const key = day(new Date(h.created));
    if (!days.has(key)) days.set(key, []);
    days.get(key).push(h);
  }
  const event = (h) => {
    const current = state.tasks.some((t) => t.id === h.task),
      project = state.projects.find((p) => p.id === h.p),
      own = h.u === state.me.id,
      [mine, theirs, icon] = events[h.action];
    return `<button type="button" class="event" ${current ? `data-a="task:${h.task}"` : "disabled"}>
 <span class="actor ${h.action}">${avatar(h.actor, own ? "me" : "partner")}<i data-lucide="${icon}"></i></span>
 <span class="what">${L(own ? mine : theirs, { actor: esc(h.actor), task: `<strong>${esc(h.title)}</strong>` })}</span>
 <small><span>${esc(project?.name || L("Inbox"))}</span><time>${new Date(h.created).toLocaleTimeString(lang, { timeStyle: "short" })}</time></small></button>`;
  };
  return [...days.values()]
    .map(
      (list, i) =>
        `<section class="report-day"><h2>${dayHeading(list[0].created)}${more && i === days.size - 1 ? "" : `<small>${list.length}</small>`}</h2>${list.map(event).join("")}</section>`,
    )
    .join("");
}
// The ids match the data-palette rules in themes.css.
const themes = [
  ["lemon", "Lemon"],
  ["lime", "Lime"],
  ["neon", "Neon"],
  ["amethyst", "Amethyst"],
  ["brass", "Brass"],
  ["lagoon", "Lagoon"],
  ["coral", "Coral"],
];
export function themePicker() {
  const current = document.documentElement.dataset.palette;
  return (
    '<fieldset class="themes"><legend>' +
    L("Theme") +
    "</legend>" +
    themes
      .map(
        ([id, name]) =>
          '<label data-palette="' +
          id +
          '"><input type="radio" name="palette" value="' +
          id +
          '" ' +
          (current === id ? "checked" : "") +
          '><span aria-hidden="true">Aa</span>' +
          name +
          "</label>",
      )
      .join("") +
    "</fieldset>"
  );
}
export function appearance() {
  const mode = localStorage.getItem("appearance") || "system";
  return (
    "<label>" +
    L("Appearance") +
    '<select id="appearance">' +
    [
      ["system", L("System")],
      ["light", L("Light")],
      ["dark", L("Dark")],
    ]
      .map(
        ([key, title]) =>
          '<option value="' +
          key +
          '" ' +
          (mode === key ? "selected" : "") +
          ">" +
          title +
          "</option>",
      )
      .join("") +
    "</select></label>"
  );
}
const dragCleanup = new WeakMap();

// Short vibration pulse while dragging. Only Android browsers vibrate; elsewhere this does nothing.
const buzz = (ms) => navigator.vibrate?.(ms);

// Moving tasks. A list is a flat row of entries
// { task, section, depth, hidden }: tasks, and section headers with no task.
// `hidden` marks the subtasks of a folded task, they have no row on screen.
const DEEPEST = 4;
// Projects move the same way, between fewer levels.
const PROJECT_DEEPEST = 3;

// The projects in the order of the sidebar, each one right before the projects
// below it, with their depth. `hidden` ones are inside a folded project.
export function projectTree(projects, folded = new Set()) {
  const below = (parent, depth, hidden) =>
    projects
      .filter((p) => (p.parent || 0) === parent)
      .flatMap((p) => [
        { p, depth, hidden },
        ...below(p.id, depth + 1, hidden || folded.has(p.id)),
      ]);
  return below(0, 0, false);
}
const levels = (tree) =>
  Math.max(...tree.map((x) => x.depth)) - tree[0].depth + 1;
// Which projects can take in the project `id`: not itself, none of those below
// it, and none so deep that the last level would be exceeded.
export function parentChoices(projects, id) {
  const all = projectTree(projects),
    at = all.findIndex((x) => x.p.id === id);
  let end = at + 1;
  while (at >= 0 && all[end]?.depth > all[at].depth) end++;
  const own = at < 0 ? [] : all.slice(at, end),
    height = own.length ? levels(own) : 1;
  return all.filter(
    (x) => !own.includes(x) && x.depth + height <= PROJECT_DEEPEST,
  );
}

// Between which depths a task can land at `index`. It can go one level below
// the task above, and must not cut the task below off from its parent.
export function depths(entries, index, deepest = DEEPEST) {
  const above = entries[index - 1];
  if (!above?.task) return [0, 0];
  const least = entries[index]?.task ? entries[index].depth : 0;
  return [least, Math.max(least, Math.min(above.depth + 1, deepest))];
}

// Where a task lands at `index` and `depth`: its section, its parent and the
// new order there. `entries` is the list without the task and its subtasks.
export function planDrop(entries, task, index, depth) {
  const above = entries.slice(0, index);
  const header = above.findLastIndex((x) => !x.task);
  const section = above[header]?.section ?? "";
  const parent =
    (depth &&
      above.slice(header + 1).findLast((x) => x.depth < depth)?.task.id) ||
    0;
  const siblings = (list) =>
    list
      .filter((x) => x.task?.parent === parent && x.task.section === section)
      .map((x) => x.task.id);
  return {
    id: task.id,
    ids: [...siblings(above), task.id, ...siblings(entries.slice(index))],
    section,
    parent,
  };
}

// A finger has to rest on a task before it moves, a mouse has to pull it.
// 250 ms without moving 5 px, or 10 px.
const HOLD = 250;
const SLOP = { touch: 5, mouse: 10 };

let dragActive = null;
// True while a row is held, so polling can leave the list alone.
export const isDragging = () => dragActive !== null;

// `projects` says that the container lists projects instead of tasks.
// `aim(x, y, task)` looks outside the list: undefined lets the list follow
// the pointer, { el, drop } is a place to drop the task on, and {} is no place
// at all, where letting go puts the task back.
export function installDrag(
  container,
  entries,
  save,
  projects = false,
  /** @type {(x: number, y: number, task: Task) => { el?: Element, drop?: Function } | undefined} */
  aim = () => undefined,
) {
  dragCleanup.get(container)?.();
  dragCleanup.set(container, () => clear());
  const reduced = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
  let drag, frame;
  // The sidebar scrolls by itself, everything else with the page.
  const sidebar = container.closest("aside");

  const middle = (el) => {
    const { top, height } = el.getBoundingClientRect();
    return top + height / 2;
  };

  // The finger rests or the mouse pulls: lift a copy of the row. The row
  // itself gives way to a slot, which shows where the task lands.
  function start() {
    const { row, at, pointerId } = drag;
    if (!row.isConnected) return clear();
    const source = entries[at];
    let end = at + 1;
    while (entries[end]?.task && entries[end].depth > source.depth) end++;
    // Tasks sit in one list per section, projects right in the container.
    const els = [
      ...(projects
        ? container.children
        : container.querySelectorAll(".row, header.section")),
    ];
    const listed = entries.map((x) => ({
      ...x,
      el: x.hidden ? null : els.shift(),
    }));
    const tree = listed.slice(at, end);
    // Completed tasks stay where they are and are no place to land next to.
    const rest = listed.filter((x, i) => (i < at || i >= end) && !x.task?.done);
    const box = row.getBoundingClientRect();

    const card = row.cloneNode(true);
    card.classList.add("drag-card");
    card.inert = true;
    delete card.dataset.task;
    delete card.dataset.project;
    delete card.dataset.depth;
    card.style.viewTransitionName = "none";
    card.style.left = box.left + "px";
    card.style.top = box.top + "px";
    card.style.width = box.width + "px";
    (projects ? container : document.body).append(card);

    const slot = document.createElement("div");
    slot.className = "drag-slot";
    slot.style.height = box.height + "px";
    slot.dataset.depth = source.depth;
    row.before(slot);
    for (const { el } of tree) el?.classList.add("drag-away");

    const shown = rest.filter((x) => x.el);
    const spot = listed
      .slice(0, at)
      .filter((x) => x.el && !x.task?.done).length;
    Object.assign(drag, { source, rest, shown, spot, box, card, slot, tree });
    // A project cannot push the ones below it past the last level.
    if (projects) drag.deepest = PROJECT_DEEPEST + 1 - levels(tree);
    drag.from = spot;
    drag.depth = source.depth;
    dragActive = drag;
    document.documentElement.classList.add("moving");
    container.setPointerCapture?.(pointerId);
    buzz(12);
    retarget();
    follow();
    frame = requestAnimationFrame(autoscroll);
  }

  // Over a place outside the list a narrow copy hangs beside the pointer,
  // so the place stays in sight.
  function follow() {
    const { card, box, x, y, startX, startY } = drag;
    card.style.translate = drag.aim?.el
      ? x - box.left + 16 + "px " + (y - box.top + 8) + "px"
      : x - startX + "px " + (y - startY) + "px";
  }

  // The slot passes a neighbour once the pointer crosses its middle.
  // Sideways, every indent of travel is one level.
  function retarget() {
    const { source, shown, slot, x, y, startX } = drag;
    const target = aim(x, y, source.task);
    if (target?.el !== drag.aim?.el) {
      drag.aim?.el?.classList.remove("drop-target");
      target?.el?.classList.add("drop-target");
      drag.card.classList.toggle("aiming", !!target?.el);
      if (target?.el) buzz(8);
    }
    drag.aim = target;
    // Outside the list the task keeps its old place there.
    if (target) {
      if (drag.spot === drag.from && drag.depth === source.depth) return;
      drag.tree[0].el.before(slot);
      slot.dataset.depth = source.depth;
      Object.assign(drag, { spot: drag.from, depth: source.depth });
      return;
    }
    let spot = drag.spot;
    while (spot > 0 && y < middle(shown[spot - 1].el)) spot--;
    while (spot < shown.length && y > middle(shown[spot].el)) spot++;
    const indent =
      1.625 * parseFloat(getComputedStyle(document.documentElement).fontSize);
    const wanted = source.depth + Math.round((x - startX) / indent);
    const [least, most] = depths(shown, spot, drag.deepest);
    // No place here for a project with that many levels below it.
    if (least > drag.deepest) return;
    const depth = Math.min(most, Math.max(least, wanted));
    if (spot === drag.spot && depth === drag.depth) return;
    if (spot !== drag.spot) {
      if (shown[spot]) shown[spot].el.before(slot);
      else if (shown.length) shown.at(-1).el.after(slot);
      else container.append(slot);
    }
    slot.dataset.depth = depth;
    // A tick each time the slot moves, like a detent under the finger.
    buzz(8);
    Object.assign(drag, { spot, depth });
  }

  function autoscroll() {
    if (!drag.slot.isConnected) return clear();
    const bar = document.querySelector(".tabbar");
    // A task held over the sidebar scrolls the sidebar.
    const side = sidebar || (drag.aim && document.querySelector("aside"));
    // The foot with the account covers the end of the sidebar.
    const end = side?.querySelector(".foot") || bar;
    const bottom = end?.offsetHeight
      ? end.getBoundingClientRect().top
      : document.documentElement.clientHeight;
    const edge = Math.min(64, bottom / 4);
    const distance = Math.min(drag.y, bottom - drag.y);
    if (distance < edge) {
      const speed = Math.min(20, Math.ceil((edge - distance) / 3));
      const scroller = side || document.scrollingElement;
      const before = scroller.scrollTop;
      scroller.scrollBy({
        top: drag.y < bottom / 2 ? -speed : speed,
        behavior: "instant",
      });
      if (scroller.scrollTop !== before) {
        retarget();
        follow();
      }
    }
    frame = requestAnimationFrame(autoscroll);
  }

  function clear() {
    if (!drag) return;
    const { card, slot, tree, timer, listeners, aim: target } = drag;
    // A late cleanup must not end a drag that started in another list since.
    if (dragActive === drag) dragActive = null;
    drag = null;
    clearTimeout(timer);
    cancelAnimationFrame(frame);
    listeners.abort();
    if (!card) return;
    card.remove();
    slot.remove();
    for (const { el } of tree) el?.classList.remove("drag-away");
    target?.el?.classList.remove("drop-target");
    document.documentElement.classList.remove("moving");
  }

  // The copy glides into the slot, then done(). Without motion at once.
  function settle(done) {
    const held = drag;
    const { card, slot, box } = held;
    const to = slot.getBoundingClientRect();
    held.settling = true;
    cancelAnimationFrame(frame);
    card.classList.add("settling");
    card.style.translate =
      to.left - box.left + "px " + (to.top - box.top) + "px";
    setTimeout(() => drag === held && done(), reduced() ? 0 : 200);
  }

  // Cancel: the slot goes back to where the row came from.
  function back() {
    drag.tree[0].el.before(drag.slot);
    drag.slot.dataset.depth = drag.source.depth;
    settle(clear);
  }

  function drop() {
    const { source, rest, shown, spot, depth, from, aim: target } = drag;
    if (target?.drop) {
      buzz(20);
      clear();
      return target.drop();
    }
    if (spot === from && depth === source.depth) return back();
    const index = shown[spot] ? rest.indexOf(shown[spot]) : rest.length;
    const plan = planDrop(rest, source.task, index, depth);
    settle(() => {
      buzz(20);
      clear();
      save(plan);
    });
  }

  function move(e) {
    if (drag.pointerId !== e.pointerId || drag.settling) return;
    drag.x = e.clientX;
    drag.y = e.clientY;
    if (drag.card) {
      retarget();
      return follow();
    }
    const far = Math.hypot(drag.x - drag.startX, drag.y - drag.startY);
    // A finger that moves before the time is up scrolls the page.
    if (drag.timer && far > SLOP.touch) clear();
    else if (!drag.timer && far > SLOP.mouse) start();
  }

  function up(e) {
    if (drag.pointerId !== e.pointerId || drag.settling) return;
    if (!drag.card) return clear();
    move(e);
    // The click that follows would open the task.
    const swallow = (click) => {
      click.preventDefault();
      click.stopPropagation();
    };
    document.addEventListener("click", swallow, true);
    setTimeout(() => document.removeEventListener("click", swallow, true), 50);
    drop();
  }

  const cancel = () => {
    if (!drag.card) clear();
    else if (!drag.settling) back();
  };

  container.onpointerdown = (e) => {
    if (drag || e.button !== 0 || !e.isPrimary) return;
    const row = e.target.closest(projects ? "[data-project]" : ".row");
    const id = +(projects ? row?.dataset.project : row?.dataset.task);
    const at = entries.findIndex((x) => x.task?.id === id);
    if (at < 0 || entries[at].task.done) return;
    const listeners = new AbortController();
    const { signal } = listeners;
    drag = {
      row,
      at,
      listeners,
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      x: e.clientX,
      y: e.clientY,
      timer: e.pointerType === "mouse" ? 0 : setTimeout(start, HOLD),
    };
    document.addEventListener("pointermove", move, { signal });
    document.addEventListener("pointerup", up, { signal });
    document.addEventListener(
      "pointercancel",
      (e) => e.pointerId === drag.pointerId && cancel(),
      { signal },
    );
    document.addEventListener(
      "keydown",
      (e) => {
        if (e.key !== "Escape" || !drag.card) return;
        e.preventDefault();
        cancel();
      },
      { signal },
    );
  };
  // Only a held task keeps the page from scrolling. Setting touch-action on
  // the rows instead would stop every swipe over the list.
  container.ontouchmove = (e) => drag?.card && e.preventDefault();
  container.ondragstart = (e) => drag && e.preventDefault();
}
// The images of a paste. Text in the clipboard goes first: office programs add
// a picture of what was copied.
export function pastedImages(e) {
  if (e.clipboardData.types.includes("text/plain")) return [];
  const images = [...e.clipboardData.files].filter((file) =>
    file.type.startsWith("image/"),
  );
  if (images.length) e.preventDefault();
  return images.map((file, i) => {
    // Browsers call every copied picture image.png.
    if (!/^image\.\w+$/.test(file.name)) return file;
    const now = new Date(),
      time = [now.getHours(), now.getMinutes(), now.getSeconds()]
        .map((n) => String(n).padStart(2, "0"))
        .join("-");
    return new File(
      [file],
      `${L("Image")} ${day(now)} ${time}${i ? " " + (i + 1) : ""}.${file.name.slice(6)}`,
      { type: file.type },
    );
  });
}
export function checkSize(file) {
  if (!file.size || file.size > 5242880)
    throw Error(L("Empty file or larger than 5 MiB"));
}
export async function attach(api, id, file) {
  checkSize(file);
  const reader = new FileReader();
  const data = await new Promise((resolve, reject) => {
    reader.onload = () =>
      resolve(/** @type {string} */ (reader.result).split(",")[1]);
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
  await api("upload", { id, data, name: file.name });
}
export async function discussion(t, me, api, refresh, native) {
  const area = document.querySelector("#discussion");
  let initial;
  try {
    initial = await api("details", { id: t.id });
  } catch {
    area.textContent = L("Connect to view comments and attachments.");
    return;
  }
  if (!area.isConnected) return;

  const writeComment = L("Write a comment");
  const attachFile = L("Attach a file, up to 5 MiB");
  area.innerHTML = `
    <h3>${L("Comments and files")} <small></small></h3>
    <div class="entries"></div>
    <div class="write">${avatar(me.name, "me")}
      <div>
        <textarea rows="1" maxlength="4000" aria-label="${writeComment}" placeholder="${writeComment}"></textarea>
        <button type="button" class="only" data-upload aria-label="${attachFile}" title="${attachFile}"><i data-lucide="paperclip"></i></button>
        <button type="button" class="only" data-comment aria-label="${L("Comment")}"><i data-lucide="arrow-up"></i></button>
      </div>
      <input type="file" hidden>
    </div>`;
  const entries = area.querySelector(".entries");
  const draft = area.querySelector("textarea");
  const picker = /** @type {HTMLInputElement} */ (
    area.querySelector("input[type=file]")
  );
  const upload = area.querySelector("[data-upload]");
  let draftVersion = 0;
  draft.oninput = () => {
    draftVersion++;
  };

  function removeButton(item, action) {
    return item.u === me.id
      ? `<button type="button" class="only" data-remove="${action}" data-id="${item.id}" aria-label="${L("Remove")}"><i data-lucide="x"></i></button>`
      : "";
  }

  function renderEntries(data) {
    if (!entries.isConnected) return;
    // Comments and files in one thread, oldest first.
    const thread = [
      ...data.comments.map((x) => ({ ...x, action: "removeComment" })),
      ...data.files.map((x) => ({ ...x, action: "removeFile" })),
    ].sort((a, b) => a.created - b.created);
    area.querySelector("h3").hidden = !thread.length;
    area.querySelector("h3 small").textContent = String(thread.length);
    entries.innerHTML = thread
      .map(
        (item) => `
      <section>${avatar(item.author, item.u === me.id ? "me" : "partner")}<div><small><b>${esc(item.author)}</b> ${stamp(item.created)}</small>${
        item.action === "removeFile"
          ? `<button type="button" class="file" data-file="${item.id}"><i data-lucide="paperclip"></i><span>${esc(item.name)}</span><small>${Math.ceil(item.size / 1024)} KB</small></button>`
          : `<p>${esc(item.body)}</p>`
      }</div>${removeButton(item, item.action)}</section>`,
      )
      .join("");
    lucide.createIcons({ root: area });
  }

  async function reload() {
    await Promise.all([
      api("details", { id: t.id }).then(renderEntries),
      refresh(),
    ]);
  }

  async function update(action, data) {
    await api(action, { id: t.id, ...data });
    await reload();
  }

  renderEntries(initial);
  upload.onclick = () => {
    if (!upload.hasAttribute("aria-disabled")) picker.click();
  };
  area.onclick = async (/** @type {Targeted<PointerEvent>} */ e) => {
    const button = e.target.closest("button");
    if (!button || button === upload) return;
    const { comment, remove, id, file } = button.dataset;
    button.disabled = true;
    try {
      if (comment !== undefined) {
        const body = draft.value.trim();
        if (!body) return;
        const submittedVersion = draftVersion;
        await api("comment", { id: t.id, body });
        if (draftVersion === submittedVersion) draft.value = "";
        await reload();
      } else if (remove && confirm(L("Remove this item?"))) {
        await update(remove, { item: +id });
      } else if (file) {
        const { name, data } = await api("download", { id: t.id, item: +file });
        if (native?.saveFile) return native.saveFile(name, data);
        const link = document.createElement("a");
        link.download = name;
        link.href = URL.createObjectURL(
          new Blob([Uint8Array.from(atob(data), (c) => c.charCodeAt(0))], {
            type: "application/octet-stream",
          }),
        );
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 30000);
      }
    } finally {
      button.disabled = false;
    }
  };
  async function send(files) {
    if (!files.length || upload.hasAttribute("aria-disabled")) return;
    upload.setAttribute("aria-disabled", "true");
    try {
      for (const file of files) {
        await attach(api, t.id, file);
        await reload();
      }
    } finally {
      upload.removeAttribute("aria-disabled");
    }
  }
  picker.onchange = () => {
    const files = [...picker.files];
    picker.value = "";
    return send(files);
  };
  // Anywhere in the task, not only in the comment.
  area.closest("form").onpaste = (e) => send(pastedImages(e));
}
