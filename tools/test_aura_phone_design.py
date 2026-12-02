"""Diseños del celular (.aura) publicados como «Con reloj» con un repositorio falso."""
import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from PIL import Image, ImageDraw

import aura_phone_design as phone
import aura_signature_sync as sync
from test_aura_signature_sync import FakeRepo


def aura_file(folder, *, mask=True, user_font=False):
    photo = Image.new("RGB", (1080, 2340), (40, 60, 90))
    ImageDraw.Draw(photo).ellipse((300, 900, 800, 2200), fill=(200, 130, 60))
    project = {
        "id": "x", "name": "La mujer del cuenco", "createdAt": 0, "updatedAt": 0, "hasMask": mask,
        "design": {"customFont": "user:mia.ttf" if user_font else "clock_aura_avant", "centerX": .7, "lightX": .3, "lightY": .5},
        "frame": {"zoom": 1.2}, "atmosphere": {"effect": "FOG"}, "mask": {"feather": 6},
    }
    path = Path(folder) / "diseño.aura"
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("project.json", json.dumps(project))
        buf = io.BytesIO(); photo.save(buf, "JPEG"); z.writestr("photo.jpg", buf.getvalue())
        if mask:
            m = Image.new("L", photo.size); ImageDraw.Draw(m).ellipse((300, 900, 800, 2200), fill=255)
            buf = io.BytesIO(); m.save(buf, "PNG"); z.writestr("mask.png", buf.getvalue())
    return path


class PhoneDesignTest(unittest.TestCase):
    def test_reads_and_publishes_as_a_design_with_clock(self):
        with tempfile.TemporaryDirectory() as folder:
            design = phone.read(aura_file(folder))
            self.assertEqual("La mujer del cuenco", design.title)
            self.assertEqual("clock_aura_avant", design.design["clock"]["customFont"])
            self.assertEqual({"zoom": 1.2}, design.design["frame"])
            self.assertEqual("FOG", design.design["atmosphere"]["effect"])
            self.assertIsNotNone(design.mask)
            repo = FakeRepo()
            gallery = sync.Gallery(repo)
            work = phone.publish(gallery, design, design.title, "Retratos", also_photo=False)
            self.assertEqual(design.design, work["studioDesign"])
            self.assertFalse(work["includePhoto"])
            self.assertTrue(work["mask"].startswith("masks/"))
            catalog = json.loads(repo.read("signature/catalog.json", repo.head()))
            self.assertEqual("La mujer del cuenco", catalog["collections"][0]["items"][0]["title"])
            mask = Image.open(io.BytesIO(repo.read("signature/" + work["mask"], repo.head())))
            self.assertEqual((1440, 3120), mask.size)
            self.assertGreater(mask.getchannel("A").getpixel((720, 2000)), 200)

    def test_phone_only_fonts_are_not_published(self):
        with tempfile.TemporaryDirectory() as folder:
            design = phone.read(aura_file(folder, user_font=True, mask=False))
            self.assertNotIn("customFont", design.design["clock"])
            self.assertEqual(["user:mia.ttf"], design.dropped_fonts)
            self.assertIsNone(design.mask)

    def test_rejects_files_that_are_not_designs(self):
        with tempfile.TemporaryDirectory() as folder:
            bad = Path(folder) / "otro.aura"
            with zipfile.ZipFile(bad, "w") as z:
                z.writestr("hola.txt", "x")
            with self.assertRaises(ValueError):
                phone.read(bad)
            empty = Path(folder) / "vacio.aura"
            empty.write_bytes(b"")
            with self.assertRaisesRegex(ValueError, "vacío"):
                phone.read(empty)
            broken = Path(folder) / "roto.aura"
            broken.write_bytes(b"no es zip")
            with self.assertRaises(ValueError):
                phone.read(broken)


if __name__ == "__main__":
    unittest.main()
