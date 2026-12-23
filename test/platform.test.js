import assert from "node:assert/strict";
import { createHash } from "node:crypto";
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

// Browsers keep the bundle for a year, so another content needs another name.
test("the address of the icons follows their content", () => {
  const bundle = readFileSync(new URL("public/icons.min.js", root));
  const hash = createHash("sha256").update(bundle).digest("hex").slice(0, 8);
  for (const path of ["public/index.html", "public/sw.js", "server/files.js"])
    assert.ok(
      readFileSync(new URL(path, root), "utf8").includes(`"/icons.${hash}.js"`),
      `${path} needs /icons.${hash}.js`,
    );
});

// Only the app needs the number, so nothing else would notice a difference.
test("the server and the Android app name the same protocol", () => {
  const of = (path) =>
    /\bPROTOCOL = (\d+)/.exec(readFileSync(new URL(path, root), "utf8"))[1];
  assert.equal(
    of("server/app.js"),
    of("mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Version.kt"),
  );
});
