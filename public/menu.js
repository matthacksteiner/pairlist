// The popup menu of a task or a project. app.js says what is in it, this file draws it,
// places it and handles keys, pointer and focus.
//
// `groups` are separated by lines. An entry is either an item
// { name, icon, run, command, danger } or { name, icon, items } with a
// submenu, or a row of small buttons { name, run, command, choices } whose
// choices are { name, icon, run, command, checked, tone }. `icon` is HTML. With a
// `command`, the key from keys.js is shown and works while the menu is open.
import { esc } from "./extras.js";
import { combo, findCommand, shortcut } from "./keys.js";
import { lang } from "./language.js";

const box = () => {
  const el = document.createElement("div");
  el.className = "menu";
  el.popover = "manual";
  el.role = "menu";
  el.onkeydown = onKey;
  el.onclick = onClick;
  el.onpointermove = onHover;
  el.oncontextmenu = (e) => e.preventDefault();
  // Chromium has no onfocusout property, only the event.
  el.addEventListener("focusout", (e) => {
    const to = /** @type {Node | null} */ (e.relatedTarget);
    if (to && !menu.contains(to) && !submenu.contains(to)) closeMenu(false);
  });
  document.body.append(el);
  return el;
};
const menu = box(),
  submenu = box();
let entries = [],
  button = null,
  opener = null,
  swallow = false,
  timer;

export const menuOpen = () => menu.matches(":popover-open");
const submenuOpen = () => submenu.matches(":popover-open");

function itemHtml(x) {
  const keys = x.command && shortcut(x.command, lang),
    i = entries.push(x) - 1;
  return `<button type="button" role="menuitem" tabindex="-1" data-item="${i}" class="${x.danger ? "danger" : ""}" ${x.items ? 'aria-haspopup="menu" aria-expanded="false"' : ""}>${x.icon}<span>${esc(x.name)}</span>${x.items ? '<i data-lucide="chevron-right"></i>' : keys ? `<small aria-hidden="true">${keys}</small>` : ""}</button>`;
}
function choicesHtml(x) {
  entries.push(x);
  return `<div role="group" aria-label="${esc(x.name)}"><strong aria-hidden="true">${esc(x.name)}<small>${shortcut(x.command, lang)}</small></strong>${x.choices
    .map(
      (c) =>
        `<button type="button" tabindex="-1" data-item="${entries.push(c) - 1}" class="${c.tone || ""}" title="${esc(c.name)}" aria-label="${esc(c.name)}" ${c.checked === undefined ? 'role="menuitem"' : `role="menuitemradio" aria-checked="${c.checked}"`}>${c.icon}</button>`,
    )
    .join("")}</div>`;
}
function draw(el, label, groups) {
  el.ariaLabel = label;
  el.innerHTML = groups
    .map((group) =>
      group.map((x) => (x.choices ? choicesHtml(x) : itemHtml(x))).join(""),
    )
    .join("<hr>");
  lucide.createIcons();
}

// Keeps `size` inside `room`: at the wanted spot, on the other side, or as
// close as it gets.
const edge = 8;
const fit = (at, flipped, size, room) =>
  Math.max(
    edge,
    at + size <= room - edge
      ? at
      : flipped >= edge
        ? Math.min(flipped, room - size - edge)
        : room - size - edge,
  );
function place(el, [x, flippedX], [y, flippedY]) {
  const { offsetWidth: w, offsetHeight: h } = el;
  el.style.left = fit(x, flippedX - w, w, innerWidth) + "px";
  el.style.top = fit(y, flippedY - h, h, innerHeight) + "px";
}

// Opens at the point `at`, otherwise below `from`, the button it belongs to.
export function openMenu(label, groups, from, at) {
  closeMenu(false);
  entries = [];
  button = from;
  opener = document.activeElement;
  draw(menu, label, groups);
  menu.showPopover();
  if (at) place(menu, [at.x, at.x], [at.y, at.y]);
  else {
    const { left, right, top, bottom } = from.getBoundingClientRect(),
      { offsetWidth: w, offsetHeight: h } = menu;
    // Too tall for above and below: beside the button, which stays visible.
    if (bottom + 4 + h <= innerHeight - edge || top - 4 - h >= edge)
      place(
        menu,
        // To the left of the dots' right edge, in the sidebar to the right.
        [right - w >= edge ? right - w : left, left + w],
        [bottom + 4, top - 4],
      );
    else place(menu, [left - 4 - w, left - 4], [top, bottom]);
  }
  button.ariaExpanded = "true";
  menu.querySelector("button").focus();
}
export function closeMenu(refocus = true) {
  if (!menuOpen()) return;
  closeSubmenu();
  // Hiding drops the focus, and that must not close the menu a second time.
  const to = opener;
  button.ariaExpanded = "false";
  button = opener = null;
  menu.hidePopover();
  if (refocus && to.isConnected) to.focus({ preventScroll: true });
}
function openSubmenu(item, enter) {
  clearTimeout(timer);
  if (!submenuOpen()) {
    const { name, items } = entries[item.dataset.item];
    draw(submenu, name, [items]);
    submenu.showPopover();
    const r = item.getBoundingClientRect(),
      w = submenu.offsetWidth,
      beside = r.right + w <= innerWidth - edge || r.left - w >= edge;
    // Phones have no room beside the menu: below the item, so it stays visible.
    if (beside) place(submenu, [r.right, r.left], [r.top, r.bottom]);
    else place(submenu, [r.left + 16, r.right], [r.bottom, r.top]);
    item.ariaExpanded = "true";
  }
  if (enter) submenu.querySelector("button").focus();
}
function closeSubmenu(refocus) {
  clearTimeout(timer);
  if (!submenuOpen()) return;
  const item = menu.querySelector("[aria-haspopup]");
  item.ariaExpanded = "false";
  if (refocus) item.focus();
  submenu.hidePopover();
}

