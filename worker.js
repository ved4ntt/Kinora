// Kinora on Cloudflare Workers. The website itself is static (see wrangler.toml, [assets]); this Worker only answers /api/badges.
//
// /api/badges?u=<link>  fetches a badge pack (.json) for the page, so browsers that are blocked by the pack's server (CORS) can still load it.
// It only fetches from the hosts listed in ALLOWED (https only), caches the answer for a day and never forwards cookies, so it cannot be used as an open proxy.
const ALLOWED = ['xperience-app.com'];

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/api/badges') {
      if (request.method !== 'GET') return new Response('method not allowed', { status: 405 });
      let target;
      try { target = new URL(url.searchParams.get('u') || ''); } catch { return new Response('bad link', { status: 400 }); }
      const ok = target.protocol === 'https:' && ALLOWED.some((h) => target.hostname === h || target.hostname.endsWith('.' + h));
      if (!ok) return new Response('this host is not allowed', { status: 403 });
      if (!/\.json$/i.test(target.pathname)) return new Response('only .json packs', { status: 400 });
      const up = await fetch(target.toString(), { headers: { accept: 'application/json' }, cf: { cacheTtl: 86400, cacheEverything: true } });
      if (!up.ok) return new Response('the pack could not be loaded (' + up.status + ')', { status: 502 });
      const body = await up.text();
      if (body.length > 2_000_000) return new Response('pack is too large', { status: 413 });
      return new Response(body, {
        headers: {
          'content-type': 'application/json; charset=utf-8',
          'cache-control': 'public, max-age=3600',
          'access-control-allow-origin': '*',
          'x-content-type-options': 'nosniff',
        },
      });
    }
    // everything else is the static website
    return env.ASSETS.fetch(request);
  },
};
