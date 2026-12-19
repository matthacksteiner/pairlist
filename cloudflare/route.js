import { baseHeaders, cacheControl, files } from "../server/files.js";

/** @param {Request} request @param {Env} env */
export async function route(request, env) {
  const url = new URL(request.url);
  const path = url.href.slice(url.origin.length);
  if (request.method === "GET" && Object.hasOwn(files, path)) {
    const [file, type] = files[path];
    const asset = await env.ASSETS.fetch(
      new Request(new URL(file.slice("public".length), url), {
        headers: request.headers,
      }),
    );
    const response = new Response(asset.body, asset);
    for (const [name, value] of Object.entries(baseHeaders(true)))
      response.headers.set(name, value);
    response.headers.set("Cache-Control", cacheControl(path));
    if (response.status === 304) response.headers.delete("Content-Type");
    else response.headers.set("Content-Type", type + "; charset=utf-8");
    return response;
  }

  const headers = new Headers(request.headers);
  headers.delete("x-pairlist-ip");
  const ip = headers.get("CF-Connecting-IP");
  if (ip) headers.set("x-pairlist-ip", ip);
  return env.PAIR.get(env.PAIR.idFromName("pairlist")).fetch(
    new Request(request, { headers, signal: request.signal }),
  );
}
