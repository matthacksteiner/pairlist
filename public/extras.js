import { lang } from "./language.js";
export const tr = (de, en) => (lang === "de" ? de : en);
export const esc = (v) =>
  String(v ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
export const names = {
  Calendar: ["Kalender", "Calendar"],
  Activity: ["Verlauf", "Activity"],
  Filters: ["Filter", "Filters"],
};
export const label = (name) => (names[name] ? tr(...names[name]) : name);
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
function options(key, items) {
  return (
    '<select aria-label="' +
    esc(items[0][1]) +
    '" data-filter="' +
    key +
    '">' +
    items
      .map(
        ([v, s]) =>
          '<option value="' +
          esc(v) +
          '" ' +
          (prefs[key] === v ? "selected" : "") +
          ">" +
          esc(s) +
          "</option>",
      )
      .join("") +
    "</select>"
  );
}
export function filters(state) {
  const labels = [
    ...new Set(state.tasks.flatMap((t) => t.labels.split(" ")).filter(Boolean)),
  ].sort();
  return (
    '<div class="filters">' +
    options("scope", [
      ["", tr("Alle Projekte", "All projects")],
      ["0", tr("Eingang", "Inbox")],
      ...state.projects.map((p) => [String(p.id), p.name]),
    ]) +
    options("priority", [
      ["", tr("Alle Prioritäten", "Any priority")],
      ...["1", "2", "3", "4"].map((x) => [x, "P" + x]),
    ]) +
    options("person", [
      ["", tr("Alle Personen", "Anyone")],
      ["me", tr("Mir zugewiesen", "Assigned to me")],
      ["other", tr("Andere Person", "Other person")],
      ["none", tr("Ohne Zuweisung", "Unassigned")],
    ]) +
    options("tag", [
      ["", tr("Alle Etiketten", "All labels")],
      ...labels.map((x) => [x, x]),
    ]) +
    options("due", [
      ["", tr("Jede Fälligkeit", "Any date")],
      ["late", tr("Überfällig", "Overdue")],
      ["none", tr("Ohne Datum", "No date")],
    ]) +
    '<button data-a="clearFilters">' +
    tr("Zurücksetzen", "Reset") +
    "</button></div>"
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
      '" aria-label="' +
      key +
      " · " +
      n +
      '">' +
      date.getDate() +
      (n ? "<i></i>" : "") +
      "</button>"
    );
  }).join("");
  return `<section class="calendar"><header><strong>${caption}</strong><button data-a="date:${today}">${tr("Heute", "Today")}</button><button data-a="month:-1" aria-label="${tr("Zurück", "Previous")}">‹</button><button data-a="month:1" aria-label="${tr("Weiter", "Next")}">›</button></header><div>${tr(
    "Mo Di Mi Do Fr Sa So",
    "Mo Tu We Th Fr Sa Su",
  )
    .split(" ")
    .map((x) => "<small>" + x + "</small>")
    .join(
      "",
    )}${days}</div></section><h3>${d.toLocaleDateString(lang, { weekday: "long", day: "numeric", month: "long" })}</h3>`;
}
const events = {
  create: ["erstellt", "created"],
  edit: ["bearbeitet", "edited"],
  complete: ["erledigt", "completed"],
  repeat: ["erledigt und wiederholt", "completed and repeated"],
  delete: ["gelöscht", "deleted"],
  reopen: ["wieder geöffnet", "reopened"],
  comment: ["kommentiert", "commented"],
  upload: ["Datei hinzugefügt", "file attached"],
  removeFile: ["Datei entfernt", "file removed"],
  removeComment: ["Kommentar entfernt", "comment removed"],
};
const stamp = (ms) =>
  new Date(ms).toLocaleString(lang, {
    dateStyle: "medium",
    timeStyle: "short",
  });
