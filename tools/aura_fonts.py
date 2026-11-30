#!/usr/bin/env python3
"""
GENERA las fuentes propias de Aura (app/src/main/res/font/clock_aura_*.ttf).

Cada carácter se dibuja como un esqueleto de trazos en una cuadrícula (alto de mayúsculas = 100,
y hacia arriba) y cada estilo lo «viste» de otra forma: línea fina, tubo de neón, esténcil art déco,
constelación de puntos, pluma caligráfica o trazo grabado. Las minúsculas son versalitas (mayúsculas
más bajas). Son diseños originales de Aura: no copian ninguna fuente existente.

Uso:  python3 tools/aura_fonts.py            (regenera los .ttf)
      python3 tools/aura_fonts.py --muestra salida.png "Texto"
Requiere: pip install fonttools shapely pillow
"""
import math
import os
import sys

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from shapely.geometry import LineString, MultiPolygon, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union
from shapely import affinity

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "res", "font")


def arc(cx, cy, rx, ry, a0, a1, n=None):
    n = n or max(8, int(abs(a1 - a0) / 4))
    return [(cx + rx * math.cos(math.radians(a0 + (a1 - a0) * i / n)),
             cy + ry * math.sin(math.radians(a0 + (a1 - a0) * i / n))) for i in range(n + 1)]


# ---------------------------------------------------------------- esqueletos
# carácter -> (ancho, [trazos], [puntos])  ·  trazo = lista de (x, y)
SK = {}


def g(ch, w, strokes, dots=()):
    SK[ch] = (w, [list(s) for s in strokes], list(dots))


# Números (ancho 60)
g("0", 60, [arc(30, 50, 26, 46, 90, 450)])
g("1", 60, [[(17, 82), (31, 96), (31, 4)]])
g("2", 60, [arc(30, 72, 24, 24, 165, -35) + [(5, 4), (56, 4)]])
g("3", 60, [arc(30, 74, 23, 22, 155, -90) + arc(30, 28, 26, 24, 90, -155)[1:]])
g("4", 60, [[(44, 4), (44, 96), (4, 30), (58, 30)]])
g("5", 60, [[(53, 96), (11, 96), (8, 54)] + arc(30, 31, 25, 27, 140, -150)[1:]])
g("6", 60, [arc(58, 40, 53, 56, 104, 180), arc(30, 30, 25, 26, 0, 360)])
g("7", 60, [[(4, 96), (56, 96), (22, 4)]])
g("8", 60, [arc(30, 75, 21, 21, 270, 630), arc(30, 28, 25, 26, 90, 450)])
g("9", 60, [[(60 - x, 100 - y) for x, y in s] for s in SK["6"][1]])

# Mayúsculas (alto 100)
g("A", 60, [[(4, 0), (30, 100), (56, 0)], [(13, 34), (47, 34)]])
g("B", 56, [[(8, 0), (8, 100), (30, 100)] + arc(30, 77, 21, 23, 90, -90)[1:] + [(8, 54)],
            [(8, 54), (31, 54)] + arc(31, 27, 23, 27, 90, -90)[1:] + [(8, 0)]])
