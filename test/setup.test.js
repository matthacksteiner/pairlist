import assert from "node:assert/strict";
import test from "node:test";
import { createApp } from "../server/app.js";
import { openDatabase } from "../server/db.js";

const password = "correct horse battery";

async function open(t, setupPassword) {
  const db = openDatabase(":memory:");
  t.after(() => db.close());
  const app = await createApp(db, {
    secure: false,
    contact: "",
    setupPassword,
  });
  let cookie = "";
  return async (action, data = {}) => {
    const res = await app.handle(
      new Request("http://localhost/api", {
        method: "POST",
        headers: { "x-pairlist": "1", cookie },
        body: JSON.stringify({ ...data, action }),
      }),
      "127.0.0.1",
    );
    const session = res.headers.get("set-cookie");
    if (session) cookie = session.split(";")[0];
    return { status: res.status, ...(await res.json()) };
  };
}

test("the setup password creates the first account and then stops working", async (t) => {
  const call = await open(t, " setup-secret ");
  assert.deepEqual(await call("state"), {
    status: 401,
    error: "Sign in again",
    setup: true,
  });
  assert.equal(
    (await call("register", { name: "first", password, code: "wrong" })).error,
    "Incorrect setup password",
  );
  const first = await call("register", {
    name: "first",
    password,
    code: " setup-secret ",
  });
  assert.equal(first.status, 200, first.error);
  assert.equal((await call("state")).me.name, "first");

  assert.equal((await call("logout")).status, 200);
  assert.deepEqual(await call("state"), {
    status: 401,
    error: "Sign in again",
  });
  assert.equal(
    (
      await call("register", {
        name: "second",
        password,
        code: " setup-secret ",
      })
    ).error,
    "Invalid or expired invitation",
  );
});

test("without a setup password the first account needs an invitation", async (t) => {
  const call = await open(t, "");
  assert.deepEqual(await call("state"), {
    status: 401,
    error: "Sign in again",
  });
  assert.equal(
    (await call("register", { name: "first", password, code: "anything" }))
      .error,
    "Invalid or expired invitation",
  );
});
