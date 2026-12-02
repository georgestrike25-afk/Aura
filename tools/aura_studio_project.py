"""Formato editable de Studio para el gestor de Signature y utilidades de imagen."""
from __future__ import annotations

import hashlib
import io
import json
import re
import tempfile
from dataclasses import dataclass, field
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

from PIL import Image, ImageDraw, ImageOps

from aura_signature_publish import SIZE

ASSET_ROOT = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res" / "font"
if not ASSET_ROOT.is_dir():
    ASSET_ROOT = Path(__file__).resolve().parent / "studio-fonts"

SLOTS = ("HOUR_TENS", "HOUR_UNITS", "MINUTE_TENS", "MINUTE_UNITS")
MATERIALS = {
    "MINIMAL": ("Mínimo", 30, 0, 0, 0, 0), "METAL": ("Metal", 55, 40, 45, 35, 0),
    "GLASS": ("Vidrio", 35, 10, 60, 60, 0), "NEON": ("Neón", 0, 0, 10, 0, 70),
    "STONE": ("Piedra", 65, 60, 35, 0, 0), "AQUA": ("Aqua", 27, 7, 36, 31, 8),
    "IGNIS": ("Ignis", 17, 12, 12, 0, 35), "VENTUS": ("Ventus", 10, 0, 0, 0, 16),
    "LUX": ("Lux", 0, 0, 0, 0, 55), "TERRA": ("Terra", 60, 55, 35, 0, 0),
    "AETHER": ("Aether", 20, 10, 14, 6, 29), "GLACIUS": ("Glacius", 35, 25, 42, 34, 10),
    "KINTSUGI": ("Kintsugi", 50, 35, 30, 19, 0),
}
MODES = {
    "PURE": ("Puro", ()), "ESSENTIAL": ("Esencial", ("DATE", "TEMPERATURE")),
    "AMBIENT": ("Ambiental", ("TEMPERATURE", "CONDITION")),
    "FULL": ("Completo", ("DATE", "LOCATION", "TEMPERATURE", "RANGE")),
    "ORIGINAL": ("Original", ("CAPTION",)),
}
FIELDS = {
    "DATE": "Fecha", "LOCATION": "Ubicación", "TEMPERATURE": "Temperatura",
    "RANGE": "Máxima / mínima", "CONDITION": "Condición", "CAPTION": "Fecha y clima",
}
SETS = ("INITIAL", "EDITORIAL", "DIAGONAL", "CLOCKSIDE", "CAPTION")
EFFECTS = {
    "NONE": "Ninguno", "RAIN": "Lluvia", "SNOW": "Nieve", "WIND": "Viento",
    "DUST": "Polvo luminoso", "FOG": "Niebla", "ASH": "Cenizas", "CLOUDS": "Nubosidad",
}
FONT_FILE = re.compile(r"[a-f0-9]{32}\.(ttf|otf)")


def from_hex(value: str) -> int:
    return int(value.lstrip("#"), 16) - (1 << 24)


def color_hex(value: int) -> str:
    return f"#{value & 0xffffff:06X}"


def defaults():
    return {
        "clock": {
            "customFont": "clock_bebas", "showColon": False, "boldHours": False, "layout": "HORIZONTAL",
            "color": from_hex("#EEE8E1"), "accentColor": from_hex("#D7B483"),
            "size": .32, "centerX": .5, "centerY": .38, "stretchX": 1., "stretchY": 1.85,
            "spread": .22, "opacity": 92, "informationMode": "PURE", "showDate": False, "showWeather": False,
            "material": "METAL", "shadow": 55, "depth": 40, "bevel": 45, "reflection": 35,
        },
        "frame": {"zoom": 1., "offsetX": 0., "offsetY": 0.},
        "maskSettings": {"feather": 4, "grow": 0, "inverted": False},
        "atmosphere": {"effect": "NONE", "enabled": True, "intensity": 50, "animate": True},
    }


def open_photo(path: Path) -> Image.Image:
    with Image.open(path) as source:
        original = ImageOps.exif_transpose(source)
        return ImageOps.fit(original.convert("RGB"), SIZE, Image.Resampling.LANCZOS)


def open_mask(path: Path) -> Image.Image:
    with Image.open(path) as image:
        return mask_alpha(ImageOps.exif_transpose(image))


def mask_alpha(image: Image.Image, *, published: bool = False) -> Image.Image:
    alpha = image.convert("RGBA").getchannel("A")
    if not published and alpha.getextrema() == (255, 255):
        alpha = image.convert("L")
    return ImageOps.fit(alpha, SIZE, Image.Resampling.BILINEAR)


def png_mask(mask: Image.Image) -> bytes:
    result = Image.new("RGBA", SIZE)
    result.putalpha(mask.resize(SIZE, Image.Resampling.BILINEAR))
    output = io.BytesIO()
    result.save(output, format="PNG")
    return output.getvalue()


def _bytes(image, image_format, **kwargs):
    output = io.BytesIO()
    image.save(output, format=image_format, **kwargs)
    return output.getvalue()


