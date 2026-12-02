"""Espacio Studio dentro de Aura Signature para Windows."""
from __future__ import annotations

import copy
import math
import re
from pathlib import Path

import tkinter as tk
from tkinter import colorchooser, filedialog, messagebox, ttk

from PIL import Image, ImageDraw, ImageOps, ImageTk

import aura_studio_render as painter
from aura_studio_project import (
    EFFECTS, FIELDS, MATERIALS, MODES, SETS, SLOTS, Project, color_hex, defaults, from_hex, open_mask, segment,
)

SLOT_LABELS = dict(zip(SLOTS, ("Horas · decenas", "Horas · unidades", "Minutos · decenas", "Minutos · unidades")))
TABS = ("AutoDesign", "Encuadre", "Reloj", "Dígitos", "Ajuste", "Deformar", "Materiales", "Fecha y clima", "Ambiente", "Capas", "Exportar",
        "Luz y sombra")
# Menú en grupos (igual que en el celular): grupo → secciones (nombre interno, nombre visible).
GROUPS = (
    ("AutoDesign", (("AutoDesign", "AutoDesign"),)),
    ("Foto", (("Encuadre", "Encuadre"), ("Capas", "Sujeto"), ("Ambiente", "Ambiente"))),
    ("Reloj", (("Reloj", "Fuente y color"), ("Ajuste", "Tamaño y lugar"), ("Dígitos", "Cada número"))),
    ("Estilo", (("Luz y sombra", "Luz y sombra"), ("Materiales", "Material"), ("Deformar", "Deformar"))),
    ("Fecha y clima", (("Fecha y clima", "Fecha y clima"),)),
    ("Listo", (("Exportar", "Exportar"),)),
)


def group_of(tab):
    return next(name for name, sections in GROUPS if any(tab == key for key, _ in sections))
PIC_TYPES = [("Imágenes", "*.png *.jpg *.jpeg *.webp")]


