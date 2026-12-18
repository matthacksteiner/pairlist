import test from "node:test";
import assert from "node:assert/strict";

// Just enough DOM for menu.js. Like a real browser, an element only runs
// focusout listeners added with addEventListener: there is no onfocusout.
const element = () => {
  const listeners = {};
  return {
    style: {},
    open: false,
    inside: new Set(),
    addEventListener(type, run) {
      (listeners[type] ??= []).push(run);
    },
    fire(type, event) {
      for (const run of listeners[type] || []) run(event);
    },
    matches(selector) {
      return selector === ":popover-open" && this.open;
    },
    showPopover() {
      this.open = true;
    },
    hidePopover() {
      this.open = false;
    },
    contains(node) {
      return node === this || this.inside.has(node);
    },
    getBoundingClientRect: () => ({ left: 0, right: 40, top: 0, bottom: 20 }),
    offsetWidth: 100,
    offsetHeight: 100,
    focus() {},
  };
};
const boxes = [];
globalThis.localStorage = { getItem: () => null, setItem() {} };
globalThis.document = {
  documentElement: {},
  body: { append() {} },
  activeElement: null,
  addEventListener() {},
  createElement() {
    const box = element(),
      item = element();
    box.inside.add(item);
    box.item = item;
    box.querySelector = () => item;
    boxes.push(box);
    return box;
  },
};
globalThis.window = { addEventListener() {} };
globalThis.innerWidth = 800;
globalThis.innerHeight = 600;
globalThis.lucide = { createIcons() {} };
const { openMenu, menuOpen } = await import("../public/menu.js");
const [menu, submenu] = boxes;

const open = () => {
  const from = element();
  openMenu("Task", [[{ name: "Edit", icon: "", run() {} }]], from);
  assert.ok(menuOpen());
  return from;
};

test("the menu closes once the focus leaves it", () => {
  const from = open();
  menu.fire("focusout", { relatedTarget: element() });
  assert.equal(menuOpen(), false);
  assert.equal(from.ariaExpanded, "false");
});

test("the menu stays open while the focus moves into its submenu", () => {
  open();
  menu.fire("focusout", { relatedTarget: submenu.item });
  assert.ok(menuOpen());
  submenu.fire("focusout", { relatedTarget: menu.item });
  assert.ok(menuOpen());
});

test("the menu stays open when the window loses the focus", () => {
  open();
  menu.fire("focusout", { relatedTarget: null });
  assert.ok(menuOpen());
});
