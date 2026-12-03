"""Prueba de interacción de la galería y el visor con Tk, sin conexión."""
import os
os.environ["AURA_NO_TRAY"] = "1"  # la bandeja del sistema no se prueba acá
import tempfile
import tkinter as tk
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from PIL import Image

import aura_signature_manager as manager


class GalleryWindowTest(unittest.TestCase):
    def close_root(self, root):
        for callback in root.tk.splitlist(root.tk.call("after", "info")):
            root.tk.call("after", "cancel", callback)
        root.destroy()

    def test_bottom_bar_stays_visible_and_phone_designs_can_be_published(self):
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
            root.update()
            # Sin el editor de PC: los diseños se publican desde el .aura de la app.
            self.assertFalse(hasattr(app, "studio"))
            self.assertTrue(callable(app.publish_phone_design))
            # «Diseños con reloj»: la vista con lo que la app muestra en «Con reloj».
            app.gallery = SimpleNamespace(collections=lambda: [{"id": "a", "title": "Arte", "items": [
                {"id": "1", "title": "Con reloj", "thumb": "x", "studioDesign": {"clock": {}}},
                {"id": "2", "title": "Solo foto", "thumb": "y"},
            ]}])
            app._render_collections()
            self.assertTrue(app.cols.exists(manager.DESIGNS))
            self.assertEqual(1, int(app.cols.item(manager.DESIGNS, "values")[0]))
            app.selected_col = manager.DESIGNS
            self.assertEqual(["1"], [w["id"] for w in app._visible_works()])
            # Con poco alto, la barra de abajo (con «Actualizar y reiniciar») se ve entera: se achica la galería.
            root.geometry("1100x420")
            app.update_button.pack(side="right", padx=8)
            root.update()
            self.assertLessEqual(app.bottom.winfo_y() + app.bottom.winfo_height(), root.winfo_height())
            self.assertGreater(app.update_button.winfo_height(), 10)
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

            # Elegir varias sin teclado y «Todas» / «Ninguna».
            app.select_none()
            app.multi.set(True)
            app._press_work(SimpleNamespace(state=0, x_root=20, y_root=20), "ciervo", app.cards["ciervo"].master)
            app._press_work(SimpleNamespace(state=0, x_root=20, y_root=20), "buho", app.cards["buho"].master)
            self.assertEqual({"ciervo", "buho"}, app.selected_works)
            app._press_work(SimpleNamespace(state=0, x_root=20, y_root=20), "ciervo", app.cards["ciervo"].master)
            self.assertEqual({"buho"}, app.selected_works)
            app.multi.set(False)
            app.select_all()
            self.assertEqual({"ciervo", "zorro", "buho"}, app.selected_works)
            self.assertIn("3 seleccionadas", app.sel_label.cget("text"))
            with patch.object(manager.messagebox, "askyesno", return_value=False) as ask:
                app.delete_works()
                self.assertIn("3 fondos", ask.call_args[0][1])
            app.select_none()
            self.assertEqual(set(), app.selected_works)

            # Estadísticas con muchas colecciones: se puede bajar hasta el final.
            many = [{"id": f"c{n}", "title": f"Colección {n}", "items": [dict(items[0], id=f"o{n}")]} for n in range(40)]
            app.gallery = SimpleNamespace(collections=lambda: many)
            app.statistics()
            root.update()
            first, last = app.stats_canvas.yview()
            self.assertLess(last, 1.0, "Con 40 colecciones el contenido tiene que desbordar y poder bajarse")
            app.stats_canvas.yview_moveto(1.0)
            root.update()
            self.assertAlmostEqual(1.0, app.stats_canvas.yview()[1], places=2)
            app.stats_canvas.winfo_toplevel().destroy()
            app.gallery = SimpleNamespace(collections=lambda: collections)

            # Orden por cantidad y copiar el pedido para Codex.
            app.col_order.set(manager.COL_ORDERS[1])
            app._render_collections()
            self.assertEqual(["mar", "bosque"], list(app.cols.get_children())[2:])
            app.col_order.set(manager.COL_ORDERS[2])
            app._render_collections()
            self.assertEqual(["bosque", "mar"], list(app.cols.get_children())[2:])
            app.cols.selection_set("bosque")
            root.update()
            app.copy_for_codex()
            self.assertIn("Amplía la colección: Bosque", root.clipboard_get())
            app.copy_for_codex(name_only=True)
            self.assertEqual("Bosque", root.clipboard_get())
            app.col_order.set(manager.COL_ORDERS[0])

            app.search.set("zorro")
            # La búsqueda espera a que se deje de escribir (220 ms) y recién ahí filtra.
            self.assertEqual(["ciervo", "zorro", "buho"], list(app.cards))
            import time as _time
            limit = _time.monotonic() + 2
            while list(app.cards) != ["zorro"] and _time.monotonic() < limit:
                root.update()
                _time.sleep(0.02)
            self.assertEqual(["zorro"], list(app.cards))
            self.assertEqual([], futures)


if __name__ == "__main__":
    unittest.main()


