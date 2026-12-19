import { createHash, timingSafeEqual } from "node:crypto";
import { network } from "../server/app.js";
import { baseHeaders, notFound } from "../server/files.js";

/** @param {string} value */
const digest = (value) => createHash("sha256").update(value).digest();

/** @param {object} body @param {number} [status] */
function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: baseHeaders(true),
  });
}

/**
 * @param {Request} request
 * @param {string} ip
 * @param {string | undefined} token
 * @param {App} app
 * @param {(target: number | string) => Promise<{ undo: string }>} restore
 */
export async function admin(request, ip, token, app, restore) {
  if (!app.allow("admin:" + network(ip), 10))
    return json({ error: "Try again in a minute" }, 429);
  const bearer = request.headers.get("Authorization")?.match(/^Bearer (.+)$/i);
  if (!token || !bearer || !timingSafeEqual(digest(token), digest(bearer[1])))
    return notFound(true);

  try {
    /** @type {{ command?: string, name?: string, at?: number, bookmark?: string } | null} */
    const body = await request.json();
    if (body?.command === "invite") return json({ code: app.invite() });
    if (body?.command === "recover" && typeof body.name === "string")
      return json({ code: app.recover(body.name) });
    if (body?.command === "restore") {
      if (Number.isSafeInteger(body.at)) return json(await restore(body.at));
      if (typeof body.bookmark === "string" && body.bookmark)
        return json(await restore(body.bookmark));
    }
    return json({ error: "Invalid request" }, 400);
  } catch (error) {
    if (error instanceof SyntaxError)
      return json({ error: "Invalid request" }, 400);
    if (error.status) return json({ error: error.message }, error.status);
    console.error(error);
    return json({ error: "Request failed" }, 500);
  }
}
