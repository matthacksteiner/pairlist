import { DurableObject } from "cloudflare:workers";
import { createApp } from "../server/app.js";
import { validSubject } from "../server/push.js";
import { admin } from "./admin.js";
import { cloudDb } from "./db.js";

/** @extends {DurableObject<Env>} */
export class Pair extends DurableObject {
  /** @type {App} */
  #app;

  /** @param {DurableObjectState} ctx @param {Env & { CONTACT?: string }} env */
  constructor(ctx, env) {
    super(ctx, env);
    const contact = env.CONTACT ?? "";
    if (contact && !validSubject(contact))
      console.warn(
        "pairlist: CONTACT is not an https: URL or a mailto: address; using the site's origin",
      );
    void ctx.blockConcurrencyWhile(async () => {
      this.#app = await createApp(cloudDb(ctx.storage.sql, ctx.storage), {
        secure: true,
        contact: validSubject(contact) ? contact : "",
        setupPassword: env.ADMIN_TOKEN,
        updateUrl: env.UPDATE_URL,
        cloudflare: true,
      });
      // A restored database may carry no alarm or a stale one.
      await this.#schedule();
    });
  }

  /** @param {Request} request */
  async fetch(request) {
    const ip = request.headers.get("x-pairlist-ip") || "";
    const url = new URL(request.url);
    let restored = false;
    try {
      if (request.method === "POST" && url.href === url.origin + "/admin")
        return await admin(
          request,
          ip,
          this.env.ADMIN_TOKEN,
          this.#app,
          async (at) => {
            const result = await this.#restore(at);
            restored = true;
            return result;
          },
        );
      return await this.#app.handle(request, ip);
    } finally {
      await this.#schedule();
      if (restored)
        this.ctx.waitUntil(
          new Promise((resolve) => setTimeout(resolve, 1000)).then(() =>
            this.ctx.abort(),
          ),
        );
    }
  }

  async alarm() {
    await this.#app.tick(Date.now());
    // A reminder that is still due after a tick (its write failed) is retried
    // after 10 s, as on Node, not in a tight loop.
    await this.#schedule(Date.now() + 10000);
  }

  /** @param {number} [earliest] */
  async #schedule(earliest = 0) {
    const { storage } = this.ctx;
    const scheduled = await storage.getAlarm();
    const next = Math.max(this.#app.nextWake(Date.now()), earliest);
    if (next !== scheduled) await storage.setAlarm(next);
  }

  /** @param {number | string} at */
  async #restore(at) {
    const { storage } = this.ctx;
    const bookmark =
      typeof at === "number"
        ? await storage.getBookmarkForTime(at).catch((error) => {
            // Cloudflare has no history for some times, for example the first
            // minutes after the database was created.
            throw Object.assign(new Error("Cannot restore: " + error.message), {
              status: 400,
            });
          })
        : at;
    const undo = await storage.onNextSessionRestoreBookmark(bookmark);
    return { undo };
  }
}
