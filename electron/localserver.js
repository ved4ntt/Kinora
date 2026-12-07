// Built-in streaming server for the Windows app (same idea as the Stremio streaming server).
// Serves the website, proxies streams and converts unsupported formats to HLS with ffmpeg.
//
// Proxy rules (this is what makes the seek bar cover the whole film):
//  - It learns once per source whether the host really supports byte ranges (a 1-byte ranged request) and the exact file size.
//  - Every ranged request from the player is answered with a correct 206 + Content-Range + Content-Length.
//  - A host that ignores Range (answers 200 with the whole file) is emulated: the proxy skips the bytes itself,
//    so the player can still jump anywhere in a file whose size is known.
//  - A broken connection in the middle of a stream is resumed from the exact byte, the player never notices.
//  - HLS playlists that need special headers are rewritten so every playlist, key and segment goes through the same proxy.
//  - Nothing is downloaded ahead of what the player asks for: no full-file downloads, no oversized buffers.
const express = require('express');
const { spawn, execFile } = require('child_process');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const dns = require('dns').promises;
const net = require('net');

function bin(name, fallback) {
  try {
    const m = require(name);
    return (typeof m === 'string' ? m : m.path).replace('app.asar', 'app.asar.unpacked');
  } catch { return fallback; }
}

const isPrivate = (ip) => /^(10\.|127\.|169\.254\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|0\.|::1$|fc|fd|fe80)/i.test(ip);
const BROWSER_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const decodeHeaders = (q) => {
  try {
    const h = q ? JSON.parse(Buffer.from(q, 'base64').toString()) : {};
    if (!h['User-Agent'] && !h['user-agent']) h['User-Agent'] = BROWSER_UA;
    if (!h['Accept'] && !h['accept']) h['Accept'] = '*/*';
    return h;
  } catch {
    return { 'User-Agent': BROWSER_UA, 'Accept': '*/*' };
  }
};
const headerArg = (h) => Object.entries(h).map(([k, v]) => `${k}: ${v}\r\n`).join('');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const cleanHeaders = () => ({ 'User-Agent': BROWSER_UA, 'Accept': '*/*', 'Accept-Encoding': 'identity' });
const hasExtraHeaders = (h) => Object.keys(h || {}).some((k) => !/^(user-agent|accept|accept-encoding)$/i.test(k));
const readWithTimeout = (reader, ms = 12000) => {
  let to;
  return Promise.race([
    reader.read().finally(() => clearTimeout(to)),
    new Promise((_, rej) => { to = setTimeout(() => { try { reader.cancel(); } catch {} rej(new Error('stream timeout')); }, ms); }),
  ]);
};
// The proxy must see the real bytes: never let the host compress them (it would break sizes and ranges).
const UP = (h) => { const o = { ...h }; for (const k of Object.keys(o)) if (/^accept-encoding$/i.test(k)) delete o[k]; o['Accept-Encoding'] = 'identity'; return o; };
const MIME = { mp4: 'video/mp4', m4v: 'video/mp4', webm: 'video/webm', mkv: 'video/x-matroska', mov: 'video/quicktime', ts: 'video/mp2t', m3u8: 'application/vnd.apple.mpegurl', mp3: 'audio/mpeg', m4a: 'audio/mp4' };
const mimeFor = (type, u) => {
  if (type && !/octet-stream|text\/|application\/(json|xml)/i.test(type)) return type;
  const m = /\.([a-z0-9]{2,4})(?:[?#]|$)/i.exec(u || '');
  return (m && MIME[m[1].toLowerCase()]) || type || 'video/mp4';
};

function startServer({ www, tmp, port = 38787 }) {
  const KEY = crypto.randomBytes(16).toString('hex');
  const FFMPEG = bin('ffmpeg-static', 'ffmpeg');
  const FFPROBE = bin('ffprobe-static', 'ffprobe');
  fs.mkdirSync(tmp, { recursive: true });
  // Conversions from an earlier run are never reused, so they are cleared on start (they used to pile up on disk).
  try { for (const d of fs.readdirSync(tmp)) fs.rmSync(path.join(tmp, d), { recursive: true, force: true }); } catch {}
  const jobs = new Map();
  const metaCache = new Map();
  const trackCache = new Map();
  const hostOk = new Map();
  const caps = { hevc: false, hw: 'none' }; // hevc: the page tells us whether this PC can decode HEVC; hw: which hardware video encoder works here
  const app = express();

  // The server's own /proxy address is allowed, so a converted stream can read through the fast proxy too.
  async function safeUrl(u) {
    try {
      const url = new URL(u);
      if (!/^https?:$/.test(url.protocol)) return false;
      if (url.hostname === '127.0.0.1' && String(url.port) === String(app.locals.port) && url.pathname === '/proxy') return true;
      const c = hostOk.get(url.hostname);
      if (c && Date.now() - c.t < 300000) return c.ok;
      const ip = net.isIP(url.hostname) ? url.hostname : (await dns.lookup(url.hostname)).address;
      const ok = !isPrivate(ip);
      hostOk.set(url.hostname, { ok, t: Date.now() });
      return ok;
    } catch { return false; }
  }

  app.get('/native.json', (req, res) => { res.set('Cache-Control', 'no-store'); res.json({ url: `http://127.0.0.1:${app.locals.port}`, key: KEY }); });
  const auth = (req, res, next) => (req.query.k === KEY ? next() : res.status(401).send('Bad key'));
  app.get('/health', auth, (req, res) => res.json({ ok: true }));
  app.get('/cfg', auth, (req, res) => { if (req.query.hevc !== undefined) caps.hevc = req.query.hevc === '1'; res.json(caps); });

  // Stops conversions that are still running. Before, a conversion that was no longer watched kept downloading the whole film for five
  // minutes (and one more for every source tried), which starved the next source of bandwidth and made the player look dead.
  function killJobs(except) {
    if (!except) for (const p of audioProcs) { try { p.kill('SIGKILL'); } catch {} }
    for (const [jid, j] of jobs) {
      if (jid === except || j.done) continue;
      try { j.proc.kill('SIGKILL'); } catch {}
      jobs.delete(jid);
      setTimeout(() => { try { fs.rmSync(j.dir, { recursive: true, force: true }); } catch {} }, 2000);
    }
  }
  app.get('/stop', auth, (req, res) => { killJobs(); res.json({ ok: true }); });

  // "Does this link answer?" Asks for the first 2 KB only. The player uses it to skip dead links before anything plays (the Android app has the same check).
  app.get('/probe', auth, async (req, res) => {
    const t0 = Date.now();
    const done = (o) => { try { res.set('Cache-Control', 'no-store').json(o); } catch {} };
    const u = req.query.u;
    if (!(await safeUrl(u))) return done({ ok: false, code: 0, ms: 0, err: 'bad url' });
    const headers = decodeHeaders(req.query.h);
    const ac = new AbortController();
    const to = setTimeout(() => ac.abort(), Math.min(8000, Math.max(1500, +req.query.ms || 3800)));
    try {
      let cur = u, r = null;
      for (let hop = 0; hop < 6; hop++) {
        r = await fetch(cur, { headers: { ...UP(headers), Range: 'bytes=0-2047' }, redirect: 'manual', signal: ac.signal });
        const loc = r.status >= 300 && r.status < 400 ? r.headers.get('location') : null;
        if (!loc) break;
        try { r.body && r.body.cancel(); } catch {}
        cur = new URL(loc, cur).href;
        if (!(await safeUrl(cur))) return done({ ok: false, code: 0, ms: Date.now() - t0, err: 'bad redirect' });
      }
      const ttfb = Date.now() - t0;
      const ct = (r.headers.get('content-type') || '').toLowerCase();
      const cr = /\/(\d+)$/.exec(r.headers.get('content-range') || '');
      const size = cr ? +cr[1] : (r.status === 200 ? +(r.headers.get('content-length') || 0) : 0);
      const range = r.status === 206 || /bytes/i.test(r.headers.get('accept-ranges') || '');
      let first = null;
      if (r.status >= 200 && r.status < 300 && r.body) {
        const reader = r.body.getReader();
        const x = await reader.read();
        first = x.value ? Buffer.from(x.value) : null;
        try { reader.cancel(); } catch {}
      } else { try { r.body && r.body.cancel(); } catch {} }
      const ms = Date.now() - t0;
      // a playlist is fine even when the host calls it text/plain
      const isList = !!first && first.subarray(0, 8).toString('latin1').trimStart().startsWith('#EXTM3U');
      const page = !isList && /text\/html|application\/json|text\/plain/.test(ct);
      done({ ok: r.status >= 200 && r.status < 300 && !page && !!first && first.length > 0, code: r.status, ms, ttfb, range, size, type: ct });
    } catch (e) {
      done({ ok: false, code: 0, ms: Date.now() - t0, err: String((e && e.message) || e) });
    } finally { clearTimeout(to); }
  });

  // ---- sound on its own: the VIDEO plays exactly as it is, in the page (hardware HEVC, 10-bit, HDR, real seeking). Only the sound that Chromium
  // cannot play (DD+, DTS, TrueHD, AC-3) is turned into AAC here, up to 5.1, and played next to the picture by the page (kaudio.js). ----
  const audioProcs = new Set();
  app.get('/tracks', auth, async (req, res) => {
    const u = req.query.u;
    if (!(await safeUrl(u))) return res.json({ ok: false, audio: [] });
    const headers = decodeHeaders(req.query.h);
    const tkey = u + '|' + JSON.stringify(headers);
    const hit = trackCache.get(tkey);
    if (hit && Date.now() - hit.t < 600000) return res.set('Cache-Control', 'no-store').json(hit.v);
    const hs = headerArg(headers);
    execFile(FFPROBE, ['-v', 'error', '-analyzeduration', '2500000', '-probesize', '4500000', ...(hs ? ['-headers', hs] : []), '-show_entries', 'stream=codec_type,codec_name,channels:stream_tags=language,title:stream_disposition=default', '-of', 'json', u], { timeout: 20000, windowsHide: true }, (err, out) => {
      let streams = [];
      try { streams = JSON.parse(out || '{}').streams || []; } catch {}
      const audio = streams.filter((s) => s.codec_type === 'audio').map((s) => ({ codec: s.codec_name || '', channels: +s.channels || 2, lang: (s.tags && s.tags.language) || '', title: (s.tags && s.tags.title) || '', def: !!(s.disposition && s.disposition.default) }));
      const v = streams.find((s) => s.codec_type === 'video') || {};
      const val = { ok: audio.length > 0, audio, video: { codec: v.codec_name || '' } };
      if (val.ok) trackCache.set(tkey, { t: Date.now(), v: val });
      res.set('Cache-Control', 'no-store').json(val);
    });
  });
  app.get('/audio', auth, async (req, res) => {
    const u = req.query.u;
    if (!(await safeUrl(u))) return res.status(400).end();
    const hs = headerArg(decodeHeaders(req.query.h));
    const ss = Math.max(0, +req.query.ss || 0);
    const a = Math.max(0, Math.min(31, parseInt(req.query.a, 10) || 0));
    const chq = parseInt(req.query.ch, 10);
    const ch = chq > 0 ? Math.min(6, chq) : 0; // 0 = not known yet: keep the track's own layout
    const args = ['-hide_banner', '-loglevel', 'error', '-nostdin', '-analyzeduration', '2000000', '-probesize', '4000000',
      ...(hs ? ['-headers', hs] : []), '-reconnect', '1', '-reconnect_streamed', '1', '-reconnect_delay_max', '4',
      ...(ss > 0 ? ['-ss', ss.toFixed(3)] : []), '-i', u,
      '-map', '0:a:' + a + '?', '-vn', '-sn', '-dn',
      '-c:a', 'aac', ...(ch ? ['-ac', String(ch)] : []), '-b:a', ch && ch <= 2 ? '192k' : '384k', '-flush_packets', '1', '-f', 'adts', 'pipe:1'];
    const proc = spawn(FFMPEG, args, { stdio: ['ignore', 'pipe', 'ignore'], windowsHide: true });
    audioProcs.add(proc);
    let sent = false;
    res.on('close', () => { try { proc.kill('SIGKILL'); } catch {} });
    proc.on('close', () => {
      audioProcs.delete(proc);
      try { if (!sent) res.status(502).end(); else res.end(); } catch {}
    });
    proc.stdout.once('data', (first) => {
      sent = true;
      res.writeHead(200, { 'Content-Type': 'audio/aac', 'Cache-Control': 'no-store' });
      res.write(first);
      proc.stdout.pipe(res);
    });
  });

  /* ---------------------------------------------------------------- proxy ---------------------------------------------------------------- */
  const keyOf = (u, h) => u + '|' + JSON.stringify(h);

  // One tiny ranged request tells us: are ranges honoured, how big is the file, what is the real address after redirects.
  async function fetchUp(u, headers, extra, signal) {
    let r = await fetch(u, { headers: { ...UP(headers), ...(extra || {}) }, redirect: 'follow', signal });
    let usedClean = false;
    if ((r.status === 400 || r.status === 401 || r.status === 403) && hasExtraHeaders(headers)) {
      try { r.body && r.body.cancel(); } catch {}
      r = await fetch(u, { headers: { ...cleanHeaders(), ...(extra || {}) }, redirect: 'follow', signal });
      usedClean = true;
    }
    return { r, usedClean };
  }

  async function getMeta(u, headers, signal) {
    const key = keyOf(u, headers);
    const hit = metaCache.get(key);
    if (hit && Date.now() - hit.t < 600000) return hit;
    const { r, usedClean } = await fetchUp(u, headers, { Range: 'bytes=0-0' }, signal);
    const meta = { size: 0, ranges: false, type: r.headers.get('content-type') || '', final: r.url || u, clean: usedClean, t: Date.now() };
    const cr = /\/(\d+)$/.exec(r.headers.get('content-range') || '');
    if (r.status === 206 && cr) { meta.size = +cr[1]; meta.ranges = true; }
    else if (r.status === 200) { meta.size = +(r.headers.get('content-length') || 0); meta.ranges = false; }
    else if (r.status >= 400) { try { r.body && r.body.cancel(); } catch {} throw new Error('status ' + r.status); }
    try { r.body && r.body.cancel(); } catch {}
    metaCache.set(key, meta);
    return meta;
  }

  const parseRange = (h, size) => {
    const m = /^bytes=(\d*)-(\d*)$/.exec(h || '');
    if (!m || (m[1] === '' && m[2] === '')) return null;
    if (m[1] === '') { const n = +m[2]; return size ? { start: Math.max(0, size - n), end: size - 1 } : null; }
    const start = +m[1];
    const end = m[2] === '' ? (size ? size - 1 : Infinity) : (size ? Math.min(+m[2], size - 1) : +m[2]);
    return { start, end };
  };

  const waitDrain = (res) => new Promise((ok) => { const f = () => { res.off('drain', f); res.off('close', f); ok(); }; res.once('drain', f); res.once('close', f); });

  // Sends bytes start..end (inclusive), reconnecting from the exact byte when the host drops the connection.
  async function streamRange(u, headers, start, end, res, ac, first) {
    let pos = start, tries = 0, resp = first || null;
    while (pos <= end && !ac.signal.aborted && !res.destroyed) {
      try {
        if (!resp) {
          resp = await fetch(u, { headers: { ...UP(headers), Range: `bytes=${pos}-${end === Infinity ? '' : end}` }, redirect: 'follow', signal: ac.signal });
          if (resp.status !== 206 && !(resp.status === 200 && pos === 0)) throw new Error('status ' + resp.status);
        }
        const reader = resp.body.getReader();
        for (;;) {
          const { done, value } = await readWithTimeout(reader, 12000);
          if (done) break;
          let buf = Buffer.from(value.buffer, value.byteOffset, value.length);
          if (end !== Infinity && pos + buf.length - 1 > end) buf = buf.subarray(0, end - pos + 1);
          pos += buf.length;
          if (!res.write(buf)) await waitDrain(res);
          if (res.destroyed || pos > end) break;
        }
        resp = null;
        if (pos <= end && end !== Infinity) throw new Error('short');
        if (end === Infinity) break;
      } catch (e) {
        resp = null;
        if (ac.signal.aborted || res.destroyed) return pos;
        if (++tries > 4) throw e;
        await sleep(200 * tries);
      }
    }
    return pos;
  }

  // The host ignores Range: read the stream from the start and drop the bytes before the one the player wants.
  async function streamSkip(u, headers, start, end, res, ac) {
    const r = await fetch(u, { headers: UP(headers), redirect: 'follow', signal: ac.signal });
    if (r.status !== 200 || !r.body) throw new Error('status ' + r.status);
    res.__begin && res.__begin();
    const reader = r.body.getReader();
    let pos = 0;
    for (;;) {
      const { done, value } = await readWithTimeout(reader, 12000);
      if (done) break;
      let buf = Buffer.from(value.buffer, value.byteOffset, value.length);
      const a = pos, b = pos + buf.length - 1;
      pos += buf.length;
      if (b < start) continue;
      if (a < start) buf = buf.subarray(start - a);
      if (end !== Infinity && b > end) buf = buf.subarray(0, buf.length - (b - end));
      if (buf.length && !res.write(buf)) await waitDrain(res);
      if (res.destroyed || b >= end) { try { reader.cancel(); } catch {} break; }
    }
    res.end();
  }

  // For jumps deep into a big file: several pieces are requested together and handed over in order (first piece is small, so playback starts fast).
  async function pump(u, headers, start, end, res, signal, begin, sent) {
    const PAR = 4, CH = 4 * 1024 * 1024, FIRST = 384 * 1024;
    const q = [];
    let next = start;
    const grab = (a, len) => {
      const b = Math.min(a + len - 1, end);
      const once = async () => {
        const cac = new AbortController();
        const onAbort = () => cac.abort();
        if (signal) {
          if (signal.aborted) cac.abort();
          else signal.addEventListener('abort', onAbort, { once: true });
        }
        const to = setTimeout(() => cac.abort(), 15000);
        try {
          const r = await fetch(u, { headers: { ...UP(headers), Range: `bytes=${a}-${b}` }, redirect: 'follow', signal: cac.signal });
          if (r.status !== 206) throw new Error('status ' + r.status);
          return Buffer.from(await r.arrayBuffer());
        } finally {
          clearTimeout(to);
          if (signal) signal.removeEventListener('abort', onAbort);
        }
      };
      const p = once().catch(() => (signal && signal.aborted ? Promise.reject(new Error('aborted')) : once()));
      p.catch(() => {});
      return p;
    };
    const fill = () => { while (q.length < PAR && next <= end) { const len = next === start ? FIRST : CH; q.push(grab(next, len)); next += len; } };
    fill();
    let firstDone = false;
    while (q.length) {
      const buf = await q.shift();
      if (!firstDone) { firstDone = true; begin(); }
      fill();
      if (!res.write(buf)) await waitDrain(res);
      sent.n += buf.length;
      if (res.destroyed) return;
    }
    res.end();
  }

  function sendM3u8(res, text, base, hParam) {
    const hq = hParam ? '&h=' + encodeURIComponent(hParam) : '';
    const prox = (x) => { try { return `/proxy?k=${KEY}&u=${encodeURIComponent(new URL(x, base).href)}${hq}`; } catch { return x; } };
    const out = text.split(/\r?\n/).map((l) => {
      if (!l.trim()) return l;
      if (l.startsWith('#')) return l.replace(/URI="([^"]+)"/g, (m, x) => `URI="${prox(x)}"`);
      return prox(l.trim());
    }).join('\n');
    res.set({ 'Content-Type': 'application/vnd.apple.mpegurl', 'Cache-Control': 'no-cache' }).send(out);
  }

  async function serveM3u8(req, res, u, headers, ac) {
    try {
      const { r } = await fetchUp(u, headers, null, ac.signal);
      if (!r.ok) return res.status(r.status).send('Upstream error');
      const text = await r.text();
      sendM3u8(res, text, r.url || u, req.query.h);
    } catch (e) {
      if (!ac.signal.aborted && !res.headersSent) res.status(502).send('Upstream error');
    }
  }

  app.get('/proxy', auth, async (req, res) => {
    const u = req.query.u;
    if (!(await safeUrl(u))) return res.status(400).send('Bad url');
    const headers = { ...decodeHeaders(req.query.h) };
    const ac = new AbortController();
    res.on('close', () => { try { if (!ac.signal.aborted) ac.abort(); } catch {} });
    if (req.query.x === '.m3u8' || /\.m3u8(\?|#|$)/i.test(u)) return serveM3u8(req, res, u, headers, ac);

    const key = keyOf(u, headers);
    const wantsRange = !!req.headers.range;
    let meta = metaCache.get(key);
    if (meta && Date.now() - meta.t > 600000) meta = null;
    try {
      // Plain request or the very first bytes of a source we have not seen yet: go straight to the host (nothing waits for a probe) and learn from the answer.
      if (!meta && (!wantsRange || /^bytes=0-/.test(req.headers.range))) {
        const { r, usedClean } = await fetchUp(u, headers, wantsRange ? { Range: req.headers.range } : null, ac.signal);
        if (r.status >= 400) { res.status(r.status === 416 ? 416 : 502).end(); try { r.body && r.body.cancel(); } catch {} return; }
        const upHdr = usedClean ? cleanHeaders() : headers;
        const ctRaw = r.headers.get('content-type') || '';
        if (/mpegurl/i.test(ctRaw) && r.status === 200) {
          const text = await r.text();
          return sendM3u8(res, text, r.url || u, usedClean ? '' : req.query.h);
        }
        const cr = /\/(\d+)$/.exec(r.headers.get('content-range') || '');
        const cl = +(r.headers.get('content-length') || 0);
        const type = mimeFor(ctRaw, u);
        let size = 0, ranges = false;
        if (r.status === 206 && cr) { size = +cr[1]; ranges = true; } else if (r.status === 200) size = cl;
        if (size) metaCache.set(key, { size, ranges, type, final: r.url || u, clean: usedClean, t: Date.now() });
        res.set({ 'Content-Type': type, 'Cache-Control': 'no-cache' });
        if (size) {
          // known size: always answer in the player's own language (206 for a ranged request) so the whole timeline is seekable
          const req0 = parseRange(req.headers.range, size) || { start: 0, end: size - 1 };
          if (r.status === 206 && ranges) {
            res.status(206).set({ 'Accept-Ranges': 'bytes', 'Content-Range': `bytes ${req0.start}-${req0.end}/${size}`, 'Content-Length': String(req0.end - req0.start + 1) });
            res.flushHeaders();
            await streamRange(r.url || u, upHdr, req0.start, req0.end, res, ac, r);
            return res.end();
          }
          // host ignored the range (200): the body is the whole file starting at byte 0
          res.status(wantsRange ? 206 : 200).set({ 'Accept-Ranges': 'bytes', 'Content-Length': String(req0.end - req0.start + 1) });
          if (wantsRange) res.set('Content-Range', `bytes ${req0.start}-${req0.end}/${size}`);
          res.flushHeaders();
          const reader = r.body.getReader();
          let pos = 0;
          for (;;) {
            const { done, value } = await readWithTimeout(reader, 12000);
            if (done) break;
            let buf = Buffer.from(value.buffer, value.byteOffset, value.length);
            if (pos + buf.length - 1 > req0.end) buf = buf.subarray(0, req0.end - pos + 1);
            pos += buf.length;
            if (!res.write(buf)) await waitDrain(res);
            if (res.destroyed || pos > req0.end) { try { reader.cancel(); } catch {} break; }
          }
          return res.end();
        }
        // size unknown (live or chunked): pass it through as it comes
        res.status(r.status === 206 ? 200 : r.status);
        res.flushHeaders();
        const reader = r.body.getReader();
        for (;;) {
          const { done, value } = await readWithTimeout(reader, 12000);
          if (done) break;
          if (!res.write(Buffer.from(value.buffer, value.byteOffset, value.length))) await waitDrain(res);
          if (res.destroyed) break;
        }
        return res.end();
      }

      // A jump (or a source we already know): we need the size and whether ranges work.
      meta = meta || await getMeta(u, headers, ac.signal);
      const upHdr = meta.clean ? cleanHeaders() : headers;
      const size = meta.size;
      const rg = parseRange(req.headers.range, size) || (size ? { start: 0, end: size - 1 } : { start: 0, end: Infinity });
      if (size && (rg.start >= size || rg.start > rg.end)) return res.status(416).set('Content-Range', 'bytes */' + size).end();
      const target = meta.final || u;
      const len = size ? rg.end - rg.start + 1 : 0;
      const head = () => {
        res.status(wantsRange ? 206 : 200).set({ 'Content-Type': mimeFor(meta.type, u), 'Accept-Ranges': size ? 'bytes' : 'none', 'Cache-Control': 'no-cache' });
        if (size) res.set('Content-Length', String(len));
        if (wantsRange && size) res.set('Content-Range', `bytes ${rg.start}-${rg.end}/${size}`);
      };
      if (!meta.ranges) {
        if (!size) return res.status(502).send('This host cannot seek');
        res.__begin = () => { head(); res.flushHeaders(); };
        return await streamSkip(target, upHdr, rg.start, rg.end, res, ac);
      }
      // Large jump: parallel pieces. If any of them fails, carry on from the exact byte with one connection.
      if (size > 48 * 1024 * 1024 && rg.start > 0 && len > 8 * 1024 * 1024 && meta.par !== false) {
        const sent = { n: 0 };
        let began = false;
        try {
          await pump(target, upHdr, rg.start, rg.end, res, ac.signal, () => { began = true; head(); res.flushHeaders(); }, sent);
          return;
        } catch (e) {
          if (ac.signal.aborted || res.destroyed) return;
          meta.par = false; // this host does not like parallel requests: do not try again
          if (!began) { head(); res.flushHeaders(); }
          await streamRange(target, upHdr, rg.start + sent.n, rg.end, res, ac);
          return res.end();
        }
      }
      head();
      res.flushHeaders();
      await streamRange(target, upHdr, rg.start, rg.end, res, ac);
      return res.end();
    } catch (e) {
      if (ac.signal.aborted || e?.name === 'AbortError') return;
      if (!res.headersSent && !res.destroyed) { try { res.status(502).send('Upstream error'); } catch {} }
      else { try { res.destroy(); } catch {} }
    }
  });

  /* ---------------------------------------------------------------- hardware video encoder (only used when a stream must be re-encoded) ---------------------------------------------------------------- */
  // Each encoder is really tried on a tiny test picture, so a name that only exists inside ffmpeg but has no matching graphics card is never chosen.
  let hwReady = null;
  function detectHw() {
    if (hwReady) return hwReady;
    const tests = [
      ['nvenc', ['-c:v', 'h264_nvenc', '-preset', 'p1', '-tune', 'll']],
      ['qsv', ['-c:v', 'h264_qsv', '-preset', 'veryfast']],
      ['amf', ['-c:v', 'h264_amf', '-quality', 'speed']],
    ];
    hwReady = (async () => {
      for (const [name, enc] of tests) {
        const ok = await new Promise((resolve) => {
          execFile(FFMPEG, ['-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i', 'color=c=black:s=256x144:d=0.2', '-frames:v', '3', ...enc, '-pix_fmt', 'yuv420p', '-f', 'null', '-'], { timeout: 6000, windowsHide: true }, (err) => resolve(!err));
        });
        if (ok) { caps.hw = name; return name; }
      }
      caps.hw = 'none';
      return 'none';
    })();
    return hwReady;
  }
  const encArgs = (hw) => hw === 'nvenc' ? ['-c:v', 'h264_nvenc', '-preset', 'p1', '-tune', 'll', '-cq', '24', '-pix_fmt', 'yuv420p']
    : hw === 'qsv' ? ['-c:v', 'h264_qsv', '-preset', 'veryfast', '-global_quality', '24', '-pix_fmt', 'nv12']
    : hw === 'amf' ? ['-c:v', 'h264_amf', '-quality', 'speed', '-rc', 'cqp', '-qp_i', '24', '-qp_p', '24', '-pix_fmt', 'yuv420p']
    : ['-c:v', 'libx264', '-preset', 'ultrafast', '-tune', 'zerolatency', '-crf', '25', '-pix_fmt', 'yuv420p'];

  /* ---------------------------------------------------------------- conversion to HLS ---------------------------------------------------------------- */
  function probe(u, hs) {
    return new Promise((resolve) => {
      execFile(FFPROBE, ['-v', 'error', '-analyzeduration', '3000000', '-probesize', '5000000', ...(hs ? ['-headers', hs] : []), '-show_entries', 'stream=codec_type,codec_name,pix_fmt,channels', '-of', 'json', u], { timeout: 20000, windowsHide: true }, (err, out) => {
        // JSON, not CSV: ffprobe prints CSV fields in its own order (codec_name before codec_type), which the old parser got wrong
        // and so never found the codec; every stream was re-encoded even when it could simply be copied.
        let streams = [];
        try { streams = JSON.parse(out || '{}').streams || []; } catch {}
        const v = streams.find((s) => s.codec_type === 'video') || {};
        const a = streams.find((s) => s.codec_type === 'audio') || {};
        resolve({ codec: v.codec_name || '', pix: v.pix_fmt || '', acodec: a.codec_name || '', channels: +a.channels || 2 });
      });
    });
  }

  async function startJob(u, headers, aIdx = 0) {
    const aSel = Math.max(0, Math.min(31, parseInt(aIdx, 10) || 0));
    const id = crypto.createHash('sha1').update(u + JSON.stringify(headers) + (caps.hevc ? 'h' : '') + '|a' + aSel).digest('hex').slice(0, 16);
    let job = jobs.get(id);
    if (job) { job.last = Date.now(); return job; }
    const dir = path.join(tmp, id);
    fs.rmSync(dir, { recursive: true, force: true });
    fs.mkdirSync(dir, { recursive: true });
    // One playback at a time: whatever is still converting for an earlier source is stopped first.
    killJobs(id);
    const hs = headerArg(headers);
    const [{ codec, pix, acodec, channels }, hw] = await Promise.all([probe(u, hs), detectHw()]);
    const hevcCopy = caps.hevc && codec === 'hevc' && /^yuv420p(10le)?$/i.test(pix);
    const copyVideo = (codec === 'h264' && (/^(yuv420p|yuvj420p|nv12)$/i.test(pix) || pix === '')) || hevcCopy;
    // Copy whenever the player can decode the video as it is (no quality loss, no CPU). Re-encode only when it cannot,
    // with the graphics card if one works, and at the original size (no downscale) in that case.
    const soft = hw === 'none';
    const args = ['-hide_banner', '-loglevel', 'error', '-analyzeduration', '2000000', '-probesize', '4000000',
      '-user_agent', BROWSER_UA,
      ...(copyVideo ? [] : ['-hwaccel', 'auto', '-threads', '0']),
      ...(hs ? ['-headers', hs] : []),
      '-reconnect', '1', '-reconnect_streamed', '1', '-reconnect_delay_max', '5', '-i', u,
      '-map', '0:v:0', '-map', `0:a:${aSel}?`, '-sn',
      ...(copyVideo ? ['-c:v', 'copy', ...(hevcCopy ? ['-tag:v', 'hvc1'] : [])] : [...encArgs(hw), ...(soft ? ['-vf', "scale='min(1920,iw)':-2"] : [])]),
      // Surround is kept (up to 5.1) instead of being folded down to stereo: DD+ 5.1 becomes AAC 5.1. Chromium cannot pass Dolby through, so this is the best it can play.
      ...(acodec === 'aac' ? ['-c:a', 'copy'] : ['-c:a', 'aac', '-ac', String(Math.max(1, Math.min(6, channels || 2))), '-b:a', (channels || 2) > 2 ? '384k' : '192k']),
      '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0', '-hls_playlist_type', 'event', '-hls_flags', 'independent_segments+temp_file',
      ...(hevcCopy ? ['-hls_segment_type', 'fmp4', '-hls_fmp4_init_filename', 'init.mp4', '-hls_segment_filename', path.join(dir, 'seg%05d.m4s')] : ['-hls_segment_filename', path.join(dir, 'seg%05d.ts')]),
      path.join(dir, 'index.m3u8')];
    const proc = spawn(FFMPEG, args, { stdio: ['ignore', 'ignore', 'pipe'], windowsHide: true });
    job = { id, dir, proc, last: Date.now(), done: false, err: '', mode: copyVideo ? 'copy' : hw };
    proc.stderr.on('data', (d) => { job.err = (job.err + d).slice(-800); });
    proc.on('error', (e) => { job.done = true; job.err = String(e); });
    proc.on('close', () => { job.done = true; });
    jobs.set(id, job);
    return job;
  }

  app.get('/stream.m3u8', auth, async (req, res) => {
    const u = req.query.u;
    if (!(await safeUrl(u))) return res.status(400).send('Bad url');
    try {
      const job = await startJob(u, decodeHeaders(req.query.h), req.query.a);
      const playlist = path.join(job.dir, 'index.m3u8');
      for (let i = 0; i < 450; i++) {
        if (fs.existsSync(playlist) && fs.readFileSync(playlist, 'utf8').includes('#EXTINF')) return res.redirect(302, `/hls/${job.id}/index.m3u8`);
        if (job.done) break;
        await sleep(80);
      }
      res.status(502).send('Could not start playback. ' + job.err);
    } catch { res.status(500).send('Error'); }
  });

  app.use('/hls/:id', (req, res, next) => {
    const j = jobs.get(req.params.id);
    if (j) { j.last = Date.now(); const m = /seg0*(\d+)\.(?:ts|m4s)$/.exec(req.path); if (m) j.maxSeg = Math.max(j.maxSeg || 0, +m[1]); }   // how far the viewer has got
    res.set('Cache-Control', 'no-cache'); next();
  });

  // Disk safety for long conversions: when a conversion's files pass 4 GB, the parts far BEHIND the viewer (more than the last 15 minutes) are deleted,
  // oldest first, down to 3 GB. Past 12 GB the conversion stops running ahead. Nothing near the playhead is ever touched.
  function trimBehind(j) {
    if (!j.dir || !fs.existsSync(j.dir)) return;
    const files = fs.readdirSync(j.dir).filter((f) => /^seg\d+\.(ts|m4s)$/.test(f));
    let total = 0;
    const sized = files.map((f) => { let n = 0; try { n = fs.statSync(path.join(j.dir, f)).size; } catch {} total += n; return [f, n]; });
    const CAP = 4 * 1024 ** 3, KEEP = 450;   // 450 segments of 2 s = 15 minutes
    if (total > 12 * 1024 ** 3 && !j.done) { try { j.proc.kill('SIGKILL'); } catch {} }
    if (total <= CAP) return;
    const lim = (j.maxSeg || 0) - KEEP;
    sized.sort((a, b) => (a[0] < b[0] ? -1 : 1));
    for (const [f, n] of sized) {
      if (+/\d+/.exec(f)[0] >= lim || total <= CAP * 0.75) break;
      try { fs.unlinkSync(path.join(j.dir, f)); total -= n; } catch {}
    }
  }
  app.use('/hls', express.static(tmp));
  // the merged bundles have the content hash in their name, so the app never has to ask again whether they changed
  app.use(express.static(www, { setHeaders: (res, p) => { if (/[\\/]k0?\.[0-9a-f]{8}\.(js|css)$/.test(p)) res.setHeader('Cache-Control', 'public, max-age=31536000, immutable'); } }));

  setInterval(() => {
    const now = Date.now();
    for (const [id, j] of jobs) {
      if (!j.done && now - j.last > 5 * 60000) j.proc.kill('SIGKILL');
      if (now - j.last > 2 * 3600000) { fs.rmSync(j.dir, { recursive: true, force: true }); jobs.delete(id); }
      else { try { trimBehind(j); } catch {} }
    }
    for (const [k, m] of metaCache) if (now - m.t > 900000) metaCache.delete(k);
    for (const [k, m] of trackCache) if (now - m.t > 900000) trackCache.delete(k);
  }, 60000).unref();

  return new Promise((resolve, reject) => {
    const tryListen = (p) => {
      const s = app.listen(p, '127.0.0.1', () => { app.locals.port = p; detectHw().catch(() => {}); resolve({ port: p, key: KEY, server: s, killAll: () => killJobs() }); });
      s.on('error', (e) => { if (e.code === 'EADDRINUSE' && p < port + 10) tryListen(p + 1); else reject(e); });
    };
    tryListen(port);
  });
}

module.exports = { startServer };
