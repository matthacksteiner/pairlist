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
  Favorites: ["Favoriten", "Favorites"],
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
      "<small>" +
      (n || "") +
      "</small></button>"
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

// Where a dragged task lands. `target` is a task row or a section header
// ({ p, section }), which puts the task at the top of that section. Top-level
// project tasks may change section; subtasks stay with their parent.
export function planDrop(items, source, target, after) {
  const header = !("id" in target);
  if (target === source || target.p !== source.p) return null;
  const crossable = !source.parent && source.p;
  if (header ? !crossable : target.parent !== source.parent) return null;
  if (!header && target.section !== source.section && !crossable) return null;
  const section = target.section;
  const group = items.filter(
    (t) =>
      t.p === source.p && t.parent === source.parent && t.section === section,
  );
  const ids = group.filter((t) => t !== source).map((t) => t.id);
  ids.splice(header ? 0 : ids.indexOf(target.id) + Number(after), 0, source.id);
  if (section === source.section && ids.every((id, i) => id === group[i].id))
    return null;
  return { ids, section };
}

// Layout maths for the drag. `blocks` are the list entries sharing the
// dragged row's parent: { top, bottom, mb } from layout (offset) values, so
// transforms never feed back. `s` is the dragged block, `j` the block the
// slot sits in front of (j === s or s + 1 means "unchanged").

// The block under y; gaps between blocks belong to the nearer one.
export function blockAt(blocks, y) {
  let found = 0;
  for (let i = 1; i < blocks.length; i++)
    if (y >= (blocks[i - 1].bottom + blocks[i].top) / 2) found = i;
  return found;
}

// Where the slot goes and how far every other block moves aside.
export function slotLayout(blocks, s, j) {
  const { top, bottom, mb } = blocks[s];
  const size = bottom - top + mb;
  const shifts = blocks.map((_, i) =>
    j < s && i >= j && i < s ? size : j > s + 1 && i > s && i < j ? -size : 0,
  );
  const prev = blocks[j - 1];
  const slot =
    j === s || j === s + 1
      ? top
      : !prev
        ? blocks[0].top
        : prev.bottom + prev.mb + shifts[j - 1];
  return { shifts, slot, height: bottom - top };
}

let dragActive = null;
// True while a row is held, so polling can leave the list alone.
export const isDragging = () => dragActive !== null;

