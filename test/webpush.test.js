import assert from "node:assert/strict";
import { createECDH, createPublicKey, randomBytes, verify } from "node:crypto";
import { test } from "node:test";
import { generateKeys, sendPush, validSubject } from "../server/push.js";
import ece from "http_ece";
import * as webpush from "web-push";

const endpoint = "https://push.example.org:8443/subscription?id=123";
const subject = "mailto:admin@example.org";
const payload = JSON.stringify({ title: "Müll rausbringen 🗑️", id: 123 });
const options = { ttl: 3600, timeout: 10000 };

function subscriber() {
  const privateKey = createECDH("prime256v1");
  const p256dh = privateKey.generateKeys().toString("base64url");
  const auth = randomBytes(16).toString("base64url");
  return { sub: { endpoint, keys: { p256dh, auth } }, privateKey };
}

function verifyVapid(headers, publicKey) {
  const authorization = new Headers(headers).get("Authorization");
  const match = /^vapid t=([\w.-]+), k=([\w-]+)$/.exec(authorization);
  assert.ok(match);
  assert.equal(match[2], publicKey);
  const [header, claims, signature] = match[1].split(".");
  assert.equal(JSON.parse(Buffer.from(header, "base64url")).alg, "ES256");
  const point = Buffer.from(publicKey, "base64url");
  assert.equal(point.length, 65);
  assert.equal(point[0], 4);
  const key = createPublicKey({
    format: "jwk",
    key: {
      kty: "EC",
      crv: "P-256",
      x: point.subarray(1, 33).toString("base64url"),
      y: point.subarray(33).toString("base64url"),
    },
  });
  assert.ok(
    verify(
      "sha256",
      Buffer.from(header + "." + claims),
      { key, dsaEncoding: "ieee-p1363" },
      Buffer.from(signature, "base64url"),
    ),
  );
  const { aud, sub, exp } = JSON.parse(Buffer.from(claims, "base64url"));
  const now = Math.floor(Date.now() / 1000);
  assert.equal(aud, new URL(endpoint).origin);
  assert.equal(sub, subject);
  assert.ok(Number.isInteger(exp) && exp > now && exp <= now + 86400);
}

test("payload decrypts with the subscriber key", async (t) => {
  const { sub, privateKey } = subscriber();
  const vapid = { ...(await generateKeys()), subject };
  const legacy = webpush.generateRequestDetails(sub, payload, {
    vapidDetails: vapid,
    TTL: options.ttl,
    timeout: options.timeout,
  });
  const timeout = t.mock.method(AbortSignal, "timeout");
  const fetch = t.mock.method(
    globalThis,
    "fetch",
    async () => new Response(null, { status: 201 }),
  );
  assert.deepEqual(await sendPush(sub, payload, vapid, options), {
    status: 201,
  });
  assert.equal(fetch.mock.callCount(), 1);
  const [url, init] = fetch.mock.calls[0].arguments;
  assert.equal(url, endpoint);
  assert.equal(init.method, legacy.method);
  assert.equal(init.redirect, "manual");
  assert.deepEqual(timeout.mock.calls[0].arguments, [legacy.timeout]);
  assert.equal(init.signal, timeout.mock.calls[0].result);
  const headers = new Headers(init.headers);
  for (const name of ["Content-Type", "Content-Encoding", "TTL", "Urgency"])
    assert.equal(headers.get(name), String(legacy.headers[name]));
  assert.equal(headers.get("Topic"), null);
  const body = Buffer.from(init.body);
  assert.equal(body.length, legacy.headers["Content-Length"]);
  assert.equal(body.readUInt32BE(16), 4096);
  assert.equal(body[20], 65);
  assert.equal(body[21], 4);
  assert.equal(
    ece
      .decrypt(body, {
        version: "aes128gcm",
        privateKey,
        authSecret: sub.keys.auth,
      })
      .toString("utf8"),
    payload,
  );
});

test("vapid header verifies", async (t) => {
  const vapid = { ...(await generateKeys()), subject };
  assert.equal(Buffer.from(vapid.privateKey, "base64url").length, 32);
  t.mock.method(globalThis, "fetch", async (_url, { headers }) => {
    verifyVapid(headers, vapid.publicKey);
    return new Response(null, { status: 201 });
  });
  await sendPush(subscriber().sub, payload, vapid, options);
});

test("existing VAPID keys still sign", async (t) => {
  const vapid = { ...webpush.generateVAPIDKeys(), subject };
  t.mock.method(globalThis, "fetch", async (_url, { headers }) => {
    verifyVapid(headers, vapid.publicKey);
    return new Response(null, { status: 201 });
  });
  await sendPush(subscriber().sub, payload, vapid, options);
});

test("404 and 410 reject with statusCode", async (t) => {
  const { sub } = subscriber();
  const vapid = { ...(await generateKeys()), subject };
  const fetch = t.mock.method(globalThis, "fetch");
  for (const status of [404, 410, 302, 503]) {
    fetch.mock.mockImplementationOnce(
      async () => new Response(null, { status }),
    );
    await assert.rejects(sendPush(sub, payload, vapid, options), {
      statusCode: status,
    });
  }
});

test("CONTACT validation agrees with web-push", (t) => {
  const keys = webpush.generateVAPIDKeys();
  t.mock.method(console, "warn", () => {});
  for (const contact of [
    subject,
    "https://example.org/contact?source=push",
    "HTTPS://example.org",
    "  https://example.org  ",
    "https:example.org",
    "https://localhost",
    "mailto:",
    "mailto:contact",
    "mailto: admin@example.org",
    "",
    " ",
    "admin@example.org",
    "https://",
    "https://example.org:65536",
    "http://example.org",
    "ftp://example.org",
    "//example.org",
    null,
    42,
  ]) {
    let accepted;
    try {
      webpush.setVapidDetails(contact, keys.publicKey, keys.privateKey);
      accepted = true;
    } catch {
      accepted = false;
    }
    assert.equal(validSubject(contact), accepted, JSON.stringify(contact));
  }
});