class Studio:
    def __init__(self, parent, app, colors):
        self.app = app
        self.colors = colors
        self.frame = ttk.Frame(parent)
        self.project = None
        self.saved = None
        self.dirty = False
        self.project_revision = 0
        self.active = False
        self.tab = "Reloj"
        self.slot = SLOTS[0]
        self.field = None
        self.edit_group = "Cifra"
        self.group_styles = None
        self.corner = 0
        self.mode = "Inteligente"
        self.radius = .026
        self.show_mask = True
        self.photo_only = False
        self.zoom = 1.
        # Vista ampliada: desplazamiento (píxeles), barra espaciadora apretada y dibujo nítido en segundo plano.
        self.pan = [0., 0.]
        self.space = False
        self.pan_drag = None
        self.placing_light = False
        self.sharp_job = None
        self.draw_seq = 0
        self.rendering = False
        self.dirty = False
        self.background = True
        # Lo que termina en segundo plano se entrega a la ventana por esta cola (Tk no admite llamadas desde otro hilo).
        import queue
        self.done = queue.SimpleQueue()
        self.polling = False
        self.sharp_busy = False
        self.preview_time = tk.StringVar(value="06:42")
        self.preview_time.trace_add("write", lambda *_: self.draw())
        self.color_target = None
        self.pending = None
        self.draw_job = None
        self.drag = None
        self.preview_bounds = None
        self.preview_image = None
        self.image_layer = None
        self.thumbnail_images = []
        self.undo_stack = []
        self.redo_stack = []
        self.proposal_round = 0
        self.choice_buttons = {}
        self.tab_columns = 0
        self.phase = 0.
        self.show_motion = False
        self.motion_job = None
        self._build()

    def _build(self):
        toolbar = ttk.Frame(self.frame, padding=(14, 10))
        toolbar.pack(fill="x")
        self.title = ttk.Label(toolbar, text="Studio", style="StudioTitle.TLabel")
        self.title.pack(side="left")
        for label, fn in (
            ("Guardar proyecto", self.save), ("Abrir proyecto", self.load), ("Abrir foto", self.open_photo),
            ("Rehacer", self.redo), ("Deshacer", self.undo),
        ):
            ttk.Button(toolbar, text=label, command=fn).pack(side="right", padx=3)
        groups = ttk.Frame(self.frame, padding=(12, 0, 12, 4))
        groups.pack(fill="x")
        self.group_buttons = {}
        for index, (name, sections) in enumerate(GROUPS):
            button = ttk.Button(groups, text=name, command=lambda first=sections[0][0]: self.set_tab(first))
            button.grid(row=0, column=index, sticky="ew", padx=1)
            groups.columnconfigure(index, weight=1)
            self.group_buttons[name] = button
        # Secciones del grupo elegido (se muestran solo las de ese grupo).
        self.sections = ttk.Frame(self.frame, padding=(12, 0, 12, 8))
        self.sections.pack(fill="x")
        labels = {key: label for _, sections in GROUPS for key, label in sections}
        for name in TABS:
            self.choice_buttons[name] = ttk.Button(self.sections, text=labels.get(name, name), command=lambda n=name: self.set_tab(n))
        body = ttk.Frame(self.frame, padding=(12, 0, 12, 10))
        body.pack(fill="both", expand=True)
        left = ttk.Frame(body, width=190, padding=(10, 8), style="Sidebar.TFrame")
        left.pack(side="left", fill="y")
        left.pack_propagate(False)
        self.layers = ttk.Frame(left, style="Sidebar.TFrame")
        self.layers.pack(fill="both", expand=True)

        right = ttk.Frame(body, width=300)
        right.pack(side="right", fill="y", padx=(10, 0))
        right.pack_propagate(False)
        self.publish_button = ttk.Button(right, text="Publicar en Signature", style="Accent.TButton", command=self.publish)
        self.publish_button.pack(side="bottom", fill="x", pady=(8, 0))
        self.settings_canvas = tk.Canvas(right, bg=self.colors["bg"], highlightthickness=0, borderwidth=0)
        settings_scroll = ttk.Scrollbar(right, orient="vertical", command=self.settings_canvas.yview)
        self.settings_canvas.configure(yscrollcommand=settings_scroll.set)
        settings_scroll.pack(side="right", fill="y")
        self.settings_canvas.pack(fill="both", expand=True)
        self.controls = ttk.Frame(self.settings_canvas, padding=(8, 5, 8, 10))
        controls_window = self.settings_canvas.create_window((0, 0), anchor="nw", window=self.controls)
        self.controls.bind("<Configure>", lambda _: self.settings_canvas.configure(scrollregion=self.settings_canvas.bbox("all")))
        self.settings_canvas.bind("<Configure>", lambda e: self.settings_canvas.itemconfigure(controls_window, width=e.width))

        middle = ttk.Frame(body)
        middle.pack(fill="both", expand=True, padx=(10, 0))
        footer = ttk.Frame(middle)
        footer.pack(side="bottom", pady=(7, 0))
        self.zoom_label = ttk.Label(footer, text="100%")
        ttk.Button(footer, text="−", width=3, command=lambda: self.zoom_by(.8)).pack(side="left")
        self.zoom_label.pack(side="left", padx=6)
        ttk.Button(footer, text="+", width=3, command=lambda: self.zoom_by(1.25)).pack(side="left")
        ttk.Button(footer, text="Ajustar", command=self.reset_zoom).pack(side="left", padx=6)
        ttk.Label(footer, text="Hora de prueba").pack(side="left", padx=(14, 5))
        ttk.Entry(footer, textvariable=self.preview_time, width=6).pack(side="left")
        self.canvas = tk.Canvas(middle, bg="#0C1014", highlightthickness=0)
        self.canvas.pack(fill="both", expand=True)
        self.canvas.bind("<Configure>", lambda _: self.draw())
        self.canvas.bind("<ButtonPress-1>", self._press)
        self.canvas.bind("<B1-Motion>", self._move)
        self.canvas.bind("<ButtonRelease-1>", self._release)
        self.canvas.bind("<Motion>", self._brush_cursor)
        self.canvas.bind("<Leave>", lambda _: self.canvas.delete("brushcursor"))
        for event in ("<MouseWheel>", "<Button-4>", "<Button-5>"):
            self.canvas.bind(event, self._wheel_zoom)
        # Barra espaciadora apretada (o botón del medio): arrastrar mueve la imagen ampliada.
        self.canvas.bind("<Enter>", lambda _: self.canvas.focus_set())
        self.canvas.bind("<KeyPress-space>", self._space_down)
        self.canvas.bind("<KeyRelease-space>", self._space_up)
        self.canvas.bind("<ButtonPress-2>", self._pan_start)
        self.canvas.bind("<B2-Motion>", self._pan_move)
        self.canvas.bind("<ButtonRelease-2>", lambda _: self._pan_end())

    def layout_sections(self):
        group = group_of(self.tab)
        for name, button in self.group_buttons.items():
            button.configure(style="Accent.TButton" if name == group else "TButton")
        keys = [key for name, sections in GROUPS if name == group for key, _ in sections]
        for button in self.choice_buttons.values():
            button.grid_forget()
        if len(keys) > 1:
            for index, key in enumerate(keys):
                self.choice_buttons[key].grid(row=0, column=index, sticky="ew", padx=1)

    def activate(self, active):
        self.active = active
        if active:
            self.refresh()
        else:
            self.stop_motion()

    def accept_project(self, project, path=None):
        self.project_revision += 1
        self.project = project
        self.saved = path
        self.dirty = False
        self.proposal_round = 0
        self.photo_only = False
        self.color_target = None
        self.canvas.configure(cursor="")
        self.undo_stack.clear()
        self.redo_stack.clear()
        self.zoom = 1.
        self.zoom_label.configure(text="100%")
        self.refresh()

    def can_replace(self):
        return not self.dirty or messagebox.askyesno("Aura Signature", "¿Abrir otro proyecto? Hay cambios sin guardar.", parent=self.app.root)

    def open_photo(self, path=None):
        if not self.can_replace():
            return
        path = path or filedialog.askopenfilename(title="Abrir fotografía en Studio", filetypes=PIC_TYPES)
        if not path:
            return
        try:
            collection = self.app._current()
            self.accept_project(Project.from_photo(Path(path), collection["title"] if collection else "Creaciones"))
        except (OSError, ValueError) as error:
            self.error(error)

    def load(self):
        if not self.can_replace():
            return
        file = filedialog.askopenfilename(filetypes=[("Proyecto Aura", "*.aura")], title="Abrir proyecto")
        if file:
            try:
                self.accept_project(Project.load(Path(file)), Path(file))
            except Exception as error:
                self.error(error)

    def save(self):
        if self.project is None:
            return
        path = self.saved or filedialog.asksaveasfilename(initialfile=self.project.title, defaultextension=".aura",
                                                         filetypes=[("Proyecto Aura", "*.aura")], title="Guardar proyecto")
        if not path:
            return
        try:
            self.project.save(Path(path))
            self.saved = Path(path)
            self.dirty = False
            self.app.log(f"Proyecto guardado en {self.saved.name}.")
        except (OSError, ValueError) as error:
            self.error(error)

    def error(self, error):
        messagebox.showerror("Aura Signature", str(error), parent=self.app.root)

    def _snapshot(self):
        return copy.deepcopy(self.project.design), self.project.mask

    def remember(self):
        self.undo_stack.append(self._snapshot())
        self.undo_stack = self.undo_stack[-12:]
        self.redo_stack.clear()
        self.dirty = True

    def undo(self):
        if self.undo_stack:
            self.redo_stack.append(self._snapshot())
            self.project.design, self.project.mask = self.undo_stack.pop()
            self.dirty = True
            self.refresh()

    def redo(self):
        if self.redo_stack:
            self.undo_stack.append(self._snapshot())
            self.project.design, self.project.mask = self.redo_stack.pop()
            self.dirty = True
            self.refresh()

    def set_tab(self, tab):
        self.tab = tab
        if tab != "Ambiente":
            self.stop_motion()
        self.refresh()

    def refresh(self):
        self.title.configure(text=self.project.title if self.project else "Studio")
        for name, button in self.choice_buttons.items():
            button.configure(style="Accent.TButton" if name == self.tab else "TButton")
        self.layout_sections()
        self.publish_button.configure(state="normal" if self.project and self.pending is None else "disabled")
        for widget in self.layers.winfo_children():
            widget.destroy()
        ttk.Label(self.layers, text="Capas", style="Sidebar.TLabel").pack(anchor="w", pady=(0, 12))
        if self.project:
            ttk.Button(self.layers, text="Protagonista", command=lambda: self.set_tab("Capas")).pack(fill="x", pady=2)
            ttk.Button(self.layers, text="Reloj", command=lambda: self.set_tab("Reloj")).pack(fill="x", pady=2)
            if self.project.design["clock"].get("artistic", {}).get("enabled"):
                for slot in reversed(self.project.design["clock"]["artistic"].get("order", SLOTS)):
                    ttk.Button(self.layers, text=SLOT_LABELS[slot], style="Accent.TButton" if self.tab == "Dígitos" and slot == self.slot else "TButton",
                               command=lambda s=slot: self.select_slot(s)).pack(fill="x", padx=(12, 0), pady=2)
            ttk.Button(self.layers, text="Fotografía", command=lambda: self.set_tab("Encuadre")).pack(fill="x", pady=2)
            ttk.Button(self.layers, text="Editar máscara", command=lambda: self.set_tab("Capas")).pack(side="bottom", fill="x")
        if self.render_controls():
            self.settings_canvas.yview_moveto(0)
        self.draw()

    def render_controls(self):
        for widget in self.controls.winfo_children():
            widget.destroy()
        self.thumbnail_images.clear()
        self.group_styles = None
        ttk.Label(self.controls, text=self.tab, style="Sidebar.TLabel").pack(anchor="w", pady=(0, 10))
        if self.project is None:
            ttk.Label(self.controls, text="Abrí una foto o un proyecto para empezar.", wraplength=240).pack(anchor="w")
            return False
        handlers = (
            self.autodesign_controls, self.frame_controls, self.clock_controls, self.digit_controls,
            self.adjust_controls, self.warp_controls, self.material_controls, self.info_controls,
            self.atmosphere_controls, self.mask_controls, self.export_controls, self.light_controls,
        )
        handlers[TABS.index(self.tab)]()
        return True

    def button(self, label, command):
        ttk.Button(self.controls, text=label, command=command).pack(fill="x", pady=3)

    def choice(self, label, options, value, callback):
        box_labels = list(options.values())
        if label:
            ttk.Label(self.controls, text=label).pack(anchor="w", pady=(7, 1))
        combo = ttk.Combobox(self.controls, values=box_labels, state="readonly")
        combo.set(options.get(value, ""))
        combo.pack(fill="x", pady=(0, 4))
        combo.bind("<<ComboboxSelected>>", lambda _: callback(list(options)[combo.current()]))
        # Flechas del teclado: pasan a la opción anterior o siguiente sin abrir la lista (la vista previa cambia).
        def step(delta):
            index = combo.current() if combo.current() >= 0 else 0
            new = max(0, min(len(box_labels) - 1, index + delta))
            if new != index:
                self.refocus = label  # al rearmar el panel, el foco vuelve a este selector
                combo.current(new)
                callback(list(options)[new])
            return "break"
        for arrow, delta in (("<Up>", -1), ("<Left>", -1), ("<Down>", 1), ("<Right>", 1)):
            combo.bind(arrow, lambda _, d=delta: step(d))
        combo.bind("<Enter>", lambda _: combo.focus_set())
        if label and getattr(self, "refocus", None) == label:
            self.refocus = None
            self.frame.after_idle(lambda: combo.winfo_exists() and combo.focus_set())

    def select(self, label, options, obj, key, default, refresh=True):
        self.choice(label, options, obj.get(key, default), lambda v: self.set_value(obj, key, v, refresh))

    def set_value(self, obj, key, value, refresh=False):
        if obj.get(key) == value and not (self.group_styles and self.group_styles[0] is obj):
            return
        self.remember()
        self.assign(obj, key, value)
        if refresh:
            position = self.settings_canvas.yview()[0]
            self.refresh()
            self.settings_canvas.update_idletasks()
            self.settings_canvas.yview_moveto(position)
        else:
            self.draw()

    def assign(self, obj, key, value):
        obj[key] = value
        if self.group_styles and self.group_styles[0] is obj:
            for other in self.group_styles[1:]:
                if key == "locked" or not other.get("locked"):
                    other[key] = value

    def toggle(self, label, obj, key, default=False, refresh=False):
        var = tk.BooleanVar(value=obj.get(key, default))
        ttk.Checkbutton(self.controls, text=label, variable=var,
                        command=lambda: self.set_value(obj, key, var.get(), refresh)).pack(anchor="w", pady=4)

    def slider(self, label, obj, key, default, lower, upper, step, suffix="", *, setter=None, edits=True):
        row = ttk.Frame(self.controls)
        row.pack(fill="x", pady=(5, 0))
        ttk.Label(row, text=label).pack(side="left")
        value = obj.get(key, default)
        var = tk.StringVar()
        ttk.Label(row, textvariable=var, style="Muted.TLabel").pack(side="right")
        def format_value(v):
            return f"{v:.{0 if step >= 1 else 3}f}".rstrip("0").rstrip(".") + suffix if step < 1 else f"{v:.0f}{suffix}"
        var.set(format_value(value))
        control = ttk.Scale(self.controls, from_=lower, to=upper, orient="horizontal", style="Studio.Horizontal.TScale")
        control.set(value)
        control.pack(fill="x", pady=(0, 4))
        changing = False
        def update(raw):
            nonlocal changing
            new = round(round(float(raw) / step)*step, 5)
            if step >= 1:
                new = round(new)
            if not changing and edits:
                self.remember()
                changing = True
            self.assign(obj, key, new)
            if setter is not None:
                setter(new)
            var.set(format_value(new))
            self.draw()
        def finish(_):
            nonlocal changing
            changing = False
        control.configure(command=update)
        control.bind("<ButtonRelease-1>", finish)
        control.bind("<KeyRelease>", finish)
        def set_to(new):
            new = max(lower, min(upper, new))
            control.set(new)
            update(new)
            finish(None)
            return "break"
        # Doble clic: vuelve al valor de fábrica. Flechas: de a un paso (con Mayús, de a diez).
        control.bind("<Double-Button-1>", lambda _: set_to(default))
        # (Ojo: no usar «key» acá; es el ajuste que cambia este deslizador.)
        for arrow, sign in (("<Left>", -1), ("<Down>", -1), ("<Right>", 1), ("<Up>", 1)):
            control.bind(arrow, lambda e, sign=sign: set_to(float(control.get()) + sign*step*(10 if e.state & 1 else 1)))
        control.bind("<Enter>", lambda _: control.focus_set())

    def textbox(self, label, obj, key, fallback):
        ttk.Label(self.controls, text=label).pack(anchor="w", pady=(6, 1))
        value = tk.StringVar(value=obj.get(key, fallback))
        entry = ttk.Entry(self.controls, textvariable=value)
        entry.pack(fill="x")
        for event in ("<FocusOut>", "<Return>"):
            entry.bind(event, lambda _: self.set_value(obj, key, value.get()))

    def color_control(self, obj, key="color", label="Color"):
        ttk.Label(self.controls, text=label).pack(anchor="w", pady=(7, 2))
        row = ttk.Frame(self.controls)
        row.pack(fill="x")
        current = obj.get(key)
        current_hex = color_hex(-1 if current is None else current)
        var = tk.StringVar(value=current_hex)
        def assign(value):
            if re.fullmatch(r"#[a-fA-F0-9]{6}", value):
                self.set_value(obj, key, from_hex(value))
                var.set(value.upper())
                swatch.configure(bg=value, activebackground=value)
        swatch = tk.Button(row, bg=current_hex, activebackground=current_hex, width=3,
                           command=lambda: assign(colorchooser.askcolor(current_hex, parent=self.app.root)[1] or ""))
        swatch.pack(side="left")
        entry = ttk.Entry(row, textvariable=var, width=8)
        entry.pack(side="left", padx=6)
        entry.bind("<Return>", lambda _: assign(var.get()))
        entry.bind("<FocusOut>", lambda _: assign(var.get()))
        def pick():
            self.color_target = assign
            self.canvas.configure(cursor="crosshair")
            self.app.log("Tocá un punto de la fotografía para tomar su color.")
        ttk.Button(row, text="Cuentagotas", command=pick).pack(side="left")

    def choose_font(self, obj, key):
        options = {None: "Predeterminada", **painter.fonts(), **{"user:" + k: f[0] for k, f in self.project.fonts.items()}}
        self.select("Tipografía", options, obj, key, None)
        def load():
            picked = filedialog.askopenfilename(title="Importar tipografía", filetypes=[("Fuentes", "*.ttf *.otf")])
            if not picked:
                return
            license_file = None
            if messagebox.askyesno("Importar tipografía", "¿Tenés el texto de una licencia que permite uso comercial y redistribución? Podés adjuntarlo ahora.", parent=self.app.root):
                license_file = filedialog.askopenfilename(title="Elegí el texto de licencia", filetypes=[("Texto", "*.txt"), ("Todos", "*")])
            try:
                key_id = self.project.add_font(Path(picked), Path(license_file) if license_file else None)
                self.set_value(obj, key, key_id, True)
            except (OSError, ValueError) as error:
                self.error(error)
        self.button("Importar TTF / OTF", load)

    def clock_controls(self):
        obj = self.project.design["clock"]
        self.choose_font(obj, "customFont")
        self.select("Formato", {"SYSTEM": "Del sistema", "H12": "12 horas", "H24": "24 horas"}, obj, "hourFormat", "SYSTEM")
        self.select("Orientación", {"HORIZONTAL": "Horizontal", "VERTICAL": "Vertical"}, obj, "layout", "HORIZONTAL")
        self.toggle("Dos puntos", obj, "showColon", True)
        self.toggle("Horas en negrita", obj, "boldHours", True)
        if not obj.get("customFont"):
            self.select("Fuente del sistema", {
                "THIN": "Fina", "LIGHT": "Ligera", "REGULAR": "Normal", "MEDIUM": "Media",
                "BLACK": "Negra", "CONDENSED": "Estrecha", "SERIF": "Serif", "MONO": "Mono",
            }, obj, "font", "THIN")
        self.color_control(obj)
        self.slider("Tamaño", obj, "size", .28, .1, .5, .005)
        self.slider("Espaciado", obj, "letterSpacing", 0., -.1, .4, .005)
        self.slider("Opacidad", obj, "opacity", 100, 0, 100, 1, "%")

    def frame_controls(self):
        frame = self.project.design.setdefault("frame", {})
        self.slider("Zoom de la foto", frame, "zoom", 1., 1., 5., .025)
        self.slider("Desplazamiento X", frame, "offsetX", 0., -1., 1., .005)
        self.slider("Desplazamiento Y", frame, "offsetY", 0., -1., 1., .005)
        self.button("Restablecer encuadre", lambda: self.set_value(self.project.design, "frame", defaults()["frame"], True))
        self.button("Comparar foto y diseño", self.toggle_original)

    def toggle_original(self):
        self.photo_only = not self.photo_only
        self.draw()

    def select_slot(self, slot):
        self.slot = slot
        self.set_tab("Dígitos")

    def digit_controls(self):
        art = self.project.design["clock"].setdefault("artistic", {})
        self.toggle("Dígitos independientes", art, "enabled", False, True)
        if not art.get("enabled"):
            return
        def select_group(group):
            self.edit_group = group
            self.refresh()
        groups = {"Cifra": (self.slot,), "Horas": SLOTS[:2], "Minutos": SLOTS[2:], "Todos": SLOTS}
        self.choice("Editar", {g: g for g in groups}, self.edit_group, select_group)
        self.choice("Posición del dígito", SLOT_LABELS, self.slot, self.select_slot)
        digits = art.setdefault("digits", {})
        targets = groups[self.edit_group]
        self.group_styles = [digits.setdefault(slot, {}) for slot in targets]
        self.group_styles.sort(key=lambda style: style.get("locked", False))
        digit = self.group_styles[0]
        self.toggle("Bloquear", digit, "locked", False, True)
        self.toggle("Ocultar", digit, "hidden", False)
        if digit.get("locked"):
            return
        for key, label, default, lo, hi, step in (
            ("offsetX", "Posición X", 0., -1., 1., .005), ("offsetY", "Posición Y", 0., -1., 1., .005),
            ("scaleX", "Ancho", 1., .25, 3., .01), ("scaleY", "Alto", 1., .25, 3., .01),
            ("rotation", "Rotación", 0., -180, 180, 1), ("skewX", "Inclinación", 0., -1, 1, .01),
            ("opacity", "Opacidad", 100, 0, 100, 1),
        ):
            self.slider(label, digit, key, default, lo, hi, step)
        self.color_control(digit)
        self.choose_font(digit, "fontId")
        self.select("Material", {None: "Como el reloj", **{k: v[0] for k, v in MATERIALS.items()}}, digit, "material", None)
        self.slider("Intensidad", digit, "intensity", 70, 0, 100, 1, "%")
        self.select("Profundidad", {"INHERIT": "Como el reloj", "BEHIND_SUBJECT": "Detrás del sujeto",
                                     "IN_FRONT_OF_SUBJECT": "Delante del sujeto"}, digit, "depth", "INHERIT")
        def move_layer(step):
            order = list(art.get("order", SLOTS))
            index = order.index(self.slot)
            other = max(0, min(len(order)-1, index+step))
            order[index], order[other] = order[other], order[index]
            self.set_value(art, "order", order, True)
        self.button("Subir capa", lambda: move_layer(1))
        self.button("Bajar capa", lambda: move_layer(-1))
        def reset():
            self.remember()
            for slot in targets:
                if not digits[slot].get("locked"):
                    digits[slot] = {}
            self.refresh()
        self.button("Restablecer selección", reset)

    def adjust_controls(self):
        d = self.project.design["clock"]
        for key, label, value, low, high, step in (
            ("stretchX", "Ancho", 1., .5, 2.5, .01), ("stretchY", "Alto", 1., .5, 2.5, .01),
            ("size", "Tamaño", .28, .1, .5, .005), ("spread", "Separación", 0., 0., 1., .01),
            ("rotation", "Rotación", 0., -45, 45, .5), ("centerX", "Posición X", .5, 0, 1, .005),
            ("centerY", "Posición Y", .3, 0, 1, .005),
        ):
            self.slider(label, d, key, value, low, high, step)
        self.button("Separar hasta los bordes", lambda: self.set_value(d, "spread", 1., True))

    def warp_controls(self):
        clock = self.project.design["clock"]
        current = list(clock.get("warp") or [0.] * 8)
        def setcorner(value):
            self.corner = value
            self.refresh()
        self.choice("Esquina", dict(enumerate(("Superior izquierda", "Superior derecha", "Inferior derecha", "Inferior izquierda"))), self.corner, setcorner)
        for axis, label in enumerate(("Desplazamiento X", "Desplazamiento Y")):
            index = self.corner * 2 + axis
            proxy = {"value": current[index]}
            def place(raw, i=index):
                values = list(clock.get("warp") or [0.] * 8)
                values[i] = raw
                clock["warp"] = values
            self.slider(label, proxy, "value", 0., -.4, .4, .005, setter=place)
        self.button("Perspectiva izquierda", lambda: self.set_value(clock, "warp", [0., .06, 0., 0., 0., 0., 0., -.06], True))
        self.button("Perspectiva derecha", lambda: self.set_value(clock, "warp", [0., 0., 0., .06, 0., -.06, 0., 0.], True))
        self.button("Quitar deformación", lambda: self.set_value(clock, "warp", [], True))

    def material_controls(self):
        clock = self.project.design["clock"]
        def apply(value):
            self.remember()
            clock["material"] = value
            clock.update(zip(("shadow", "depth", "bevel", "reflection", "glow"), MATERIALS[value][1:]))
            self.refresh()
        self.choice("Acabado", {k: v[0] for k, v in MATERIALS.items()}, clock.get("material", "METAL"), apply)
        self.color_control(clock, "accentColor", "Color de acento")
        for key, label, default, lower, upper in (
            ("elementIntensity", "Intensidad", 70, 0, 100), ("textureScale", "Textura", 50, 0, 100),
            ("opacity", "Opacidad", 100, 0, 100), ("shadow", "Sombra pegada", 55, 0, 100), ("depth", "Relieve", 40, 0, 100),
            ("bevel", "Bisel", 45, 0, 100), ("reflection", "Reflejo", 35, 0, 100),
            ("glow", "Brillo", 0, 0, 100), ("chameleon", "Mimetización", 0, 0, 100),
            ("chameleonLift", "Luz del camuflaje", 25, -100, 100),
        ):
            self.slider(label, clock, key, default, lower, upper, 1)

    def light_controls(self):
        """Luz y sombra: de dónde sale la luz (de la foto o puesta a mano), su color y la sombra sobre la foto."""
        clock = self.project.design["clock"]
        # Luz de la foto: de dónde sale y de qué color (igual que en el celular).
        def take_light():
            light = painter.light_settings(self.project.image, clock.get("centerX", .5), clock.get("centerY", .3))
            if not light:
                self.app.log("No encontré una luz en la foto.")
                return
            self.remember()
            clock.update(light, reflection=max(clock.get("reflection", 35), 30), bevel=max(clock.get("bevel", 45), 22))
            self.refresh()
        self.button("Tomar la luz de la foto", take_light)
        if clock.get("lightX", -1) >= 0:
            def drop_light():
                self.remember()
                clock.update(lightX=-1, lightY=-1)
                self.refresh()
            self.button("Quitar el punto de luz", drop_light)
        def toggle_placing():
            self.placing_light = not self.placing_light
            self.canvas.configure(cursor="crosshair" if self.placing_light else "")
            self.refresh()
        self.button("Listo, dejar la luz ahí" if self.placing_light else "Poner luz a mano (clic en la foto)", toggle_placing)
        if self.placing_light:
            ttk.Label(self.controls, text="Hacé clic o arrastrá sobre la foto donde está la luz.", wraplength=240,
                      style="Muted.TLabel").pack(anchor="w")
        self.color_control(clock, "lightColor", "Color de la luz")
        self.slider("Intensidad de la luz", clock, "lightGlow", 0, 0, 100, 1)
        self.slider("Sombra sobre la foto", clock, "castShadow", 0, 0, 100, 1)
        self.slider("Largo de la sombra", clock, "castLength", 40, 0, 100, 1)
        def manual_angle(_):
            clock["lightX"] = clock["lightY"] = -1  # moverla a mano deja de usar el punto de la foto
        self.slider("Dirección de la luz", clock, "lightAngle", 225, 0, 359, 1, setter=manual_angle)

    def info_controls(self):
        clock = self.project.design["clock"]
        mode = clock.get("informationMode") or "ORIGINAL"
        self.select("Modo", {k: v[0] for k, v in MODES.items()}, clock, "informationMode", mode)
        if mode == "PURE":
            return
        self.toggle("Con el estilo del reloj (material, luz y sombra)", clock, "informationLikeClock", False)
        if mode == "ORIGINAL":
            self.toggle("Fecha", clock, "showDate", True)
            self.toggle("Clima", clock, "showWeather", True)
            self.select("Formato de fecha", {"TEXT": "Palabras", "NUMERIC": "dd/mm/aaaa",
                                             "WEEKDAY_NUMERIC": "Día y número"}, clock, "dateStyle", "TEXT")
        def choose(value):
            def score(set_id):
                items = painter.info_styles(self.project, mode, set_id).values()
                width, height = self.project.image.size
                photo = self.project.image.convert("L")
                cy = clock.get("centerY", .3)
                total = 0.
                for s in items:
                    x, y = round(width*s["x"]), round(height*s["y"])
                    area = photo.crop((max(0, x-100), max(0, y-35), min(width, x+100), min(height, y+35)))
                    total += abs(s["y"]-cy)*150 - painter.ImageStat.Stat(area).stddev[0]
                return total
            actual = max(SETS, key=score) if value is None else value
            arr = copy.deepcopy(clock.get("informationArrangement") or {"styles": {}})
            arr.update(set=actual, automatic=value is None)
            arr["styles"][mode] = painter.info_styles(self.project, mode, actual)
            self.set_value(clock, "informationArrangement", arr, True)
        arr = clock.get("informationArrangement") or {}
        self.choice("Conjunto", {k: f"Conjunto {i}" for i, k in enumerate(SETS, 1)}, arr.get("set"), choose)
        self.button("Elegir conjunto automáticamente", lambda: choose(None))
        choices = {k: FIELDS[k] for k in MODES[mode][1]}
        self.field = self.field if self.field in choices else next(iter(choices))
        def select_field(value):
            self.field = value
            self.refresh()
        self.choice("Campo", choices, self.field, select_field)
        styles = arr["styles"].setdefault(mode, {}) if arr else clock.setdefault("informationStyles", {})
        field = styles.setdefault(self.field, {})
        self.toggle("Visible", field, "visible", True)
        self.choose_font(field, "fontId")
        self.color_control(field)
        self.select("Alineación", {"LEFT": "Izquierda", "CENTER": "Centro", "RIGHT": "Derecha"}, field, "alignment", "CENTER")
        for key, label, default, lo, hi, step in (
            ("x", "Posición X", .5, 0, 1, .005), ("y", "Posición Y", .13, 0, 1, .005),
            ("size", "Tamaño", .04, .015, .1, .001), ("opacity", "Opacidad", 90, 0, 100, 1),
        ):
            self.slider(label, field, key, default, lo, hi, step)

    def atmosphere_controls(self):
        a = self.project.design.setdefault("atmosphere", {})
        self.toggle("Ambiente activo", a, "enabled", True)
        self.select("Efecto", EFFECTS, a, "effect", "NONE")
        self.slider("Intensidad", a, "intensity", 50, 0, 100, 1, "%")
        self.toggle("Animar en el teléfono", a, "animate", True)
        self.toggle("Seguir clima real en el teléfono", a, "followWeather")
        self.toggle("Luz según la hora", a, "timeLight")
        self.slider("Fuerza de la luz", a, "timeLightStrength", 50, 0, 100, 1, "%")
        self.button("Detener animación" if self.show_motion else "Previsualizar animación", self.toggle_motion)

    def toggle_motion(self):
        if self.show_motion:
            self.stop_motion()
        else:
            self.show_motion = True
            self._animate()
        self.render_controls()

    def _animate(self):
        self.motion_job = None
        if self.show_motion and self.active:
            self.phase += .24
            self.draw(delay=0)
            self.motion_job = self.frame.after(240, self._animate)

    def stop_motion(self):
        self.show_motion = False
        self.phase = 0.
        if self.motion_job is not None:
            self.frame.after_cancel(self.motion_job)
            self.motion_job = None

    def mask_controls(self):
        self.button("Detectar sujeto automáticamente", lambda: self.run_segmentation())
        self.button("Importar máscara PNG", self.import_mask)
        # Herramientas a la vista: pincel y borrador libres (pintás sobre la foto) y selección asistida.
        ttk.Label(self.controls, text="Herramienta").pack(anchor="w", pady=(7, 1))
        tools = ttk.Frame(self.controls)
        tools.pack(fill="x", pady=(0, 4))
        for index, (name, hint) in enumerate((("Pincel", "suma al sujeto"), ("Borrador", "quita del sujeto"),
                                              ("Inteligente", "marcá adentro y busca el borde"), ("Rectángulo", "encerrá el sujeto"))):
            ttk.Button(tools, text=name, style="Accent.TButton" if self.mode == name else "TButton",
                       command=lambda n=name: (self.set_mask_mode(n), self.refresh())).grid(row=index // 2, column=index % 2, sticky="ew", padx=1, pady=1)
            tools.columnconfigure(index % 2, weight=1)
        ttk.Label(self.controls, text={"Pincel": "Pintá sobre la foto lo que es sujeto.", "Borrador": "Pintá sobre la foto lo que no es sujeto.",
                                       "Inteligente": "Pintá adentro del sujeto: busca su borde solo.",
                                       "Rectángulo": "Arrastrá un rectángulo alrededor del sujeto."}[self.mode],
                  wraplength=240, style="Muted.TLabel").pack(anchor="w")
        widths = {"radius": self.radius}
        self.slider("Radio de pincel", widths, "radius", .026, .004, .14, .001,
                    setter=lambda radius: setattr(self, "radius", radius), edits=False)
        mask_settings = self.project.design.setdefault("maskSettings", {})
        self.slider("Suavizado", mask_settings, "feather", 4, 0, 30, 1)
        self.slider("Expandir / contraer", mask_settings, "grow", 0, -20, 20, 1)
        self.toggle("Invertir máscara", mask_settings, "inverted")
        self.toggle("Reloj detrás del sujeto", self.project.design["clock"], "behindSubject", True)
        self.button("Ocultar guía de máscara" if self.show_mask else "Mostrar guía de máscara", self.toggle_mask)
        self.button("Quitar máscara", lambda: self.replace_mask(None))

    def set_mask_mode(self, mode):
        self.mode = mode

    def toggle_mask(self):
        self.show_mask = not self.show_mask
        self.refresh()

    def import_mask(self):
        path = filedialog.askopenfilename(title="Elegí una máscara para la foto", filetypes=[("Máscara PNG", "*.png")])
        if path:
            try:
                self.replace_mask(open_mask(Path(path)))
            except OSError as error:
                self.error(error)

    def replace_mask(self, result):
        self.remember()
        self.project.mask = result
        self.refresh()

    def run_segmentation(self, bounds=None, seed=None):
        project = self.project
        revision = self.project_revision
        def finished(result):
            if self.project_revision == revision:
                self.replace_mask(result)
        self.app.studio_job("Buscando bordes del protagonista…",
                            lambda: segment(project.image, bounds, seed, project.mask), finished)

    def export_controls(self):
        self.button("Exportar diseño PNG", lambda: self.export(False))
        self.button("Exportar solo foto", lambda: self.export(True))
        self.button("Comparar foto y diseño", self.toggle_original)

    def export(self, photo_only):
        path = filedialog.asksaveasfilename(initialfile=self.project.title, defaultextension=".png",
                                            filetypes=[("PNG", "*.png")], title="Exportar composición")
        if path:
            project = copy.copy(self.project)
            project.design = copy.deepcopy(project.design)
            hour = self.hour()
            def save():
                painter.render(project, 1440, hour, photo_only=photo_only).save(path)
            self.app.studio_job("Exportando composición…", save, lambda _: self.app.log(f"Exportado a {Path(path).name}."))

    def autodesign_controls(self):
        self.button("Generar alternativas", self.new_proposals)
        self.button("Aura Fusion · armonizar", self.harmonize)
        for label, proposal in painter.alternatives(self.project, self.proposal_round):
            project = copy.copy(self.project)
            project.design = {**project.design, "clock": {**project.design["clock"], **proposal}}
            thumbnail = ImageTk.PhotoImage(painter.render(project, 90, self.hour()))
            self.thumbnail_images.append(thumbnail)
            ttk.Button(self.controls, text=label, image=thumbnail, compound="left",
                       command=lambda d=project.design["clock"]: self.set_value(self.project.design, "clock", d, True)).pack(fill="x", pady=3)

    def new_proposals(self):
        self.proposal_round += 3
        self.render_controls()

    HARMONIES = ("Tono sobre tono", "Complementario", "Análogo", "Acento de la foto")

    def harmonize(self):
        """Aura Fusion: color del reloj en armonía con la foto (cada clic, otra armonía) y la luz de la foto."""
        import colorsys
        clock = self.project.design["clock"]
        photo = self.project.image.convert("RGB")
        # Zona donde está el reloj: su tono manda y su brillo decide claro u oscuro (para que se lea).
        cx, cy = clock.get("centerX", .5), clock.get("centerY", .3)
        w, h = photo.size
        area = photo.crop((round(max(0, cx-.3)*w), round(max(0, cy-.12)*h), round(min(1, cx+.3)*w), round(min(1, cy+.12)*h)))
        small = area.resize((40, 20))
        base = small.resize((1, 1), Image.Resampling.BOX).getpixel((0, 0))
        bright = sum(base) / 3 / 255
        # El color más intenso de toda la foto (para «Acento de la foto»).
        pal = photo.resize((48, 104)).quantize(8)
        colors = [tuple(pal.getpalette()[i*3:i*3+3]) for _, i in sorted(pal.getcolors(), reverse=True)]
        vivid = max(colors, key=lambda c: colorsys.rgb_to_hsv(*(v/255 for v in c))[1])
        hue, sat, _ = colorsys.rgb_to_hls(*(v/255 for v in base))
        light = .86 if bright < .55 else .16
        index = getattr(self, "harmony_round", 0) % len(self.HARMONIES)
        self.harmony_round = index + 1
        scheme = self.HARMONIES[index]
        if scheme == "Tono sobre tono":
            rgb = colorsys.hls_to_rgb(hue, light, min(.30, sat + .1))
        elif scheme == "Complementario":
            rgb = colorsys.hls_to_rgb((hue + .5) % 1, light if bright < .55 else .22, .45)
        elif scheme == "Análogo":
            rgb = colorsys.hls_to_rgb((hue + .08) % 1, light, .42)
        else:
            vh, _, vs = colorsys.rgb_to_hls(*(v/255 for v in vivid))
            rgb = colorsys.hls_to_rgb(vh, .72 if bright < .55 else .28, max(.5, vs))
        main = tuple(round(v*255) for v in rgb)
        accent = tuple(round(c*.6 + (255 if bright < .55 else 0)*.4) for c in main)
        self.remember()
        clock["color"] = from_hex("".join(f"{c:02x}" for c in main))
        clock["accentColor"] = from_hex("".join(f"{c:02x}" for c in accent))
        clock.update(painter.light_settings(self.project.image, cx, cy))
        self.app.log(f"Aura Fusion: {scheme}. Tocá otra vez para probar otra armonía.")
        self.refresh()

    def publish(self):
        if self.pending is not None or self.project is None:
            return
        if not self.app.gallery:
            self.app.settings()
            return
        project = self.project
        popup = tk.Toplevel(self.app.root)
        popup.title("Publicar en Signature")
        popup.transient(self.app.root)
        popup.grab_set()
        popup.columnconfigure(1, weight=1)
        preview = ImageTk.PhotoImage(painter.render(project, 130, self.hour()))
        art = ttk.Label(popup, image=preview, padding=12)
        art.image = preview
        art.grid(row=0, column=0, rowspan=6, sticky="n")
        title = tk.StringVar(value=project.title)
        collection = tk.StringVar(value=project.collection)
        ttk.Label(popup, text="Título").grid(row=0, column=1, sticky="sw", padx=12, pady=(12, 2))
        ttk.Entry(popup, textvariable=title, width=32).grid(row=1, column=1, sticky="ew", padx=12)
        ttk.Label(popup, text="Colección").grid(row=2, column=1, sticky="sw", padx=12, pady=(8, 2))
        ttk.Combobox(popup, textvariable=collection, state="disabled" if project.work_id else "normal",
                     values=[c["title"] for c in self.app.gallery.collections()]).grid(row=3, column=1, sticky="ew", padx=12)
        with_clock = tk.BooleanVar(value=project.include_design)
        with_photo = tk.BooleanVar(value=project.include_photo)
        checks = ttk.Frame(popup)
        checks.grid(row=4, column=1, sticky="w", padx=12)
        ttk.Checkbutton(checks, text="Con reloj", variable=with_clock).pack(anchor="w")
        ttk.Checkbutton(checks, text="Solo fondo", variable=with_photo).pack(anchor="w")
        revision = self.project_revision
        gallery = self.app.gallery
        def commit():
            if not title.get().strip() or not collection.get().strip() or not (with_clock.get() or with_photo.get()):
                messagebox.showinfo("Publicar en Signature", "Completá el título, la colección y al menos una opción de publicación.", parent=popup)
                return
            self.pending = revision
            project.title, project.collection = title.get().strip(), collection.get().strip()
            project.include_design, project.include_photo = with_clock.get(), with_photo.get()
            self.dirty = True
            snapshot = copy.copy(project)
            snapshot.design = copy.deepcopy(project.design)
            snapshot.fonts = dict(project.fonts)
            popup.destroy()
            self.publish_button.configure(state="disabled")
            def complete(work):
                project.work_id = work["id"]
                self.app.log(f"Se publicó «{work['title']}» en Signature.")
                self.app._render_collections()
                if self.project_revision == revision:
                    self.refresh()
            def done():
                self.pending = None
                if self.project is not None:
                    self.publish_button.configure(state="normal")
            self.app.studio_job("Publicando la obra y sus ajustes…",
                                lambda: snapshot.publish(gallery, snapshot.include_design, snapshot.include_photo),
                                complete, done)
        ttk.Button(popup, text="Publicar", style="Accent.TButton", command=commit).grid(row=5, column=1, sticky="ew", padx=12, pady=12)

    def hour(self):
        value = self.preview_time.get()
        return value if re.fullmatch(r"(?:[01][0-9]|2[0-3]):[0-5][0-9]", value) else "06:42"

    def reset_zoom(self):
        self.zoom = 1.
        self.pan = [0., 0.]
        self.zoom_label.configure(text="100%")
        self.draw()

    def zoom_by(self, multiplier, at=None):
        """Acerca o aleja; con [at] (punto del lienzo) ese punto de la imagen queda bajo el mouse."""
        old = self.zoom
        self.zoom = max(.5, min(8., self.zoom*multiplier))
        if at is not None and self.preview_bounds:
            left, top, width, height = self.preview_bounds
            fx, fy = (at[0]-left)/width, (at[1]-top)/height
            k = self.zoom/old
            cw, ch = self.canvas.winfo_width(), self.canvas.winfo_height()
            new_w, new_h = width*k, height*k
            self.pan = [at[0]-fx*new_w-(cw-new_w)/2, at[1]-fy*new_h-(ch-new_h)/2]
        if self.zoom <= 1.:
            self.pan = [0., 0.]
        self.zoom_label.configure(text=f"{self.zoom:.0%}")
        self.draw(delay=15)

    def _wheel_zoom(self, event):
        self.zoom_by(1.15 if event.num == 4 or event.delta > 0 else 1/1.15, at=(event.x, event.y))
        return "break"

    def _space_down(self, _):
        if not self.space:
            self.space = True
            self.canvas.configure(cursor="fleur")
        return "break"

    def _space_up(self, _):
        self.space = False
        self.canvas.configure(cursor="")
        self._pan_end()
        return "break"

    def _pan_start(self, event):
        self.pan_drag = (event.x, event.y, *self.pan)
        self.canvas.configure(cursor="fleur")

    def _pan_move(self, event):
        if not self.pan_drag:
            return
        x0, y0, px, py = self.pan_drag
        new = [px+event.x-x0, py+event.y-y0]
        # Mover la vista no necesita volver a dibujar: se corre lo que ya está en pantalla.
        dx, dy = new[0]-self.pan[0], new[1]-self.pan[1]
        self.pan = new
        self.canvas.move("all", dx, dy)
        if self.preview_bounds:
            left, top, width, height = self.preview_bounds
            self.preview_bounds = left+dx, top+dy, width, height

    def _pan_end(self):
        if self.pan_drag:
            self.pan_drag = None
            if not self.space:
                self.canvas.configure(cursor="")
            self.draw()

    def scroll_controls(self, event):
        widget = str(event.widget)
        if not self.active or not (widget == str(self.settings_canvas) or widget.startswith(str(self.controls))):
            return False
        delta = -1 if event.num == 4 or event.delta > 0 else 1
        self.settings_canvas.yview_scroll(delta, "units")
        return True

    def draw(self, delay=65):
        if not self.active:
            return
        if self.draw_job is not None:
            self.frame.after_cancel(self.draw_job)
        self.draw_job = self.frame.after(delay, self._draw_now)

    def _draw_now(self):
        self.draw_job = None
        if not self.active:
            return
        w, h = self.canvas.winfo_width(), self.canvas.winfo_height()
        if self.project is None or w < 10 or h < 10:
            self.canvas.delete("all")
            self.canvas.create_text(w/2, h/2, text="Abrí una foto para diseñar", fill=self.colors["muted"])
            return
        # Un dibujo por vez, fuera de la ventana (no se traba); si cambia algo mientras, se vuelve a dibujar al terminar.
        if self.rendering:
            self.dirty = True
            return
        base = min((w-24), (h-24)*6/13)
        width = max(40, round(base*self.zoom))
        hour = self.hour()
        show_mask = self.tab == "Capas" and self.show_mask
        height = round(width*13/6)
        self.draw_seq += 1
        seq = self.draw_seq
        if self.sharp_job is not None:
            self.frame.after_cancel(self.sharp_job)
            self.sharp_job = None
        project, phase, photo_only = self.project, self.phase, self.photo_only
        def render():
            photo = painter.render(project, min(width, 540), hour, phase, photo_only=photo_only, show_mask=show_mask)
            if photo.size != (width, height):
                photo = photo.resize((width, height), Image.Resampling.BILINEAR if width > 1200 else Image.Resampling.LANCZOS)
            return photo
        if not self.background:
            self._show_frame(seq, render(), w, h, width, height, hour, show_mask)
            return
        self.rendering = True
        import threading
        def work():
            try:
                photo = render()
            except Exception as error:  # se informa en la ventana
                photo = error
            self.done.put(lambda: self._rendered(seq, photo, w, h, width, height, hour, show_mask))
        threading.Thread(target=work, daemon=True).start()
        if not self.polling:
            self._poll()

    def _poll(self):
        """Entrega a la ventana lo que terminó en segundo plano; sigue mirando mientras haya trabajo."""
        while not self.done.empty():
            self.done.get()()
        self.polling = self.rendering or self.sharp_busy
        if self.polling:
            self.frame.after(25, self._poll)

    def _rendered(self, seq, photo, w, h, width, height, hour, show_mask):
        self.rendering = False
        if self.dirty:
            self.dirty = False
            self._draw_now()
            return
        if isinstance(photo, Exception):
            self.error(photo)
            return
        if seq == self.draw_seq and self.active:
            self._show_frame(seq, photo, w, h, width, height, hour, show_mask)

    def _show_frame(self, seq, photo, w, h, width, height, hour, show_mask):
        self.canvas.delete("all")
        self.preview_image = ImageTk.PhotoImage(photo)
        # Que la imagen ampliada no se pierda del todo al moverla.
        limit_x, limit_y = max(0., (width-w)/2+w*.4), max(0., (height-h)/2+h*.4)
        self.pan = [max(-limit_x, min(limit_x, self.pan[0])), max(-limit_y, min(limit_y, self.pan[1]))]
        left, top = (w-width)/2+self.pan[0], (h-height)/2+self.pan[1]
        if width > 560:
            self.sharp_job = self.frame.after(450, lambda: self._sharpen(seq, width, height, hour, show_mask))
        self.preview_bounds = left, top, width, height
        self.canvas.create_image(left, top, image=self.preview_image, anchor="nw", tags="photo")
        if self.tab == "Dígitos" and not self.photo_only:
            obj = self.project.design["clock"]
            pivot, _, runs = painter.runs(self.project, (width, height), hour)
            selected = next((r for r in runs if r[0] == self.slot and not r[5].get("hidden")), None)
            if selected:
                _, text, x, y, font, style = selected
                ax, ay = obj.get("stretchX", 1.), obj.get("stretchY", 1.)
                cx = pivot[0] + (x+font.getlength(text)/2-pivot[0]+style.get("offsetX", 0)*width)*ax
                cy = pivot[1] + (y-font.size*.35-pivot[1]+style.get("offsetY", 0)*height)*ay
                sx = font.getlength(text)*ax*style.get("scaleX", 1)/2
                sy = font.size*.36*ay*style.get("scaleY", 1)
                self.canvas.create_rectangle(left+cx-sx, top+cy-sy, left+cx+sx, top+cy+sy,
                                             outline=self.colors["accent"], dash=(3, 3))
        if self.tab == "Deformar" and not self.photo_only:
            self._draw_corners(left, top, width, height)
        light = self.project.design["clock"]
        if self.tab == "Luz y sombra" and light.get("lightX", -1) >= 0:
            lx, ly = left + light["lightX"]*width, top + light["lightY"]*height
            self.canvas.create_oval(lx-16, ly-16, lx+16, ly+16, outline=self.colors["accent"], width=2, fill="#1a1a1a")
            self.canvas.create_text(lx, ly, text="☀", fill=self.colors["accent"], font=("Segoe UI Symbol", 14))

    def _sharpen(self, seq, width, height, hour, show_mask):
        """Vuelve a dibujar la vista ampliada con más detalle, sin trabar la ventana."""
        self.sharp_job = None
        import threading
        project, phase, photo_only = self.project, self.phase, self.photo_only
        def work():
            try:
                image = painter.render(project, min(width, 1080), hour, phase, photo_only=photo_only, show_mask=show_mask)
                if image.size != (width, height):
                    image = image.resize((width, height), Image.Resampling.LANCZOS)
            except Exception:
                self.done.put(lambda: setattr(self, "sharp_busy", False))
                return
            def show():
                self.sharp_busy = False
                if seq != self.draw_seq or not self.active or not self.preview_bounds:
                    return
                self.preview_image = ImageTk.PhotoImage(image)
                left, top, _, _ = self.preview_bounds
                self.canvas.delete("photo")
                self.canvas.create_image(left, top, image=self.preview_image, anchor="nw", tags="photo")
                self.canvas.tag_lower("photo")
            self.done.put(show)
        self.sharp_busy = True
        threading.Thread(target=work, daemon=True).start()
        if not self.polling:
            self._poll()

    def _draw_corners(self, left, top, width, height):
        _, _, runs = painter.runs(self.project, (width, height), self.hour())
        if not runs:
            return
        x0 = min(run[2] for run in runs)
        x1 = max(run[2]+run[4].getlength(run[1]) for run in runs)
        y0 = min(run[3]-run[4].size*.73 for run in runs)
        y1 = max(run[3] for run in runs)
        center, _, _ = painter.runs(self.project, (width, height), self.hour())
        clock = self.project.design["clock"]
        corners = (clock.get("warp") or [0.] * 8)
        self.corner_positions = []
        for index, (x, y) in enumerate(((x0,y0), (x1,y0), (x1,y1), (x0,y1))):
            x = left+center[0]+(x-center[0])*clock.get("stretchX", 1.)+corners[index*2]*width
            y = top+center[1]+(y-center[1])*clock.get("stretchY", 1.)+corners[index*2+1]*height
            self.corner_positions.append((x, y))
            self.canvas.create_rectangle(x-4, y-4, x+4, y+4, outline=self.colors["accent"], fill=self.colors["accent"])

    def _ratio(self, event):
        left, top, w, h = self.preview_bounds
        return (event.x-left)/w, (event.y-top)/h

    def _source(self, x, y):
        frame = self.project.design.get("frame", {})
        zoom = frame.get("zoom", 1.)
        margin = (zoom-1)/2
        def shift(value):
            return min(margin, max(-margin, value))
        return (
            max(0., min(.999, (x+margin-shift(frame.get("offsetX", 0)))/zoom)),
            max(0., min(.999, (y+margin-shift(frame.get("offsetY", 0)))/zoom)),
        )

    def _brush_cursor(self, event):
        """En Sujeto, con pincel o borrador: un círculo del tamaño del pincel sigue al mouse."""
        self.canvas.delete("brushcursor")
        if self.tab != "Capas" or self.mode not in ("Pincel", "Borrador") or not self.preview_bounds:
            return
        r = max(2, self.radius*self.preview_bounds[2])
        color = self.colors["accent"] if self.mode == "Pincel" else "#E05A5A"
        self.canvas.create_oval(event.x-r, event.y-r, event.x+r, event.y+r, outline=color, width=2, tags="brushcursor")

    def _place_light(self, x, y):
        clock = self.project.design["clock"]
        x, y = max(0., min(1., x)), max(0., min(1., y))
        aspect = 13/6
        angle = round(math.degrees(math.atan2((y-clock.get("centerY", .3))*aspect, x-clock.get("centerX", .5)))) % 360
        clock.update(lightX=x, lightY=y, lightAngle=angle, lightGlow=clock.get("lightGlow") or 35)
        self.draw(delay=15)

    def _press(self, event):
        if not (self.project and self.preview_bounds):
            return
        self.canvas.focus_set()
        if self.space:
            self._pan_start(event)
            return
        x, y = self._ratio(event)
        if not (0 <= x <= 1 and 0 <= y <= 1):
            return
        if self.color_target:
            px, py = self._source(x, y)
            rgb = self.project.image.getpixel((round(px*(self.project.image.width-1)), round(py*(self.project.image.height-1))))
            self.color_target("#" + "".join(f"{c:02x}" for c in rgb))
            self.color_target = None
            self.canvas.configure(cursor="")
            return
        if self.tab == "Luz y sombra" and self.placing_light:
            self.remember()
            self._place_light(x, y)
            self.drag = {"kind": "light"}
            return
        if self.tab == "Capas":
            self.drag = {"kind": "mask", "points": [self._source(x, y)], "last": (event.x, event.y)}
            return
        design = self.project.design
        if self.tab == "Encuadre":
            obj, keys, fallback = design["frame"], ("offsetX", "offsetY"), (0., 0.)
        elif self.tab == "Dígitos" and design["clock"].get("artistic", {}).get("enabled"):
            obj = design["clock"]["artistic"].setdefault("digits", {}).setdefault(self.slot, {})
            if obj.get("locked"):
                return
            keys, fallback = ("offsetX", "offsetY"), (0., 0.)
        elif self.tab == "Deformar" and getattr(self, "corner_positions", []):
            self.corner = min(range(4), key=lambda i: (event.x-self.corner_positions[i][0])**2 + (event.y-self.corner_positions[i][1])**2)
            old = list(design["clock"].get("warp") or [0.] * 8)
            self.drag = {"kind": "warp", "first": (x, y), "base": old, "changed": False}
            return
        else:
            obj, keys, fallback = design["clock"], ("centerX", "centerY"), (.5, .3)
        original = tuple(obj.get(key, value) for key, value in zip(keys, fallback))
        self.drag = {"kind": "move", "obj": obj, "keys": keys, "base": original, "first": (x, y), "changed": False}

    def _move(self, event):
        if self.pan_drag:
            self._pan_move(event)
            return
        if not self.drag:
            return
        x, y = self._ratio(event)
        drag = self.drag
        if drag["kind"] == "light":
            self._place_light(x, y)
            return
        if drag["kind"] == "mask":
            drag["points"].append(self._source(x, y))
            old_x, old_y = drag["last"]
            # Pincel y borrador: el trazo se ve con su ancho real mientras se pinta.
            brush = self.mode in ("Pincel", "Borrador") and self.preview_bounds
            width = max(3, round(self.radius*2*self.preview_bounds[2])) if brush else 3
            color = self.colors["accent"] if self.mode != "Borrador" else "#E05A5A"
            self.canvas.create_line(old_x, old_y, event.x, event.y, fill=color, width=width, capstyle="round", tags="stroke")
            drag["last"] = event.x, event.y
            return
        if not drag["changed"]:
            self.remember()
            drag["changed"] = True
        dx, dy = x-drag["first"][0], y-drag["first"][1]
        if drag["kind"] == "warp":
            corners = list(drag["base"])
            index = self.corner * 2
            corners[index] = min(.75, max(-.75, corners[index]+dx))
            corners[index+1] = min(.75, max(-.75, corners[index+1]+dy))
            self.project.design["clock"]["warp"] = corners
        else:
            low = 0. if drag["keys"][0] == "centerX" else -1.
            for key, base, delta in zip(drag["keys"], drag["base"], (dx, dy)):
                drag["obj"][key] = max(low, min(1., base+delta))
        self.draw()

    def _release(self, _):
        if self.pan_drag:
            self._pan_end()
            return
        if not self.drag:
            return
        drag, self.drag = self.drag, None
        if drag["kind"] != "mask":
            self.refresh()
            return
        points = drag["points"]
        x, y = zip(*points)
        if self.mode in ("Inteligente", "Rectángulo"):
            left, top, right, bottom = min(x), min(y), max(x), max(y)
            margin = .22 if self.mode == "Inteligente" else 0.
            bounds = (max(0., left-margin), max(0., top-margin), min(.999, right+margin), min(.999, bottom+margin))
            self.run_segmentation(bounds, points if self.mode == "Inteligente" else None)
        else:
            mask = self.project.mask.copy() if self.project.mask is not None else Image.new("L", self.project.image.size)
            px = [(round(x*mask.width), round(y*mask.height)) for x, y in points]
            radius = max(1, round(self.radius*mask.width))
            shade = 255 if self.mode == "Pincel" else 0
            draw = ImageDraw.Draw(mask)
            draw.line(px, fill=shade, width=radius*2, joint="curve")
            for x, y in px:
                draw.ellipse((x-radius, y-radius, x+radius, y+radius), fill=shade)
            self.replace_mask(mask)
        self.canvas.delete("stroke")
