import test from "node:test";
import assert from "node:assert/strict";
import { reconcilePush } from "../public/push.js";

function fixture() {
  const saved = [];
  const prefs = new Map();
  const options = {
    account: { pub: "site", me: { id: 1 }, pushEnabled: false },
    storage: {
      getItem: (k) => prefs.get(k),
      setItem: (k, v) => prefs.set(k, v),
    },
    permission: () => "granted",
    current: () => true,
    manager: async () => ({
      getSubscription: async () => ({ endpoint: "rotated" }),
    }),
    save: async (payload) => saved.push(payload),
  };
  return { options, saved };
}
test("a previous opt-in survives session expiry only for the same account", async () => {
  const { options, saved } = fixture();
  assert.equal(await reconcilePush(options), undefined);
  assert.equal(await reconcilePush({ ...options, manual: true }), "ready");
  options.account.me.id = 2;
  assert.equal(await reconcilePush(options), undefined);
  options.account.me.id = 1;
  assert.equal(await reconcilePush(options), "ready");
  assert.deepEqual(
    saved.map((s) => s.userId),
    [1, 1],
  );
});
test("focus recovers rotated or missing subscriptions without worker events", async () => {
  const { options, saved } = fixture();
  options.account.pushEnabled = true;
  await reconcilePush(options);
  options.manager = async () => ({
    getSubscription: async () => null,
    subscribe: async (config) => {
      assert.equal(config.applicationServerKey, "site");
      return { endpoint: "new" };
    },
  });
  await reconcilePush(options);
  assert.deepEqual(
    saved.map((s) => s.sub.endpoint),
    ["rotated", "new"],
  );
});
test("a subscription for the key of an earlier server is replaced", async () => {
  const { options, saved } = fixture();
  const bytes = Uint8Array.from({ length: 65 }, (_, i) => 255 - i);
  options.account.pub = Buffer.from(bytes).toString("base64url");
  const calls = [];
  const subscription = (endpoint, key) => ({
    endpoint,
    options: { applicationServerKey: key.buffer },
    unsubscribe: async () => calls.push("unsubscribe " + endpoint),
  });
  let sub = subscription("current", bytes);
  options.manager = async () => ({
    getSubscription: async () => sub,
    subscribe: async () => {
      calls.push("subscribe");
      return subscription("fresh", bytes);
    },
  });
  await reconcilePush({ ...options, manual: true });
  assert.deepEqual(calls, []);
  sub = subscription(
    "old",
    bytes.map((x) => x ^ 1),
  );
  await reconcilePush({ ...options, manual: true });
  assert.deepEqual(calls, ["unsubscribe old", "subscribe"]);
  assert.deepEqual(
    saved.map((s) => s.sub.endpoint),
    ["current", "fresh"],
  );
});
test("revoked permission prompts an in-app warning and a stale account cannot subscribe", async () => {
  const { options, saved } = fixture();
  options.account.pushEnabled = true;
  options.permission = () => "denied";
  assert.equal(await reconcilePush(options), "permission");
  options.permission = () => "granted";
  let active = true;
  options.current = () => active;
  options.manager = async () => ({
    getSubscription: async () => {
      active = false;
      return { endpoint: "stale" };
    },
  });
  await reconcilePush(options);
  assert.equal(saved.length, 0);
});
