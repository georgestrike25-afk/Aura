"""Contrato de Studio y publicación de Signature con un repositorio falso."""
import io
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from PIL import Image, ImageChops, ImageDraw

import aura_signature_sync as sync
import aura_signature_update as updater
import aura_studio_render as renderer
from aura_studio_project import ASSET_ROOT, EFFECTS, MATERIALS, SIZE, Project, segment
from test_aura_signature_sync import FakeRepo


class StudioTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        path = self.root / "Obra.png"
        source = Image.new("RGB", (360, 780), (25, 42, 65))
        ImageDraw.Draw(source).ellipse((128, 230, 232, 624), fill=(194, 130, 55))
        source.save(path)
        self.project = Project.from_photo(path, "Retratos")
        self.project.mask = Image.new("L", SIZE)
        ImageDraw.Draw(self.project.mask).ellipse((512, 920, 928, 2496), fill=255)

    def test_draft_is_portable_and_keeps_fonts_and_mask(self):
        font_key = self.project.add_font(ASSET_ROOT / "clock_bebas.ttf", None)
        self.project.design["clock"]["customFont"] = font_key
        draft = self.root / "Obra.aura"
        self.project.save(draft)
        restored = Project.load(draft)
        self.assertEqual(self.project.design, restored.design)
        self.assertEqual(self.project.fonts, restored.fonts)
        self.assertIsNone(ImageChops.difference(self.project.mask, restored.mask).getbbox())
        self.assertIsNone(ImageChops.difference(self.project.image, restored.image).getbbox())

    def test_works_publish_in_one_commit_and_updating_preserves_photo(self):
        repo = FakeRepo()
        gallery = sync.Gallery(repo)
        notice = self.root / "OFL.txt"
        notice.write_text("License notice for test.")
        key = self.project.add_font(ASSET_ROOT / "clock_bebas.ttf", notice)
        self.project.design["clock"]["customFont"] = key
        work = self.project.publish(gallery, include_design=True, include_photo=True)
        self.assertTrue(work["includePhoto"])
        self.assertEqual(1, repo.n)
        for path in (work["image"], work["mask"], work["thumb"]):
            self.assertIn("signature/" + path, repo.files())
        mask = Image.open(io.BytesIO(repo.files()["signature/" + work["mask"]]))
        self.assertEqual(SIZE, mask.size)
        self.assertEqual((0, 255), mask.getchannel("A").getextrema())
        font = work["studioDesign"]["fonts"][0]
        self.assertIn("signature/" + font["file"], repo.files())
        self.assertIn("signature/" + font["license"], repo.files())

        self.project.work_id = work["id"]
        self.project.design["frame"]["zoom"] = 1.6
        updated = self.project.publish(gallery, include_design=True, include_photo=False)
        self.assertEqual(work["image"], updated["image"])
        self.assertEqual(work["id"], updated["id"])
        self.assertFalse(updated["includePhoto"])
        self.assertEqual(1.6, updated["studioDesign"]["frame"]["zoom"])
        photo_only = self.project.publish(gallery, include_design=False, include_photo=True)
        self.assertTrue(photo_only["includePhoto"])
        self.assertNotIn("studioDesign", photo_only)
        self.assertEqual(1, sum(len(c["items"]) for c in repo.catalog()["collections"]))

    def test_font_requires_license_for_publication(self):
        repo = FakeRepo()
        self.project.design["clock"]["customFont"] = self.project.add_font(ASSET_ROOT / "clock_bebas.ttf", None)
        with self.assertRaisesRegex(ValueError, "licencia"):
            self.project.publish(sync.Gallery(repo), True, True)
        self.assertEqual(0, repo.n)

    def test_three_distinct_proposals_and_every_material_and_atmosphere_render(self):
        initial = renderer.alternatives(self.project, 0)
        later = renderer.alternatives(self.project, 3)
        self.assertNotEqual(initial, later)
        self.assertEqual(3, len({(d["layout"], d["spread"]) for _, d in initial}))
        base = renderer.render(self.project, 88, photo_only=True)
        for material in MATERIALS:
            self.project.design["clock"].update(material=material)
            clock = renderer.render(self.project, 88)
            self.assertIsNotNone(ImageChops.difference(base.convert("RGB"), clock.convert("RGB")).getbbox(), material)
        for effect in EFFECTS:
            self.project.design["atmosphere"]["effect"] = effect
            artwork = renderer.render(self.project, 88)
            self.assertEqual((88, 191), artwork.size, effect)

    def test_light_of_the_photo_and_date_with_the_clock_style(self):
        # La luz de la foto (la figura naranja) ilumina el reloj desde su lado, con su color.
        light = renderer.light_settings(self.project.image, .85, .3)
        self.assertTrue(0 <= light["lightX"] <= 1 and light["lightColor"] != -1)
        clock = self.project.design["clock"]
        clock.update(light, material="METAL", informationMode="ESSENTIAL", informationLikeClock=False,
                     informationStyles={"DATE": {"x": .5, "y": .62, "size": .07}, "TEMPERATURE": {"x": .5, "y": .7, "size": .05}})
        flat = renderer.render(self.project, 180)
        clock["informationLikeClock"] = True
        styled = renderer.render(self.project, 180)
        # Con el estilo del reloj la fecha cambia (material, borde y sombra), y todo sigue del mismo tamaño.
        region = (0, round(191*2*.55), 180, round(191*2*.75))
        self.assertIsNotNone(ImageChops.difference(flat.crop(region).convert("RGB"), styled.crop(region).convert("RGB")).getbbox())
        self.assertEqual(flat.size, styled.size)
        for _, design in renderer.alternatives(self.project, 0):
            self.assertIn("lightX", design)

    def test_cast_shadow_falls_on_the_photo_away_from_the_light(self):
        clock = self.project.design["clock"]
        clock.update(centerX=.5, centerY=.3, lightX=.1, lightY=.3, castShadow=0)
        plain = renderer.render(self.project, 180, photo_only=False)
        clock["castShadow"] = 80
        shaded = renderer.render(self.project, 180)
        diff = ImageChops.difference(plain.convert("RGB"), shaded.convert("RGB")).convert("L").point(lambda v: 255 if v > 12 else 0)
        box = diff.getbbox()
        self.assertIsNotNone(box)
        # La luz está a la izquierda: la sombra cae a la derecha del reloj.
        self.assertGreater((box[0] + box[2]) / 2, 90)

    def test_automatic_selection_finds_the_subject(self):
        # Con el modelo local (U²-Net) encuentra la figura y deja afuera el fondo.
        mask = segment(self.project.image)
        self.assertEqual(SIZE, mask.size)
        w, h = SIZE
        self.assertGreater(mask.getpixel((w // 2, h // 2)), 128)
        self.assertLess(mask.getpixel((w // 12, h // 12)), 64)
        self.assertLess(mask.getpixel((w - w // 12, h - h // 12)), 64)

    def test_seeded_selection_respects_a_foreground_stroke(self):
        try:
            import cv2  # noqa: F401
        except ImportError:
            self.skipTest("OpenCV is installed in the Windows and Linux workflows.")
        mask = segment(self.project.image, (.20, .12, .80, .92), [(0.5, 0.55)])
        self.assertEqual(255, mask.getpixel((720, 1700)))
        self.assertEqual(0, mask.getpixel((100, 100)))

    def test_folder_version_is_staged_safely(self):
        import zipfile
        with tempfile.TemporaryDirectory() as folder, patch.object(updater, "install_dir", return_value=Path(folder) / "Aura Signature"):
            good = Path(folder) / "ok.zip"
            with zipfile.ZipFile(good, "w") as z:
                z.writestr("AuraSignature.exe", b"MZ")
                z.writestr("_internal/base_library.zip", b"x")
            staging = updater._stage(good)
            self.assertTrue((staging / "AuraSignature.exe").is_file())
            self.assertTrue((staging / "_internal" / "base_library.zip").is_file())
            bad = Path(folder) / "malo.zip"
            with zipfile.ZipFile(bad, "w") as z:
                z.writestr("../afuera.txt", b"x")
                z.writestr("AuraSignature.exe", b"MZ")
            with self.assertRaises(IOError):
                updater._stage(bad)
            # Desde el código (no compilado) no es la versión carpeta ni se instala.
            self.assertFalse(updater.is_folder_build())

    def test_windows_updates_stay_in_the_selected_channel(self):
        channel = self.root / "AuraSignature.channel"
        with patch.object(updater.sys, "_MEIPASS", str(self.root), create=True):
            self.assertIn("/aura-signature-pc/", updater.release_url())
            self.assertEqual("Aura Signature", updater.install_dir().name)
            channel.write_text(updater.TEST_RELEASE, encoding="utf-8")
            (self.root / "AuraSignature.version").write_text("a" * 12, encoding="utf-8")
            self.assertIn("/aura-signature-studio-windows-test/", updater.release_url())
            self.assertEqual("Aura Signature Prueba", updater.install_dir().name)
            with patch.object(updater, "latest_build", return_value="b" * 12):
                self.assertEqual("b" * 12, updater.update_available())
            with patch.object(updater, "latest_build", return_value="a" * 12):
                self.assertIsNone(updater.update_available())


if __name__ == "__main__":
    unittest.main()
