import assert from "node:assert/strict";
import test from "node:test";
import { admin } from "../cloudflare/admin.js";
import { cloudDb } from "../cloudflare/db.js";
import { route } from "../cloudflare/route.js";
import { baseHeaders, cacheControl } from "../server/files.js";

test("cloudDb returns Uint8Array, reports changes and refuses async transactions", () => {
  const statements = [];
  const blob = Uint8Array.of(1, 2, 3).buffer;
  const sql = {
    exec(query, ...args) {
      statements.push([query, ...args]);
      return {
        toArray() {
          if (query === "SELECT data") return [{ data: blob }];
          if (query === "SELECT changes() c, last_insert_rowid() id")
            return [{ c: 1, id: 42 }];
          return [];
        },
      };
    },
  };
  let transactions = 0;
  const db = cloudDb(sql, {
    transactionSync(fn) {
      transactions++;
      const start = statements.length;
      try {
        return fn();
      } catch (error) {
        statements.length = start;
        throw error;
      }
    },
  });
  assert.deepEqual(db.one("SELECT data").data, new Uint8Array(blob));
  assert.deepEqual(db.all("SELECT data"), [{ data: new Uint8Array(blob) }]);
  assert.equal(db.one("SELECT missing"), undefined);
  const data = Buffer.from([9, 1, 2, 3, 9]).subarray(1, 4);
  assert.deepEqual(db.run("INSERT data", data), {
    changes: 1,
    lastInsertRowid: 42,
  });
  assert.deepEqual(statements.slice(-2), [
    ["INSERT data", blob],
    ["SELECT changes() c, last_insert_rowid() id"],
  ]);
  assert.equal(
    db.transaction(() => db.transaction(() => 42)),
    42,
  );
  assert.equal(transactions, 1);
  const before = statements.length;
  assert.throws(
    () =>
      db.transaction(async () => {
        db.exec("INSERT rollback");
      }),
    /transaction callback returned a promise/,
  );
  assert.equal(statements.length, before);
});

function pair(fetch) {
  return {
    idFromName(name) {
      assert.equal(name, "pairlist");
      return name;
    },
    get(id) {
      assert.equal(id, "pairlist");
      return { fetch };
    },
  };
}

test("client cannot set its own ip", async () => {
  const controller = new AbortController();
  const request = new Request("https://example.org/api", {
    method: "POST",
    body: '{"action":"state"}',
    headers: {
      "x-pairlist-ip": "203.0.113.1",
      "CF-Connecting-IP": "198.51.100.1",
    },
    signal: controller.signal,
  });
  await route(request, {
    PAIR: pair(async (forwarded) => {
      assert.equal(forwarded.headers.get("x-pairlist-ip"), "198.51.100.1");
      assert.equal(await forwarded.text(), '{"action":"state"}');
      controller.abort();
      assert.ok(forwarded.signal.aborted);
      return new Response();
    }),
  });
  await route(
    new Request("https://example.org/api", {
      headers: { "x-pairlist-ip": "203.0.113.1" },
    }),
    {
      PAIR: pair((forwarded) => {
        assert.ok(!forwarded.headers.get("x-pairlist-ip"));
        return new Response();
      }),
    },
  );
});

test("admin needs the token", async () => {
  let hits = 0;
  const app = {
    allow(key, max) {
      assert.equal(key, "admin:2001:db8:0:1::/64");
      assert.equal(max, 10);
      return ++hits <= max;
    },
    invite: () => "invite-code",
  };
  function call(secret, authorization) {
    return admin(
      new Request("https://example.org/admin", {
        method: "POST",
        headers: authorization ? { authorization } : {},
        body: '{"command":"invite"}',
      }),
      "2001:db8:0:1::2",
      secret,
      app,
      () => assert.fail("unexpected restore"),
    );
  }
  assert.equal((await call(undefined, "Bearer token")).status, 404);
  assert.equal((await call("", "Bearer token")).status, 404);
  assert.equal((await call("token")).status, 404);
  assert.equal((await call("token", "Bearer wrong")).status, 404);
  const response = await call("token", "Bearer token");
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { code: "invite-code" });
  while (hits < 10) assert.equal((await call("token")).status, 404);
  assert.equal((await call("token", "Bearer token")).status, 429);
});

test("static paths map to assets", async () => {
  const assets = [];
  const forwarded = [];
  const env = {
    ASSETS: {
      fetch(url) {
        assets.push(new URL(url.url ?? url).pathname);
        return new Response("asset");
      },
    },
    PAIR: pair((request) => {
      forwarded.push(new URL(request.url).pathname);
      return new Response(null, { status: 404 });
    }),
  };
  for (const [path, type] of [
    ["/", "text/html"],
    ["/fonts/outfit.5.3.1.woff2", "font/woff2"],
    ["/icons-license.txt", "text/plain"],
  ]) {
    const response = await route(
      new Request("https://example.org" + path),
      env,
    );
    assert.equal(response.status, 200);
    assert.equal(
      response.headers.get("content-type"),
      type + "; charset=utf-8",
    );
    assert.equal(response.headers.get("cache-control"), cacheControl(path));
    assert.equal(
      response.headers.get("content-security-policy"),
      baseHeaders(true)["Content-Security-Policy"],
    );
  }
  const missing = await route(
    new Request("https://example.org/style.css.map"),
    env,
  );
  assert.equal(missing.status, 404);
  assert.deepEqual(assets, [
    "/index.html",
    "/fonts/outfit.woff2",
    "/icons-license.txt",
  ]);
  assert.deepEqual(forwarded, ["/style.css.map"]);
});
