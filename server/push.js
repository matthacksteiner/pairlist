import { Buffer } from "node:buffer";

const { subtle } = crypto;
const namedCurve = "P-256";
const recordSize = 4096;

/** @param {string} subject */
export function validSubject(subject) {
  if (typeof subject !== "string" || !subject) return false;
  try {
    const { protocol } = new URL(subject);
    return protocol === "https:" || protocol === "mailto:";
  } catch {
    return false;
  }
}

/** @returns {Promise<{ publicKey: string, privateKey: string }>} */
export async function generateKeys() {
  const pair = await subtle.generateKey({ name: "ECDSA", namedCurve }, true, [
    "sign",
  ]);
  const publicPoint = await subtle.exportKey("raw", pair.publicKey);
  const { d } = await subtle.exportKey("jwk", pair.privateKey);
  return {
    publicKey: Buffer.from(publicPoint).toString("base64url"),
    privateKey: d,
  };
}

/**
 * @param {string} audience
 * @param {{ publicKey: string, privateKey: string, subject: string }} vapid
 */
async function authorization(audience, { publicKey, privateKey, subject }) {
  const point = Buffer.from(publicKey, "base64url");
  const signingKey = await subtle.importKey(
    "jwk",
    {
      kty: "EC",
      crv: namedCurve,
      x: point.subarray(1, 33).toString("base64url"),
      y: point.subarray(33).toString("base64url"),
      d: privateKey,
    },
    { name: "ECDSA", namedCurve },
    false,
    ["sign"],
  );
  const header = Buffer.from(
    JSON.stringify({ typ: "JWT", alg: "ES256" }),
  ).toString("base64url");
  const exp = Math.floor(Date.now() / 1000) + 12 * 60 * 60;
  const claims = Buffer.from(
    JSON.stringify({ aud: audience, exp, sub: subject }),
  ).toString("base64url");
  const token = header + "." + claims;
  const signature = await subtle.sign(
    { name: "ECDSA", hash: "SHA-256" },
    signingKey,
    Buffer.from(token),
  );
  return `vapid t=${token}.${Buffer.from(signature).toString("base64url")}, k=${publicKey}`;
}

/**
 * @param {CryptoKey} key
 * @param {BufferSource} salt
 * @param {BufferSource} info
 * @param {number} bits
 */
function hkdf(key, salt, info, bits) {
  return subtle.deriveBits(
    { name: "HKDF", hash: "SHA-256", salt, info },
    key,
    bits,
  );
}

/** @param {{ p256dh: string, auth: string }} keys @param {string} payload */
async function encrypt({ p256dh, auth }, payload) {
  const plaintext = Buffer.concat([Buffer.from(payload), Buffer.from([2])]);
  // RFC 8291 requires one record and a record size greater than its
  // encrypted length, including the final delimiter and the 16-byte tag.
  if (plaintext.length + 16 >= recordSize)
    throw new RangeError("Push payload exceeds the record size");

  const ecdh = { name: "ECDH", namedCurve };
  const receiverPoint = Buffer.from(p256dh, "base64url");
  const authSecret = Buffer.from(auth, "base64url");
  if (receiverPoint.length !== 65 || authSecret.length < 16)
    throw new Error("Invalid push subscription keys");
  const receiver = await subtle.importKey(
    "raw",
    receiverPoint,
    ecdh,
    false,
    [],
  );
  const sender = await subtle.generateKey(ecdh, false, ["deriveBits"]);
  const senderPoint = Buffer.from(
    await subtle.exportKey("raw", sender.publicKey),
  );
  const sharedSecret = await subtle.deriveBits(
    { name: "ECDH", public: receiver },
    sender.privateKey,
    256,
  );
  const sharedKey = await subtle.importKey("raw", sharedSecret, "HKDF", false, [
    "deriveBits",
  ]);
  const info = Buffer.concat([
    Buffer.from("WebPush: info\0"),
    receiverPoint,
    senderPoint,
  ]);
  const ikm = await hkdf(sharedKey, authSecret, info, 256);
  const material = await subtle.importKey("raw", ikm, "HKDF", false, [
    "deriveBits",
  ]);
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const [keyBytes, nonce] = await Promise.all([
    hkdf(material, salt, Buffer.from("Content-Encoding: aes128gcm\0"), 128),
    hkdf(material, salt, Buffer.from("Content-Encoding: nonce\0"), 96),
  ]);
  const key = await subtle.importKey("raw", keyBytes, "AES-GCM", false, [
    "encrypt",
  ]);
  const ciphertext = await subtle.encrypt(
    { name: "AES-GCM", iv: nonce },
    key,
    plaintext,
  );

  const header = Buffer.alloc(21);
  header.set(salt);
  header.writeUInt32BE(recordSize, 16);
  header[20] = senderPoint.length;
  return Buffer.concat([header, senderPoint, Buffer.from(ciphertext)]);
}

/**
 * @param {{ endpoint: string, keys: { p256dh: string, auth: string } }} sub
 * @param {string} payload
 * @param {{ publicKey: string, privateKey: string, subject: string }} vapid
 * @param {{ ttl: number, timeout: number }} options
 * @returns {Promise<{ status: number }>}
 */
export async function sendPush(
  { endpoint, keys },
  payload,
  vapid,
  { ttl, timeout },
) {
  const audience = new URL(endpoint).origin;
  const [body, auth] = await Promise.all([
    encrypt(keys, payload),
    authorization(audience, vapid),
  ]);
  const response = await fetch(endpoint, {
    method: "POST",
    headers: {
      Authorization: auth,
      "Content-Type": "application/octet-stream",
      "Content-Encoding": "aes128gcm",
      TTL: String(ttl),
      Urgency: "normal",
    },
    body,
    redirect: "manual",
    signal: AbortSignal.timeout(timeout),
  });
  // Push callers only need the status. Release the body even on an error.
  await response.body?.cancel().catch(() => {});
  if (!response.ok)
    throw Object.assign(new Error("Received unexpected response code"), {
      statusCode: response.status,
    });
  return { status: response.status };
}