g("C", 60, [arc(32, 50, 27, 47, 42, 318)])
g("D", 60, [[(8, 0), (8, 100), (24, 100)] + arc(24, 50, 30, 50, 90, -90)[1:] + [(8, 0)]])
g("E", 54, [[(50, 100), (8, 100), (8, 0), (50, 0)], [(8, 52), (42, 52)]])
g("F", 52, [[(50, 100), (8, 100), (8, 0)], [(8, 52), (42, 52)]])
g("G", 62, [arc(32, 50, 27, 47, 42, 360) + [(59, 50), (59, 8)], [(59, 46), (36, 46)]])
g("H", 60, [[(8, 0), (8, 100)], [(52, 0), (52, 100)], [(8, 52), (52, 52)]])
g("I", 24, [[(12, 0), (12, 100)]])
g("J", 50, [[(42, 100), (42, 30)] + arc(24, 30, 18, 26, 0, -180)[1:]])
g("K", 56, [[(8, 0), (8, 100)], [(52, 100), (8, 38)], [(23, 58), (54, 0)]])
g("L", 50, [[(8, 100), (8, 0), (48, 0)]])
g("M", 66, [[(7, 0), (7, 100), (33, 30), (59, 100), (59, 0)]])
g("N", 60, [[(8, 0), (8, 100), (52, 0), (52, 100)]])
g("O", 66, [arc(33, 50, 29, 47, 90, 450)])
g("P", 54, [[(8, 0), (8, 100), (30, 100)] + arc(30, 74, 21, 26, 90, -90)[1:] + [(8, 48)]])
g("Q", 66, [arc(33, 50, 29, 47, 90, 450), [(38, 22), (60, -4)]])
g("R", 56, [[(8, 0), (8, 100), (30, 100)] + arc(30, 74, 21, 26, 90, -90)[1:] + [(8, 48)], [(28, 48), (54, 0)]])
g("S", 56, [arc(28, 74, 21, 23, 25, 270) + arc(28, 27, 24, 24, 90, -150)[1:]])
g("T", 56, [[(2, 100), (54, 100)], [(28, 100), (28, 0)]])
g("U", 60, [[(8, 100), (8, 34)] + arc(30, 34, 22, 32, 180, 360)[1:] + [(52, 100)]])
g("V", 60, [[(3, 100), (30, 0), (57, 100)]])
g("W", 76, [[(3, 100), (19, 0), (38, 72), (57, 0), (73, 100)]])
g("X", 58, [[(5, 0), (53, 100)], [(5, 100), (53, 0)]])
g("Y", 58, [[(3, 100), (29, 52), (55, 100)], [(29, 52), (29, 0)]])
g("Z", 56, [[(6, 100), (50, 100), (6, 0), (50, 0)]])

# Signos
g(":", 24, [], [(12, 30), (12, 70)])
g(".", 22, [], [(11, 4)])
g(",", 22, [[(13, 4), (7, -14)]], [(11, 4)])
g("·", 22, [], [(11, 50)])
g("-", 40, [[(6, 44), (34, 44)]])
g("/", 42, [[(5, 0), (37, 100)]])
g("°", 34, [arc(17, 84, 10, 10, 90, 450)])
g("%", 66, [arc(16, 80, 11, 15, 90, 450), arc(50, 20, 11, 15, 90, 450), [(8, 0), (58, 100)]])
g("'", 18, [[(9, 100), (9, 76)]])
g("+", 50, [[(6, 46), (44, 46)], [(25, 27), (25, 65)]])
g("(", 30, [arc(34, 50, 22, 56, 120, 240)])
g(")", 30, [arc(-4, 50, 22, 56, 60, -60)])
g("!", 22, [[(11, 100), (11, 24)]], [(11, 4)])
g("?", 50, [arc(25, 76, 19, 20, 160, -60) + [(25, 42), (25, 26)]], [(25, 4)])


def scaled(ch, sx, sy):
    w, strokes, dots = SK[ch]
    return (w * sx, [[(x * sx, y * sy) for x, y in s] for s in strokes], [(x * sx, y * sy) for x, y in dots])


SMALL = 0.72  # alto de las versalitas (minúsculas)
for c in "ABCDEFGHIJKLMNOPQRSTUVWXYZ":
    SK[c.lower()] = scaled(c, 0.88, SMALL)


def accented(base, mark, ch):
    w, strokes, dots = SK[base]
    top = SMALL * 100 if base.islower() else 100
    cx = w / 2
    s, d = [], []
    if mark == "acute":
        s = [[(cx - 5, top + 9), (cx + 6, top + 22)]]
    elif mark == "tilde":
        s = [[(cx - 13 + 26 * i / 16, top + 15 + 5 * math.sin(math.pi * 2 * i / 16)) for i in range(17)]]
    elif mark == "diaeresis":
        d = [(cx - 9, top + 14), (cx + 9, top + 14)]
    SK[ch] = (w, strokes + s, dots + d)


for b, ch in zip("aeiouAEIOU", "áéíóúÁÉÍÓÚ"):
    accented(b, "acute", ch)
accented("n", "tilde", "ñ")
accented("N", "tilde", "Ñ")
accented("u", "diaeresis", "ü")
accented("U", "diaeresis", "Ü")


