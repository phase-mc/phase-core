"""Builds the static Inter TTFs of the Phase UI (assets/phase-core/font/inter) from the variable
Inter woff2 files of @fontsource-variable/inter (OFL-1.1): one instance per weight and optical size,
merged across the latin, latin-ext, cyrillic and cyrillic-ext subsets and cut to the glyphs the UI uses.

Usage: python tools/build_inter_fonts.py <fontsource files dir> <out dir>   (needs fonttools, brotli)
"""
import sys, os, io
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools.merge import Merger
src, out = sys.argv[1], sys.argv[2]
subsets = ["latin", "latin-ext", "cyrillic", "cyrillic-ext"]
variants = {"regular": (400, 14), "medium": (500, 14), "semibold": (600, 14), "bold": (700, 14),
            "display-semibold": (600, 32), "display-bold": (700, 32)}
os.makedirs(out, exist_ok=True)
tmp = os.path.join(out, "_tmp"); os.makedirs(tmp, exist_ok=True)
for name, (w, o) in variants.items():
    parts = []
    for s in subsets:
        f = TTFont(os.path.join(src, f"inter-{s}-opsz-normal.woff2"))
        f = instancer.instantiateVariableFont(f, {"wght": w, "opsz": o})
        for t in ["GSUB", "GPOS", "GDEF", "STAT", "fvar", "avar", "HVAR", "MVAR", "gvar"]:
            if t in f: del f[t]
        f.flavor = None
        p = os.path.join(tmp, f"{name}-{s}.ttf"); f.save(p); parts.append(p)
    m = Merger().merge(parts)
    m["name"].setName(f"Phase Inter {name}", 4, 3, 1, 0x409)
    dst = os.path.join(out, f"inter-{name}.ttf"); m.save(dst)
    print(name, os.path.getsize(dst), len(m.getBestCmap()))

from fontTools import subset
ranges = [(0x20,0x7E),(0xA0,0xFF),(0x100,0x17F),(0x400,0x45F),(0x490,0x491),(0x2010,0x2027),(0x2030,0x203A),
          (0x2116,0x2116),(0x2122,0x2122),(0x20AC,0x20AC),(0x2190,0x2193),(0x2212,0x2212),(0x2713,0x2713)]
uni = [c for a,b in ranges for c in range(a,b+1)]
for name in variants:
    p = os.path.join(out, f"inter-{name}.ttf")
    f = TTFont(p)
    o = subset.Options(); o.layout_features = []; o.hinting = False; o.notdef_outline = True; o.name_IDs = ['*']
    s = subset.Subsetter(o); s.populate(unicodes=uni); s.subset(f); f.save(p)
    print("subset", name, os.path.getsize(p), len(f.getBestCmap()))
