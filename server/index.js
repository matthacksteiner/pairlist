import { createHash } from "node:crypto";
import { mkdirSync, readFileSync } from "node:fs";
import { createServer } from "node:http";
import { isIP } from "node:net";
import { Readable } from "node:stream";
import { promisify } from "node:util";
import { gzip, gzipSync } from "node:zlib";
import { createApp } from "./app.js";
import { openDatabase } from "./db.js";
import { baseHeaders, cacheControl, files } from "./files.js";
import { validSubject } from "./push.js";
import { SOURCE } from "./updates.js";

// A wrong setting stops the start with one line instead of a stack trace.
function fail(message) {
  console.error("pairlist: " + message);
  process.exit(1);
}
const env = process.env;
const port = Number(env.PORT || 3847),
  host = env.HOST || "127.0.0.1";
if (!/^\d{1,5}$/.test(env.PORT || "3847") || port > 65535)
  fail("PORT must be a whole number from 0 to 65535, not " + env.PORT);
for (const name of ["INSECURE", "TRUST_PROXY"])
  if (![undefined, "", "0", "1"].includes(env[name]))
    fail(name + " must be 0 or 1, not " + env[name]);
const secure = env.INSECURE !== "1" || host !== "127.0.0.1";
if (env.INSECURE === "1" && secure)
  console.warn("pairlist: INSECURE=1 only applies when HOST is 127.0.0.1");
const dir = env.DATA || "data";
/** @type {ReturnType<typeof openDatabase>} */
let db;
try {
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  db = openDatabase(dir + "/pair.db");
} catch (e) {
  fail("cannot open the database in DATA=" + dir + ": " + e.message);
}

const contact = env.CONTACT || "mailto:admin@example.org";
const updateUrl = env.UPDATE_URL ?? SOURCE;
if (updateUrl && !/^https?:/.test(URL.parse(updateUrl)?.protocol ?? ""))
  fail("UPDATE_URL must be a web address, or empty to turn it off.");
const app = await createApp(db, { secure, contact, updateUrl });
if (process.argv[2] === "invite") {
  console.log(app.invite());
  db.close();
  process.exit();
}
if (process.argv[2] === "recover") {
  console.log(app.recover(process.argv[3]));
  db.close();
  process.exit();
}
if (!validSubject(contact))
  fail("CONTACT must be an https: URL or a mailto: address.");
if (new URL(contact).hostname === "localhost")
  console.warn(
    "Vapid subject points to a localhost web URI, which is unsupported by Apple's push notification server and will result in a BadJwtToken error when sending notifications.",
  );
let warned = false;
const compress = promisify(gzip);
/** @param {import("node:http").IncomingMessage} req */
const acceptsGzip = (req) =>
  /(?:^|,)\s*gzip\s*(?:$|,|;(?!\s*q=0(?:\.0*)?\s*(?:,|$)))/i.test(
    String(req.headers["accept-encoding"] || ""),
  );
