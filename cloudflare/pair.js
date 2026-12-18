import { DurableObject } from "cloudflare:workers";
import { createApp } from "../server/app.js";
import { validSubject } from "../server/push.js";
import { admin } from "./admin.js";
import { cloudDb } from "./db.js";

/** @extends {DurableObject<Env>} */
export class Pair extends DurableObject {
  /** @type {App} */
  #app;

  /** @param {DurableObjectState} ctx @param {Env} env */
  constructor(ctx, env) {
    super(ctx, env);
    void ctx.blockConcurrencyWhile(async () => {
      this.#app = await createApp(cloudDb(ctx.storage.sql, ctx.storage), {
        secure: true,
        contact: validSubject(env.CONTACT) ? env.CONTACT : "",
      });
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
    await this.#schedule();
  }

  async #schedule() {
    const { storage } = this.ctx;
    const scheduled = await storage.getAlarm();
    const next = this.#app.nextWake(Date.now());
    if (next !== scheduled) await storage.setAlarm(next);
  }

  /** @param {number | string} at */
  async #restore(at) {
    const { storage } = this.ctx;
    const bookmark =
      typeof at === "number" ? await storage.getBookmarkForTime(at) : at;
    const undo = await storage.onNextSessionRestoreBookmark(bookmark);
    return { undo };
  }
}