function run(entry) {
  closeMenu();
  return entry.run();
}
function onClick(e) {
  const item = e.target.closest("button");
  if (!item) return;
  const entry = entries[item.dataset.item];
  if (entry.items) return openSubmenu(item, !e.detail);
  return run(entry);
}
// The pointer moves the focus, so hovering and arrow keys share one position.
function onHover(e) {
  if (e.pointerType === "touch") return;
  const item = e.target.closest("button");
  if (e.currentTarget === submenu || item === document.activeElement)
    clearTimeout(timer);
  if (!item || item === document.activeElement) return;
  if (e.currentTarget === submenu) return item.focus();
  if (item.ariaHasPopup) {
    item.focus();
    return openSubmenu(item);
  }
  clearTimeout(timer);
  if (!submenuOpen()) return item.focus();
  // Crossing other items on the way into the submenu must not close it.
  timer = setTimeout(() => {
    closeSubmenu();
    item.focus();
  }, 250);
}
function onKey(e) {
  // The shortcuts of the page rest while the menu is open.
  e.stopPropagation();
  const el = e.currentTarget,
    active = document.activeElement,
    lines = [...el.children]
      .filter((x) => x.matches("button, [role=group]"))
      .map((x) => (x.matches("button") ? [x] : [...x.children].slice(1))),
    at = lines.findIndex((line) => line.includes(active)),
    line = lines[at] || [],
    column = line.indexOf(active);
  const go = (to, x = 0) => {
    const next = lines.at(to % lines.length);
    next[Math.min(x, next.length - 1)].focus();
  };
  const press = combo(e);
  if (press === "Enter" || press === "Space") {
    // The browser clicks the button. Holding the key must not run an item.
    if (e.repeat) e.preventDefault();
    return;
  }
  if (press === "ArrowDown") go(at + 1, Math.max(column, 0));
  else if (press === "ArrowUp") go(at < 0 ? -1 : at - 1, Math.max(column, 0));
  else if (press === "Home") go(0);
  else if (press === "End") go(-1);
  else if (press === "ArrowRight" && active.ariaHasPopup)
    openSubmenu(active, true);
  else if (press === "ArrowRight") line[(column + 1) % line.length]?.focus();
  else if (el === submenu && (press === "ArrowLeft" || press === "Escape"))
    closeSubmenu(true);
  else if (press === "ArrowLeft") line.at(column - 1)?.focus();
  else if (press === "Escape" || press === "Tab" || press === "shift+Tab")
    closeMenu();
  else {
    const command = press && findCommand(press, ["task", "project"]),
      entry = command && all(entries).find((x) => x.command === command);
    if (!entry) return;
    run(entry);
  }
  e.preventDefault();
}
const all = (list) => list.flatMap((x) => [x, ...(x.items || [])]);

// A press outside only closes the menu, whatever is under the pointer.
document.addEventListener(
  "pointerdown",
  (/** @type {Targeted<PointerEvent, Node>} */ e) => {
    swallow =
      menuOpen() && !menu.contains(e.target) && !submenu.contains(e.target);
    if (!swallow) return;
    closeMenu(false);
    e.stopPropagation();
  },
  true,
);
document.addEventListener(
  "click",
  (e) => {
    if (swallow && e.detail) {
      e.stopPropagation();
      e.preventDefault();
    }
    swallow = false;
  },
  true,
);
document.addEventListener(
  "wheel",
  (/** @type {Targeted<WheelEvent, Node>} */ e) =>
    !menu.contains(e.target) && closeMenu(),
  { passive: true },
);
window.addEventListener("resize", () => closeMenu());