def font_refs(clock: dict) -> set[str]:
    values = [clock.get("customFont")]
    values.extend(style.get("fontId") for style in clock.get("artistic", {}).get("digits", {}).values())
    values.extend(style.get("fontId") for style in clock.get("informationStyles", {}).values())
    for styles in (clock.get("informationArrangement") or {}).get("styles", {}).values():
        values.extend(style.get("fontId") for style in styles.values())
    return {value for value in values if isinstance(value, str) and value.startswith("user:")}


@dataclass
class Project:
    title: str
    collection: str
    image: Image.Image = field(repr=False)
    filename: str = "obra"
    design: dict = field(default_factory=defaults)
    work_id: str | None = None
    mask: Image.Image | None = field(default=None, repr=False)
    fonts: dict[str, tuple[str, bytes, bytes]] = field(default_factory=dict, repr=False)
    include_photo: bool = True
    include_design: bool = True

    @classmethod
    def from_photo(cls, path: Path, collection: str):
        return cls(path.stem, collection, open_photo(path), filename=path.stem)

    def add_font(self, path: Path, license_path: Path | None) -> str:
        from PIL import ImageFont
        if path.suffix.lower() not in (".ttf", ".otf") or not 0 < path.stat().st_size <= 8 * 1024 ** 2:
            raise ValueError("Elegí una fuente TTF u OTF de hasta 8 MB.")
        data = path.read_bytes()
        ImageFont.truetype(io.BytesIO(data), 48)
        license_text = b""
        if license_path is not None:
            if not 0 < license_path.stat().st_size <= 64 * 1024:
                raise ValueError("El texto de licencia debe pesar hasta 64 KB.")
            license_text = license_path.read_bytes()
        key = hashlib.sha256(data).hexdigest()[:32] + path.suffix.lower()
        self.fonts[key] = (path.stem, data, license_text)
        return "user:" + key

    def publish(self, gallery, include_design: bool, include_photo: bool):
        assets = {}
        preset = None
        if include_design:
            preset = dict(self.design)
            manifest = []
            for key in sorted(font_refs(preset["clock"])):
                filename = key.removeprefix("user:")
                name, data, license_text = self.fonts.get(filename, (filename, b"", b""))
                if not license_text or not data:
                    raise ValueError(f"Agregá el archivo y la licencia de redistribución de «{name}».")
                font_path = "fonts/" + filename
                license_path = font_path.rsplit(".", 1)[0] + ".txt"
                assets.update({font_path: data, license_path: license_text})
                manifest.append({"file": font_path, "license": license_path})
            if len(manifest) > 12:
                raise ValueError("La obra admite hasta 12 fuentes publicadas.")
            preset["fonts"] = manifest
        with tempfile.TemporaryDirectory() as temporary:
            name = Path(self.filename).name.replace("\\", "_") or "obra"
            source = Path(temporary) / (name + ".png")
            if self.work_id is None:
                self.image.save(source)
            return gallery.publish_design(
                self.title, self.collection, source=source, work_id=self.work_id, design=preset,
                include_photo=include_photo, mask_png=png_mask(self.mask) if self.mask is not None else None,
                remove_mask=self.mask is None, font_files=assets,
            )

    def save(self, target: Path):
        meta = {key: getattr(self, key) for key in (
            "title", "collection", "filename", "design", "work_id", "include_photo", "include_design",
        )}
        meta["version"] = 1
        meta["fonts"] = {key: value[0] for key, value in self.fonts.items()}
        with tempfile.NamedTemporaryFile(dir=target.parent, suffix=".tmp", delete=False) as temp:
            temporary = Path(temp.name)
        try:
            with ZipFile(temporary, "w", ZIP_DEFLATED) as package:
                package.writestr("project.json", json.dumps(meta, ensure_ascii=False, allow_nan=False))
                package.writestr("photo.png", _bytes(self.image, "PNG"))
                if self.mask is not None:
                    package.writestr("mask.png", png_mask(self.mask))
                for key, (_, data, license_text) in self.fonts.items():
                    package.writestr("fonts/" + key, data)
                    package.writestr("licenses/" + key + ".txt", license_text)
            temporary.replace(target)
        finally:
            temporary.unlink(missing_ok=True)

    @classmethod
    def load(cls, source: Path):
        with ZipFile(source) as package:
            def read(name, maximum):
                if package.getinfo(name).file_size > maximum:
                    raise ValueError("Archivo demasiado grande dentro del proyecto.")
                return package.read(name)

            meta = json.loads(read("project.json", 256 * 1024))
            if meta.pop("version") != 1:
                raise ValueError("Versión de proyecto no compatible.")
            fonts = meta.pop("fonts", {})
            image = Image.open(io.BytesIO(read("photo.png", 24 * 1024 ** 2)))
            if image.size != SIZE:
                raise ValueError("La foto del proyecto tiene un tamaño inesperado.")
            project = cls(**meta, image=image.convert("RGB"))
            if "mask.png" in package.namelist():
                mask = Image.open(io.BytesIO(read("mask.png", 8 * 1024 ** 2)))
                if mask.size != SIZE:
                    raise ValueError("La máscara del proyecto tiene un tamaño inesperado.")
                project.mask = mask_alpha(mask, published=True)
            for key, label in fonts.items():
                if not FONT_FILE.fullmatch(key):
                    raise ValueError("Nombre de fuente inválido.")
                data = read("fonts/" + key, 8 * 1024 ** 2)
                if hashlib.sha256(data).hexdigest()[:32] != key.split(".")[0]:
                    raise ValueError("Una fuente del proyecto está dañada.")
                project.fonts[key] = (label, data, read("licenses/" + key + ".txt", 64 * 1024))
        return project


