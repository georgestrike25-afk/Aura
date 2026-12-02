"""Actualizaciones del gestor de PC: canal estable o de prueba y versión carpeta."""
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import aura_signature_update as updater


class UpdaterTest(unittest.TestCase):
    def test_folder_version_is_staged_safely(self):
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
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            channel = root / "AuraSignature.channel"
            with patch.object(updater.sys, "_MEIPASS", str(root), create=True):
                self.assertIn("/aura-signature-pc/", updater.release_url())
                self.assertEqual("Aura Signature", updater.install_dir().name)
                channel.write_text(updater.TEST_RELEASE, encoding="utf-8")
                (root / "AuraSignature.version").write_text("a" * 12, encoding="utf-8")
                self.assertIn("/aura-signature-studio-windows-test/", updater.release_url())
                self.assertEqual("Aura Signature Prueba", updater.install_dir().name)
                with patch.object(updater, "latest_build", return_value="b" * 12):
                    self.assertEqual("b" * 12, updater.update_available())
                with patch.object(updater, "latest_build", return_value="a" * 12):
                    self.assertIsNone(updater.update_available())


if __name__ == "__main__":
    unittest.main()


class SwapScriptTest(unittest.TestCase):
    def test_waits_without_console_windows_and_closes_stuck_copy(self):
        import tempfile
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as tmp, \
                patch.object(updater, "tempfile") as fake_tmp, patch.object(updater, "_launch") as launch, \
                patch.dict(updater.os.environ, {"LOCALAPPDATA": tmp}):
            fake_tmp.gettempdir.return_value = tmp
            updater._swap_script(Path(tmp) / ".nueva")
            script = Path(launch.call_args[0][0][2]).read_text()
        self.assertNotIn("timeout", script)  # «timeout» abría una ventana negra en cada vuelta
        self.assertIn("ping -n 2 127.0.0.1", script)
        self.assertIn("Get-Process -Name 'AuraSignature'", script)