# ---------------------------------------------------------------- estilos
def _lines(strokes):
    return [LineString(s) for s in strokes if len(s) > 1]


def _ends(strokes):
    return [p for s in strokes for p in (s[0], s[-1]) if math.dist(s[0], s[-1]) > 1]


def _star(x, y, r):
    return Polygon([(x + (r if i % 2 == 0 else r * 0.3) * math.cos(math.radians(90 + 45 * i)),
                     y + (r if i % 2 == 0 else r * 0.3) * math.sin(math.radians(90 + 45 * i))) for i in range(8)])


def hilo(strokes, dots, h):
    shapes = [l.buffer(2.6, cap_style="round", join_style="round") for l in _lines(strokes)]
    return unary_union(shapes + [Point(p).buffer(3.4) for p in dots])


def neon(strokes, dots, h):
    full = unary_union([l.buffer(7.5, cap_style="round", join_style="round") for l in _lines(strokes)] + [Point(p).buffer(7) for p in dots])
    inner = unary_union([l.buffer(4.2, cap_style="round", join_style="round") for l in _lines(strokes)] + [Point(p).buffer(3.6) for p in dots])
    return full.difference(inner)


def deco(strokes, dots, h):
    full = unary_union([l.buffer(8, cap_style="flat", join_style="mitre", mitre_limit=1.6) for l in _lines(strokes)]
                       + [box(x - 6.5, y - 6.5, x + 6.5, y + 6.5) for x, y in dots])
    if h >= 60:  # cortes del esténcil solo en letras de alto completo
        full = full.difference(unary_union([box(-40, y, 140, y + 3.2) for y in (h * 0.33, h * 0.66)]))
    return full


def constelacion(strokes, dots, h):
    pts = []
    for l in _lines(strokes):
        n = max(2, int(l.length / 9))
        pts += [l.interpolate(i / n, normalized=True) for i in range(n + 1)]
    shapes = [p.buffer(2.6) for p in pts] + [_star(x, y, 8) for x, y in _ends(strokes)] + [_star(x, y, 7) for x, y in dots]
    return unary_union(shapes)


def pluma(strokes, dots, h, nib=15, angle=35, thin=1.6):
    a = math.radians(angle)
    ca, sa = math.cos(a), math.sin(a)
    nibp = Polygon([(-nib / 2 * ca - thin * sa, -nib / 2 * sa + thin * ca), (nib / 2 * ca - thin * sa, nib / 2 * sa + thin * ca),
                    (nib / 2 * ca + thin * sa, nib / 2 * sa - thin * ca), (-nib / 2 * ca + thin * sa, -nib / 2 * sa - thin * ca)])
    parts = []
    for s in strokes:
        for (x0, y0), (x1, y1) in zip(s, s[1:]):
            parts.append(unary_union([affinity.translate(nibp, x0, y0), affinity.translate(nibp, x1, y1)]).convex_hull)
    parts += [Point(p).buffer(5.5) for p in dots]
    return unary_union(parts)


def grabado(strokes, dots, h):
    full = unary_union([l.buffer(8, cap_style="round", join_style="round") for l in _lines(strokes)] + [Point(p).buffer(8) for p in dots])
    cut = unary_union([l.buffer(1.3, cap_style="flat", join_style="round") for l in _lines(strokes)] + [Point(p).buffer(1.6) for p in dots])
    return full.difference(cut.intersection(full.buffer(-3.2)))


# id -> (nombre, estilo, aire a cada lado del carácter)
STYLES = {
    "hilo": ("Aura Hilo", hilo, 4),
    "neon": ("Aura Neon", neon, 9),
    "deco": ("Aura Deco", deco, 10),
    "constelacion": ("Aura Constelacion", constelacion, 7),
    "pluma": ("Aura Pluma", pluma, 8),
    "grabado": ("Aura Grabado", grabado, 10),
}


def shape(style, ch):
    w, strokes, dots = SK[ch]
    h = max([y for s in strokes for _, y in s] + [y for _, y in dots] + [0])
    return STYLES[style][1](strokes, dots, h)


def polys(geom):
    if geom.is_empty:
        return []
    if isinstance(geom, Polygon):
        return [geom]
    return [p for p in getattr(geom, "geoms", []) if isinstance(p, Polygon)]


