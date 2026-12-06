// Builds every Kinora logo asset from YOUR original logo image (assets/kinora-source.png): launcher icons, splash, Windows icon, website icons and the
// transparent logo the app shows in its header, loader and splash.   Run:  npm i --no-save sharp && node scripts/make-brand.mjs
//
// What it does to the image (the design is not changed):
//   1. finds the mark on the black background and crops it with a little space around it
//   2. lifts the dark greys a little (gamma 0.78, gain 1.12) so the ribbon stays readable on dark screens and at small sizes
//   3. icon version: the mark centred on black. App version: the same mark on a TRANSPARENT background (white with the picture's brightness as
//      opacity), so it sits cleanly on both the Default and the AMOLED theme.
import sharp from 'sharp';
import { mkdirSync, existsSync } from 'node:fs';

const SRC = process.argv[2] || 'assets/kinora-source.png';
if (!existsSync(SRC)) {
  console.error('make-brand: ' + SRC + ' not found. Put your logo image there (the Kinora.png with the folded play mark on black) and run this again.');
  process.exit(1);
}

// ---------------------------------------------------------------- 1. crop the mark
const { data, info } = await sharp(SRC).removeAlpha().raw().toBuffer({ resolveWithObject: true });
const W = info.width, H = info.height, C = info.channels; // C = 3
let x0 = W, y0 = H, x1 = 0, y1 = 0;
for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
  const i = (y * W + x) * C;
  if ((data[i] + data[i + 1] + data[i + 2]) / 3 > 10) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
}
const bw = x1 - x0 + 1, bh = y1 - y0 + 1, pad = Math.round(0.05 * Math.max(bw, bh));
const S = Math.max(bw, bh) + 2 * pad;           // square canvas around the mark
const ox = Math.round((S - bw) / 2), oy = Math.round((S - bh) / 2);

// ---------------------------------------------------------------- 2. lifted brightness (0-255) on the square canvas
const lum = new Float32Array(S * S);
for (let y = 0; y < bh; y++) for (let x = 0; x < bw; x++) {
  const i = ((y + y0) * W + (x + x0)) * C;
  const v = ((data[i] + data[i + 1] + data[i + 2]) / 3) / 255;
  lum[(y + oy) * S + (x + ox)] = Math.min(1, Math.pow(v, 0.78) * 1.12) * 255;
}
// icon source: lifted grey on black
const icon = Buffer.alloc(S * S * 3);
for (let k = 0; k < S * S; k++) { const v = Math.round(lum[k]); icon[k * 3] = v; icon[k * 3 + 1] = v; icon[k * 3 + 2] = v; }
// app logo: white, opacity = brightness
const logo = Buffer.alloc(S * S * 4);
for (let k = 0; k < S * S; k++) { logo[k * 4] = 255; logo[k * 4 + 1] = 255; logo[k * 4 + 2] = 255; logo[k * 4 + 3] = Math.min(255, Math.round(lum[k] * 1.18)); }

const iconImg = () => sharp(icon, { raw: { width: S, height: S, channels: 3 } });
const logoImg = () => sharp(logo, { raw: { width: S, height: S, channels: 4 } });
const png = { compressionLevel: 9 };
const wrote = (n) => console.log('wrote', n);

mkdirSync('assets', { recursive: true });
mkdirSync('build', { recursive: true });
mkdirSync('www', { recursive: true });

// a square canvas of `size` with the mark `ratio` of its height in the middle
const onBlack = async (size, ratio, bg = { r: 0, g: 0, b: 0 }) =>
  sharp({ create: { width: size, height: size, channels: 3, background: bg } })
    .composite([{ input: await iconImg().resize(Math.round(size * ratio), Math.round(size * ratio)).png().toBuffer(), gravity: 'centre' }]).png(png).toBuffer();
const transparent = async (size, ratio, bg) =>
  sharp({ create: { width: size, height: size, channels: 4, background: bg || { r: 0, g: 0, b: 0, alpha: 0 } } })
    .composite([{ input: await logoImg().resize(Math.round(size * ratio), Math.round(size * ratio)).png().toBuffer(), gravity: 'centre' }]).png(png).toBuffer();
const save = async (name, buf) => { await sharp(buf).toFile(name); wrote(name); };

// ---------------------------------------------------------------- launcher + store + Windows
await save('assets/icon-only.png', await onBlack(1024, 0.74));
await save('build/icon.png', await onBlack(1024, 0.74));
// Android adaptive icon: a solid background and the mark on transparent (the visible area is the middle two thirds, so the mark stays inside it)
await save('assets/icon-background.png', await sharp({ create: { width: 1024, height: 1024, channels: 3, background: { r: 0, g: 0, b: 0 } } }).png(png).toBuffer());
await save('assets/icon-foreground.png', await transparent(1024, 0.58));
// splash (same dark colour as the app)
const splash = await transparent(2732, 0.28, { r: 7, g: 8, b: 11, alpha: 1 });
await save('assets/splash.png', splash);
await save('assets/splash-dark.png', splash);

// ---------------------------------------------------------------- website + app
await save('www/icon-512.png', await onBlack(512, 0.74));
await save('www/icon-192.png', await onBlack(192, 0.76));
await save('www/apple-touch-icon.png', await onBlack(180, 0.76));
await save('www/logo.png', await logoImg().resize(256, 256).png(png).toBuffer());      // header, loader, splash
await save('www/favicon.png', await logoImg().resize(64, 64).png(png).toBuffer());      // browser tab
console.log('make-brand: done. Commit www/*.png, assets/*.png and build/icon.png.');