MODEL = Path(__file__).resolve().parent / "models" / "u2netp.onnx"
_net = None


def _salient(photo: Image.Image, cv2, np):
    """Probabilidad de sujeto (0–1) con U²-Net liviano, local; None si el modelo no está."""
    global _net
    if not MODEL.is_file():
        return None
    if _net is None:
        _net = cv2.dnn.readNetFromONNX(str(MODEL))
    pixels = np.asarray(photo.convert("RGB").resize((320, 320), Image.Resampling.BILINEAR), np.float32) / 255.
    pixels = (pixels - (0.485, 0.456, 0.406)) / (0.229, 0.224, 0.225)
    _net.setInput(pixels.transpose(2, 0, 1)[None].astype(np.float32))
    out = _net.forward()[0, 0]
    return (out - out.min()) / max(1e-6, float(out.max() - out.min()))


def segment(photo: Image.Image, box=None, seed=None, existing=None) -> Image.Image:
    """
    Sujeto de la foto. Sin trazo: U²-Net (red local que encuentra al protagonista; si se marcó una zona, solo ahí).
    Con trazo, o si el modelo no está: GrabCut, que fija el interior marcado y busca en el entorno.
    """
    try:
        import cv2
        import numpy as np
    except ImportError as error:
        raise RuntimeError("El motor de selección automática no está disponible.") from error
    if not seed:
        probability = _salient(photo, cv2, np)
        if probability is not None:
            p = np.asarray(Image.fromarray((probability * 255).astype(np.uint8)).resize(SIZE, Image.Resampling.BILINEAR), np.float32) / 255.
            # Borde nítido pero suave: transición entre 0,35 y 0,65.
            alpha = np.clip((p - .35) / .30, 0, 1)
            if box:
                left, top, right, bottom = box
                inside = np.zeros_like(alpha)
                inside[round(top * SIZE[1]):round(bottom * SIZE[1]), round(left * SIZE[0]):round(right * SIZE[0])] = 1
                alpha *= inside
            if (alpha > .5).mean() > .002:
                return Image.fromarray((alpha * 255).astype(np.uint8))
    width, height = 360, 780
    rgb = np.array(photo.resize((width, height), Image.Resampling.LANCZOS))
    colors = cv2.cvtColor(rgb, cv2.COLOR_RGB2Lab)
    luminance = colors[:, :, 0]
    gx = cv2.Sobel(luminance, cv2.CV_32F, 1, 0)
    gy = cv2.Sobel(luminance, cv2.CV_32F, 0, 1)
    texture = cv2.GaussianBlur(cv2.magnitude(gx, gy), (0, 0), 2.0)
    colors[:, :, 0] = np.clip(luminance*.86+texture*.65, 0, 255).astype(np.uint8)
    labels = np.zeros((height, width), np.uint8)
    foreground, background = np.zeros((1, 65), np.float64), np.zeros((1, 65), np.float64)
    left, top, right, bottom = box or (.12, .24, .88, .92)
    x = max(1, round(left * width))
    y = max(1, round(top * height))
    w = min(width - x - 1, round(right * width) - x)
    h = min(height - y - 1, round(bottom * height) - y)
    if min(w, h) < 8:
        raise ValueError("Marcá una zona más grande.")
    if seed:
        labels[y:y+h, x:x+w] = cv2.GC_PR_BGD
        if existing is not None:
            prior = np.asarray(existing.resize((width, height))) > 128
            inside = labels == cv2.GC_PR_BGD
            labels[prior & inside] = cv2.GC_PR_FGD
        marks = Image.new("L", (width, height))
        draw = ImageDraw.Draw(marks)
        points = [(round(px * width), round(py * height)) for px, py in seed]
        draw.line(points, fill=255, width=7)
        for px, py in points:
            draw.ellipse((px - 3, py - 3, px + 3, py + 3), fill=255)
        marked = np.asarray(marks)
        likely = cv2.dilate(marked, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (31, 31))) > 0
        labels[likely & (labels != cv2.GC_BGD)] = cv2.GC_PR_FGD
        labels[marked > 0] = cv2.GC_FGD
        cv2.grabCut(colors, labels, None, background, foreground, 4, cv2.GC_INIT_WITH_MASK)
    else:
        cv2.grabCut(colors, labels, (x, y, w, h), background, foreground, 4, cv2.GC_INIT_WITH_RECT)
    selected = ((labels == cv2.GC_FGD) | (labels == cv2.GC_PR_FGD)).astype("uint8") * 255
    if not selected.any():
        raise ValueError("No se encontró un sujeto. Marcá su interior o probá con el pincel.")
    return Image.fromarray(selected).resize(SIZE, Image.Resampling.BILINEAR)
