#!/usr/bin/env node
/* Kinora bundler: www/ -> www-dist/
   The app loads ~90 separate CSS and JS files. Every one is a request to open, read, parse and run in order, which is what makes starting and
   changing pages feel laggy (most of all on phones). This script builds a copy of www/ where:
     - every local stylesheet is ONE file            k.<hash>.css
     - the two big inline scripts of index.html are  k0.<hash>.js   (so they are cached and parsed once, and index.html stays small)
     - every local script after them is ONE file     k.<hash>.js
   Order is kept exactly (it matters: the files patch each other). config.js and capacitor.js stay separate on purpose (deploy-time settings and the
   native bridge). Original sources are never touched: edit www/ as before, run this, and ship www-dist/.

   Used by: the Windows app (electron/main.js loads www-dist when it exists), the Android build (capacitor webDir), Cloudflare Workers (wrangler.toml)
   and Vercel. Flags:  --minify  (needs the esbuild package; shrinks JS and CSS further)   --keep-inline  (do not move the inline scripts out) */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const ROOT = process.env.KINORA_ROOT ? path.resolve(process.env.KINORA_ROOT) : path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const SRC = path.join(ROOT, 'www');
const OUT = path.join(ROOT, 'www-dist');
const MINIFY = process.argv.includes('--minify');
const KEEP_INLINE = process.argv.includes('--keep-inline');

const die = (m) => { console.error('bundle: ' + m); process.exit(1); };
const rd = (f) => { const p = path.join(SRC, f); if (!fs.existsSync(p)) die('missing file referenced by index.html: ' + f); return fs.readFileSync(p, 'utf8'); };
const hash = (s) => crypto.createHash('sha1').update(s).digest('hex').slice(0, 8);
const isLocal = (u) => !!u && !/^([a-z][a-z0-9+.-]*:)?\/\//i.test(u) && !/^(data|blob|javascript):/i.test(u);
const attr = (tag, name) => { const m = new RegExp('\\b' + name + '\\s*=\\s*["\']([^"\']*)["\']', 'i').exec(tag); return m ? m[1] : null; };

if (!fs.existsSync(path.join(SRC, 'index.html'))) die('www/index.html not found');
let html = rd('index.html');

/* ---------------------------------------------------------------- 1. find what to merge */
const edits = []; // { start, end, text }
const cssFiles = [], jsFiles = [];