export function historyList(state) {
  return (
    (state.history || [])
      .map((h) => {
        const current = state.tasks.find((t) => t.id === h.task);
        const project = state.projects.find((p) => p.id === h.p);
        return (
          '<button class="event" ' +
          (current ? 'data-a="task:' + h.task + '"' : "disabled") +
          "><small>" +
          esc(h.actor) +
          " · " +
          tr(...events[h.action]) +
          " · " +
          stamp(h.created) +
          "</small>" +
          esc(h.title) +
          "<small>" +
          esc(project?.name || tr("Eingang", "Inbox")) +
          "</small></button>"
        );
      })
      .join("") ||
    "<p>" + tr("Noch keine Aktivitäten", "No activity yet") + "</p>"
  );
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
    tr("Design", "Theme") +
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
    tr("Darstellung", "Appearance") +
    '<select id="appearance">' +
    [
      ["system", tr("System", "System")],
      ["light", tr("Hell", "Light")],
      ["dark", tr("Dunkel", "Dark")],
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

// Moving tasks works like Todoist on the web. A list is a flat row of entries
// { task, section, depth, hidden }: tasks, and section headers with no task.
// `hidden` marks the subtasks of a folded task, they have no row on screen.
const DEEPEST = 4;

// Between which depths a task can land at `index`. It can go one level below
// the task above, and must not cut the task below off from its parent.
export function depths(entries, index) {
  const above = entries[index - 1];
  if (!above?.task) return [0, 0];
  const least = entries[index]?.task ? entries[index].depth : 0;
  return [least, Math.max(least, Math.min(above.depth + 1, DEEPEST))];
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
// Both values are Todoist's: 250 ms without moving 5 px, or 10 px.
const HOLD = 250;
const SLOP = { touch: 5, mouse: 10 };

let dragActive = null;
// True while a row is held, so polling can leave the list alone.
export const isDragging = () => dragActive !== null;

export function installDrag(container, entries, save) {
  dragCleanup.get(container)?.();
  dragCleanup.set(container, () => clear());
  const reduced = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
  let drag, frame;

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
    const els = [...container.children];
    const listed = entries.map((x) => ({
      ...x,
      el: x.hidden ? null : els.shift(),
    }));
    const tree = listed.slice(at, end);
    const rest = listed.toSpliced(at, end - at);
    const box = row.getBoundingClientRect();

    const card = row.cloneNode(true);
    card.classList.add("drag-card");
    card.inert = true;
    delete card.dataset.task;
    delete card.dataset.depth;
    card.style.viewTransitionName = "none";
    card.style.left = box.left + "px";
    card.style.top = box.top + "px";
    card.style.width = box.width + "px";
    document.body.append(card);

    const slot = document.createElement("div");
    slot.className = "drag-slot";
    slot.style.height = box.height + "px";
    row.before(slot);
    for (const { el } of tree) el?.classList.add("drag-away");

    const shown = rest.filter((x) => x.el);
    const spot = rest.slice(0, at).filter((x) => x.el).length;
    Object.assign(drag, { source, rest, shown, spot, box, card, slot, tree });
    drag.from = spot;
    dragActive = drag;
    document.documentElement.classList.add("moving");
    container.setPointerCapture?.(pointerId);
    buzz(12);
    follow();
    retarget();
    frame = requestAnimationFrame(autoscroll);
  }

  function follow() {
    drag.card.style.translate =
      drag.x - drag.startX + "px " + (drag.y - drag.startY) + "px";
  }

  // The slot passes a neighbour once the pointer crosses its middle.
  // Sideways, every indent of travel is one level.
  function retarget() {
    const { source, shown, slot, x, y, startX } = drag;
    let spot = drag.spot;
    while (spot > 0 && y < middle(shown[spot - 1].el)) spot--;
    while (spot < shown.length && y > middle(shown[spot].el)) spot++;
    const indent =
      1.75 * parseFloat(getComputedStyle(document.documentElement).fontSize);
    const wanted = source.depth + Math.round((x - startX) / indent);
    const [least, most] = depths(shown, spot);
    const depth = Math.min(most, Math.max(least, wanted));
    if (spot === drag.spot && depth === drag.depth) return;
    if (spot !== drag.spot) {
      if (shown[spot]) shown[spot].el.before(slot);
      else container.append(slot);
    }
    slot.dataset.depth = depth;
    // A tick each time the slot moves, like a detent under the finger.
    if (drag.depth !== undefined) buzz(8);
    Object.assign(drag, { spot, depth });
  }

  function autoscroll() {
    if (!drag.slot.isConnected) return clear();
    const bar = document.querySelector(".tabbar");
    const bottom = bar?.offsetHeight
      ? bar.getBoundingClientRect().top
      : document.documentElement.clientHeight;
    const edge = Math.min(64, bottom / 4);
    const distance = Math.min(drag.y, bottom - drag.y);
    if (distance < edge) {
      const speed = Math.min(20, Math.ceil((edge - distance) / 3));
      const before = window.scrollY;
      window.scrollBy({
        top: drag.y < bottom / 2 ? -speed : speed,
        behavior: "instant",
      });
      if (window.scrollY !== before) retarget();
    }
    frame = requestAnimationFrame(autoscroll);
  }

  function clear() {
    if (!drag) return;
    const { card, slot, tree, timer, listeners } = drag;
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
    const { source, rest, shown, spot, depth, from } = drag;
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
      follow();
      return retarget();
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
    const row = e.target.closest(".row");
    const id = +row?.dataset.task;
    const at = entries.findIndex((x) => x.task?.id === id);
    if (at < 0) return;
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
      `${tr("Bild", "Image")} ${day(now)} ${time}${i ? " " + (i + 1) : ""}.${file.name.slice(6)}`,
      { type: file.type },
    );
  });
}
export function checkSize(file) {
  if (!file.size || file.size > 5242880)
    throw Error(
      tr("Datei leer oder größer als 5 MiB", "Empty file or larger than 5 MiB"),
    );
}
export async function attach(api, id, file) {
  checkSize(file);
  const reader = new FileReader();
  const data = await new Promise((resolve, reject) => {
    reader.onload = () => resolve(reader.result.split(",")[1]);
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
  await api("upload", { id, data, name: file.name });
}
export async function discussion(t, user, api, refresh, native) {
  const area = document.querySelector("#discussion");
  let initial;
  try {
    initial = await api("details", { id: t.id });
  } catch {
    area.textContent = tr(
      "Kommentare und Dateien benötigen eine Verbindung.",
      "Connect to view comments and attachments.",
    );
    return;
  }
  if (!area.isConnected) return;

  const writeComment = tr("Kommentar schreiben", "Write a comment");
  area.innerHTML = `
    <h3>${tr("Kommentare und Dateien", "Comments and files")}</h3>
    <article></article>
    <textarea maxlength="4000" aria-label="${writeComment}" placeholder="${writeComment}"></textarea>
    <div>
      <button type="button" data-comment>${tr("Kommentieren", "Comment")}</button>
      <button type="button" data-upload>${tr("Datei anhängen", "Attach file")} · 5 MiB</button>
      <input type="file" hidden>
    </div>`;
  const entries = area.querySelector("article");
  const draft = area.querySelector("textarea");
  const picker = area.querySelector("input[type=file]");
  const upload = area.querySelector("[data-upload]");
  let draftVersion = 0;
  draft.oninput = () => {
    draftVersion++;
  };

  function removeButton(item, action) {
    return item.u === user
      ? `<button type="button" class="danger" data-remove="${action}" data-id="${item.id}" aria-label="${tr("Entfernen", "Remove")}">×</button>`
      : "";
  }

  function renderEntries(data) {
    if (!entries.isConnected) return;
    entries.innerHTML =
      data.comments
        .map(
          (item) => `
      <section><div><small>${esc(item.author)} · ${stamp(item.created)}</small><p>${esc(item.body)}</p></div>${removeButton(item, "removeComment")}</section>`,
        )
        .join("") +
      data.files
        .map(
          (item) => `
      <section><button type="button" data-file="${item.id}">↓ ${esc(item.name)} · ${Math.ceil(item.size / 1024)} KB</button>${removeButton(item, "removeFile")}</section>`,
        )
        .join("");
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
  area.onclick = async (e) => {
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
      } else if (
        remove &&
        confirm(tr("Wirklich entfernen?", "Remove this item?"))
      ) {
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
