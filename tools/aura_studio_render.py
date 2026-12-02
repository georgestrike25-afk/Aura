"""Vista previa de escritorio de un diseño editable de Aura."""
from __future__ import annotations

import io
import math
import os
import random
from datetime import datetime
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageChops, ImageColor, ImageDraw, ImageFilter, ImageFont, ImageOps, ImageStat

from aura_studio_project import ASSET_ROOT, EFFECTS, MATERIALS, MODES, SETS, SLOTS, color_hex, from_hex

RESAMPLE = Image.Resampling.BICUBIC
SURFACES = {
    "AQUA": ("#487e8b", "#c5f4ea", "#144658"), "IGNIS": ("#ff7429", "#fff1ac", "#6b1422"),
    "VENTUS": ("#9ebcc6", "#ecfbff", "#4a6877"), "LUX": ("#ffc46a", "#fff9e2", "#9e5734"),
    "TERRA": ("#806342", "#c7b983", "#36291b"), "AETHER": ("#7471b3", "#e5dfff", "#242747"),
    "GLACIUS": ("#8eb4cd", "#e2fbff", "#275170"), "KINTSUGI": ("#e2d8b9", "#f3c461", "#74634e"),
}

@lru_cache(maxsize=96)
def _font(path_or_bytes, size):
    if isinstance(path_or_bytes, bytes):
        path_or_bytes = io.BytesIO(path_or_bytes)
    return ImageFont.truetype(path_or_bytes, max(1, size))


def fonts():
    return {f.stem: f.name.removeprefix("clock_").removesuffix(".ttf").title()
            for f in sorted(ASSET_ROOT.glob("clock_*.ttf"))}


def font(project, font_id, size):
    if font_id and font_id.startswith("user:"):
        record = project.fonts.get(font_id[5:])
        if record:
            return _font(record[1], round(size))
    if font_id in ("clock_roboto", "system") or (font_id or "").startswith("system:"):
        variant = (font_id or "").partition(":")[2]
        windows, linux = {
            "THIN": ("segoeuil.ttf", "DejaVuSans-ExtraLight.ttf"),
            "LIGHT": ("segoeuil.ttf", "DejaVuSans-ExtraLight.ttf"),
            "MEDIUM": ("seguisb.ttf", "DejaVuSans-Bold.ttf"),
            "BLACK": ("seguibl.ttf", "DejaVuSans-Bold.ttf"),
            "CONDENSED": ("arialn.ttf", "DejaVuSansCondensed.ttf"),
            "SERIF": ("georgia.ttf", "DejaVuSerif.ttf"),
            "MONO": ("consola.ttf", "DejaVuSansMono.ttf"),
        }.get(variant, ("segoeui.ttf", "DejaVuSans.ttf"))
        for system_path in (
            Path(os.environ.get("WINDIR", "C:/Windows")) / "Fonts" / windows,
            Path("/usr/share/fonts/truetype/dejavu") / linux,
        ):
            if system_path.is_file():
                return _font(str(system_path), round(size))
        return ImageFont.load_default(size=round(size))
    path = ASSET_ROOT / ((font_id or "clock_bebas") + ".ttf")
    if not path.is_file() or path.parent != ASSET_ROOT:
        path = ASSET_ROOT / "clock_bebas.ttf"
    return _font(str(path), round(size))


def _framed(image, size, settings):
    w, h = size
    scale = max(w / image.width, h / image.height) * max(1, settings.get("zoom", 1))
    sw, sh = max(w, round(image.width * scale)), max(h, round(image.height * scale))
    max_x, max_y = (sw-w)/2, (sh-h)/2
    left = round(max_x - max(-max_x, min(max_x, settings.get("offsetX", 0) * w)))
    top = round(max_y - max(-max_y, min(max_y, settings.get("offsetY", 0) * h)))
    return image.resize((sw, sh), RESAMPLE, box=None, reducing_gap=2).crop((left, top, left+w, top+h))