class SingleInstanceTest(unittest.TestCase):
    def test_second_launch_shows_the_open_window(self):
        import os, threading
        import socket
        with socket.socket() as probe:  # un puerto libre de esta máquina
            probe.bind(("127.0.0.1", 0))
            os.environ["AURA_SINGLE_PORT"] = str(probe.getsockname()[1])
        try:
            first = manager.claim_single_instance()
            self.assertTrue(first)
            shown = threading.Event()
            manager.listen_single_instance(first, shown.set)
            self.assertIsNone(manager.claim_single_instance())
            self.assertTrue(shown.wait(3))
            shown.clear()
            self.assertIsNone(manager.claim_single_instance(show=False))
            self.assertFalse(shown.wait(0.5))
            first.close()
        finally:
            del os.environ["AURA_SINGLE_PORT"]


class PopupMenuTest(unittest.TestCase):
    def test_menu_runs_the_chosen_item_and_closes(self):
        root = tk.Tk()
        self.addCleanup(root.destroy)
        done = []
        menu = manager.PopupMenu(root, [("title", "GALERÍA"), ("⟳", "Sincronizar ahora", lambda: done.append("sync"), "F5"),
                                        ("sep",), ("🗑", "Quitar", lambda: done.append("no"), None, True, False)])
        menu.show(10, 10)
        root.update()
        rows = {text: (enabled, parts) for text, _, enabled, parts in menu.rows}
        self.assertFalse(rows["Quitar"][0])  # deshabilitado: no hace nada
        rows["Sincronizar ahora"][1][2].event_generate("<ButtonRelease-1>")
        root.update()
        root.after(30)
        root.update()
        self.assertEqual(["sync"], done)
        self.assertIsNone(menu.win)


class GalleryPerformanceTest(unittest.TestCase):
    def test_many_works_render_in_chunks_and_clicks_do_not_rebuild(self):
        with tempfile.TemporaryDirectory() as folder:
            root = tk.Tk()
            self.addCleanup(root.destroy)
            with (
                patch.object(manager, "data_dir", return_value=Path(folder)),
                patch.object(manager.ManagerApp, "_connect"),
                patch.object(manager, "pystray", None),
            ):
                app = manager.ManagerApp(root)
            items = [{"id": f"w{i}", "title": f"Obra {i}", "thumb": f"w{i}.png"} for i in range(300)]
            app.gallery = SimpleNamespace(collections=lambda: [{"id": "c", "title": "Muchas", "items": items}])
            root.update()
            app._render_collections()
            # Enseguida aparece la primera tanda; el resto llega sin congelar la ventana.
            self.assertEqual(app.RENDER_CHUNK, len(app.cards))
            for _ in range(200):
                root.update()
                if len(app.cards) == 300:
                    break
            self.assertEqual(300, len(app.cards))
            first = app.cards["w0"]
            # Elegir una obra (aparece la barra de abajo) no vuelve a armar las tarjetas.
            app.selected_works = {"w0"}
            app._paint_selection()
            root.update()
            root.after(150)
            root.update()
            self.assertIs(first, app.cards["w0"])
            # Releer la galería sin cambios tampoco.
            app.events.put(("catalog", None))
            app._drain()
            app._drain()
            root.update()
            self.assertIs(first, app.cards["w0"])


class RealThumbnailsTest(unittest.TestCase):
    def test_cards_and_covers_show_real_thumbnails(self):
        with tempfile.TemporaryDirectory() as folder:
            root = tk.Tk()
            self.addCleanup(root.destroy)
            with (
                patch.object(manager, "data_dir", return_value=Path(folder)),
                patch.object(manager.ManagerApp, "_connect"),
                patch.object(manager, "pystray", None),
            ):
                app = manager.ManagerApp(root)
            app.cache.mkdir(parents=True, exist_ok=True)
            Image.new("RGB", (1080, 2340), "#336699").save(app.cache / "a.jpg")
            Image.new("RGB", (1080, 2340), "#993366").save(app.cache / "b.png")
            items = [{"id": "a", "title": "Jpg", "thumb": "a.jpg"}, {"id": "b", "title": "Png", "thumb": "b.png"}]
            app.gallery = SimpleNamespace(collections=lambda: [{"id": "c", "title": "Fotos", "items": items}])
            root.update()
            app._render_collections()
            root.update()
            self.assertTrue(app.cols.exists("c"))
            self.assertTrue(app.cols.item("c", "image"))
            for wid in ("a", "b"):
                self.assertTrue(app.cards[wid].find_withtag("thumb"))
                self.assertEqual("image", app.cards[wid].type(app.cards[wid].find_withtag("thumb")[0]))

    def test_designs_published_from_this_pc_show_the_clock_preview(self):
        with tempfile.TemporaryDirectory() as folder:
            root = tk.Tk()
            self.addCleanup(root.destroy)
            with (
                patch.object(manager, "data_dir", return_value=Path(folder)),
                patch.object(manager.ManagerApp, "_connect"),
                patch.object(manager, "pystray", None),
            ):
                app = manager.ManagerApp(root)
            app.cache.mkdir(parents=True, exist_ok=True)
            Image.new("RGB", (1080, 2340), "#000000").save(app.cache / "a.jpg")
            item = {"id": "a", "title": "Con reloj", "thumb": "a.jpg", "studioDesign": {"clock": {}}}
            app._save_design_preview("a", Image.new("RGB", (360, 780), "#ff0000"))
            image = app._thumb_image(item)
            self.assertIsNotNone(image)
            r, g, b = (int(v) for v in root.tk.call(str(image), "get", 50, 50))
            self.assertGreater(r, 200)  # la miniatura de la app (roja), no la foto sola (negra)
