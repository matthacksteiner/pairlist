import assert from "node:assert/strict";
import { execFile, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { readFileSync } from "node:fs";
import { createServer as createWebServer } from "node:http";
import { createServer } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { promisify } from "node:util";

const host = "127.0.0.1";
const exec = promisify(execFile);

async function freePort() {
  const server = createServer();
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, host, resolve);
  });
  const { port } = server.address();
  await new Promise((resolve, reject) =>
    server.close((error) => (error ? reject(error) : resolve())),
  );
  return port;
}

// Stands in for GitHub: release notes with one entry more than this server has.
async function release() {
  const notes = JSON.parse(readFileSync("public/release-notes.json", "utf8"));
  notes.unshift({ id: notes[0].id + 1, en: "Next", de: "Weiter" });
  const server = createWebServer((req, res) => res.end(JSON.stringify(notes)));
  await new Promise((resolve) => server.listen(0, host, resolve));
  server.unref();
  return `http://${host}:${server.address().port}/release-notes.json`;
}

export async function start() {
  const platform = process.env.PAIRLIST_TARGET ?? "node";
  assert.ok(
    ["node", "cloudflare"].includes(platform),
    "unknown PAIRLIST_TARGET",
  );
  const cloudflare = platform === "cloudflare";
  const dir = await mkdtemp(join(tmpdir(), "pairlist-contract-"));
  const updates = await release();
  const env = {
    ...process.env,
    UPDATE_URL: updates,
    DATA: dir,
    HOST: host,
    PORT: "0",
    INSECURE: "0",
    TRUST_PROXY: "0",
    CONTACT: "mailto:admin@example.org",
  };
  let child, closed, token, url, stopping;
  const stop = () => (stopping ??= shutdown());
  async function shutdown() {
    if (child?.pid) {
      function signal(name) {
        try {
          // Wrangler's local runtime is a separate process in this group.
          process.kill(cloudflare ? -child.pid : child.pid, name);
        } catch (error) {
          if (error.code !== "ESRCH") throw error;
        }
      }
      if (cloudflare || (child.exitCode === null && child.signalCode === null))
        signal("SIGTERM");
      const finished = await Promise.race([
        closed.then(() => true),
        delay(6000, false, { ref: false }),
      ]);
      if (!finished || cloudflare) signal("SIGKILL");
      await closed;
    }
    await rm(dir, { recursive: true, force: true });
  }

  try {
    if (cloudflare) {
      token = randomUUID();
      const envFile = join(dir, ".dev.vars");
      await writeFile(
        envFile,
        `ADMIN_TOKEN=${token}\nUPDATE_URL=${updates}\n`,
        { mode: 0o600 },
      );
      child = spawn(
        "node_modules/.bin/wrangler",
        [
          "dev",
          "--ip",
          host,
          "--port",
          String(await freePort()),
          "--persist-to",
          dir,
          "--env-file",
          envFile,
        ],
        {
          detached: true,
          env: {
            ...process.env,
            WRANGLER_SEND_METRICS: "false",
            WRANGLER_LOG_PATH: join(dir, "wrangler.log"),
            WRANGLER_REGISTRY_PATH: join(dir, "registry"),
          },
          stdio: ["ignore", "pipe", "pipe"],
        },
      );
    } else {
      child = spawn(process.execPath, ["server/index.js"], {
        env,
        stdio: ["ignore", "pipe", "pipe", "ipc"],
      });
    }
    closed = new Promise((resolve) => child.once("close", resolve));
    const port = await new Promise((resolve, reject) => {
      let output = "";
      const timeout = setTimeout(() => fail("startup timed out"), 30000);
      function fail(reason) {
        clearTimeout(timeout);
        const log = token ? output.replaceAll(token, "[redacted]") : output;
        reject(new Error(`${platform} ${reason}\n${log}`));
      }
      function ready(port) {
        clearTimeout(timeout);
        resolve(port);
      }
      function capture(chunk) {
        output = (output + chunk).slice(-16000);
        if (cloudflare) {
          const match = /Ready on http:\/\/127\.0\.0\.1:(\d+)/.exec(output);
          if (match) ready(Number(match[1]));
        }
      }
      child.stdout.setEncoding("utf8").on("data", capture);
      child.stderr.setEncoding("utf8").on("data", capture);
      child.once("error", (error) => fail(error.message));
      child.once("close", (code, signal) =>
        fail(`exited before readiness (${code ?? signal})`),
      );
      if (!cloudflare) child.once("message", ({ port }) => ready(port));
    });
    url = `http://${host}:${port}`;
  } catch (error) {
    await stop();
    throw error;
  }

  async function command(command, name) {
    if (cloudflare) {
      const response = await fetch(url + "/admin", {
        method: "POST",
        headers: { Authorization: `Bearer ${token}` },
        body: JSON.stringify({ command, name }),
        signal: AbortSignal.timeout(10000),
      });
      const body = await response.json();
      assert.equal(response.status, 200, body.error);
      return body.code;
    }
    const args = ["server/index.js", command];
    if (name !== undefined) args.push(name);
    const { stdout } = await exec(process.execPath, args, {
      env,
      timeout: 10000,
    });
    return stdout.trim();
  }

  return {
    url,
    invite: () => command("invite"),
    recover: (name) => command("recover", name),
    stop,
  };
}