def _transform(layer, point, sx, sy, angle=0, skew=0):
    x, y = point
    theta = math.radians(angle)
    a, b = math.cos(theta)/sx, math.sin(theta)/sx
    d, e = -math.sin(theta)/sy, math.cos(theta)/sy
    a, b = a - skew*d, b - skew*e
    return layer.transform(layer.size, Image.Transform.AFFINE,
                           (a, b, x-a*x-b*y, d, e, y-d*x-e*y), RESAMPLE)


def ink(value):
    return ImageColor.getrgb(color_hex(value))


def _mix(color, other, percent):
    return tuple(round(x + (y-x)*percent) for x, y in zip(color, other))


def _gradient(size, stops):
    width, height = size
    line = Image.new("RGB", (1, height))
    for y in range(height):
        position = y / max(1, height-1)
        index = next((i for i in range(1, len(stops)) if stops[i][0] >= position), len(stops)-1)
        f0, c0 = stops[index-1]
        f1, c1 = stops[index]
        line.putpixel((0, y), _mix(c0, c1, (position-f0)/(f1-f0)))
    return line.resize((width, height)).convert("RGBA")


@lru_cache(maxsize=38)
def _texture(size, material, scale):
    width, height = size
    rng = random.Random(451)
    texture = Image.new("L", size, 128)
    draw = ImageDraw.Draw(texture)
    detail = max(1, round(width * (.014 + .055*scale)))
    if material == "AQUA":
        for y in range(-detail, height, detail):
            points = [(x, y + math.sin(x/detail + y/detail) * detail * .6 +
                       math.sin(x/(detail*2) - y/detail) * detail) for x in range(0, width+4, 3)]
            draw.line(points, fill=rng.randint(150, 240), width=max(1, width//130))
        return texture.filter(ImageFilter.GaussianBlur(max(.4, width/380)))
    if material in ("IGNIS", "VENTUS", "LUX", "GLACIUS", "KINTSUGI"):
        for x in range(-detail, width, detail):
            shift = rng.randrange(2, max(3, detail))
            if material == "IGNIS":
                draw.polygon([(x, height), (x+detail, height), (x+shift, height*.52),
                              (x+detail, height*.33), (x, height*.65)], fill=rng.randint(65, 245))
            else:
                points = [(x - detail, height), (x+shift, height*.6), (x+detail, height*.35), (x+shift, 0)]
                draw.line(points, fill=rng.randint(160, 250), width=max(1, width//140))
        return texture.filter(ImageFilter.GaussianBlur(max(.2, width/650)))
    if material == "AETHER":
        for _ in range(160):
            x, y = rng.randrange(width), rng.randrange(height)
            shade = rng.randrange(150, 255)
            draw.point((x, y), fill=shade)
        return texture
    noisy = Image.new("L", (max(2, width//detail*6), max(2, height//detail*6)))
    noisy.putdata([rng.randrange(52, 204) for _ in range(noisy.width*noisy.height)])
    return noisy.resize(size, RESAMPLE)


def _colored(mask, color):
    layer = Image.new("RGBA", mask.size, (*color, 0))
    layer.putalpha(mask)
    return layer


def _field(size, value):
    """Imagen en escala de grises con value(x, y) por píxel (0–255), con numpy si está; si no, píxel a píxel."""
    w, h = size
    try:
        import numpy as np
        j, i = np.mgrid[0:h, 0:w].astype(np.float32)
        return Image.fromarray(np.clip(value(i, j), 0, 255).astype(np.uint8), "L")
    except ImportError:
        out = Image.new("L", size)
        out.putdata([max(0, min(255, round(value(i, j)))) for j in range(h) for i in range(w)])
        return out


def material_layer(mask, background, settings):
    box = mask.getbbox()
    if not box:
        return Image.new("RGBA", mask.size)
    w, h = mask.size
    m = settings.get("material", "METAL")
    color, accent = ink(settings.get("color", -1)), ink(settings.get("accentColor", from_hex("#D7B483")))
    dark, white = (0, 0, 0), (255, 255, 255)
    out = Image.new("RGBA", mask.size)
    x, y = math.cos(math.radians(settings.get("lightAngle", 225))), math.sin(math.radians(settings.get("lightAngle", 225)))
    # Luz desde un punto de la foto: la dirección es la de estos números hacia la luz (igual que en Android).
    lx, ly = settings.get("lightX", -1), settings.get("lightY", -1)
    point = (lx*w, ly*h) if lx >= 0 and ly >= 0 else None
    if point:
        cx, cy = (box[0]+box[2])/2, (box[1]+box[3])/2
        length = math.hypot(point[0]-cx, point[1]-cy)
        if length > 1:
            x, y = (point[0]-cx)/length, (point[1]-cy)/length
    light_color = ink(settings.get("lightColor", -1))
    shadow = settings.get("shadow", 55) / 100
    relief = settings.get("depth", 40) / 100
    glow = settings.get("glow", 0) / 100
    size = settings.get("size", .32) * w
    def translated(dx, dy):
        # Corrimiento en píxeles enteros (pegar es ~20 veces más rápido que transformar toda la imagen).
        moved = Image.new("L", mask.size)
        moved.paste(mask, (round(dx), round(dy)))
        return moved
    if shadow:
        dist = size*(.03+.07*shadow)
        layer = translated(-x*dist, -y*dist).filter(ImageFilter.GaussianBlur(size*(.02+.05*shadow)))
        out.alpha_composite(_colored(layer.point(lambda a: a*(.4+.5*shadow)), dark))
    depth = size*.085*relief
    for i in range(round(depth), 0, -1):
        out.alpha_composite(_colored(translated(-x*i, -y*i).point(lambda a: a*.7), _mix(color, dark, .65)))
    if glow:
        blurred = mask.filter(ImageFilter.GaussianBlur(size*(.05+glow*.14)))
        out.alpha_composite(_colored(blurred.point(lambda a: min(255, a*1.6*glow)), accent))
    face_mask = mask.crop(box)
    if m == "METAL":
        tint = _mix(white, accent, .25)
        face = _gradient(face_mask.size, [
            (0, white), (.32, tint), (.52, _mix(tint, dark, .55)),
            (.70, _mix(tint, white, .3)), (1, _mix(tint, dark, .4)),
        ])
    elif m in SURFACES:
        base, light, shade = [ImageColor.getrgb(c) for c in SURFACES[m]]
        textured = _texture(face_mask.size, m, round(settings.get("textureScale", 50)/100, 1))
        face = ImageOps.colorize(textured, shade, light, mid=base).convert("RGBA")
        face = Image.blend(Image.new("RGBA", face.size, color), face, settings.get("elementIntensity", 70)/100)
    elif m == "NEON":
        face = _gradient(face_mask.size, [(0, _mix(accent, white, .7)), (.4, white), (1, accent)])
    elif m == "STONE":
        texture = _texture(face_mask.size, m, round(settings.get("textureScale", 50)/100, 1))
        face = ImageOps.colorize(texture, _mix(color, dark, .65), _mix(color, white, .45)).convert("RGBA")
    else:
        face = Image.new("RGBA", face_mask.size, color)
    if m == "GLASS":
        face_mask = face_mask.point(lambda a: a * .34)
    camo = settings.get("chameleon", 0)/100
    if camo > 0:
        original = background.crop(box).convert("RGBA")
        lift = settings.get("chameleonLift", 25) / 100
        tint = Image.new("RGBA", face.size, white if lift >= 0 else dark)
        face = Image.blend(face, Image.blend(original, tint, abs(lift)), camo)
    face.putalpha(face_mask)
    out.alpha_composite(face, box[:2])
    bevel = settings.get("bevel", 45)/100
    if bevel:
        dist = max(.65, size*.022*bevel)
        rim = ImageChops.subtract(mask, translated(-x*dist, -y*dist))
        out.alpha_composite(_colored(rim.point(lambda a: a*bevel), _mix(white, light_color, .75)))
        lower = ImageChops.subtract(mask, translated(x*dist, y*dist))
        out.alpha_composite(_colored(lower.point(lambda a: a*bevel*.8), dark))
    # Baño de luz: el color de la luz sobre la cara, más fuerte del lado y cerca de la luz.
    wash = settings.get("lightGlow", 0) / 100
    if wash:
        bw, bh = box[2]-box[0], box[3]-box[1]
        gx, gy = (point[0]-box[0], point[1]-box[1]) if point else (bw/2+x*bw, bh/2+y*bh)
        radius = max(math.hypot(gx-bw/2, gy-bh/2)*1.25, max(bw, bh)*.6)
        falloff = _field((bw, bh), lambda i, j: 255*(1-((i-gx)**2+(j-gy)**2)**.5/radius))
        alpha = ImageChops.multiply(face_mask, falloff).point(lambda a: a*wash*.92)
        out.alpha_composite(_colored(alpha, light_color), box[:2])
    reflection = settings.get("reflection", 35) / 100
    if reflection:
        # Brillo del lado que mira a la luz, con su color.
        bw, bh = face_mask.size
        reach = max(bw, bh)/2
        highlight = _field((bw, bh), lambda i, j: 255*((i-bw/2)*x+(j-bh/2)*y)/reach)
        alpha = ImageChops.multiply(face_mask, highlight).point(lambda a: a*reflection*.32)
        out.alpha_composite(_colored(alpha, _mix(white, light_color, .8)), box[:2])
    opacity = settings.get("opacity", 100) / 100
    out.putalpha(out.getchannel("A").point(lambda a: a*opacity))
    return out


def _glyph_mask(layer_size, position, characters, face, spacing, bold=False):
    mask = Image.new("L", layer_size)
    draw = ImageDraw.Draw(mask)
    x, y = position
    for char in characters:
        draw.text((x, y), char, 255, font=face, anchor="ls", stroke_width=max(1, round(face.size*.012)) if bold else 0)
        x += face.getlength(char) + spacing
    return mask


def runs(project, size, hour):
    w, h = size
    d = project.design["clock"]
    font_id = d.get("customFont") or "system:" + d.get("font", "THIN")
    cx, cy = w*d.get("centerX", .5), h*d.get("centerY", .3)
    sx, sy = d.get("stretchX", 1), d.get("stretchY", 1)
    spread = d.get("spread", 0)
    ts = d.get("size", .28)*w
    first, second = hour.split(":")
    h12 = d.get("hourFormat") == "H12"
    if h12:
        first = str(int(first) % 12 or 12)
    def metrics(size):
        f = font(project, font_id, size)
        spacing = size*d.get("letterSpacing", 0)
        widths = [f.getlength(text) + max(0, len(text)-1)*spacing for text in (first, ":", second)]
        return f, spacing, widths
    f, spacing, (hw, cw, mw) = metrics(ts)
    available = max(.3*w, 2*min(cx, w-cx)-.04*w)
    vertical = d.get("layout") == "VERTICAL"
    extent = max(hw, mw) if vertical else hw+cw+mw
    if extent*sx > available:
        ts *= available/(extent*sx)
        f, spacing, (hw, cw, mw) = metrics(ts)
    baseline = cy+ts*.36
    if vertical:
        step = ts*.86
        half = (step/2+ts*.44)*sy
        hx, mx = cx-hw/2, cx-mw/2
        hy = baseline-step/2 - spread*max(0, cy-half-.03*w)/sy
        my = baseline+step/2 + spread*max(0, h-.03*w-cy-half)/sy
    else:
        half = (hw+cw+mw)/2
        left = spread*max(0, (cx-.03*w)/sx-half)
        right = spread*max(0, (w-.03*w-cx)/sx-half)
        hx, mx = cx-half-left, cx-half+hw+cw+right
        hy = my = baseline
    runs = []
    artistic = d.get("artistic") or {}
    styles = artistic.get("digits", {})
    if artistic.get("enabled"):
        for text, start, y, slots in ((first, hx, hy, SLOTS[:2]), (second, mx, my, SLOTS[2:])):
            for char, slot in zip(text, slots[-len(text):]):
                style = dict(styles.get(slot, {}), bold=slot in SLOTS[:2] and d.get("boldHours", True))
                actual = font(project, style.get("fontId") or font_id, ts)
                runs.append((slot, char, start, y, actual, style))
                start += f.getlength(char) + spacing
        order = artistic.get("order", list(SLOTS))
        runs.sort(key=lambda run: order.index(run[0]) if run[0] in order else len(order))
    else:
        runs.extend([(None, first, hx, hy, f, {"bold": d.get("boldHours", True)}), (None, second, mx, my, f, {})])
    if not vertical and d.get("showColon", True):
        runs.append((None, ":", (hx+hw+mx-cw)/2, baseline, f, {}))
    if h12:
        suffix = "am" if int(hour[:2]) < 12 else "pm"
        runs.append((None, suffix, mx+mw+ts*.05, my, font(project, None, ts*.23), {}))
    return (cx, cy), spacing, runs


def _perspective(layer, offsets, bounds):
    if len(offsets) != 8 or not any(offsets) or not bounds:
        return layer
    try:
        import cv2
        import numpy as np
    except ImportError:
        return layer
    w, h = layer.size
    left, top, right, bottom = bounds
    source = np.float32([(left, top), (right, top), (right, bottom), (left, bottom)])
    target = source + np.float32([(offsets[i]*w, offsets[i+1]*h) for i in range(0, 8, 2)])
    matrix = cv2.getPerspectiveTransform(source, target)
    return Image.fromarray(cv2.warpPerspective(np.asarray(layer), matrix, (w, h), flags=cv2.INTER_CUBIC))


def info_styles(project, mode, set_id):
    if mode == "PURE":
        return {}
    clock = project.design["clock"]
    settings = {}
    x0, y0 = clock.get("centerX", .5), clock.get("centerY", .3)
    rgb = ink(clock.get("color", -1))
    for index, field in enumerate(MODES[mode][1]):
        x, y, align = .5, max(.08, y0-.24)+index*.032, "CENTER"
        if set_id == "EDITORIAL":
            x, y, align = .10, max(.08, y0-.23)+index*.032, "LEFT"
        elif set_id == "DIAGONAL":
            x, y, align = .20+index*.18, max(.08, y0-.19)+index*.031, "CENTER"
        elif set_id == "CLOCKSIDE":
            x, y, align = min(.87, x0+.28), min(.81, y0+.19)+index*.029, "RIGHT"
        elif set_id == "CAPTION":
            x, y, align = .5, .82+index*.028, "CENTER"
        photo = project.image.resize((40, 86))
        luminance = photo.convert("L").getpixel((min(39, round(x*39)), min(85, round(y*85))))
        color = _mix(rgb, (30, 29, 29) if luminance > 150 else (245, 244, 239), .78)
        settings[field] = {
            "x": x, "y": y, "alignment": align, "size": .045 if field == "TEMPERATURE" else .035,
            "opacity": 90, "visible": True, "color": from_hex("".join(f"{value:02x}" for value in color)),
        }
    return settings


def _information(output, project, hour):
    clock = project.design["clock"]
    mode = clock.get("informationMode") or "ORIGINAL"
    if mode == "PURE":
        return
    current = datetime.now()
    weather = project.design.get("previewWeather", {})
    date = current.strftime("%d/%m/%Y")
    values = {"DATE": date, "TEMPERATURE": weather.get("temperature", "18°"),
              "CONDITION": weather.get("condition", "Parcialmente nublado"),
              "LOCATION": weather.get("location", "Buenos Aires"), "RANGE": weather.get("range", "21° / 13°")}
    values["CAPTION"] = " · ".join(text for text, show in (
        (date, clock.get("showDate", True)),
        (values["TEMPERATURE"]+" "+values["LOCATION"], clock.get("showWeather", True)),
    ) if show)
    styles = (clock.get("informationArrangement") or {}).get("styles", {}).get(mode, clock.get("informationStyles", {}))
    w, h = output.size
    layer = Image.new("RGBA", output.size)
    draw = ImageDraw.Draw(layer)
    for index, field in enumerate(MODES.get(mode, MODES["PURE"])[1]):
        style = styles.get(field, {})
        if not style.get("visible", True) or not values[field]:
            continue
        anchor = {"LEFT": "ls", "RIGHT": "rs", "START": "ls", "END": "rs"}.get(style.get("alignment"), "ms")
        color = ink(style.get("color") if style.get("color") is not None else clock.get("color", -1))
        if clock.get("informationLikeClock"):
            # Mismo acabado que el reloj grande: material, luz (dirección y color), reflejo, borde y sombra.
            mask = Image.new("L", output.size)
            ImageDraw.Draw(mask).text((style.get("x", .5)*w, style.get("y", .13+index*.034)*h), values[field], 255,
                                      font=font(project, style.get("fontId") or "clock_roboto", style.get("size", .04)*w), anchor=anchor)
            look = dict(clock, color=style.get("color") if style.get("color") is not None else clock.get("color", -1),
                        size=style.get("size", .04), opacity=style.get("opacity", 90))
            layer.alpha_composite(material_layer(mask, output, look))
            continue
        draw.text((style.get("x", .5)*w, style.get("y", .13+index*.034)*h),
                  values[field], (*color, round(style.get("opacity", 90)*2.55)),
                  font=font(project, style.get("fontId") or "clock_roboto", style.get("size", .04)*w), anchor=anchor)
    output.alpha_composite(layer)


def _atmosphere(output, settings, hour, phase):
    if not settings.get("enabled", True):
        return
    effect = settings.get("effect", "NONE")
    strength = settings.get("intensity", 50)/100
    if settings.get("timeLight"):
        time_strength = settings.get("timeLightStrength", 50)/100
        local = int(hour.split(":")[0])
        tint = (29, 37, 79, round(130*time_strength)) if local < 6 or local >= 21 else None
        if 6 <= local < 8 or 17 <= local < 21:
            tint = (255, 155, 92, round(72*time_strength))
        if tint:
            output.alpha_composite(Image.new("RGBA", output.size, tint))
    if effect not in EFFECTS or effect == "NONE" or strength <= 0:
        return
    w, h = output.size
    rng = random.Random(180)
    layer = Image.new("RGBA", output.size)
    draw = ImageDraw.Draw(layer)
    if effect in ("FOG", "CLOUDS"):
        offset = .1 if effect == "CLOUDS" else .55
        for _ in range(21):
            x, y = rng.random()*w, (offset + rng.random()*.35)*h
            draw.ellipse((x-w*.25, y-h*.06, x+w*.3, y+h*.07), fill=(182, 199, 209, round(75*strength)))
        layer = layer.filter(ImageFilter.GaussianBlur(w*.09))
    else:
        for _ in range(round(30+100*strength)):
            x, y, scale = rng.random()*w, rng.random()*h, rng.random()
            x = (x+phase*w*.12) % w
            y = (y+phase*h*(.42 if effect == "RAIN" else .05)) % h
            alpha = round((55+95*scale)*strength)
            if effect == "RAIN":
                draw.line((x, y, x+w*.012, y+w*(.035+scale*.03)), (188, 216, 229, alpha), max(1, w//420))
            elif effect == "WIND":
                draw.line((x, y, x+w*(.11+scale*.24), y-w*.012), (216, 226, 225, alpha//2), 1)
            else:
                tint = (241, 217, 170) if effect == "DUST" else (216, 220, 222)
                radius = w*(.001+scale*.005)
                draw.ellipse((x-radius, y-radius, x+radius, y+radius), fill=(*tint, alpha))
    output.alpha_composite(layer)


def render(project, width: int, hour="06:42", phase=0., photo_only=False, show_mask=False):
    size = (width, round(width*13/6))
    settings = project.design
    photo = _framed(project.image, size, settings.get("frame", {})).convert("RGBA")
    if photo_only:
        return photo
    clock = settings["clock"]
    point, spacing, text_runs = runs(project, size, hour)
    buffers = [Image.new("RGBA", size), Image.new("RGBA", size)]
    silhouette = Image.new("L", size)
    for slot, text, x, y, face, style in text_runs:
        if style.get("hidden"):
            continue
        mask = _glyph_mask(size, (x, y), text, face, spacing, style.get("bold"))
        if slot is not None:
            pivot = (x+face.getlength(text)/2, y-face.size*.36)
            mask = _transform(mask, pivot, style.get("scaleX", 1), style.get("scaleY", 1),
                              style.get("rotation", 0), style.get("skewX", 0))
            mask = mask.transform(size, Image.Transform.AFFINE, (
                1, 0, -style.get("offsetX", 0)*width, 0, 1, -style.get("offsetY", 0)*size[1],
            ), RESAMPLE)
        transformed = _transform(mask, point, clock.get("stretchX", 1), clock.get("stretchY", 1), clock.get("rotation", 0))
        silhouette = ImageChops.lighter(silhouette, transformed)
        material = dict(clock)
        for key in ("color", "material"):
            if style.get(key) is not None:
                material[key] = style[key]
        if style.get("material") is not None:
            material["elementIntensity"] = style.get("intensity", 70)
        material["opacity"] = clock.get("opacity", 100)*style.get("opacity", 100)/100
        behind = clock.get("behindSubject", True)
        if style.get("depth", "INHERIT") != "INHERIT":
            behind = style["depth"] == "BEHIND_SUBJECT"
        buffers[0 if behind else 1].alpha_composite(material_layer(transformed, photo, material))
    whole = ImageChops.lighter(buffers[0].getchannel("A"), buffers[1].getchannel("A")).getbbox()
    out = photo.copy()
    warp = clock.get("warp", [])
    _cast_shadow(out, _perspective(silhouette.convert("RGBA"), warp, whole).getchannel("R") if warp else silhouette, clock, size)
    out.alpha_composite(_perspective(buffers[0], warp, whole))
    if project.mask is not None:
        prefs = settings.get("maskSettings", {})
        layer_mask = _framed(project.mask, size, settings.get("frame", {}))
        grow = prefs.get("grow", 0)
        if grow:
            radius = (max(1, round(abs(grow)*width/1000))*2)+1
            layer_mask = layer_mask.filter(ImageFilter.MaxFilter(radius) if grow > 0 else ImageFilter.MinFilter(radius))
        if prefs.get("inverted"):
            layer_mask = ImageOps.invert(layer_mask)
        layer_mask = layer_mask.filter(ImageFilter.GaussianBlur(prefs.get("feather", 4)*width/1000))
        out.paste(photo, (0, 0), layer_mask)
        if show_mask:
            out.alpha_composite(_colored(layer_mask.point(lambda a: a*.38), (225, 176, 90)))
    out.alpha_composite(_perspective(buffers[1], warp, whole))
    _information(out, project, hour)
    _atmosphere(out, settings.get("atmosphere", {}), hour, phase)
    return out


def photo_light(image, min_strength=.18):
    """Zona más luminosa de la foto (una vela, el sol, un zorro de brasas): (x, y, color ARGB, fuerza) o None."""
    small = image.convert("RGB").resize((72, max(1, round(72*image.height/image.width))))
    w, h = small.size
    px = list(small.getdata())
    lum = [math.sqrt(.299*(r/255)**2 + .587*(g/255)**2 + .114*(b/255)**2) for r, g, b in px]
    ordered = sorted(lum)
    threshold = ordered[int((len(ordered)-1)*.99)]
    strength = max(0., min(1., threshold - sum(lum)/len(lum)))
    if strength < min_strength:
        return None
    sx = sy = sw = r = g = b = 0.
    for i, (l, c) in enumerate(zip(lum, px)):
        if l < threshold:
            continue
        k = l - threshold + .02
        sx += (i % w + .5)*k; sy += (i // w + .5)*k; sw += k
        r += c[0]*k; g += c[1]*k; b += c[2]*k
    r, g, b = r/sw, g/sw, b/sw
    top = max(r, g, b, 1)
    rgb = (255, 246, 232) if (top - min(r, g, b))/top < .12 else tuple(round(v/top*255) for v in (r, g, b))
    return sx/sw/w, sy/sw/h, from_hex("".join(f"{v:02x}" for v in rgb)), strength


def light_settings(image, center_x, center_y, glow=None):
    """Ajustes para iluminar el reloj desde la luz de la foto (dirección según dónde está la hora)."""
    found = photo_light(image, 0.)
    if not found:
        return {}
    lx, ly, color, strength = found
    angle = round(math.degrees(math.atan2((ly-center_y)*image.height/image.width, lx-center_x))) % 360
    return {"lightAngle": angle, "lightColor": color, "lightX": lx, "lightY": ly,
            "lightGlow": glow if glow is not None else max(25, min(55, round(25+strength*70)))}


def _cast_shadow(out, silhouette, clock, size):
    """Sombra que el reloj proyecta sobre la foto, del lado contrario a la luz (igual que en el celular)."""
    amount = clock.get("castShadow", 0) / 100
    if amount <= 0 or not silhouette.getbbox():
        return
    w, h = size
    box = silhouette.getbbox()
    cx, cy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
    angle = math.radians(clock.get("lightAngle", 225))
    sx, sy = -math.cos(angle), -math.sin(angle)
    lx, ly = clock.get("lightX", -1), clock.get("lightY", -1)
    if lx >= 0 and ly >= 0:
        dx, dy = cx - lx * w, cy - ly * h
        length = math.hypot(dx, dy)
        if length > 1:
            sx, sy = dx / length, dy / length
    text_size = clock.get("size", .28) * w
    length = clock.get("castLength", 40) / 100
    reach = text_size * (.15 + 1.1 * length)
    shadow = Image.new("L", size)
    shadow.paste(silhouette, (round(sx * reach), round(sy * reach)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(text_size * (.04 + .10 * length)))
    out.alpha_composite(_colored(shadow.point(lambda a: a * min(.86, amount * .86)), (0, 0, 0)))


def alternatives(project, round_number):
    photo = project.image.resize((48, 104))
    palette = [ImageStat.Stat(photo.crop((0, a, 48, b))).mean for a, b in ((12, 38), (33, 64), (61, 94))]
    styles = [
        ("Elevado", {"layout": "HORIZONTAL", "centerY": .27, "size": .4, "stretchY": 2.1, "spread": .35}),
        ("Apilado", {"layout": "VERTICAL", "centerY": .45, "size": .45, "stretchY": 1.15, "spread": .14}),
        ("Entre el sujeto", {"layout": "HORIZONTAL", "centerY": .46, "size": .44, "stretchY": 1.55, "spread": .68}),
    ]
    if project.mask is not None and project.mask.getbbox():
        left, top, right, _ = project.mask.getbbox()
        styles[0][1]["centerY"] = max(.18, min(.47, top/project.image.height+.02))
        styles[1][1]["centerX"] = .30 if (left+right)/2 > project.image.width*.5 else .70
    material_order = ("METAL", "GLASS", "MINIMAL", "GLACIUS", "STONE", "VENTUS", "LUX")
    font_order = ("clock_bebas", "clock_anton", "clock_sixcaps", "clock_teko", "clock_oswald")
    result = []
    for n, (name, values) in enumerate(styles):
        idx = round_number + n
        tint = palette[idx % len(palette)]
        contrast = (246, 241, 233) if sum(tint)/3 < 150 else (36, 40, 43)
        accent = _mix(contrast, tint, .38)
        material = material_order[idx % len(material_order)]
        look = dict(zip(("shadow", "depth", "bevel", "reflection", "glow"), MATERIALS[material][1:]))
        values.setdefault("centerX", .5)
        result.append((name, dict(
            values, **look, customFont=font_order[idx % len(font_order)], material=material,
            color=from_hex("".join(f"{v:02x}" for v in contrast)),
            accentColor=from_hex("".join(f"{v:02x}" for v in accent)),
            informationMode="PURE", showDate=False, showWeather=False, showColon=False,
            behindSubject=True, rotation=0, artistic={}, warp=[], opacity=95, stretchX=1.,
        )))
        # Todas las propuestas se iluminan desde la luz de la foto.
        light = light_settings(project.image, result[-1][1]["centerX"], result[-1][1]["centerY"])
        result[-1][1].update(light)
        if light:
            result[-1][1]["reflection"] = max(result[-1][1].get("reflection", 0), 30)
            result[-1][1]["bevel"] = max(result[-1][1].get("bevel", 0), 22)
    return result
