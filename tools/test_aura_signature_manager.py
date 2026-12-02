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
            app.studio.background = False  # dibujo inmediato para poder comprobarlo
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
            # Con poco alto, la barra de abajo (con «Actualizar y reiniciar») se ve entera: se achica la galería.
            root.geometry("1100x420")
            app.update_button.pack(side="right", padx=8)
            root.update()
            self.assertLessEqual(app.bottom.winfo_y() + app.bottom.winfo_height(), root.winfo_height())
            self.assertGreater(app.update_button.winfo_height(), 10)
            self.assertFalse(app.gallery_page.winfo_ismapped())
            app.show_workspace(False)
            root.update()
            self.assertTrue(app.gallery_page.winfo_ismapped())
            self.assertIs(app.studio.project, project)
            self.assertEqual([], errors)

    def test_studio_wheel_zoom_space_pan_and_slider_reset(self):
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
            app.studio.background = False  # dibujo inmediato para poder comprobarlo
            studio = app.studio
            studio.accept_project(Project("Prueba", "Bosque", Image.new("RGB", SIZE, "#354352")))
            app.show_workspace(True)
            root.geometry("1200x900")
            studio.set_tab("Materiales")
            root.update()
            def redraw():
                if studio.draw_job:
                    studio.frame.after_cancel(studio.draw_job)
                studio._draw_now()
                root.update()
            redraw()
            # Rueda del mouse: acerca hacia donde está el puntero (ese punto queda quieto).
            left, top, width, height = studio.preview_bounds
            point = (left + width * .25, top + height * .25)
            studio.zoom_by(1.5, at=point)
            redraw()
            l2, t2, w2, h2 = studio.preview_bounds
            self.assertAlmostEqual(.25, (point[0] - l2) / w2, delta=.02)
            self.assertAlmostEqual(.25, (point[1] - t2) / h2, delta=.02)
            # Barra espaciadora + arrastrar: mueve la imagen.
            before = list(studio.pan)
            studio._space_down(None)
            studio._press(type("E", (), {"x": 300, "y": 300, "num": 1})())
            studio._move(type("E", (), {"x": 340, "y": 280})())
            studio._release(None)
            studio._space_up(None)
            self.assertEqual([before[0] + 40, before[1] - 20], studio.pan)
            # Deslizador: las flechas suben y bajan, el doble clic vuelve al valor de fábrica.
            scales = [w for w in studio.controls.winfo_children() if isinstance(w, manager.ttk.Scale)]
            self.assertTrue(scales)
            scale = scales[0]
            start = float(scale.get())
            scale.focus_force()
            root.update()
            scale.event_generate("<Right>")
            root.update()
            self.assertGreater(float(scale.get()), start)
            for _ in range(2):  # dos clics seguidos en el mismo lugar = doble clic
                scale.event_generate("<ButtonPress-1>", x=5, y=5)
                scale.event_generate("<ButtonRelease-1>", x=5, y=5)
            root.update()
            self.assertAlmostEqual(start, float(scale.get()), delta=1)
            # Cada deslizador cambia SU ajuste (antes las flechas pisaban la clave y ninguno funcionaba).
            studio.set_tab("Encuadre")
            redraw()
            zoom = [w for w in studio.controls.winfo_children() if isinstance(w, manager.ttk.Scale)][0]
            zoom.set(2.5)
            root.call(zoom.cget("command"), 2.5)
            self.assertEqual(2.5, studio.project.design["frame"]["zoom"])
            self.assertFalse(any(k.startswith("<") for k in studio.project.design["frame"]))
            # Pincel libre: pintar sobre la foto suma al sujeto; el borrador lo quita.
            studio.set_tab("Capas")
            studio.set_mask_mode("Pincel")
            redraw()
            left, top, width, height = studio.preview_bounds
            def stroke(x0, x1, y):
                studio._press(type("E", (), {"x": left + width * x0, "y": top + height * y, "num": 1})())
                studio._move(type("E", (), {"x": left + width * x1, "y": top + height * y})())
                studio._release(None)
            stroke(.3, .7, .5)
            mask = studio.project.mask
            self.assertGreater(mask.getpixel((mask.width // 2, mask.height // 2)), 200)
            studio.set_mask_mode("Borrador")
            stroke(.3, .7, .5)
            self.assertLess(studio.project.mask.getpixel((mask.width // 2, mask.height // 2)), 50)
            # Tipografía con las flechas del teclado: pasa a la siguiente y sigue con el foco para seguir cambiando.
            studio.set_tab("Reloj")
            redraw()
            combos = [w for w in studio.controls.winfo_children() if isinstance(w, manager.ttk.Combobox)]
            font_box = combos[0]
            font_box.focus_force()
            root.update()
            first = studio.project.design["clock"].get("customFont")
            font_box.event_generate("<Down>")
            root.update()
            second = studio.project.design["clock"].get("customFont")
            self.assertNotEqual(first, second)
            again = [w for w in studio.controls.winfo_children() if isinstance(w, manager.ttk.Combobox)][0]
            root.update()
            again.event_generate("<Down>")
            root.update()
            self.assertNotEqual(second, studio.project.design["clock"].get("customFont"))
            # Aura Fusion: cada clic propone otra armonía (cambia el color del reloj).
            studio.set_tab("AutoDesign")
            seen = set()
            for _ in range(3):
                studio.harmonize()
                seen.add(studio.project.design["clock"]["color"])
            self.assertGreaterEqual(len(seen), 2)
            # Estilo → Luz y sombra: con «Poner luz a mano», un clic en la foto pone la luz ahí.
            studio.set_tab("Luz y sombra")
            studio.placing_light = True
            redraw()
            left, top, width, height = studio.preview_bounds
            studio._press(type("E", (), {"x": left + width * .2, "y": top + height * .4, "num": 1})())
            studio._release(None)
            clock = studio.project.design["clock"]
            self.assertAlmostEqual(.2, clock["lightX"], delta=.02)
            self.assertAlmostEqual(.4, clock["lightY"], delta=.02)
            self.assertTrue(studio.group_buttons["Estilo"].cget("style").startswith("Accent"))
            # En la app real se dibuja en segundo plano: la ventana sigue respondiendo y la imagen llega igual.
            import time
            studio.background = True
            studio.preview_image = None
            studio._draw_now()
            self.assertTrue(studio.rendering)
            limit = time.time() + 20
            while studio.preview_image is None and time.time() < limit:
                root.update()
                time.sleep(.02)
            self.assertIsNotNone(studio.preview_image)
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
            app.studio.background = False  # dibujo inmediato para poder comprobarlo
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
            self.assertEqual(["mar", "bosque"], list(app.cols.get_children())[1:])
            app.col_order.set(manager.COL_ORDERS[2])
            app._render_collections()
            self.assertEqual(["bosque", "mar"], list(app.cols.get_children())[1:])
            app.cols.selection_set("bosque")
            root.update()
            app.copy_for_codex()
            self.assertIn("Amplía la colección: Bosque", root.clipboard_get())
            app.copy_for_codex(name_only=True)
            self.assertEqual("Bosque", root.clipboard_get())
            app.col_order.set(manager.COL_ORDERS[0])

            app.search.set("zorro")
            self.assertEqual(["zorro"], list(app.cards))
            self.assertEqual([], futures)


if __name__ == "__main__":
    unittest.main()