export function installDrag(container, items, save) {
  dragCleanup.get(container)?.();
  dragCleanup.set(container, () => clear());
  const byId = new Map(items.map((task) => [task.id, task]));
  const reduced = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
  let drag, frame;

  const siblingIds = (source) =>
    items
      .filter(
        (task) =>
          task.parent === source.parent &&
          task.p === source.p &&
          task.section === source.section,
      )
      .map((task) => task.id);

  function move(ids, from, to) {
    if (to < 0 || to >= ids.length || from === to) return;
    const [movedId] = ids.splice(from, 1);
    ids.splice(to, 0, movedId);
    save(ids, movedId);
  }

  const shift = (block, dy) => {
    block.el.style.translate = dy ? "0 " + dy + "px" : "";
    if (block.kids) block.kids.style.translate = block.el.style.translate;
  };

  // The source follows the pointer; page scroll counts as pointer movement.
  function follow() {
    const { blocks, s } = drag;
    const lift = drag.y - drag.startY + (window.scrollY - drag.scrollY);
    const low = blocks[0].top - blocks[s].top;
    const high = blocks.at(-1).bottom - blocks[s].bottom;
    shift(blocks[s], Math.min(high, Math.max(low, lift)));
  }

  // Which slot the pointer asks for. "Unchanged" (back over the original
  // spot) is a valid answer, a spot planDrop refuses keeps the last one.
  function retarget() {
    const { blocks, s, area, source } = drag;
    const y = drag.y - area.getBoundingClientRect().top;
    const i = blockAt(blocks, y);
    let j = s,
      target = null,
      after = false;
    if (i !== s) {
      const block = blocks[i];
      const header = !block.task;
      after = header || y > (block.top + block.bottom) / 2;
      j = i + Number(after);
      target = header
        ? { p: source.p, section: block.el.dataset.section }
        : block.task;
    }
    if (j === s + 1) j = s;
    if (j === s) target = null;
    else if (!planDrop(items, source, target, after)) return;
    if (j === drag.j) return;
    drag.j = j;
    drag.target = target;
    drag.after = after;
    const layout = slotLayout(blocks, s, j);
    blocks.forEach((block, n) => n !== s && shift(block, layout.shifts[n]));
    drag.slot.style.translate = "0 " + layout.slot + "px";
    drag.sectionHeader?.classList.remove("drop-section");
    drag.sectionHeader = null;
    if (target && target.section !== source.section)
      drag.sectionHeader = blocks.find(
        (block) => !block.task && block.el.dataset.section === target.section,
      )?.el;
    drag.sectionHeader?.classList.add("drop-section");
    // A tick each time the slot moves, like a detent under the finger.
    buzz(8);
  }

  function autoscroll() {
    if (!drag.row.isConnected) return clear();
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
      if (window.scrollY !== before) {
        follow();
        retarget();
      }
    }
    frame = requestAnimationFrame(autoscroll);
  }

  function clear() {
    if (!drag) return;
    const { row, handle, pointerId, area, slot, blocks, sectionHeader } = drag;
    // A late cleanup must not end a drag that started in another list since.
    if (dragActive === drag) dragActive = null;
    drag = null;
    cancelAnimationFrame(frame);
    document.removeEventListener("keydown", escape);
    if (handle.hasPointerCapture?.(pointerId))
      handle.releasePointerCapture(pointerId);
    slot.remove();
    sectionHeader?.classList.remove("drop-section");
    for (const block of blocks) {
      shift(block, 0);
      for (const el of [block.el, block.kids])
        el?.classList.remove("lifted", "settling");
    }
    area.classList.remove("drag-area");
    row.classList.remove("dragging");
  }

  // Glide to `dy`, then run done(). Without motion it happens at once.
  function settle(dy, done) {
    const { blocks, s, row } = drag;
    drag.settling = true;
    for (const el of [blocks[s].el, blocks[s].kids])
      el?.classList.add("settling");
    shift(blocks[s], dy);
    cancelAnimationFrame(frame);
    const wait = reduced() ? 0 : 200;
    setTimeout(() => drag?.row === row && done(), wait);
  }

  function escape(e) {
    if (e.key === "Escape" && drag && !drag.settling) {
      e.preventDefault();
      back();
    }
  }
  // Cancel: the row glides back to where it came from.
  function back() {
    if (!drag || drag.settling) return;
    drag.slot.style.opacity = 0;
    const blocks = drag.blocks;
    blocks.forEach((block, n) => n !== drag.s && shift(block, 0));
    settle(0, clear);
  }

  function drop() {
    const { row, source, target, after, blocks, s, j } = drag;
    const plan = target && planDrop(items, source, target, after);
    if (!plan) return back();
    const layout = slotLayout(blocks, s, j);
    settle(layout.slot - blocks[s].top, () => {
      buzz(20);
      save(plan.ids, source.id, plan.section);
      // The save redraws the list. If it did not (refused, or the view
      // changed during the glide), clean up here.
      setTimeout(() => drag?.row === row && clear(), 300);
    });
  }

  container.onpointerdown = (e) => {
    if (drag || e.button !== 0 || !e.isPrimary) return;
    const handle = e.target.closest(".grip");
    if (!handle) return;
    const row = handle.closest(".row");
    const source = byId.get(+row.dataset.task);
    if (!source) return;
    const area = row.parentElement;
    // Everything that can be a target sits in this one parent. A row and its
    // subtasks (.children) travel as one block.
    area.classList.add("drag-area");
    const blocks = [];
    for (const el of area.children) {
      if (el.classList.contains("children")) blocks.at(-1).kids = el;
      else
        blocks.push({
          el,
          kids: null,
          task: el.matches(".row") ? byId.get(+el.dataset.task) : null,
        });
    }
    for (const block of blocks) {
      const last = block.kids || block.el;
      block.top = block.el.offsetTop;
      block.bottom = last.offsetTop + last.offsetHeight;
      block.mb = parseFloat(getComputedStyle(last).marginBottom) || 0;
    }
    const s = blocks.findIndex((block) => block.el === row);
    const slot = document.createElement("div");
    slot.className = "drag-slot";
    slot.style.left = row.offsetLeft + "px";
    slot.style.width = row.offsetWidth + "px";
    slot.style.height = blocks[s].bottom - blocks[s].top + "px";
    slot.style.translate = "0 " + blocks[s].top + "px";
    area.append(slot);
    handle.setPointerCapture(e.pointerId);
    drag = {
      handle,
      row,
      source,
      area,
      blocks,
      s,
      slot,
      j: s,
      target: null,
      after: false,
      pointerId: e.pointerId,
      y: e.clientY,
      startY: e.clientY,
      scrollY: window.scrollY,
    };
    dragActive = drag;
    row.classList.add("dragging");
    for (const el of [row, blocks[s].kids]) el?.classList.add("lifted");
    document.addEventListener("keydown", escape);
    buzz(12);
    frame = requestAnimationFrame(autoscroll);
  };
  container.onpointermove = (e) => {
    if (drag?.pointerId !== e.pointerId || drag.settling) return;
    drag.y = e.clientY;
    follow();
    retarget();
  };
  container.onpointerup = (e) => {
    if (drag?.pointerId !== e.pointerId || drag.settling) return;
    drag.y = e.clientY;
    follow();
    retarget();
    drop();
  };
  container.onpointercancel = container.onlostpointercapture = (e) => {
    if (drag?.pointerId === e.pointerId) back();
  };
  container.onkeydown = (e) => {
    if (!["ArrowUp", "ArrowDown"].includes(e.key) || !e.target.closest(".grip"))
      return;
    const source = byId.get(+e.target.closest(".row").dataset.task);
    if (!source) return;
    e.preventDefault();
    const ids = siblingIds(source);
    const from = ids.indexOf(source.id);
    move(ids, from, from + (e.key === "ArrowDown" ? 1 : -1));
  };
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
  picker.onchange = async () => {
    const file = picker.files[0];
    picker.value = "";
    if (!file) return;
    if (!file.size || file.size > 5242880)
      throw Error(
        tr(
          "Datei leer oder größer als 5 MiB",
          "Empty file or larger than 5 MiB",
        ),
      );
    upload.setAttribute("aria-disabled", "true");
    try {
      const reader = new FileReader();
      const data = await new Promise((resolve, reject) => {
        reader.onload = () => resolve(reader.result.split(",")[1]);
        reader.onerror = () => reject(reader.error);
        reader.readAsDataURL(file);
      });
      await update("upload", { data, name: file.name });
    } finally {
      upload.removeAttribute("aria-disabled");
    }
  };
}
