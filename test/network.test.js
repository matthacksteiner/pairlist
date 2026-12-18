import assert from "node:assert/strict";
import test from "node:test";
import { network } from "../server/app.js";

test("one /64 shares a bucket", () => {
  assert.equal(network("2001:db8:1:2::5"), "2001:db8:1:2::/64");
  assert.equal(network("2001:db8:1:2:ffff::1"), network("2001:db8:1:2::5"));
  assert.equal(network("1.2.3.4"), "1.2.3.4");
  assert.equal(network("::ffff:1.2.3.4"), network("1.2.3.4"));
});