// stylesheets: every local one after the last inline <style> block (so the cascade order cannot change)
const lastStyleEnd = html.lastIndexOf('</style>');
const cssTags = [];
for (const m of html.matchAll(/<link\b[^>]*>/gi)) {
  if (m.index < lastStyleEnd) continue;
  if (!/\brel\s*=\s*["']stylesheet["']/i.test(m[0]) || /\bmedia\s*=/i.test(m[0])) continue;
  const href = attr(m[0], 'href');
  if (!isLocal(href)) continue;
  cssTags.push({ start: m.index, end: m.index + m[0].length });
  cssFiles.push(href.split('?')[0]);
}

// scripts
const scripts = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)].map((m) => ({ start: m.index, end: m.index + m[0].length, attrs: m[1], body: m[2] }));
const bigInline = KEEP_INLINE ? [] : scripts.filter((s) => !/\bsrc\s*=/i.test(s.attrs) && !/\btype\s*=\s*["'](?!text\/javascript|application\/javascript)/i.test(s.attrs) && s.body.length > 4000);
const tailStart = bigInline.length ? bigInline[bigInline.length - 1].end : (scripts.find((s) => /\bsrc\s*=\s*["']config\.js/i.test(s.attrs)) || { start: 0 }).start;
const KEEP_SEPARATE = /(^|\/)(config|capacitor|kguard)\.js$/i;
const jsTags = scripts.filter((s) => {
  if (s.start < tailStart) return false;
  const src = attr(s.attrs, 'src');
  if (!isLocal(src) || /\b(defer|async)\b/i.test(s.attrs) || /\btype\s*=/i.test(s.attrs)) return false;
  return !KEEP_SEPARATE.test(src.split('?')[0]);
});
jsTags.forEach((s) => jsFiles.push(attr(s.attrs, 'src').split('?')[0]));

/* ---------------------------------------------------------------- 2. build the bundles */
let esbuild = null;
if (MINIFY) { try { esbuild = await import('esbuild'); } catch { console.warn('bundle: esbuild is not installed, skipping minify (npm i -D esbuild)'); } }
const stripCss = (s) => s.replace(/\/\*[\s\S]*?\*\//g, '').replace(/\n{2,}/g, '\n');
const minCss = (s) => (esbuild ? esbuild.transformSync(s, { loader: 'css', minify: true }).code : stripCss(s));
const minJs = (s) => (esbuild ? esbuild.transformSync(s, { loader: 'js', minify: true, target: 'es2020', legalComments: 'none' }).code : s);

const cssText = minCss(cssFiles.map((f) => '\n' + rd(f)).join('\n'));
const jsText = minJs(jsFiles.map((f) => '\n;/* ' + f + ' */\n' + rd(f)).join('\n'));
const cssName = 'k.' + hash(cssText) + '.css';
const jsName = 'k.' + hash(jsText) + '.js';

// the big inline scripts (they are consecutive: only white space between them)
let inlineName = null, inlineText = '';
if (bigInline.length) {
  for (let i = 1; i < bigInline.length; i++) if (html.slice(bigInline[i - 1].end, bigInline[i].start).trim()) die('the inline scripts of index.html are not next to each other; run with --keep-inline');
  inlineText = minJs(bigInline.map((s) => s.body).join('\n;\n'));
  inlineName = 'k0.' + hash(inlineText) + '.js';
}

/* ---------------------------------------------------------------- 3. rewrite index.html */
cssTags.forEach((t, i) => edits.push({ ...t, text: i === 0 ? '<link rel="stylesheet" href="' + cssName + '">' : '' }));
jsTags.forEach((t, i) => edits.push({ start: t.start, end: t.end, text: i === 0 ? '<script src="' + jsName + '"></script>' : '' }));
bigInline.forEach((t, i) => edits.push({ start: t.start, end: t.end, text: i === 0 ? '<script src="' + inlineName + '"></script>' : '' }));
edits.sort((a, b) => b.start - a.start).forEach((e) => { html = html.slice(0, e.start) + e.text + html.slice(e.end); });
html = html.replace(/\n{3,}/g, '\n\n');

/* ---------------------------------------------------------------- 4. write www-dist */
fs.rmSync(OUT, { recursive: true, force: true });
fs.cpSync(SRC, OUT, { recursive: true });
fs.writeFileSync(path.join(OUT, 'index.html'), html);
fs.writeFileSync(path.join(OUT, cssName), cssText);
fs.writeFileSync(path.join(OUT, jsName), jsText);
if (inlineName) fs.writeFileSync(path.join(OUT, inlineName), inlineText);

// remove the merged sources from the copy, unless another page of the site still uses them
const used = new Set();
const scan = (txt) => { for (const m of txt.matchAll(/(?:src|href)\s*=\s*["']([^"'#?]+\.(?:js|css))/gi)) if (isLocal(m[1])) used.add(path.normalize(m[1]).replace(/^[\\/]+/, '')); };
scan(html);
for (const f of fs.readdirSync(SRC)) if (/\.html?$/i.test(f) && f !== 'index.html') scan(fs.readFileSync(path.join(SRC, f), 'utf8'));
let removed = 0;
for (const f of new Set([...cssFiles, ...jsFiles])) { const n = path.normalize(f); if (!used.has(n)) { try { fs.rmSync(path.join(OUT, n)); removed++; } catch {} } }

// Cloudflare Workers serves the single-page fallback from wrangler.toml, so the Pages-style rewrite file is dropped
try { fs.rmSync(path.join(OUT, '_redirects')); } catch {}

// cache rules: the hashed bundles never change under the same name, so they are cached for a year
const hdr = [
  '/*', '  X-Content-Type-Options: nosniff', '  Referrer-Policy: strict-origin-when-cross-origin', '  Permissions-Policy: camera=(), microphone=(), geolocation=()', '',
  '/index.html', '  Cache-Control: no-cache, must-revalidate', '',
  '/sw.js', '  Cache-Control: no-cache, must-revalidate', '',
  '/config.js', '  Cache-Control: no-cache, must-revalidate', '',
  '/manifest.json', '  Cache-Control: public, max-age=3600', '',
  '/k.*', '  Cache-Control: public, max-age=31536000, immutable', '',
  '/k0.*', '  Cache-Control: public, max-age=31536000, immutable', '',
  '/*.png', '  Cache-Control: public, max-age=86400, stale-while-revalidate=604800', '',
].join('\n');
fs.writeFileSync(path.join(OUT, '_headers'), hdr);

// service worker: the shell is the page + the three bundles; the bundles are served from the cache first (their names change when their content does)
const sw = `// Kinora service worker (generated by scripts/bundle.mjs): lets the installed web app open offline and pick up updates.
const C='kinora-${hash(cssText + jsText + inlineText + html)}',SHELL=['./','./index.html','./manifest.json','./icon-192.png','./icon-512.png','./${cssName}',${inlineName ? "'./" + inlineName + "'," : ''}'./${jsName}'];
const HASHED=/\\/k0?\\.[0-9a-f]{8}\\.(?:js|css)$/;
self.addEventListener('install',e=>{e.waitUntil(caches.open(C).then(c=>c.addAll(SHELL)).then(()=>self.skipWaiting()))});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(x=>x!==C).map(x=>caches.delete(x)))).then(()=>self.clients.claim()))});
self.addEventListener('fetch',e=>{
  const r=e.request;
  if(r.method!=='GET'||new URL(r.url).origin!==location.origin)return;
  if(HASHED.test(new URL(r.url).pathname)){e.respondWith(caches.match(r).then(m=>m||fetch(r).then(res=>{const cp=res.clone();caches.open(C).then(c=>c.put(r,cp));return res})));return}
  e.respondWith(fetch(r).then(res=>{const cp=res.clone();caches.open(C).then(c=>c.put(r,cp));return res}).catch(()=>caches.match(r).then(m=>m||caches.match('./index.html'))));
});
`;
fs.writeFileSync(path.join(OUT, 'sw.js'), sw);

/* ---------------------------------------------------------------- 5. report */
const kb = (n) => (n / 1024).toFixed(0) + ' KB';
console.log('bundle: ' + cssFiles.length + ' stylesheets -> ' + cssName + ' (' + kb(cssText.length) + ')');
console.log('bundle: ' + jsFiles.length + ' scripts     -> ' + jsName + ' (' + kb(jsText.length) + ')');
if (inlineName) console.log('bundle: ' + bigInline.length + ' inline scripts -> ' + inlineName + ' (' + kb(inlineText.length) + ')');
console.log('bundle: index.html is now ' + kb(html.length) + '; ' + removed + ' merged source files left out of www-dist; wrote ' + path.relative(ROOT, OUT));
