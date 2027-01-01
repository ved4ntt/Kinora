// Kinora API: Cloudflare Worker + D1 (https://kinora-api.lazydevs.workers.dev)
const SB = 'https://tmjrxyspvkiluwrpmsax.supabase.co';
const json = (b, s = 200) => Response.json(b, { status: s, headers: { 'cache-control': 'no-store' } });
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, '0')).join('');
const hash = async t => hex(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(t)));
const token = () => hex(crypto.getRandomValues(new Uint8Array(32)));
const now = () => Math.floor(Date.now() / 1000);

async function session(db, uid) {
  const access = token(), refresh = token(), t = now();
  await db.prepare('INSERT INTO sessions VALUES (?,?,?,?,?)')
    .bind(await hash(access), uid, t + 3600, await hash(refresh), t + 7776000).run();
  return json({ access_token: access, refresh_token: refresh, expires_in: 3600, user_id: uid });
}

// Moves an existing Supabase sign-in across without asking the person to sign in again.
async function bridge(req, db) {
  const headers = { authorization: req.headers.get('authorization') || '', apikey: req.headers.get('apikey') || '' };
  const u = await fetch(SB + '/auth/v1/user', { headers });
  if (!u.ok) return json({ error: 'not signed in' }, 401);
  const { id, email } = await u.json();
  const r = await fetch(SB + '/rest/v1/kinora_users?select=name,avatar,data&id=eq.' + encodeURIComponent(id), { headers });
  if (!r.ok) return json({ error: 'could not read account' }, 502);
  const row = (await r.json())[0];
  await db.prepare('INSERT OR IGNORE INTO users (id,email) VALUES (?,?)').bind(id, email ?? null).run();
  if (row) await db.prepare('INSERT OR IGNORE INTO profiles (user_id,name,avatar,data) VALUES (?,?,?,?)')
    .bind(id, row.name ?? '', row.avatar ?? 0, JSON.stringify(row.data ?? {})).run();
  return session(db, id);
}

const profile = async (db, uid) => {
  const p = await db.prepare('SELECT name,avatar,data,version FROM profiles WHERE user_id=?').bind(uid).first();
  return p ? { ...p, data: JSON.parse(p.data) } : { name: '', avatar: 0, data: {}, version: 0 };
};

export default {
  async fetch(req, env) {
    const db = env.DB, path = new URL(req.url).pathname, post = req.method === 'POST';
    try {
      if (path === '/health') return json({ ok: true });
      if (path === '/auth/bridge' && post) return await bridge(req, db);
      if (path === '/auth/refresh' && post) {
        const { refresh_token } = await req.json();
        const s = await db.prepare('DELETE FROM sessions WHERE refresh_hash=? AND refresh_exp>? RETURNING user_id')
          .bind(await hash(String(refresh_token)), now()).first();
        return s ? await session(db, s.user_id) : json({ error: 'sign in again' }, 401);
      }
      const bearer = await hash((req.headers.get('authorization') || '').replace(/^Bearer /, ''));
      const s = await db.prepare('SELECT user_id FROM sessions WHERE access_hash=? AND access_exp>?').bind(bearer, now()).first();
      if (!s) return json({ error: 'unauthorized' }, 401);
      if (path === '/auth/logout' && post) {
        await db.prepare('DELETE FROM sessions WHERE access_hash=?').bind(bearer).run();
        return json({ ok: true });
      }
      if (path === '/me/data' && req.method === 'GET') return json(await profile(db, s.user_id));
      if (path === '/me/data' && req.method === 'PUT') {
        const text = await req.text();
        if (text.length > 900000) return json({ error: 'too large' }, 413);
        const b = JSON.parse(text);
        if (!b.data || typeof b.data !== 'object') return json({ error: 'bad data' }, 400);
        const v = [String(b.name ?? '').slice(0, 80), Number(b.avatar) | 0, JSON.stringify(b.data)];
        // A save based on an old version is refused, so one device cannot wipe another's progress.
        const res = b.version
          ? await db.prepare('UPDATE profiles SET name=?,avatar=?,data=?,version=version+1 WHERE user_id=? AND version=?').bind(...v, s.user_id, b.version).run()
          : await db.prepare('INSERT OR IGNORE INTO profiles (name,avatar,data,user_id) VALUES (?,?,?,?)').bind(...v, s.user_id).run();
        const current = await profile(db, s.user_id);
        return res.meta.changes ? json({ version: current.version }) : json(current, 409);
      }
      return json({ error: 'not found' }, 404);
    } catch (e) {
      console.error(path, e.message);
      return json({ error: 'server error' }, 500);
    }
  }
};
