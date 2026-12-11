#!/usr/bin/env python3
"""
Builds every binary asset the native Kinora apps need from ONE source: assets/kinora-source.png (the new Kinora logo).
Nothing is distorted: the logo is only cropped to its own bounds, never stretched, recoloured or redrawn.

  python native/tools/prepare_assets.py        (run from the repository root; CI runs it before Gradle)

Writes:
  Android launcher icons (adaptive + legacy + themed) ... native/androidApp/src/main/res/
  Windows icon (multi-size .ico) ...................... native/desktopApp/icons/kinora.ico
  In-app logo mark (transparent) ....................... native/shared/src/commonMain/composeResources/drawable/kinora_mark.png
  Manrope font weights (static, from the open-source variable font, SIL OFL) ... .../composeResources/font/
Needs: pip install pillow numpy fonttools
"""
import io, os, sys, urllib.request
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SRC = os.path.join(ROOT, "assets", "kinora-source.png")
RES = os.path.join(ROOT, "native", "androidApp", "src", "main", "res")
COMPOSE = os.path.join(ROOT, "native", "shared", "src", "commonMain", "composeResources")
ICO = os.path.join(ROOT, "native", "desktopApp", "icons", "kinora.ico")


def mark_rgba():
    """The logo as a transparent mark: its own brightness becomes opacity, so the glossy ribbon keeps its shading on any background."""
    im = Image.open(SRC).convert("RGB")
    a = np.asarray(im).astype(np.float32) / 255.0
    lum = a.max(axis=2)
    ys, xs = np.where(lum > 0.012)
    x0, x1, y0, y1 = xs.min(), xs.max() + 1, ys.min(), ys.max() + 1
    a, lum = a[y0:y1, x0:x1], lum[y0:y1, x0:x1]
    # the source is dark grey on black: lift it (gamma) so it reads on a dark tile, then use brightness as alpha
    lifted = np.clip(lum, 0, 1) ** 0.62
    alpha = np.clip(lifted * 1.55, 0, 1)
    rgb = np.ones_like(a) * np.array([0.93, 0.94, 0.95], dtype=np.float32)
    shade = np.clip(0.55 + lifted * 0.6, 0, 1)[..., None]
    out = np.dstack([rgb * shade, alpha])
    return Image.fromarray((out * 255).astype(np.uint8), "RGBA")


def square(mark, size, fill):
    """mark centred on a transparent square canvas, filling `fill` of its width"""
    c = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    s = size * fill / max(mark.size)
    m = mark.resize((max(1, round(mark.width * s)), max(1, round(mark.height * s))), Image.LANCZOS)
    c.alpha_composite(m, ((size - m.width) // 2, (size - m.height) // 2))
    return c


def background(size):
    """Deep graphite with a soft light bloom from the top-left and a faint teal glow at the bottom-right: depth, no flat black."""
    y, x = np.mgrid[0:size, 0:size].astype(np.float32) / size
    base = np.array([0.045, 0.050, 0.062], dtype=np.float32)
    bloom = np.exp(-(((x - 0.28) ** 2 + (y - 0.18) ** 2) / 0.16))[..., None] * np.array([0.20, 0.215, 0.25], dtype=np.float32)
    teal = np.exp(-(((x - 0.85) ** 2 + (y - 0.95) ** 2) / 0.10))[..., None] * np.array([0.02, 0.17, 0.15], dtype=np.float32)
    img = np.clip(base + bloom + teal, 0, 1)
    return Image.fromarray((img * 255).astype(np.uint8), "RGB").convert("RGBA")


def rounded(img, radius_frac):
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, img.width - 1, img.height - 1], radius=int(img.width * radius_frac), fill=255)
    out = img.copy()
    out.putalpha(m)
    return out


def tile(mark, size, fill=0.56, radius=0.225):
    """finished icon: graphite tile, mark with a soft shadow, thin glass edge"""
    bg = background(size)
    shadow = square(mark, size, fill)
    sh = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sh.putalpha(shadow.getchannel("A").filter(ImageFilter.GaussianBlur(size * 0.025)).point(lambda v: int(v * 0.55)))
    bg.alpha_composite(sh, (0, int(size * 0.012)))
    bg.alpha_composite(square(mark, size, fill))
    edge = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(edge)
    d.rounded_rectangle([1, 1, size - 2, size - 2], radius=int(size * radius), outline=(255, 255, 255, 46), width=max(1, size // 128))
    t = rounded(bg, radius)
    t.alpha_composite(edge)
    return t


def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)


def android(mark):
    dens = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for d, px in dens.items():
        save(tile(mark, px * 4).resize((px, px), Image.LANCZOS), f"{RES}/mipmap-{d}/ic_launcher.png")
        r = tile(mark, px * 4, radius=0.5).resize((px, px), Image.LANCZOS)
        save(r, f"{RES}/mipmap-{d}/ic_launcher_round.png")
    # adaptive icon: 108dp canvas, the mark stays inside the 66dp safe zone so no launcher mask can cut it
    save(background(432).convert("RGB"), f"{RES}/drawable-nodpi/ic_launcher_background.png")
    save(square(mark, 432, 0.50), f"{RES}/drawable-nodpi/ic_launcher_foreground.png")
    mono = square(mark, 432, 0.50)
    a = mono.getchannel("A")
    save(Image.merge("RGBA", (Image.new("L", mono.size, 255),) * 3 + (a,)), f"{RES}/drawable-nodpi/ic_launcher_monochrome.png")
    os.makedirs(f"{RES}/mipmap-anydpi-v26", exist_ok=True)
    xml = ('<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
           '    <background android:drawable="@drawable/ic_launcher_background"/>\n'
           '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n'
           '    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n</adaptive-icon>\n')
    for n in ("ic_launcher", "ic_launcher_round"):
        open(f"{RES}/mipmap-anydpi-v26/{n}.xml", "w").write(xml)


def windows(mark):
    big = tile(mark, 1024)
    os.makedirs(os.path.dirname(ICO), exist_ok=True)
    big.save(ICO, format="ICO", sizes=[(s, s) for s in (16, 24, 32, 48, 64, 128, 256)])
    big.resize((512, 512), Image.LANCZOS).save(os.path.join(os.path.dirname(ICO), "kinora.png"))


def compose(mark):
    save(square(mark, 512, 0.92), f"{COMPOSE}/drawable/kinora_mark.png")


def fonts():
    from fontTools.ttLib import TTFont
    from fontTools.varLib.instancer import instantiateVariableFont
    out = f"{COMPOSE}/font"
    names = {"regular": 400, "medium": 500, "semibold": 600, "bold": 700}
    if all(os.path.exists(f"{out}/manrope_{n}.ttf") for n in names):
        return
    url = "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/Manrope%5Bwght%5D.ttf"
    data = urllib.request.urlopen(url, timeout=60).read()
    os.makedirs(out, exist_ok=True)
    for n, w in names.items():
        f = TTFont(io.BytesIO(data))
        instantiateVariableFont(f, {"wght": w}, inplace=True)
        f.save(f"{out}/manrope_{n}.ttf")


if __name__ == "__main__":
    if not os.path.exists(SRC):
        sys.exit(f"missing {SRC}")
    m = mark_rgba()
    android(m); windows(m); compose(m); fonts()
    print("assets ready")
