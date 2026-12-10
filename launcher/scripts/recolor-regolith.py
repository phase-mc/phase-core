# Перекраска встроенных ассетов Phase Core в палитру «Реголит» (docs/design-system.md).
# Форма пикселей не меняется — только цвет:
#   тёмные синие  -> графит #2A2A2F..#44444D (порядок яркости сохраняется);
#   насыщенный синий акцент -> «Солнце» #F2B65A и его оттенки;
#   светлые голубые блики -> «Кость» #E9E4DA и её оттенки.
# Запуск (из launcher/): python scripts/recolor-regolith.py [--preview <папка>]
# Запускать один раз — по синим исходникам, которые выдаёт scripts/generate-phase-assets.mjs.
import colorsys
import os
import sys

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FILES = [os.path.join("src", "assets", "skins", "phase-default.png")] + [
    os.path.join("src", "assets", "capes", f) for f in ("new-moon.png", "crescent.png", "full-moon.png", "eclipse.png")
]

GRAPHITE_LO = (0x2A, 0x2A, 0x2F)
GRAPHITE_HI = (0x44, 0x44, 0x4D)
SUN_HSV = colorsys.rgb_to_hsv(0xF2 / 255, 0xB6 / 255, 0x5A / 255)
BONE_HSV = colorsys.rgb_to_hsv(0xE9 / 255, 0xE4 / 255, 0xDA / 255)


def luma(r, g, b):
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def classify(r, g, b):
    h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
    if v > 0.55 and s > 0.45:
        return "accent", s, v
    if v > 0.5:
        return "pale", s, v
    return "dark", s, v


def recolor(path):
    im = Image.open(path).convert("RGBA")
    px = im.load()
    w, h = im.size
    darks = [luma(*px[x, y][:3]) for y in range(h) for x in range(w) if px[x, y][3] and classify(*px[x, y][:3])[0] == "dark"]
    lo, hi = (min(darks), max(darks)) if darks else (0, 1)
    span = max(1e-6, hi - lo)
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            kind, s, v = classify(r, g, b)
            if kind == "dark":
                t = (luma(r, g, b) - lo) / span
                c = tuple(round(GRAPHITE_LO[i] + (GRAPHITE_HI[i] - GRAPHITE_LO[i]) * t) for i in range(3))
            elif kind == "accent":
                hh, ss, vv = SUN_HSV
                # насыщенность и яркость относительно чистого акцента #2F5BFF (s 0.82, v 1.0)
                rr, gg, bb = colorsys.hsv_to_rgb(hh, min(1, ss * s / 0.82), min(1, vv * v))
                c = (round(rr * 255), round(gg * 255), round(bb * 255))
            else:
                hh, ss, vv = BONE_HSV
                rr, gg, bb = colorsys.hsv_to_rgb(hh, ss, min(1, vv * v))
                c = (round(rr * 255), round(gg * 255), round(bb * 255))
            px[x, y] = (*c, a)
    im.save(path, optimize=True)
    return im


def main():
    os.chdir(ROOT)
    preview = sys.argv[sys.argv.index("--preview") + 1] if "--preview" in sys.argv else None
    images = [(f, recolor(f)) for f in FILES]
    if preview:
        os.makedirs(preview, exist_ok=True)
        sheet = Image.new("RGBA", (64 * 10 + 64 * 8 * 4 + 60, 64 * 10 + 20), (120, 120, 120, 255))
        x = 10
        for _, im in images:
            s = 10 if im.size[1] == 64 else 8
            big = im.resize((im.size[0] * s, im.size[1] * s), Image.NEAREST)
            sheet.alpha_composite(big, (x, 10))
            x += big.size[0] + 10
        sheet.save(os.path.join(preview, "assets-after.png"))
    for f, _ in images:
        print("recolored", f)


if __name__ == "__main__":
    main()
