import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import test from "node:test";

const root = new URL("../", import.meta.url);
const { dependencies } = JSON.parse(
  readFileSync(new URL("package.json", root), "utf8"),
);
const builtins = new Set(["node:crypto", "node:buffer", "node:util"]);
const forbidden =
  /\bprocess\.|\bsetInterval\(|\brequire\(|node:(fs|http|net|os|child_process|sqlite|zlib)/;
const staticImports =
  /(?:^|;)\s*(?:import|export)\b\s*(?:[\w$*,{}\s]+?\bfrom\b\s*)?(["'])([^"'\r\n]+)\1/gm;
const dynamicImports = /\bimport\s*\(\s*(?:(["'`])([^"'`]+)\1\s*(?=[,)])|)/g;

test("core modules stay platform-free", () => {
  const seen = new Set();
  function visit(url) {
    if (seen.has(url.href)) return;
    seen.add(url.href);
    assert.ok(url.href.startsWith(root.href), url.href);
    const path = url.href.slice(root.href.length);
    assert.doesNotMatch(path, /^(?:server\/(?:index|db)\.js$|cloudflare\/)/);
    const code = readFileSync(url, "utf8");
    assert.doesNotMatch(code, forbidden, path);
    for (const [, quote, specifier] of [
      ...code.matchAll(staticImports),
      ...code.matchAll(dynamicImports),
    ]) {
      assert.ok(
        specifier && (quote !== "`" || !specifier.includes("${")),
        `${path}: imports must use a string literal`,
      );
      if (/^\.\.?\//.test(specifier)) {
        visit(new URL(specifier, url));
      } else {
        const name = specifier
          .split("/")
          .slice(0, specifier.startsWith("@") ? 2 : 1)
          .join("/");
        assert.ok(
          builtins.has(specifier) || Object.hasOwn(dependencies, name),
          `${path}: disallowed import ${specifier}`,
        );
      }
    }
  }
  visit(new URL("server/app.js", root));
  visit(new URL("server/files.js", root));
});

test("adapters stay thin", () => {
  const cloudflare = readdirSync(new URL("cloudflare/", root))
    .filter((name) => name.endsWith(".js") && name !== "db.js")
    .map((name) => "cloudflare/" + name);
  for (const path of ["server/index.js", ...cloudflare]) {
    const code = readFileSync(new URL(path, root), "utf8");
    const sql = code.match(/\b(?:SELECT|INSERT|UPDATE|DELETE)\b/);
    assert.ok(!sql, `${path}: SQL keyword ${sql?.[0]}`);
  }
});
