/* Kinora - Xperience source (kxperience.js)

   The Xperience add-on link carries a personal signed token, so it is NOT in the app, the website or the Git repository.
   It lives in Supabase (private table app_secrets, name "xperience_manifest_url") and the edge function "xperience" forwards
   add-on requests for signed-in Kinora users only (see native/supabase/functions/xperience/index.ts).

   This page only does two small things while a user is signed in:
     1. it adds that function to the add-on list as an ordinary built-in add-on  <project>/functions/v1/xperience/manifest.json
     2. it attaches the user's session token to requests that go to that function (Authorization header)
   Everything else is the normal add-on code: every catalog the manifest lists becomes a row on Home (however many there are), and its
   streams appear in the source picker next to the other sources. Nothing about the rows is hard-coded here.
   Signed out: the entry is removed again and nothing is requested. It is never synced (core add-ons are not written to the cloud copy). */
(function () {
  if (window.__kxp) return;
  window.__kxp = 1;

  const FN = '/functions/v1/xperience';
  const base = () => { try { return CL().url.replace(/\/$/, '') + FN; } catch { return ''; } };
  const mine = (u) => { const b = base(); return !!b && typeof u === 'string' && u.indexOf(b + '/') === 0; };
  const manifestUrl = () => base() + '/manifest.json';

  async function token() {
    try {
      const r = await SB.auth.getSession();
      return (r && r.data && r.data.session && r.data.session.access_token) || '';
    } catch { return ''; }
  }

  /* requests to the function carry the signed-in user's token; every other request is untouched */
  const f0 = window.fetch.bind(window);
  window.fetch = function (input, init) {
    let u = '';
    try { u = typeof input === 'string' ? input : (input && input.url) || ''; } catch { /* ignore */ }
    if (!mine(u)) return f0(input, init);
    return token().then((t) => {
      const h = new Headers((init && init.headers) || (input && input.headers) || {});
      if (t) h.set('Authorization', 'Bearer ' + t);
      try { h.set('apikey', CL().key); } catch { /* ignore */ }
      return f0(input, Object.assign({}, init, { headers: h }));
    });
  };

  const signedIn = () => typeof USER !== 'undefined' && !!USER && !!SB;

  function drop() {
    const n = addons.length;
    addons = addons.filter((a) => !a.xp);
    if (addons.length !== n) { try { LS.set('addons', addons); } catch { /* ignore */ } }
  }

  const onHome = () => { const h = location.hash; return !h || h === '#' || h === '#/' || /^#\/(home|movies|series)?$/.test(h); };

  let busy = false;
  async function sync() {
    if (busy) return;
    busy = true;
    try {
      if (!signedIn()) { drop(); return; }
      if (!(await token())) return;
      const m = await getJSON(manifestUrl(), { fresh: true, timeout: 15000 });
      if (!m || !Array.isArray(m.resources)) return;
      let a = addons.find((x) => x.xp);
      const hadRows = !!(a && a.manifest && (a.manifest.catalogs || []).length);
      if (!a) {
        a = { url: manifestUrl(), manifest: m, core: 1, kin: 1, xp: 1 };
        addons.splice(Math.min(1, addons.length), 0, a); /* right after Cinemeta, so its rows sit near the top of Home */
      } else {
        a.manifest = m;
      }
      try { LS.set('kman:' + a.url, m); LS.set('addons', addons); } catch { /* ignore */ }
      /* the rows were missing when Home was drawn: draw it again once, unless the player or a detail page is open */
      if (!hadRows && (m.catalogs || []).length && onHome()) { try { route(); } catch { /* ignore */ } }
      try { dispatchEvent(new CustomEvent('k-addon-refreshed', { detail: { addon: a, ok: true, hadCats: hadRows ? 1 : 0 } })); } catch { /* ignore */ }
    } catch { /* the source is optional: a failure must never break the app */ }
    finally { busy = false; }
  }

  /* run when the signed-in user changes (sign in, sign out, switching account) and now and then to pick up manifest changes */
  let last = null;
  const id = () => (signedIn() && USER.id) || '';
  setInterval(() => { const now = id(); if (now !== last) { last = now; sync(); } }, 1500);
  setInterval(() => { if (signedIn()) sync(); }, 30 * 60 * 1000);
  addEventListener('online', () => { if (signedIn()) sync(); });
})();