// The compressed files, each with the version it was made from.
const packed = new Map();
function compressedFile(file, etag, body) {
  if (packed.get(file)?.etag !== etag)
    packed.set(file, { etag, body: gzipSync(body) });
  return packed.get(file).body;
}
const server = createServer(async (req, res) => {
  for (const [name, value] of Object.entries(baseHeaders(secure)))
    res.setHeader(name, value);
  try {
    if (req.method === "GET" && Object.hasOwn(files, req.url)) {
      const [file, type] = files[req.url],
        font = type === "font/woff2",
        body = readFileSync(file),
        etag = `W/"${createHash("sha256").update(body).digest("hex").slice(0, 32)}"`;
      res.setHeader("Cache-Control", cacheControl(req.url));
      res.setHeader("ETag", etag);
      res.setHeader("Vary", "Accept-Encoding");
      if (req.headers["if-none-match"]?.includes(etag)) {
        res.removeHeader("Content-Type");
        res.statusCode = 304;
        return res.end();
      }
      res.setHeader("Content-Type", type + "; charset=utf-8");
      // Fonts are compressed already.
      if (font || !acceptsGzip(req)) return res.end(body);
      res.setHeader("Content-Encoding", "gzip");
      return res.end(compressedFile(file, etag, body));
    }

    const forwarded = String(req.headers["x-forwarded-for"] || "")
      .split(",")
      .at(-1)
      .trim();
    const trusted = env.TRUST_PROXY === "1" && isIP(forwarded);
    const ip = trusted ? forwarded : req.socket.remoteAddress;
    const controller = new AbortController();
    res.once("close", () => {
      if (!res.writableFinished) controller.abort();
    });
    if (res.destroyed) controller.abort();
    const headers = new Headers();
    for (const [name, value] of Object.entries(req.headers)) {
      if (typeof value === "string") headers.set(name, value);
      else for (const part of value ?? []) headers.append(name, part);
    }
    // Preserve Node's exact request-target check and let the core handle the
    // JSON 404. Fetch normalizes paths and disallows TRACE and TRACK.
    const url =
      req.url === "/api" ? "http://localhost/api" : "http://localhost/";
    const method = ["TRACE", "TRACK"].includes(req.method) ? "GET" : req.method;
    /** @type {RequestInit & { duplex: "half" }} */
    const init = { method, headers, signal: controller.signal, duplex: "half" };
    if (req.url === "/api" && method === "POST") {
      // The Node and DOM types describe the same Web stream at runtime.
      init.body = /** @type {ReadableStream<Uint8Array>} */ (
        /** @type {unknown} */ (
          Readable.toWeb(req, { strategy: { highWaterMark: 0 } })
        )
      );
    }
    const response = await app.handle(new Request(url, init), ip);
    const type = response.headers.get("Content-Type");
    // A validated body has reached the point where the proxy address is used.
    // Otherwise every visitor shares the proxy's address and its sign-in limit.
    if (
      env.TRUST_PROXY === "1" &&
      !trusted &&
      !warned &&
      type === "application/json"
    ) {
      warned = true;
      console.warn(JSON.stringify({ event: "proxy_without_x_forwarded_for" }));
    }
    res.setHeader("Content-Type", type);
    const cookies = response.headers.getSetCookie();
    if (cookies.length) res.setHeader("Set-Cookie", cookies);
    res.statusCode = response.status;
    const body = Buffer.from(await response.arrayBuffer());
    // The state of a busy account is more than a megabyte of JSON.
    if (type !== "application/json" || body.length < 1024) return res.end(body);
    res.setHeader("Vary", "Accept-Encoding");
    if (!acceptsGzip(req)) return res.end(body);
    const small = await compress(body);
    res.setHeader("Content-Encoding", "gzip");
    res.end(small);
  } catch (e) {
    // The core answers its own errors. What is left is a file that cannot be read
    // or a request that cannot be converted.
    console.error(e);
    res.statusCode = 500;
    res.end(JSON.stringify({ error: "Request failed" }));
  }
});
server.on("error", (e) =>
  fail(
    (server.listening
      ? "server error: "
      : `cannot listen on ${host}:${port}: `) + e.message,
  ),
);
server.listen(port, host, () =>
  process.send?.({
    port: /** @type {import("node:net").AddressInfo} */ (server.address()).port,
  }),
);
// On SIGTERM (docker stop) and SIGINT: stop accepting, answer waiting long
// polls, let running requests finish, then close the database cleanly.
let stopping = false;
function stop(signal) {
  if (stopping) return;
  stopping = true;
  console.log(JSON.stringify({ event: "shutdown", signal }));
  clearInterval(alarms);
  server.close(() => {
    try {
      db.close();
    } catch (e) {
      console.error(e);
    }
    process.exit(0);
  });
  app.release();
  server.closeIdleConnections();
  // Answered keep-alive connections go once they are idle, the rest after 5 s.
  const idle = setInterval(() => server.closeIdleConnections(), 100).unref();
  setTimeout(() => {
    clearInterval(idle);
    server.closeAllConnections();
  }, 5000).unref();
}
process.once("SIGTERM", stop);
process.once("SIGINT", stop);
const alarms = setInterval(
  () => app.tick(Date.now()).catch((e) => console.error(e)),
  10000,
);