# ---------------------------------------------------------------- fuente TTF
UNIT = 7  # unidades de fuente por unidad de la cuadrícula (mayúsculas = 700)


def build(style):
    name, _, pad = STYLES[style]
    order = [".notdef", "space"] + ["uni%04X" % ord(c) for c in SK]
    cmap = {32: "space", 160: "space"}
    glyphs, metrics = {}, {}
    pen = TTGlyphPen(None)
    glyphs[".notdef"] = pen.glyph()
    metrics[".notdef"] = (300, 0)
    glyphs["space"] = TTGlyphPen(None).glyph()
    metrics["space"] = (int(26 * UNIT), 0)
    for ch, (w, _, _) in SK.items():
        gn = "uni%04X" % ord(ch)
        cmap[ord(ch)] = gn
        pen = TTGlyphPen(None)
        geom = shape(style, ch).simplify(0.12)
        xmin = None
        for p in polys(geom):
            p = orient(p, sign=-1.0)  # TrueType: contorno exterior en sentido horario
            for ring in [p.exterior] + list(p.interiors):
                pts = []
                for x, y in list(ring.coords)[:-1]:
                    q = (round((x + pad) * UNIT), round(y * UNIT))
                    if not pts or pts[-1] != q:
                        pts.append(q)
                if len(pts) > 1 and pts[0] == pts[-1]:
                    pts.pop()
                if len(pts) < 3:
                    continue
                pen.moveTo(pts[0])
                for q in pts[1:]:
                    pen.lineTo(q)
                pen.closePath()
                xmin = min([xmin] + [q[0] for q in pts]) if xmin is not None else min(q[0] for q in pts)
        glyphs[gn] = pen.glyph()
        metrics[gn] = (round((w + 2 * pad) * UNIT), xmin or 0)
    fb = FontBuilder(1000, isTTF=True)
    fb.setupGlyphOrder(order)
    fb.setupCharacterMap(cmap)
    fb.setupGlyf(glyphs)
    fb.setupHorizontalMetrics(metrics)
    fb.setupHorizontalHeader(ascent=950, descent=-250)
    family = name
    fb.setupNameTable({
        "familyName": family, "styleName": "Regular", "uniqueFontIdentifier": family.replace(" ", "") + "-Regular",
        "fullName": family, "psName": family.replace(" ", "") + "-Regular", "version": "Version 1.000",
        "copyright": "Aura. Diseño original generado por tools/aura_fonts.py.",
        "licenseDescription": "Parte de la app Aura.",
    })
    fb.setupOS2(sTypoAscender=950, sTypoDescender=-250, sTypoLineGap=0, usWinAscent=1050, usWinDescent=320,
                sCapHeight=700, sxHeight=round(700 * SMALL), achVendID="AURA", fsType=0)
    fb.setupPost()
    from fontTools.misc.timeTools import timestampFromString
    stamp = timestampFromString("Mon Nov 30 00:00:00 2026")  # fijo: el mismo .ttf en cada regeneración
    fb.setupHead(unitsPerEm=1000, created=stamp, modified=stamp)
    path = os.path.join(OUT, "clock_aura_%s.ttf" % style)
    fb.save(path)
    return path


def muestra(out, text):
    from PIL import Image, ImageDraw, ImageFont
    rows = []
    for st in STYLES:
        f = ImageFont.truetype(os.path.join(OUT, "clock_aura_%s.ttf" % st), 90)
        im = Image.new("RGB", (1700, 140), (24, 24, 28))
        ImageDraw.Draw(im).text((20, 10), text, font=f, fill=(245, 240, 230))
        rows.append(im)
    sheet = Image.new("RGB", (1700, 140 * len(rows)), (24, 24, 28))
    for i, r in enumerate(rows):
        sheet.paste(r, (0, i * 140))
    sheet.save(out)


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--muestra":
        muestra(sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else "09:50 Lunes 30 de noviembre · 24° Soleado")
    else:
        for st in STYLES:
            print(build(st), os.path.getsize(os.path.join(OUT, "clock_aura_%s.ttf" % st)), "bytes")
