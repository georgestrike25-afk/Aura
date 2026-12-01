"""Prueba de interacción de la galería y el visor con Tk, sin conexión."""
import tempfile
import tkinter as tk
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from PIL import Image

import aura_signature_manager as manager
from aura_studio_project import SIZE, Project


class GalleryWindowTest(unittest.TestCase):
    def close_root(self, root):
        for callback in root.tk.splitlist(root.tk.call("after", "info")):
            root.tk.call("after", "cancel", callback)
        root.destroy()

    def test_studio_and_gallery_share_window_and_render_every_panel(self):
        with tempfile.TemporaryDirectory() as folder:
            root = tk.Tk()
            self.addCleanup(self.close_root, root)
            errors = []
            root.report_callback_exception = lambda *error: errors.append(error)
            with (
                patch.object(manager, "data_dir", return_value=Path(folder)),
                patch.object(manager.ManagerApp, "_connect"),
                patch.object(manager, "pystray", None),
            ):
                app = manager.ManagerApp(root)
            project = Project("Prueba", "Bosque", Image.new("RGB", SIZE, "#354352"))
            app.studio.accept_project(project)
            app.show_workspace(True)
            root.update()
            for tab in app.studio.choice_buttons:
                app.studio.set_tab(tab)
                root.update()
                if app.studio.draw_job:
                    app.studio.frame.after_cancel(app.studio.draw_job)
                    app.studio._draw_now()
                self.assertIsNotNone(app.studio.preview_image, tab)
            self.assertIs(app.studio.frame.winfo_toplevel(), root)
            self.assertFalse(app.gallery_page.winfo_ismapped())
            app.show_workspace(False)
            root.update()
            self.assertTrue(app.gallery_page.winfo_ismapped())
            self.assertIs(app.studio.project, project)
            self.assertEqual([], errors)

    def test_selection_double_click_and_fullscreen_zoom(self):
        with tempfile.TemporaryDirectory() as folder:
            root = tk.Tk()
            self.addCleanup(self.close_root, root)
            self.addCleanup(root.update_idletasks)
            futures = []
            root.report_callback_exception = lambda *error: futures.append(error)
            with (
                patch.object(manager, "data_dir", return_value=Path(folder)),
                patch.object(manager.ManagerApp, "_connect"),
                patch.object(manager, "pystray", None),
            ):
                app = manager.ManagerApp(root)
            items = [
                {"id": key, "title": name, "thumb": f"{key}.png", "image": f"{key}.png"}
                for key, name in (("ciervo", "Ciervo"), ("zorro", "Zorro"), ("buho", "Búho"))
            ]
            collections = [{"id": "bosque", "title": "Bosque", "items": items},
                           {"id": "mar", "title": "Mar", "items": []}]
            app.gallery = SimpleNamespace(collections=lambda: collections)
            root.update()
            app._render_collections()
            root.update()

            def click(card, stamp):
                card.event_generate("<ButtonPress-1>", x=25, y=30, time=stamp)
                card.event_generate("<ButtonRelease-1>", x=25, y=30, time=stamp + 30)
                root.update()

            card = app.cards["ciervo"]
            click(card, 1000)
            self.assertIs(card, app.cards["ciervo"], "El primer clic debe conservar el objetivo del doble clic")
            self.assertEqual({"ciervo"}, app.selected_works)

            opened = []
            init = manager.Viewer.__init__

            def capture(viewer, *args):
                opened.append(viewer)
                init(viewer, *args)

            def load(viewer, item):
                viewer.images[item["id"]] = Image.new("RGB", (160, 320), "#425266")

            with patch.object(manager.Viewer, "__init__", capture), patch.object(manager.Viewer, "_load", load):
                click(card, 1200)
            self.assertEqual(1, len(opened))
            viewer = opened[0]
            self.assertEqual("ciervo", viewer.current()["id"])
            viewer.fullscreen(True)
            root.update()
            self.assertEqual("", viewer.bar.winfo_manager())
            viewer.zoom_by(1.25, (100, 120))
            self.assertIsNotNone(viewer.zoom)
            viewer.set_zoom(None)
            self.assertIsNone(viewer.zoom)
            viewer.fullscreen(False)
            root.update()
            self.assertEqual("pack", viewer.bar.winfo_manager())
            viewer.win.destroy()

            app._press_work(SimpleNamespace(state=1, x_root=20, y_root=20), "buho", app.cards["buho"].master)
            self.assertEqual({"ciervo", "zorro", "buho"}, app.selected_works)
            _, y, _, h = app.cols.bbox("mar")
            target = SimpleNamespace(x_root=app.cols.winfo_rootx() + 30, y_root=app.cols.winfo_rooty() + y + h // 2)
            app._drag_work(target)
            self.assertEqual("mar", app.drop_target)
            with patch.object(app, "_queue_move") as move:
                app._drop_work(target)
                move.assert_called_once_with("Mar", "mar")

            app.search.set("zorro")
            self.assertEqual(["zorro"], list(app.cards))
            self.assertEqual([], futures)


if __name__ == "__main__":
    unittest.main()
