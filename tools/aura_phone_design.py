"""
Diseños hechos en la app (Studio del celular o BlueStacks) publicados en Signature como «Con reloj».

La app comparte cada diseño como un archivo .aura (zip con project.json, photo.jpg y, si hay, mask.png).
Acá se lee ese archivo y se publica con la misma ficha que usa la app: el reloj, el encuadre, el ambiente y
la máscara del sujeto; el teléfono lo vuelve a dibujar con su propio motor, así que se ve igual que en Studio.
"""
from __future__ import annotations

import io
import json
import tempfile
import zipfile
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps

from aura_signature_publish import SIZE, dhash, same

MAX_ENTRY = 60 * 1024 * 1024


@dataclass
class PhoneDesign:
    title: str
    photo: Image.Image
    mask: Image.Image | None
    design: dict
    dropped_fonts: list[str]
    # La miniatura que guarda la app, ya con el reloj dibujado (para la vista previa en la PC).
    preview: Image.Image | None = None


def read(path: Path) -> PhoneDesign:
    """Lee un .aura de la app. Las fuentes importadas en el teléfono no viajan (se usan las de Aura)."""
    if path.stat().st_size == 0:
        raise ValueError("El archivo está vacío (0 bytes): la app no llegó a guardarlo. Volvé a guardarlo desde "
                         "Studio con «Compartir → Guardar el archivo .aura» (con la versión nueva de la app).")
    if not zipfile.is_zipfile(path):
        raise ValueError("No es un diseño de Aura: el archivo está dañado o no es un .aura.")
    with zipfile.ZipFile(path) as z:
        names = set(z.namelist())
        if "project.json" not in names or "photo.jpg" not in names:
            raise ValueError("No es un diseño de Aura (falta el proyecto o la foto).")
        for name in ("project.json", "photo.jpg", "mask.png"):
            if name in names and z.getinfo(name).file_size > MAX_ENTRY:
                raise ValueError("El archivo es demasiado grande.")
        project = json.loads(z.read("project.json"))
        preview = None
        if "thumb.jpg" in names and z.getinfo("thumb.jpg").file_size <= MAX_ENTRY:
            try:
                preview = Image.open(io.BytesIO(z.read("thumb.jpg"))).convert("RGB")
            except OSError:
                preview = None
        photo = Image.open(io.BytesIO(z.read("photo.jpg")))
        photo = ImageOps.exif_transpose(photo).convert("RGB")
        mask = None
        if "mask.png" in names and project.get("hasMask", True):
            raw = Image.open(io.BytesIO(z.read("mask.png")))
            # La máscara del teléfono puede venir como transparencia o como blanco y negro.
            if raw.mode in ("RGBA", "LA") and raw.getchannel("A").getextrema() != (255, 255):
                mask = raw.getchannel("A")
            else:
                mask = raw.convert("L")
            mask = mask.resize(photo.size, Image.Resampling.BILINEAR)
    clock = dict(project.get("design") or {})
    if not clock:
        raise ValueError("El diseño no trae reloj.")
    dropped = []
    # Fuentes importadas a mano en el teléfono: no se publican (no viajan con su licencia); queda la de Aura.
    if str(clock.get("customFont") or "").startswith("user:"):
        dropped.append(clock.pop("customFont"))
    for field, style in list((clock.get("informationStyles") or {}).items()):
        if str(style.get("fontId") or "").startswith("user:"):
            dropped.append(style.pop("fontId"))
    design = {
        "clock": clock,
        "frame": project.get("frame") or {},
        "atmosphere": project.get("atmosphere") or {},
        "maskSettings": project.get("mask") or {},
        "fonts": [],
    }
    title = " ".join(str(project.get("name") or Path(path).stem).split()) or "Diseño"
    return PhoneDesign(title, photo, mask, design, sorted(set(dropped)), preview)


def _mask_png(mask: Image.Image) -> bytes:
    """Máscara como la guarda Signature: transparencia del tamaño de la obra."""
    result = Image.new("RGBA", SIZE)
    result.putalpha(ImageOps.fit(mask, SIZE, Image.Resampling.BILINEAR))
    out = io.BytesIO()
    result.save(out, format="PNG")
    return out.getvalue()


def existing_work(gallery, design: PhoneDesign) -> dict | None:
    """La obra ya publicada con la misma foto (por ejemplo, subida antes con «Agregar fotos»)."""
    mark = dhash(ImageOps.fit(design.photo, SIZE, Image.Resampling.LANCZOS))
    for col in gallery.collections():
        for item in col["items"]:
            if item.get("dhash") and same(mark, item["dhash"]):
                return item
    return None


def publish(gallery, design: PhoneDesign, title: str, collection: str, also_photo: bool = True) -> dict:
    """Publica el diseño en Signature: en «Con reloj» y la foto también en «Solo fondo» ([also_photo] ya no se usa).

    Si la foto ya estaba publicada, no se repite: se le agrega el reloj a esa obra (queda en su colección y,
    si ya se veía en «Solo fondo», se sigue viendo)."""
    found = existing_work(gallery, design)
    if found is not None:
        work = gallery.publish_design(
            title, collection, work_id=found["id"], design=design.design,
            include_photo=True,  # la foto sigue también en «Solo fondo»
            mask_png=_mask_png(design.mask) if design.mask is not None else None,
        )
        return dict(work, updatedExisting=True)
    with tempfile.TemporaryDirectory() as folder:
        source = Path(folder) / (title.replace("/", "-").replace("\\", "-") + ".png")
        # La foto se recorta igual que al publicar (proporción de la pantalla) y la máscara igual.
        ImageOps.fit(design.photo, SIZE, Image.Resampling.LANCZOS).save(source)
        return gallery.publish_design(
            title, collection, source=source, design=design.design, include_photo=True,
            mask_png=_mask_png(design.mask) if design.mask is not None else None,
        )
