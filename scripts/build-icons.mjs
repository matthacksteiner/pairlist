// Run with pnpm exec node scripts/build-icons.mjs
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { runInNewContext } from "node:vm";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";

const root = fileURLToPath(new URL("../", import.meta.url));
// Keep in sync with tabs, nav(), btn() and icon() in public/app.js and extras.js.
const names = `
  inbox calendar-check calendar-days calendar-range star sliders-horizontal
  search circle-check circle history hash users circle-user-round menu plus bell
  server list-plus x trash-2 key-round user-plus log-out check
  calendar repeat user align-left message-circle paperclip alarm-clock
  ellipsis arrow-left arrow-up tag gallery-vertical
  keyboard chevron-down arrow-down-up arrow-down pencil star-off link
  sun sofa ban arrow-right arrow-up-right copy-plus copy chevron-right map-pin
  mic square share-2 chart-no-axes-column-increasing
`.trim().split(/\s+/);
const exportsList = names.map(name =>
  name.split("-").map(part => part[0].toUpperCase() + part.slice(1)).join("")
).join(", ");
const input = `
  import { createIcons, ${exportsList} } from "lucide";
  const icons = { ${exportsList} };
  globalThis.lucide = { createIcons: options => createIcons({ icons, ...options }) };
`;
const license = readFileSync(root + "node_modules/lucide/LICENSE", "utf8");
const js = execFileSync("pnpm", [
  "dlx", "esbuild@0.25.12", "--bundle", "--minify", "--format=iife",
  "--legal-comments=none", "--target=es2020",
], { cwd: root, input, encoding: "utf8" });
assert(js.length < 30000, "Check tree shaking");

// Exercise the same no-argument call used in the app before replacing assets.
const rendered = [];
const document = {
  querySelectorAll: selector => selector === "[data-lucide]" ? names.map(name => ({
    attributes: [],
    getAttribute: () => name,
    parentNode: { replaceChild: svg => {
      assert.equal(svg.tag, "svg");
      assert(svg.children.length);
      rendered.push(svg["data-lucide"]);
    } },
  })) : [],
  createElementNS: (_, tag) => ({
    tag, children: [],
    setAttribute(key, value) { this[key] = value; },
    appendChild(child) { this.children.push(child); },
  }),
};
runInNewContext(js + "\nlucide.createIcons()", { document, console });
assert.deepEqual(rendered, names);
writeFileSync(root + "public/icons-license.txt", license);
const bundle = "/*! Lucide — see icons-license.txt */\n" + js;
writeFileSync(root + "public/icons.min.js", bundle);
const name = `/icons.${createHash("sha256").update(bundle).digest("hex").slice(0, 8)}.js`;
console.log("Verified", names.length, "icons. Their address is now", name);
