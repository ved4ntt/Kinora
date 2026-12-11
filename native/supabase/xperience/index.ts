// Kinora - Xperience add-on proxy.   (this is the source that is deployed as the edge function "xperience" on the Kinora Supabase project)
//
// The Xperience manifest link carries a personal signed token. It is kept in the private app_secrets table
// (name: xperience_manifest_url) and never reaches an app, a browser or the Git repository.
//
// Apps use this function like any other Stremio add-on:
//   https://<project>.supabase.co/functions/v1/xperience/manifest.json
//   https://<project>.supabase.co/functions/v1/xperience/{catalog|meta|stream|subtitles}/<type>/<id>[/<extra>].json
//
// Only signed-in Kinora users may call it (Authorization: Bearer <user access token>); the publishable key alone is not enough,
// so the token cannot be used by strangers. Only the four add-on resources are forwarded, to the one host stored in the secret.
// verify_jwt is OFF on purpose: the new publishable keys are not JWTs, so the function checks the user's token itself below.
import { createClient } from "jsr:@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, OPTIONS",
};
const json = (body: unknown, status = 200, extra: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { ...cors, "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...extra },
  });

const sb = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {
  auth: { persistSession: false, autoRefreshToken: false },
});

type Source = { base: string; manifestUrl: string; at: number };
let cachedSource: Source | null = null;

async function source(): Promise<Source | null> {
  if (cachedSource && Date.now() - cachedSource.at < 300_000) return cachedSource;
  const { data } = await sb.from("app_secrets").select("value").eq("name", "xperience_manifest_url").maybeSingle();
  if (!data?.value) return null;
  let u: URL;
  try {
    u = new URL(String(data.value).trim());
  } catch {
    return null;
  }
  if (u.protocol !== "https:") return null;
  const manifestUrl = u.toString();
  const base = manifestUrl.replace(/\/manifest\.json(\?.*)?$/i, "").replace(/\/$/, "");
  cachedSource = { base, manifestUrl, at: Date.now() };
  return cachedSource;
}

async function userOf(req: Request) {
  const m = /^Bearer\s+(.+)$/i.exec(req.headers.get("authorization") || "");
  if (!m) return null;
  const { data, error } = await sb.auth.getUser(m[1]);
  return error ? null : data.user;
}

// 240 requests a minute per user (per running instance) is far above normal use and stops a leaked session from hammering the provider
const hits = new Map<string, number[]>();
function limited(uid: string): boolean {
  const now = Date.now();
  const list = (hits.get(uid) || []).filter((t) => now - t < 60_000);
  list.push(now);
  hits.set(uid, list);
  return list.length > 240;
}

// Only a manifest and the four add-on resources are forwarded: /catalog|meta|stream|subtitles/<type>/<id>[/<extra>].json
const RESOURCE = /^\/(catalog|meta|stream|subtitles)(?:\/[^/]+){1,3}\.json$/;
const badSegment = (s: string) => s === "." || s === ".." || /%2e|%2f|%5c|\\/i.test(s);

// Whitelist: nothing from the original manifest that could carry the token (configuration links, contact links ...) is passed on.
// deno-lint-ignore no-explicit-any
function cleanManifest(m: any) {
  return {
    id: "kinora.xperience",
    version: String(m?.version ?? "1.0.0"),
    name: String(m?.name ?? "Xperience"),
    description: String(m?.description ?? ""),
    logo: typeof m?.logo === "string" ? m.logo : undefined,
    background: typeof m?.background === "string" ? m.background : undefined,
    resources: Array.isArray(m?.resources) ? m.resources : [],
    types: Array.isArray(m?.types) ? m.types : [],
    idPrefixes: Array.isArray(m?.idPrefixes) ? m.idPrefixes : undefined,
    catalogs: Array.isArray(m?.catalogs) ? m.catalogs : [],
    behaviorHints: { adult: !!m?.behaviorHints?.adult, p2p: !!m?.behaviorHints?.p2p },
  };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "GET") return json({ error: "method not allowed" }, 405);

  const user = await userOf(req);
  if (!user) return json({ error: "sign in to Kinora to use this source" }, 401);
  if (limited(user.id)) return json({ error: "too many requests, try again in a minute" }, 429);

  const src = await source();
  if (!src) return json({ error: "this source is not configured" }, 503);

  // the function is served under /xperience (the exact prefix differs between runtimes, so everything up to it is dropped)
  const full = new URL(req.url).pathname;
  const at = full.indexOf("/xperience");
  const path = (at >= 0 ? full.slice(at + "/xperience".length) : full) || "/";

  try {
    if (path === "/manifest.json") {
      const up = await fetch(src.manifestUrl, { headers: { accept: "application/json" }, signal: AbortSignal.timeout(20_000) });
      if (!up.ok) return json({ error: "the source did not answer", status: up.status }, 502);
      return json(cleanManifest(await up.json()), 200, { "Cache-Control": "private, max-age=300" });
    }

    if (!RESOURCE.test(path) || path.split("/").some(badSegment)) return json({ error: "not an add-on resource" }, 400);
    const kind = path.split("/")[1];
    const up = await fetch(src.base + path, {
      headers: { accept: "application/json", "user-agent": "Kinora/2" },
      signal: AbortSignal.timeout(kind === "stream" ? 30_000 : 20_000),
    });
    if (up.status === 404) return json({ error: "not found" }, 404);
    if (!up.ok) return json({ error: "the source did not answer", status: up.status }, 502);
    const body = await up.text();
    if (body.length > 4_000_000) return json({ error: "answer too large" }, 502);
    return new Response(body, {
      headers: {
        ...cors,
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": kind === "stream" ? "no-store" : "private, max-age=300",
        "X-Content-Type-Options": "nosniff",
      },
    });
  } catch {
    return json({ error: "the source could not be reached" }, 502);
  }
});
