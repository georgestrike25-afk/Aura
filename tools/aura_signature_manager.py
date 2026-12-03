"""Aura Signature para PC: gestiona los fondos de la galería Signature y los publica en GitHub.

Guardá imágenes en «Documentos\\Aura Signature\\<Colección>\\» (o arrastralas a la ventana) y se publican
solas: se preparan en la PC (1440×3120, miniatura, sin repetidas) y se suben en un solo commit a la rama
main del repositorio Aura. La app del teléfono las muestra en Signature en unos minutos.
"""
from __future__ import annotations

import io
import json
import os
import queue
import shutil
import socket
import subprocess
import sys
import threading
import time
import traceback
import webbrowser
from pathlib import Path

import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, ttk

from PIL import Image, ImageOps, ImageTk

import aura_signature_sync as sync
import aura_signature_update as updater
import aura_phone_design as phone_design

COL_ORDERS = ("Como en la app", "Menos fotos primero", "Más fotos primero", "A–Z")
APP = "Aura Signature"
VERSION = "1.2.0"
TOKEN_URL = "https://github.com/settings/personal-access-tokens/new"
IS_WINDOWS = sys.platform == "win32"
UI_FONT = "Segoe UI" if IS_WINDOWS else "DejaVu Sans"

try:  # ícono en la bandeja del sistema (opcional)
    import pystray
except Exception:  # pragma: no cover
    pystray = None

try:  # arrastrar y soltar (opcional)
    from tkinterdnd2 import DND_FILES, TkinterDnD
except Exception:  # pragma: no cover
    TkinterDnD = None
    DND_FILES = None


# ------------------------------------------------------------------ configuración

def stable_data_dir() -> Path:
    base = os.environ.get("APPDATA") if IS_WINDOWS else os.environ.get("XDG_CONFIG_HOME", str(Path.home() / ".config"))
    return Path(base or Path.home()) / "AuraSignature"


def data_dir() -> Path:
    stable = stable_data_dir()
    return stable.with_name("AuraSignatureTest") if updater.is_test_channel() else stable


def default_folder() -> Path:
    docs = Path.home() / "Documents"
    if IS_WINDOWS:
        try:  # la carpeta Documentos real (puede estar en OneDrive)
            import ctypes.wintypes
            buf = ctypes.create_unicode_buffer(ctypes.wintypes.MAX_PATH)
            ctypes.windll.shell32.SHGetFolderPathW(None, 5, None, 0, buf)
            if buf.value:
                docs = Path(buf.value)
        except Exception:
            pass
    return docs / "Aura Signature"


class Config:
    def __init__(self):
        self.file = data_dir() / "config.json"
        try:
            self.values = json.loads(self.file.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            self.values = {}
            if updater.is_test_channel():
                try:
                    stable = json.loads((stable_data_dir() / "config.json").read_text(encoding="utf-8"))
                    self.values = {name: stable[name] for name in ("repo", "branch", "folder") if name in stable}
                except (OSError, ValueError):
                    pass
        self.values.setdefault("repo", "georgestrike25-afk/Aura")
        self.values.setdefault("branch", "main")
        self.values.setdefault("folder", str(default_folder()))

    def save(self):
        self.file.parent.mkdir(parents=True, exist_ok=True)
        self.file.write_text(json.dumps(self.values, ensure_ascii=False, indent=1), encoding="utf-8")

    # El token va al administrador de credenciales de Windows (nunca a un archivo del repositorio).
    def token(self) -> str | None:
        try:
            import keyring
            value = keyring.get_password(APP, "github")
            if value:
                return value
        except Exception:
            pass
        return self.values.get("token_fallback")

    def set_token(self, token: str):
        try:
            import keyring
            keyring.set_password(APP, "github", token)
            self.values.pop("token_fallback", None)
        except Exception:
            self.values["token_fallback"] = token
        self.save()


def set_autostart(enabled: bool):
    if not IS_WINDOWS:
        return
    import winreg
    key = winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Run", 0, winreg.KEY_SET_VALUE)
    with key:
        if enabled:
            exe = sys.executable if getattr(sys, "frozen", False) else f'"{sys.executable}" "{Path(__file__).resolve()}"'
            winreg.SetValueEx(key, updater.install_name(), 0, winreg.REG_SZ, f'"{exe}" --minimized' if getattr(sys, "frozen", False) else f"{exe} --minimized")
        else:
            try:
                winreg.DeleteValue(key, updater.install_name())
            except FileNotFoundError:
                pass


def desktop_dir() -> Path:
    """El Escritorio real (puede estar en OneDrive)."""
    if IS_WINDOWS:
        try:
            import ctypes.wintypes
            buf = ctypes.create_unicode_buffer(ctypes.wintypes.MAX_PATH)
            ctypes.windll.shell32.SHGetFolderPathW(None, 0x10, None, 0, buf)  # CSIDL_DESKTOPDIRECTORY
            if buf.value:
                return Path(buf.value)
        except Exception:
            pass
    return Path.home() / "Desktop"


def create_desktop_shortcut() -> Path:
    """Crea «Aura Signature.lnk» en el Escritorio apuntando a este .exe (con PowerShell, sin dependencias)."""
    if not IS_WINDOWS or not getattr(sys, "frozen", False):
        raise RuntimeError("El acceso directo se crea desde AuraSignature.exe en Windows")
    exe = Path(sys.executable)
    link = desktop_dir() / (updater.install_name() + ".lnk")

    def q(text) -> str:
        return "'" + str(text).replace("'", "''") + "'"
    script = (
        "$s = (New-Object -ComObject WScript.Shell).CreateShortcut(" + q(link) + "); "
        "$s.TargetPath = " + q(exe) + "; $s.WorkingDirectory = " + q(exe.parent) + "; "
        "$s.IconLocation = " + q(f"{exe},0") + "; $s.Description = 'Gestor de fondos de Aura Signature'; $s.Save()"
    )
    subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-Command", script],
                   check=True, capture_output=True, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0), timeout=30)
    return link


def open_path(path: Path):
    path.mkdir(parents=True, exist_ok=True)
    if IS_WINDOWS:
        os.startfile(path)  # noqa: S606
    elif sys.platform == "darwin":
        subprocess.Popen(["open", str(path)])
    else:
        subprocess.Popen(["xdg-open", str(path)])


# ------------------------------------------------------------------ ventana

PALETTE = {"bg": "#14171B", "panel": "#171B20", "card": "#20252B", "field": "#1F242A", "line": "#232930", "line2": "#2F363E",
           "hover": "#2A3037", "sel": "#2F2A22", "text": "#EDE9E1", "muted": "#8C949C", "faint": "#6F777F",
           "accent": "#D9AD6C", "ok": "#6CC28A", "danger": "#F08A7A"}


def _logo_image(size: int):
    """El ícono de Aura Signature (el mismo del .exe) chico para la barra de arriba."""
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    try:
        with Image.open(base / "aura_signature.ico") as im:
            im.size = max(im.info.get("sizes", {im.size}), key=lambda s: s[0])
            return ImageTk.PhotoImage(im.convert("RGBA").resize((size, size), Image.LANCZOS))
    except Exception:
        return None


class PopupMenu:
    """Menú propio (oscuro, con íconos, grupos y atajos). Los menús de Tk en Windows son los del sistema:
    claros y sin márgenes, por eso se veían «hechos a las apuradas».

    items: ("title", texto) · ("sep",) · (ícono, texto, acción[, atajo[, peligroso[, habilitado]]])
    """

    def __init__(self, root: tk.Misc, items: list[tuple]):
        self.root = root
        self.items = items
        self.win: tk.Toplevel | None = None

    def _build(self):
        win = self.win = tk.Toplevel(self.root, bg=PALETTE["line2"])
        win.withdraw()
        win.overrideredirect(True)
        try:
            win.attributes("-topmost", True)
        except tk.TclError:
            pass
        box = tk.Frame(win, bg=PALETTE["card"], padx=6, pady=6)
        box.pack(padx=1, pady=1)
        self.rows = []
        for item in self.items:
            if item[0] == "title":
                tk.Label(box, text=item[1], bg=PALETTE["card"], fg=PALETTE["faint"], font=(UI_FONT, 7, "bold"),
                         anchor="w").pack(fill="x", padx=10, pady=(4, 2))
                continue
            if item[0] == "sep":
                tk.Frame(box, bg=PALETTE["line2"], height=1).pack(fill="x", padx=4, pady=5)
                continue
            icon, text, command = item[:3]
            accel = item[3] if len(item) > 3 else None
            danger = item[4] if len(item) > 4 else False
            enabled = item[5] if len(item) > 5 else True
            fg = PALETTE["faint"] if not enabled else PALETTE["danger"] if danger else PALETTE["text"]
            row = tk.Frame(box, bg=PALETTE["card"], padx=10, pady=6, cursor="hand2" if enabled else "")
            row.pack(fill="x")
            parts = [row,
                     tk.Label(row, text=icon, width=2, bg=PALETTE["card"], fg=PALETTE["danger"] if danger else PALETTE["accent"]
                              if enabled else PALETTE["faint"], font=(UI_FONT, 10)),
                     tk.Label(row, text=text, bg=PALETTE["card"], fg=fg, font=(UI_FONT, 10), anchor="w")]
            parts[1].pack(side="left", padx=(0, 10))
            parts[2].pack(side="left", fill="x", expand=True)
            if accel:
                parts.append(tk.Label(row, text=accel, bg=PALETTE["card"], fg=PALETTE["faint"], font=(UI_FONT, 8)))
                parts[-1].pack(side="right", padx=(24, 0))
            if enabled:
                for w in parts:
                    w.bind("<Enter>", lambda _, ps=parts: [p.configure(bg=PALETTE["sel"]) for p in ps])
                    w.bind("<Leave>", lambda _, ps=parts: [p.configure(bg=PALETTE["card"]) for p in ps])
                    w.bind("<ButtonRelease-1>", lambda _, c=command: self._run(c))
            self.rows.append((text, command, enabled, parts))
        win.bind("<Escape>", lambda _: self.close())
        win.bind("<FocusOut>", lambda _: self.root.after(80, self._close_if_unfocused))
        win.bind("<Button-1>", self._click, add="+")
        return win

    def _run(self, command):
        self.close()
        self.root.after(10, command)

    def _click(self, event):
        w = self.win
        if w is None:
            return
        x, y = event.x_root - w.winfo_rootx(), event.y_root - w.winfo_rooty()
        if not (0 <= x < w.winfo_width() and 0 <= y < w.winfo_height()):
            self.close()

    def _close_if_unfocused(self):
        if self.win is not None and self.win.focus_get() is None:
            self.close()

    def show(self, x: int, y: int):
        win = self._build()
        win.update_idletasks()
        w, h = win.winfo_reqwidth(), win.winfo_reqheight()
        x = max(0, min(x, win.winfo_screenwidth() - w - 4))
        y = max(0, min(y, win.winfo_screenheight() - h - 4))
        win.geometry(f"+{x}+{y}")
        win.deiconify()
        _round_corners(win)
        win.lift()
        win.focus_force()
        try:
            win.grab_set()
        except tk.TclError:
            pass
        return win

    def show_below(self, widget: tk.Misc, align: str = "left", above: bool = False):
        win = self._build()
        win.update_idletasks()
        w, h = win.winfo_reqwidth(), win.winfo_reqheight()
        self.win.destroy()
        x = widget.winfo_rootx() + (widget.winfo_width() - w if align == "right" else 0)
        y = widget.winfo_rooty() - h - 6 if above else widget.winfo_rooty() + widget.winfo_height() + 6
        return self.show(x, y)

    def close(self):
        if self.win is not None:
            try:
                self.win.grab_release()
                self.win.destroy()
            except tk.TclError:
                pass
            self.win = None


def _round_corners(win: tk.Misc) -> None:
    """Esquinas redondeadas y sombra de Windows 11 para los menús (en otros sistemas no hace nada)."""
    if not IS_WINDOWS:
        return
    try:
        import ctypes
        hwnd = ctypes.windll.user32.GetParent(win.winfo_id()) or win.winfo_id()
        pref = ctypes.c_int(2)  # DWMWCP_ROUND
        ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 33, ctypes.byref(pref), ctypes.sizeof(pref))
    except Exception:
        pass
THUMB_SIZES = {"Chicas": (108, 156), "Medianas": (156, 224), "Grandes": (216, 300)}
ALL_WORKS = ":all:"
DESIGNS_COLLECTION = "Diseños de autor"  # adonde van los diseños del celular con foto nueva
DESIGNS = ":designs:"  # vista: los diseños con reloj publicados (lo que la app muestra en «Con reloj»)


class ManagerApp:
    def __init__(self, root: tk.Tk, start_minimized: bool = False):
        self.root = root
        self.cfg = Config()
        self.events: queue.Queue = queue.Queue()
        self.jobs: queue.Queue = queue.Queue()
        self.gallery: sync.Gallery | None = None
        self.folder: sync.FolderSync | None = None
        self.selected_col = ALL_WORKS
        self.selection_anchor = None
        self.cards = {}
        self.drag_origin = None
        self.drop_target = None
        self.resize_job = None
        self.failed_uploads = []
        self.thumb_size = THUMB_SIZES.get(self.cfg.values.get("thumb_size"), THUMB_SIZES["Grandes"])
        self.selected_works: set[str] = set()
        self.images: dict[tuple[str, tuple[int, int]], ImageTk.PhotoImage] = {}
        self.cache = data_dir() / "cache"
        self.busy = False
        self._last_update_check = 0.

        root.title(updater.install_name())
        root.geometry("1320x860")
        root.minsize(860, 560)
        self._style()
        self._build()
        self._connect()
        threading.Thread(target=self._worker, daemon=True).start()
        root.after(150, self._drain)
        root.after(1500, self._first_run_shortcut)
        root.after(800, self._after_install)
        root.after(10_000, self._check_updates)
        root.after(4000, self._tick)
        # Sin bandeja en las pruebas automáticas (su hilo no dejaría terminar el proceso).
        use_tray = pystray is not None and not os.environ.get("AURA_NO_TRAY")
        self.tray = Tray(self) if use_tray else None
        root.protocol("WM_DELETE_WINDOW", self.close_window)
        if start_minimized:
            if self.tray:
                root.withdraw()  # arranca solo en la bandeja
            else:
                root.iconify()
        else:
            # Invisible hasta que el contenido está dibujado: antes se veía un rectángulo blanco al abrir.
            try:
                root.attributes("-alpha", 0.0)
            except tk.TclError:
                pass
            root.update_idletasks()
            self._maximize()
            root.update_idletasks()
            root.after(60, self._reveal)

    def _reveal(self):
        try:
            self.root.update_idletasks()
            self.root.attributes("-alpha", 1.0)
        except tk.TclError:
            pass

    # ---------- bandeja del sistema

    def close_window(self):
        """Cerrar la ventana no corta la sincronización: el gestor sigue en la bandeja."""
        if self.tray is None:
            self.quit()
            return
        self.root.withdraw()
        if not self.cfg.values.get("tray_hint_shown"):
            self.tray.notify("Aura Signature sigue sincronizando en la bandeja. Para salir: clic derecho en el ícono › Salir.")
            self.cfg.values["tray_hint_shown"] = True
            self.cfg.save()

    def _maximize(self):
        """Siempre maximizada (ocupa toda la pantalla, con la barra de tareas de Windows visible)."""
        self.root.deiconify()
        try:
            self.root.state("zoomed")
        except tk.TclError:  # Linux (pruebas): no existe «zoomed»
            try:
                self.root.attributes("-zoomed", True)
            except tk.TclError:
                pass

    def show_window(self):
        self._reveal()
        self.root.deiconify()
        self._maximize()
        self.root.lift()
        self.root.focus_force()
        self._check_updates(schedule=False)

    def quit(self):
        if self.tray:
            self.tray.stop()
        self.root.destroy()

    # ---------- aspecto

    def _style(self):
        self.root.configure(bg=PALETTE["bg"])
        style = ttk.Style()
        style.theme_use("clam")
        # Ventanas secundarias y listas desplegables también oscuras (si no, Windows las pinta blancas).
        self.root.option_add("*Toplevel.background", PALETTE["bg"])
        self.root.option_add("*TCombobox*Listbox.background", PALETTE["field"])
        self.root.option_add("*TCombobox*Listbox.foreground", PALETTE["text"])
        self.root.option_add("*TCombobox*Listbox.selectBackground", PALETTE["sel"])
        style.configure(".", font=(UI_FONT, 10), background=PALETTE["bg"], foreground=PALETTE["text"],
                        bordercolor="#323940", lightcolor="#323940", darkcolor="#323940",
                        troughcolor=PALETTE["panel"], arrowcolor=PALETTE["text"])
        style.configure("TButton", padding=(12, 6), background=PALETTE["card"], bordercolor=PALETTE["line2"],
                        lightcolor=PALETTE["card"], darkcolor=PALETTE["card"], focuscolor=PALETTE["card"])
        style.map("TButton", background=[("disabled", PALETTE["panel"]), ("active", PALETTE["hover"])],
                  foreground=[("disabled", PALETTE["faint"])])
        style.configure("Accent.TButton", background=PALETTE["accent"], foreground="#1B1610", bordercolor=PALETTE["accent"],
                        lightcolor=PALETTE["accent"], darkcolor=PALETTE["accent"], focuscolor=PALETTE["accent"], font=(UI_FONT, 10, "bold"))
        style.map("Accent.TButton", background=[("active", "#ecc58a")])
        style.configure("Icon.TButton", padding=(6, 6), font=(UI_FONT, 11))
        style.configure("Bar.TButton", padding=(10, 4), background=PALETTE["field"], lightcolor=PALETTE["field"], darkcolor=PALETTE["field"])
        style.configure("Danger.TButton", padding=(10, 4), background=PALETTE["field"], foreground=PALETTE["danger"],
                        lightcolor=PALETTE["field"], darkcolor=PALETTE["field"])
        style.map("Danger.TButton", background=[("active", "#3a2724")], foreground=[("disabled", PALETTE["faint"])])
        style.configure("Flat.TButton", padding=(8, 2), background=PALETTE["panel"], bordercolor=PALETTE["panel"],
                        lightcolor=PALETTE["panel"], darkcolor=PALETTE["panel"], foreground=PALETTE["muted"], font=(UI_FONT, 9))
        style.map("Flat.TButton", background=[("active", PALETTE["hover"])], foreground=[("active", PALETTE["text"])])
        style.configure("Dashed.TButton", padding=(10, 7), background=PALETTE["panel"], bordercolor="#39414A",
                        lightcolor=PALETTE["panel"], darkcolor=PALETTE["panel"], foreground="#B9B2A6")
        style.map("Dashed.TButton", background=[("active", PALETTE["hover"])])
        style.configure("Section.TLabel", background=PALETTE["panel"], foreground=PALETTE["muted"], font=(UI_FONT, 8, "bold"))
        style.configure("Small.TCombobox", padding=(4, 1))
        style.configure("TCheckbutton", background=PALETTE["bg"], foreground=PALETTE["muted"])
        style.map("TCheckbutton", background=[("active", PALETTE["bg"])])
        style.configure("Title.TLabel", font=(UI_FONT, 22, "bold"))
        style.configure("Horizontal.TProgressbar", background=PALETTE["accent"], troughcolor=PALETTE["field"],
                        bordercolor=PALETTE["line2"], lightcolor=PALETTE["accent"], darkcolor=PALETTE["accent"])
        # Barras de desplazamiento finas y oscuras (las de Tk eran blancas y anchas).
        for orient in ("Vertical", "Horizontal"):
            style.configure(f"{orient}.TScrollbar", background=PALETTE["line2"], troughcolor=PALETTE["bg"],
                            bordercolor=PALETTE["bg"], lightcolor=PALETTE["line2"], darkcolor=PALETTE["line2"],
                            arrowcolor=PALETTE["muted"], gripcount=0, arrowsize=11)
            style.map(f"{orient}.TScrollbar", background=[("active", "#4A525B")])
        style.configure("TCombobox", background=PALETTE["field"], bordercolor=PALETTE["line2"], lightcolor=PALETTE["field"],
                        darkcolor=PALETTE["field"], arrowcolor=PALETTE["muted"], foreground=PALETTE["text"])
        style.configure("StudioTitle.TLabel", font=("Georgia" if IS_WINDOWS else "DejaVu Serif", 20))
        style.configure("Studio.Horizontal.TScale", background=PALETTE["accent"], troughcolor=PALETTE["panel"])
        style.configure("Muted.TLabel", foreground=PALETTE["muted"])
        style.configure("Sidebar.TFrame", background=PALETTE["panel"])
        style.configure("Sidebar.TLabel", background=PALETTE["panel"], font=(UI_FONT, 16, "bold"))
        style.configure("Gallery.Treeview", background=PALETTE["panel"], fieldbackground=PALETTE["panel"],
                        borderwidth=0, rowheight=44, foreground="#C9C3B8")
        style.map("Gallery.Treeview", background=[("selected", PALETTE["sel"])], foreground=[("selected", "#F3E3C6")])
        style.configure("TEntry", fieldbackground=PALETTE["bg"], insertcolor=PALETTE["text"])
        style.configure("TCombobox", fieldbackground=PALETTE["field"], arrowsize=12)
        style.map("TCombobox", fieldbackground=[("readonly", PALETTE["field"])], background=[("readonly", PALETTE["field"])],
                  selectbackground=[("readonly", PALETTE["field"])], selectforeground=[("readonly", PALETTE["text"])])
        self.root.option_add("*TCombobox*Listbox.background", PALETTE["card"])
        self.root.option_add("*TCombobox*Listbox.foreground", PALETTE["text"])

    def _build(self):
        # ---------- barra de arriba: marca, buscador y acciones principales
        header = tk.Frame(self.root, bg=PALETTE["panel"], padx=18, pady=11)
        header.pack(fill="x")
        tk.Frame(self.root, bg=PALETTE["line"], height=1).pack(fill="x")
        brand = tk.Frame(header, bg=PALETTE["panel"], width=262, height=34)
        brand.pack(side="left")
        brand.pack_propagate(False)
        self._logo = _logo_image(28)
        if self._logo is not None:
            tk.Label(brand, image=self._logo, bg=PALETTE["panel"]).pack(side="left", padx=(0, 10))
        tk.Label(brand, text=APP, bg=PALETTE["panel"], fg=PALETTE["text"], font=(UI_FONT, 14, "bold")).pack(side="left")
        self.search = tk.StringVar()
        search_box = tk.Frame(header, bg=PALETTE["field"], highlightthickness=1, highlightbackground=PALETTE["line2"],
                              highlightcolor=PALETTE["accent"])
        search_box.pack(side="left", fill="x", expand=True, padx=(0, 18), ipady=3)
        search_box.configure(width=420)
        tk.Label(search_box, text="⌕", bg=PALETTE["field"], fg=PALETTE["muted"], font=(UI_FONT, 12)).pack(side="left", padx=(10, 4))
        search = tk.Entry(search_box, textvariable=self.search, bg=PALETTE["field"], fg=PALETTE["text"], relief="flat",
                          insertbackground=PALETTE["text"], font=(UI_FONT, 10), highlightthickness=0, bd=0)
        search.pack(side="left", fill="both", expand=True, pady=4)
        hint = tk.Label(search_box, text="Buscar colecciones u obras…", bg=PALETTE["field"], fg=PALETTE["muted"], font=(UI_FONT, 10))
        hint.place(x=34, rely=0.5, anchor="w")
        hint.bind("<Button-1>", lambda _: search.focus_set())
        tk.Label(search_box, text="Ctrl+F", bg=PALETTE["field"], fg=PALETTE["faint"], font=(UI_FONT, 8)).pack(side="right", padx=10)
        self.search.trace_add("write", lambda *_: hint.place_forget() if self.search.get() else hint.place(x=34, rely=0.5, anchor="w"))
        search.bind("<Escape>", lambda _: self.search.set(""))
        self.menu_button = ttk.Button(header, text="⋯", style="Icon.TButton", width=3)
        self.menu_button.configure(command=lambda: self._main_menu().show_below(self.menu_button, align="right"))
        self.menu_button.pack(side="right")
        ttk.Button(header, text="⟳", style="Icon.TButton", width=3, command=self.refresh_catalog).pack(side="right", padx=(0, 8))
        ttk.Button(header, text="＋  Agregar fotos", style="Accent.TButton", command=self.add_images).pack(side="right", padx=(0, 8))
        # Los diseños con reloj se arman en la app (celular o BlueStacks) y se publican desde acá (.aura).
        ttk.Button(header, text="🕒  Publicar diseño (.aura)", command=self.publish_phone_design).pack(side="right", padx=(0, 8))

        self.pages = pages = ttk.Frame(self.root)
        pages.pack(fill="both", expand=True)
        self.gallery_page = body = ttk.Frame(pages)
        body.pack(fill="both", expand=True)

        # ---------- colecciones (izquierda)
        left = ttk.Frame(body, padding=(12, 16, 12, 14), style="Sidebar.TFrame")
        left.pack(side="left", fill="y")
        tk.Frame(body, bg=PALETTE["line"], width=1).pack(side="left", fill="y")
        top = ttk.Frame(left, style="Sidebar.TFrame")
        top.pack(fill="x", pady=(0, 10))
        ttk.Label(top, text="COLECCIONES", style="Section.TLabel").pack(side="left", padx=(8, 0))
        # Orden de la lista (solo en la PC; el orden de la app se cambia con Subir / Bajar).
        self.col_order = tk.StringVar(value=self.cfg.values.get("col_order", COL_ORDERS[0]))
        order = ttk.Combobox(top, textvariable=self.col_order, values=COL_ORDERS, state="readonly", width=17,
                             style="Small.TCombobox")
        order.pack(side="right")
        order.bind("<<ComboboxSelected>>", lambda _: self._set_col_order())
        # Nombre a la izquierda (se acorta con «…») y la cantidad en su propia columna, siempre visible.
        list_box = ttk.Frame(left, style="Sidebar.TFrame")
        self.cols = ttk.Treeview(list_box, show="tree", columns=("count",), selectmode="browse", style="Gallery.Treeview", height=10)
        self.cols.column("#0", width=238, minwidth=200, stretch=True)
        self.cols.column("count", width=46, minwidth=40, stretch=False, anchor="e")
        self.cols.tag_configure("drop", background="#79613c", foreground="#ffffff")
        side_scroll = ttk.Scrollbar(list_box, orient="vertical", command=self.cols.yview)
        self.cols.configure(yscrollcommand=side_scroll.set)
        side_scroll.pack(side="right", fill="y")
        row = ttk.Frame(left, style="Sidebar.TFrame")
        row.pack(side="bottom", fill="x", pady=(12, 0))
        self.col_menu_button = ttk.Button(row, text="⋯", style="Icon.TButton", width=3)
        self.col_menu_button.configure(command=lambda: self._collection_menu().show_below(self.col_menu_button, above=True))
        self.col_menu_button.pack(side="right", padx=(6, 0))
        ttk.Button(row, text="＋  Nueva colección", style="Dashed.TButton", command=self.new_collection).pack(side="left", fill="x", expand=True)
        self.cols.pack(side="left", fill="both", expand=True)
        list_box.pack(fill="both", expand=True)
        self.cols.bind("<<TreeviewSelect>>", lambda _: self._select_collection())

        def context_menu(event):
            iid = self.cols.identify_row(event.y)
            if iid and iid not in (ALL_WORKS, DESIGNS):
                self.cols.selection_set(iid)
                self.root.update_idletasks()
                self._collection_menu().show(event.x_root, event.y_root)
        self.cols.bind("<Button-3>", context_menu)
        # Buscar espera a que se deje de escribir un momento (antes redibujaba todo con cada letra).
        self._search_job = None

        def searched(*_):
            if self._search_job:
                self.root.after_cancel(self._search_job)
            self._search_job = self.root.after(220, self._render_collections)
        self.search.trace_add("write", searched)

        # ---------- obras (derecha)
        right = ttk.Frame(body, padding=(22, 16, 18, 0))
        right.pack(side="left", fill="both", expand=True)
        bar = ttk.Frame(right)
        bar.pack(fill="x", pady=(0, 14))
        self.col_title = ttk.Label(bar, text="Todas las obras", style="Title.TLabel")
        self.col_title.pack(side="left")
        self.col_count = ttk.Label(bar, text="", style="Muted.TLabel", font=(UI_FONT, 11))
        self.col_count.pack(side="left", padx=(12, 0), pady=(10, 0))
        # Tamaño de las miniaturas: tres botones juntos (antes, una lista desplegable).
        seg = tk.Frame(bar, bg=PALETTE["field"], highlightthickness=1, highlightbackground=PALETTE["line2"], padx=3, pady=3)
        seg.pack(side="right")
        self.size_buttons = {}
        for label in THUMB_SIZES:
            b = tk.Label(seg, text=label, bg=PALETTE["field"], fg=PALETTE["muted"], font=(UI_FONT, 9), padx=11, pady=3, cursor="hand2")
            b.pack(side="left")
            b.bind("<Button-1>", lambda _, key=label: self.set_thumb_size(key))
            self.size_buttons[label] = b
        self._paint_size_buttons()

        # Abajo: sin elegir, la ayuda y «Elegir varias»; con obras elegidas, la barra con lo que se puede hacer.
        self.actions = ttk.Frame(right, padding=(0, 10))
        self.actions.pack(side="bottom", fill="x")
        self.idle_bar = ttk.Frame(self.actions)
        self.hint_label = ttk.Label(self.idle_bar, text="Ctrl + clic: varias · Ctrl + A: todas · doble clic: ver en grande", style="Muted.TLabel")
        self.hint_label.pack(side="left")
        self.multi = tk.BooleanVar(value=False)
        ttk.Button(self.idle_bar, text="Elegir todas", command=self.select_all).pack(side="right")
        ttk.Checkbutton(self.idle_bar, text="Elegir varias", variable=self.multi).pack(side="right", padx=(0, 12))
        self.sel_bar = tk.Frame(self.actions, bg=PALETTE["card"], highlightthickness=1, highlightbackground=PALETTE["line2"], padx=10, pady=7)
        self.sel_label = tk.Label(self.sel_bar, bg=PALETTE["card"], fg=PALETTE["text"], font=(UI_FONT, 10, "bold"))
        self.sel_label.pack(side="left", padx=(6, 14))
        self.work_buttons = []
        for label, cmd, style in (("Ver en grande", self.view_selected, "Bar.TButton"), ("Renombrar", self.rename_work, "Bar.TButton"),
                                  ("Mover a…", self.move_works, "Bar.TButton"), ("Quitar de Signature", self.delete_works, "Danger.TButton")):
            button = ttk.Button(self.sel_bar, text=label, command=cmd, style=style)
            button.pack(side="left", padx=(0, 6))
            self.work_buttons.append(button)
        ttk.Button(self.sel_bar, text="✕  Ninguna", style="Bar.TButton", command=self.select_none).pack(side="right")
        ttk.Button(self.sel_bar, text="Todas", style="Bar.TButton", command=self.select_all).pack(side="right", padx=(0, 6))
        self.idle_bar.pack(fill="x")

        holder = ttk.Frame(right)
        holder.pack(fill="both", expand=True)
        self.canvas = tk.Canvas(holder, highlightthickness=0, bg=PALETTE["bg"])
        scroll = ttk.Scrollbar(holder, orient="vertical", command=self.canvas.yview)
        self.canvas.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        self.canvas.pack(side="left", fill="both", expand=True)
        self.grid = tk.Frame(self.canvas, bg=PALETTE["bg"])
        self.grid_window = self.canvas.create_window((0, 0), window=self.grid, anchor="nw")
        self.grid.bind("<Configure>", lambda _: self.canvas.configure(scrollregion=self.canvas.bbox("all")))
        self.canvas.bind("<Configure>", self._resize_gallery)
        self.root.bind("<MouseWheel>", self._scroll_gallery)
        self.root.bind("<Button-4>", self._scroll_gallery)
        self.root.bind("<Button-5>", self._scroll_gallery)
        self.root.bind("<Delete>", self._delete_selection)
        self.root.bind("<Control-a>", self._select_all_key)
        self.root.bind("<Escape>", lambda _: self.select_none())
        self.root.bind("<Control-f>", lambda _: search.focus_set())
        self.root.bind("<F5>", lambda _: self.refresh_catalog())
        self.root.bind("<Control-comma>", lambda _: self.settings())

        # ---------- barra de estado
        bottom = tk.Frame(self.root, bg=PALETTE["panel"], padx=16, pady=5)
        # La barra de abajo se reserva primero: si falta alto, se achica la galería y no se corta la barra
        # (antes quedaba debajo de la barra de tareas y no se veía «Actualizar y reiniciar»).
        bottom.pack(side="bottom", fill="x", before=self.pages)
        tk.Frame(self.root, bg=PALETTE["line"], height=1).pack(side="bottom", fill="x", before=bottom)
        self.bottom = bottom
        self.status_dot = tk.Label(bottom, text="●", bg=PALETTE["panel"], fg=PALETTE["ok"], font=(UI_FONT, 9))
        self.status_dot.pack(side="left", padx=(0, 6))
        self.status = tk.Label(bottom, text="", bg=PALETTE["panel"], fg=PALETTE["muted"], font=(UI_FONT, 9))
        self.status.pack(side="left")
        # Primero lo de la derecha, así el mensaje ocupa solo el lugar que sobra y no achica los botones.
        self.progress = ttk.Progressbar(bottom, mode="indeterminate", length=90)
        self.progress.pack(side="right")
        ttk.Button(bottom, text="Actividad ▴", style="Flat.TButton", command=self._toggle_log).pack(side="right", padx=8)
        self.retry_uploads = ttk.Button(bottom, text="Reintentar", style="Flat.TButton", command=self._retry_failed, state="disabled")
        self.retry_uploads.pack(side="right")
        # Aparece solo cuando hay una versión nueva descargada.
        self.update_button = ttk.Button(bottom, text="Actualizar y reiniciar", style="Accent.TButton", command=self.install_update)
        self.activity = tk.Label(bottom, text="", bg=PALETTE["panel"], fg=PALETTE["muted"], font=(UI_FONT, 9), anchor="w")
        self.activity.pack(side="left", padx=12, fill="x", expand=True)
        self.log_box = tk.Text(bottom, height=5, bg=PALETTE["card"], fg=PALETTE["text"], relief="flat", wrap="word",
                               font=(UI_FONT, 9), state="disabled")
        if TkinterDnD is not None and hasattr(self.root, "drop_target_register"):
            self.root.drop_target_register(DND_FILES)
            self.root.dnd_bind("<<Drop>>", self._on_drop)

    # ---------- menús

    def _main_menu(self) -> "PopupMenu":
        return PopupMenu(self.root, [
            ("title", "GALERÍA"),
            ("⟳", "Sincronizar ahora", self.refresh_catalog, "F5"),
            ("▭", "Abrir carpeta en el Explorador", self.open_folder),
            ("▦", "Estadísticas", self.statistics),
            ("sep",), ("title", "MANTENIMIENTO"),
            ("⇣", "Pasar las quitadas a Descartadas…", self.find_orphans),
            ("☰", "Ver actividad", self._toggle_log),
            ("sep",),
            ("⚙", "Configuración", self.settings, "Ctrl+,"),
            ("ⓘ", "Buscar actualizaciones", self._check_updates_now),
        ])

    def _collection_menu(self) -> "PopupMenu":
        col = self._current()
        on = col is not None
        return PopupMenu(self.root, [
            ("title", (col["title"] if on else "ELEGÍ UNA COLECCIÓN").upper()[:34]),
            ("✎", "Renombrar…", self.edit_collection, None, False, on),
            ("↑", "Subir", lambda: self.move_collection(-1), None, False, on),
            ("↓", "Bajar", lambda: self.move_collection(1), None, False, on),
            ("sep",),
            ("⧉", "Copiar pedido para Codex", self.copy_for_codex, None, False, on),
            ("⧉", "Copiar nombre", lambda: self.copy_for_codex(name_only=True), None, False, on),
            ("sep",),
            ("🗑", "Quitar colección…", self.delete_collection, None, True, on),
        ])

    def _check_updates_now(self):
        self.log("Buscando actualizaciones…")
        self._last_update_check = 0
        self._check_updates(schedule=False)

    def _paint_size_buttons(self):
        for label, b in getattr(self, "size_buttons", {}).items():
            on = THUMB_SIZES[label] == self.thumb_size
            b.configure(bg=PALETTE["line2"] if on else PALETTE["field"], fg=PALETTE["text"] if on else PALETTE["muted"])

    def _toggle_log(self):
        if self.log_box.winfo_manager():
            self.log_box.pack_forget()
        else:
            self.log_box.pack(side="bottom", fill="x", pady=(8, 0), before=self.status)

    def refresh_catalog(self):
        if self.gallery:
            self.run(self._refresh, "Actualizando la galería…")
        else:
            self.settings()

    def _resize_gallery(self, event):
        self.canvas.itemconfigure(self.grid_window, width=event.width)
        # Solo se vuelve a armar la grilla si cambia cuántas obras entran por fila (no al cambiar el alto:
        # antes, mostrar la barra de selección redibujaba todas las obras en cada clic).
        per_row = max(1, (event.width - 8) // (self.thumb_size[0] + 18))
        if per_row == getattr(self, "_per_row", None):
            return
        if self.resize_job:
            self.root.after_cancel(self.resize_job)
        self.resize_job = self.root.after(85, self._render_works)

    def _scroll_gallery(self, event):
        if event.widget not in (self.canvas, self.grid) and not str(event.widget).startswith(str(self.grid) + "."):
            return
        delta = -1 if event.num == 4 else 1 if event.num == 5 else -1 if event.delta > 0 else 1
        self.canvas.yview_scroll(delta, "units")

    def _delete_selection(self, event):
        if event.widget == self.cols or str(event.widget).startswith(str(self.grid)):
            if self.selected_works:
                self.delete_works()
                return "break"

    def set_thumb_size(self, label):
        self.thumb_size = THUMB_SIZES[label]
        self.cfg.values["thumb_size"] = label
        self.cfg.save()
        self._paint_size_buttons()
        self.images.clear()
        self._render_collections()

    # ---------- instalación y actualizaciones

    def _after_install(self):
        """Ya corriendo desde la carpeta fija: borra la copia descargada y apunta acceso directo e inicio acá."""
        def remove():  # en segundo plano: puede esperar unos segundos a que se cierre la copia descargada
            removed = updater.remove_old_copy(sys.argv)
            if removed:
                self.events.put(("log", f"Aura Signature quedó instalado. Borré la copia descargada ({removed.name})."))
        threading.Thread(target=remove, daemon=True).start()
        here = str(updater.current_exe())
        if updater.is_installed() and self.cfg.values.get("installed_path") != here:
            self.cfg.values["installed_path"] = here
            self.cfg.save()
            try:
                create_desktop_shortcut()
                if self.cfg.values.get("autostart"):
                    set_autostart(True)
            except Exception as e:  # noqa: BLE001
                self.log(f"⚠ No se pudo actualizar el acceso directo: {e}")

    def _check_updates(self, schedule=True):
        """Mira en GitHub si hay una versión nueva (al abrir y cada 6 horas) y la deja lista para instalar."""
        def job():
            try:
                build = updater.update_available()
                if build:
                    path = updater.download_update()
                    self.events.put(("update", str(path)))
            except Exception as e:  # noqa: BLE001
                self.events.put(("log", f"⚠ No se pudo bajar la actualización: {e}"))
        now = time.monotonic()
        if updater.is_installed() and (not self._last_update_check or now - self._last_update_check > 60):
            self._last_update_check = now
            threading.Thread(target=job, daemon=True).start()
        if schedule:
            self.root.after(6 * 3600 * 1000, self._check_updates)

    def _offer_update(self, path: str):
        self.pending_update = path
        self.update_button.pack(side="right", padx=8)
        self.log("Hay una versión nueva de Aura Signature: tocá «Actualizar y reiniciar».")
        if self.tray:
            self.tray.notify("Hay una versión nueva de Aura Signature lista para instalar.")

    def install_update(self):
        path = getattr(self, "pending_update", None)
        if not path:
            return
        if getattr(self, "updating", False):
            return
        # Descomprimir la versión nueva tarda (y el antivirus la revisa): se hace en otro hilo para que la
        # ventana no quede «No responde»; al terminar se cierra del todo y el script abre la versión nueva.
        self.updating = True
        self.update_button.configure(state="disabled", text="Actualizando…")
        self.events.put(("busy", "Preparando la actualización… (Aura Signature se reinicia sola)"))

        def job():
            try:
                updater.apply_update_and_restart(Path(path))
                self.events.put(("restart", None))
            except Exception as e:  # noqa: BLE001
                self.events.put(("update_failed", str(e)))
        threading.Thread(target=job, daemon=True).start()

    def _restart_now(self):
        """Cierra el proceso entero (bandeja e hilos incluidos) para que el script pueda reemplazar el programa."""
        try:
            self.quit()
        finally:
            os._exit(0)

    def _first_run_shortcut(self):
        """La primera vez deja el acceso directo en el escritorio."""
        if self.cfg.values.get("shortcut_done") or not (IS_WINDOWS and getattr(sys, "frozen", False)):
            return
        try:
            link = create_desktop_shortcut()
            self.log(f"Dejé un acceso directo en el escritorio: {link.name}")
        except Exception as e:  # noqa: BLE001
            self.log(f"⚠ No se pudo crear el acceso directo: {e}")
        self.cfg.values["shortcut_done"] = True
        self.cfg.save()

    # ---------- conexión

    def _connect(self):
        token = self.cfg.token()
        folder = Path(self.cfg.values["folder"])
        self.folder = sync.FolderSync(folder, data_dir() / "sync-state.json")
        if not token:
            self.status.configure(text="Sin conectar · tocá Configuración y pegá tu token de GitHub")
            self.status_dot.configure(fg=PALETTE["danger"])
            self.gallery = None
            self.root.after(400, self.settings)
            return
        repo = sync.GitHubRepo(token, self.cfg.values["repo"], self.cfg.values["branch"])
        self.gallery = sync.Gallery(repo)
        self.status.configure(text=f"{self.cfg.values['repo']} · {self.cfg.values['branch']}")
        # Arranque rápido: la última galería conocida se muestra al instante y se actualiza en segundo plano.
        try:
            self.gallery.catalog = json.loads((data_dir() / "catalog-cache.json").read_text(encoding="utf-8"))
            self.root.after(0, self._render_collections)
        except (OSError, ValueError):
            pass
        self.run(self._refresh, "Leyendo la galería…")

    # ---------- trabajo en segundo plano

    def run(self, fn, label: str):
        self.jobs.put((fn, label))

    def background_job(self, label, execute, success, done=None):
        def job():
            try:
                result = execute()
                self.events.put(("job", (result, success, done, None)))
            except Exception as error:
                self.events.put(("job", (None, success, done, error)))
        self.run(job, label)

    def _worker(self):
        while True:
            fn, label = self.jobs.get()
            self.events.put(("busy", label))
            try:
                fn()
            except sync.GitHubError as e:
                hint = " Revisá el token en Configuración." if e.status in (401, 403, 404) else ""
                self.events.put(("log", f"⚠ {e}.{hint}"))
            except Exception as e:  # noqa: BLE001
                self.events.put(("log", f"⚠ {e}"))
                traceback.print_exc()
            finally:
                self.events.put(("idle", None))

    def _drain(self):
        refresh = False
        thumbs = set()
        try:
            while True:
                kind, value = self.events.get_nowait()
                if kind == "log":
                    self.log(value)
                elif kind == "busy":
                    self.busy = True
                    self.progress.start(12)
                    self.status_dot.configure(fg=PALETTE["accent"])
                    if value:
                        self.log(value)
                elif kind == "idle":
                    self.busy = False
                    self.progress.stop()
                    self.status_dot.configure(fg=PALETTE["ok"])
                elif kind == "catalog":
                    refresh = True
                elif kind == "thumb":
                    # Una miniatura que terminó de bajar: se pone en su tarjeta, sin redibujar toda la galería.
                    thumbs.add(value)
                elif kind == "update":
                    self._offer_update(value)
                elif kind == "restart":
                    self._restart_now()
                    return
                elif kind == "update_failed":
                    self.updating = False
                    self.busy = False
                    self.progress.stop()
                    self.update_button.configure(state="normal", text="Actualizar y reiniciar")
                    messagebox.showerror(APP, f"No se pudo actualizar: {value}")
                elif kind == "tray":
                    {"open": self.show_window, "sync": self.refresh_catalog, "quit": self.quit}[value]()
                    if value == "quit":
                        return
                elif kind == "published" and self.tray and self.root.state() == "withdrawn":
                    self.tray.notify(value)
                elif kind == "orphans":
                    self._confirm_orphans(value)
                elif kind == "failed":
                    self.failed_uploads = value
                    self.retry_uploads.configure(state="normal" if value else "disabled")
                elif kind == "job":
                    result, success, done, error = value
                    try:
                        if error is None:
                            success(result)
                        else:
                            self.log(f"⚠ {error}")
                            messagebox.showerror(APP, str(error), parent=self.root)
                    finally:
                        if done is not None:
                            done()
        except queue.Empty:
            pass
        if refresh:
            # Releer la galería cada 2 minutos no redibuja nada si no cambió.
            signature = json.dumps(self._collections(), sort_keys=True, ensure_ascii=False)
            if signature != getattr(self, "_rendered_signature", None):
                self._render_collections()
                thumbs.clear()
        if thumbs:
            self._place_thumbs(thumbs)
        self.root.after(150, self._drain)

    def _place_thumbs(self, thumbs: set):
        width, height = self.thumb_size
        for wid, item in getattr(self, "card_items", {}).items():
            if None not in thumbs and item.get("thumb") not in thumbs:
                continue
            art = self.cards.get(wid)
            image = self._thumb_image(item)
            if art is None or image is None:
                continue
            art.delete("thumb")
            art.create_image(width // 2, height // 2, image=image, tags="thumb")
            art.tag_raise("selection")
        # La tapa de cada colección en la lista de la izquierda.
        for col in self._collections():
            items = col["items"]
            if items and self.cols.exists(col["id"]) and (None in thumbs or items[0].get("thumb") in thumbs):
                cover = self._thumb_image(items[0], (38, 38))
                if cover is not None:
                    self.cols.item(col["id"], image=cover)

    def _tick(self):
        """Cada 4 s mira la carpeta; cada 2 min vuelve a leer la galería publicada."""
        if self.gallery and not self.busy and self.jobs.empty():
            ready = self.folder.pending()
            if ready:
                self.run(lambda r=ready: self._publish(r), f"Encontré {len(ready)} imágenes nuevas en la carpeta.")
            elif time.time() - getattr(self, "_last_refresh", 0) > 120:
                self.run(self._refresh, "")
        self.root.after(4000, self._tick)

    def _refresh(self):
        self.gallery.refresh()
        self._last_refresh = time.time()
        try:
            cache = data_dir() / "catalog-cache.json"
            cache.parent.mkdir(parents=True, exist_ok=True)
            cache.write_text(json.dumps(self.gallery.catalog, ensure_ascii=False), encoding="utf-8")
        except OSError:
            pass
        self.folder.ensure_folders([c["title"] for c in self.gallery.collections()])
        self.events.put(("catalog", None))
        self._fetch_thumbs()

    def _fetch_thumbs(self):
        for col in self.gallery.collections():
            for item in col["items"]:
                path = self.cache / item["thumb"]
                if path.exists():
                    continue
                data = self.gallery.repo.read("signature/" + item["thumb"], self.cfg.values["branch"])
                if data:
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_bytes(data)
                    self.events.put(("thumb", item["thumb"]))

    def _publish(self, items):
        r = self.gallery.publish(items, progress=lambda m: self.events.put(("log", m)))
        for thumb, data in r.thumbs.items():
            path = self.cache / thumb
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        self.folder.mark([p for p, _ in items])
        failed_paths = {path for path, _ in r.failed}
        self.events.put(("failed", [(path, collection) for path, collection in items if path in failed_paths]))
        parts = []
        if r.added:
            parts.append(f"✓ Publicadas {len(r.added)}: " + ", ".join(w["title"] for w in r.added[:6]) + ("…" if len(r.added) > 6 else ""))
        if r.repeated:
            parts.append(f"{len(r.repeated)} ya estaban publicadas (no se repiten)")
        for path, err in r.failed:
            parts.append(f"⚠ {path.name}: {err}")
        self.events.put(("log", " · ".join(parts) or "Nada nuevo."))
        if r.added:
            self.events.put(("log", "En unos minutos aparecen en Signature (el teléfono revisa cada 5 minutos)."))
            self.events.put(("published", f"Se publicaron {len(r.added)} fondos en Signature."))
        self.events.put(("catalog", None))

    def _retry_failed(self):
        if self.failed_uploads and not self.busy:
            items = self.failed_uploads[:]
            self.retry_uploads.configure(state="disabled")
            self.run(lambda: self._publish(items), f"Reintentando {len(items)} imágenes…")

    # ---------- listas

    def log(self, text: str):
        if not text:
            return
        line = text.splitlines()[0] if text else ""
        self.activity.configure(text=line if len(line) <= 80 else line[:78].rstrip() + "…")
        self.log_box.configure(state="normal")
        self.log_box.insert("end", time.strftime("%H:%M  ") + text + "\n")
        self.log_box.see("end")
        self.log_box.configure(state="disabled")

    def _set_col_order(self):
        self.cfg.values["col_order"] = self.col_order.get()
        self.cfg.save()
        self._render_collections()

    def codex_request(self, title: str) -> str:
        return f"Amplía la colección: {title}"

    def copy_for_codex(self, name_only: bool = False):
        col = self._current()
        if not col:
            messagebox.showinfo(APP, "Elegí una colección en la lista de la izquierda.")
            return
        text = col["title"] if name_only else self.codex_request(col["title"])
        self.root.clipboard_clear()
        self.root.clipboard_append(text)
        self.root.update()
        self.log(f"Copiado: «{col['title']}»" + ("" if name_only else " (pedido para Codex). Pegalo en Codex con Ctrl + V."))

    def _collections(self) -> list[dict]:
        return self.gallery.collections() if self.gallery else []

    def _render_collections(self):
        self.cols.delete(*self.cols.get_children())
        collections = self._collections()
        self._rendered_signature = json.dumps(collections, sort_keys=True, ensure_ascii=False)
        all_count = sum(len(col["items"]) for col in collections)
        self.cols.insert("", "end", iid=ALL_WORKS, text="Todas las obras", values=(all_count,))
        designs = sum(1 for col in collections for w in col["items"] if w.get("studioDesign") or w.get("recommendedDesign"))
        self.cols.insert("", "end", iid=DESIGNS, text="🕒 Diseños con reloj", values=(designs,))
        query = self.search.get().strip().casefold()
        order = self.col_order.get()
        if order == COL_ORDERS[1]:
            collections = sorted(collections, key=lambda c: (len(c["items"]), c["title"].casefold()))
        elif order == COL_ORDERS[2]:
            collections = sorted(collections, key=lambda c: (-len(c["items"]), c["title"].casefold()))
        elif order == COL_ORDERS[3]:
            collections = sorted(collections, key=lambda c: c["title"].casefold())
        for col in collections:
            items = col["items"]
            if query and query not in col["title"].casefold() and not any(query in w["title"].casefold() for w in items):
                continue
            cover = self._thumb_image(items[0], (38, 38)) if items else None
            options = {"image": cover} if cover else {}
            title = col["title"] if len(col["title"]) <= 22 else col["title"][:21].rstrip() + "…"
            self.cols.insert("", "end", iid=col["id"], text=title, values=(len(items),), **options)
        if not self.cols.exists(self.selected_col):
            self.selected_col = ALL_WORKS
            self.selected_works.clear()
        self.cols.selection_set(self.selected_col)
        self._render_works()

    def _select_collection(self):
        selected = self.cols.selection()
        if selected and selected[0] != self.selected_col:
            self.selected_col = selected[0]
            self.selected_works.clear()
            self.selection_anchor = None
            self.canvas.yview_moveto(0)
            self._render_works()

    def _current(self) -> dict | None:
        return next((c for c in self._collections() if c["id"] == self.selected_col), None)

    def _visible_works(self):
        col = self._current()
        groups = [col] if col else self._collections()
        query = self.search.get().strip().casefold()
        designs_only = self.selected_col == DESIGNS
        return [item for group in groups for item in group["items"]
                if (query in group["title"].casefold() or query in item["title"].casefold())
                and (not designs_only or item.get("studioDesign") or item.get("recommendedDesign"))]

    def _design_preview_path(self, work_id: str) -> Path:
        return self.cache / "con-reloj" / f"{work_id}.jpg"

    def _save_design_preview(self, work_id: str, preview) -> None:
        """Guarda la miniatura con el reloj que trae el .aura (la PC no dibuja relojes: se ve la de la app)."""
        if preview is None:
            return
        try:
            path = self._design_preview_path(work_id)
            path.parent.mkdir(parents=True, exist_ok=True)
            preview.convert("RGB").save(path, "JPEG", quality=88)
            # Que se vuelva a armar la miniatura de esa obra con el reloj.
            self.images = {k: v for k, v in self.images.items() if k[0] != str(path)}
        except OSError:
            pass

    def _thumb_image(self, item: dict, size=None) -> ImageTk.PhotoImage | None:
        size = size or self.thumb_size
        path = self.cache / item["thumb"]
        if item.get("studioDesign") and self._design_preview_path(item["id"]).exists():
            path = self._design_preview_path(item["id"])  # con el reloj, tal como se ve en el celular
        key = (str(path), size)
        if key in self.images:
            return self.images[key]
        try:
            with Image.open(path) as source:
                source.draft("RGB", (size[0] * 2, size[1] * 2))  # JPEG: decodifica ya achicada (mucho más rápido)
                image = source.convert("RGB")
            if image.width > size[0] * 3 and image.height > size[1] * 3:  # PNG grande: achicar rápido primero
                image = image.reduce(max(1, min(image.width // (size[0] * 2), image.height // (size[1] * 2))))
            tile = ImageOps.fit(image, size, Image.Resampling.BILINEAR)
            self.images[key] = ImageTk.PhotoImage(tile, master=self.root)
            return self.images[key]
        except Exception:  # noqa: BLE001 — una miniatura rota nunca puede frenar la galería
            return None

    def _render_works(self):
        if self.resize_job:
            self.root.after_cancel(self.resize_job)
            self.resize_job = None
        items = self._visible_works()
        self.selected_works.intersection_update(item["id"] for item in items)
        for widget in self.grid.winfo_children():
            widget.destroy()
        self.cards.clear()
        self._painted = set()
        col = self._current()
        self.col_title.configure(text=col["title"] if col else "Diseños con reloj" if self.selected_col == DESIGNS else "Todas las obras")
        self.col_count.configure(text="1 obra" if len(items) == 1 else f"{len(items)} obras")
        if not items:
            text = ("No hay resultados para esa búsqueda." if self.search.get().strip()
                    else "Todavía no publicaste diseños con reloj: guardalo como .aura en la app y usá «Publicar diseño del celular»."
                    if self.selected_col == DESIGNS else "Arrastrá fotos acá o usá Agregar fotos.")
            tk.Label(self.grid, text=text, bg=PALETTE["bg"], fg=PALETTE["muted"],
                     font=(UI_FONT, 11)).grid(padx=22, pady=44)
        width, height = self.thumb_size
        # Cada tarjeta ocupa el ancho de la miniatura + borde de selección (4) + separación (12); margen extra
        # para que la última columna nunca quede debajo de la barra de desplazamiento.
        per_row = max(1, (self.canvas.winfo_width() - 8) // (width + 18))
        self._per_row = per_row
        self._render_gen = getattr(self, "_render_gen", 0) + 1
        self.card_items = {}
        # Las primeras tarjetas enseguida y el resto de a tandas: con cientos de obras la ventana no se congela.
        self._render_cards(items, 0, per_row, self._render_gen)

    RENDER_CHUNK = 48

    def _render_cards(self, items, start, per_row, gen):
        if gen != self._render_gen:
            return  # se empezó a dibujar otra lista (otra colección, búsqueda o tamaño)
        width, height = self.thumb_size
        end = min(len(items), start + self.RENDER_CHUNK)
        for i in range(start, end):
            item = items[i]
            wid = item["id"]
            cell = tk.Frame(self.grid, bg=PALETTE["bg"], takefocus=True, padx=0, pady=0)
            cell.grid(row=i // per_row, column=i % per_row, padx=6, pady=(0, 14), sticky="n")
            art = tk.Canvas(cell, width=width, height=height, bg=PALETTE["card"], bd=0, highlightthickness=2,
                            highlightbackground=PALETTE["bg"], highlightcolor=PALETTE["accent"])
            art.pack()
            image = self._thumb_image(item)
            if image is not None:
                art.create_image(width // 2, height // 2, image=image, tags="thumb")
            else:
                art.create_text(width // 2, height // 2, text="Cargando…", fill=PALETTE["muted"], tags="thumb")
            # Ancho mínimo: la tarjeta la define la miniatura (un ancho en caracteres la ensanchaba y la
            # última columna quedaba debajo de la barra de desplazamiento). Los títulos largos se acortan.
            title = item["title"] if len(item["title"]) <= width // 8 else item["title"][: width // 8 - 1].rstrip() + "…"
            if item.get("studioDesign") or item.get("recommendedDesign"):
                title = "🕒 " + title  # tiene diseño con reloj («Con reloj» en la app)
            name = tk.Label(cell, text=title, width=1, anchor="w",
                            bg=PALETTE["bg"], fg=PALETTE["text"], font=(UI_FONT, 10))
            name.pack(fill="x", pady=(3, 0))
            self.cards[wid] = art
            self.card_items[wid] = item
            for widget in (cell, art, name):
                widget.bind("<Button-1>", lambda e, key=wid, card=cell: self._press_work(e, key, card))
                widget.bind("<Double-Button-1>", lambda e, current=item: self._open_preview(current))
                widget.bind("<B1-Motion>", self._drag_work)
                widget.bind("<ButtonRelease-1>", self._drop_work)
            cell.bind("<Return>", lambda _, current=item: self._open_preview(current))
            if wid in self.selected_works:
                self._paint_card(wid, art)
        if end < len(items):
            self.root.after(1, lambda: self._render_cards(items, end, per_row, gen))
        if start == 0:
            self._paint_selection()

    def select_all(self):
        self.selected_works = set(self.cards)
        self._paint_selection()

    def select_none(self):
        self.selected_works.clear()
        self._paint_selection()

    def _select_all_key(self, event):
        if isinstance(event.widget, (tk.Entry, ttk.Entry)):
            return None  # en el buscador, Ctrl + A selecciona el texto
        self.select_all()
        return "break"

    def _paint_selection(self):
        count = len(self.selected_works)
        self.sel_label.configure(text=f"{count} seleccionadas" if count != 1 else "1 seleccionada")
        # La barra de acciones aparece solo con obras elegidas.
        showing = bool(self.sel_bar.winfo_manager())
        if count and not showing:
            self.idle_bar.pack_forget()
            self.sel_bar.pack(fill="x")
        elif not count and showing:
            self.sel_bar.pack_forget()
            self.idle_bar.pack(fill="x")
        for button, enabled in zip(self.work_buttons, (count > 0, count == 1, count > 0, count > 0)):
            button.configure(state="normal" if enabled else "disabled")
        # Solo se repintan las tarjetas que cambiaron (antes, las cientos de tarjetas en cada clic).
        painted = getattr(self, "_painted", set())
        for wid in painted ^ self.selected_works:
            art = self.cards.get(wid)
            if art is not None:
                self._paint_card(wid, art)

    def _paint_card(self, wid, art):
        selected = wid in self.selected_works
        art.configure(highlightbackground=PALETTE["accent"] if selected else PALETTE["bg"])
        art.delete("selection")
        if selected:
            x = self.thumb_size[0] - 18
            art.create_oval(x - 11, 7, x + 11, 29, fill=PALETTE["accent"], outline="", tags="selection")
            art.create_text(x, 18, text="✓", fill=PALETTE["bg"], tags="selection")
            self._painted.add(wid)
        else:
            self._painted.discard(wid)

    def _press_work(self, event, wid, cell):
        cell.focus_set()
        ctrl = bool(event.state & 0x0004) or self.multi.get()
        shift = bool(event.state & 0x0001)
        ids = list(self.cards)
        if shift and self.selection_anchor in ids:
            first, last = sorted((ids.index(self.selection_anchor), ids.index(wid)))
            selected = set(ids[first:last + 1])
            self.selected_works = self.selected_works | selected if ctrl else selected
        elif ctrl:
            self.selected_works ^= {wid}
            self.selection_anchor = wid
        elif wid not in self.selected_works or len(self.selected_works) == 1:
            self.selected_works = {wid}
            self.selection_anchor = wid
        self.drag_origin = (event.x_root, event.y_root, wid, ctrl or shift)
        self._paint_selection()

    def _collection_at(self, x, y):
        offset_x, offset_y = x - self.cols.winfo_rootx(), y - self.cols.winfo_rooty()
        if not (0 <= offset_x < self.cols.winfo_width() and 0 <= offset_y < self.cols.winfo_height()):
            return None
        row = self.cols.identify_row(offset_y)
        return next((col for col in self._collections() if col["id"] == row), None)

    def _highlight_drop(self, col):
        if self.drop_target and self.cols.exists(self.drop_target):
            self.cols.item(self.drop_target, tags=())
        self.drop_target = col["id"] if col else None
        if self.drop_target:
            self.cols.item(self.drop_target, tags=("drop",))

    def _drag_work(self, event):
        if self.drag_origin and self.selected_works:
            self._highlight_drop(self._collection_at(event.x_root, event.y_root))

    def _drop_work(self, event):
        origin, self.drag_origin = self.drag_origin, None
        self._highlight_drop(None)
        if origin is None:
            return
        x, y, wid, modifier = origin
        if abs(event.x_root - x) + abs(event.y_root - y) < 8:
            if not modifier and wid in self.selected_works:
                self.selected_works = {wid}
                self.selection_anchor = wid
                self._paint_selection()
            return
        col = self._collection_at(event.x_root, event.y_root)
        if col and col["id"] != self.selected_col and self.selected_works:
            self._queue_move(col["title"], col["id"])

    def _open_preview(self, item):
        self.drag_origin = None
        self.preview(item)
        return "break"

    def preview(self, item: dict):
        items = self._visible_works() or [item]
        start = next((i for i, it in enumerate(items) if it["id"] == item["id"]), 0)
        Viewer(self, items, start)

    def full_image(self, item: dict) -> Image.Image | None:
        """Obra completa (en caché en la PC después de la primera vez)."""
        path = self.cache / "full" / item["image"]
        if not path.exists():
            data = self.gallery.repo.read("signature/" + item["image"], self.cfg.values["branch"])
            if not data:
                return None
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        try:
            return Image.open(path).convert("RGB")
        except Exception:
            return None

    # ---------- acciones

    def _folder_for(self, title: str) -> Path:
        name = "".join(ch for ch in title if ch not in '<>:"/\\|?*').strip().rstrip(".") or sync.DEFAULT_COLLECTION
        return self.folder.root / name

    def _copy_in(self, paths: list[Path], col: dict | None = None):
        if self.folder is None:
            self.settings()
            return
        col = col or self._current()
        target = self._folder_for(col["title"] if col else sync.DEFAULT_COLLECTION)
        target.mkdir(parents=True, exist_ok=True)
        n = 0
        for p in paths:
            if p.suffix.lower() in sync.IMAGES and p.is_file():
                dest = target / p.name
                if dest.resolve() != p.resolve():
                    shutil.copy2(p, dest)
                n += 1
        self.log(f"Copié {n} imágenes a «{target.name}»: se publican en unos segundos." if n else "No había imágenes (PNG, JPG o WEBP).")

    def add_images(self):
        files = filedialog.askopenfilenames(title="Elegí imágenes", filetypes=[("Imágenes", "*.png *.jpg *.jpeg *.webp")])
        if files:
            self._copy_in([Path(f) for f in files])

    def _on_drop(self, event):
        paths = [Path(p) for p in self.root.tk.splitlist(event.data)]
        designs = [p for p in paths if p.suffix.lower() == ".aura"]
        if designs:  # un diseño del celular soltado sobre la ventana: se publica
            self.publish_phone_design(designs[0])
            return "copy"
        col = self._collection_at(event.x_root, event.y_root)
        self._copy_in(paths, col)
        return "copy"

    def open_folder(self):
        open_path(self.folder.root)

    def new_collection(self):
        title = simpledialog.askstring(APP, "Nombre de la colección nueva:", parent=self.root)
        if title and title.strip():
            folder = self._folder_for(title.strip())
            folder.mkdir(parents=True, exist_ok=True)
            self.log(f"Carpeta «{folder.name}» lista: guardá ahí las imágenes y se publican solas.")
            open_path(folder)

    def edit_collection(self):
        col = self._current()
        if not col:
            return
        title = simpledialog.askstring(APP, "Nombre de la colección:", initialvalue=col["title"], parent=self.root)
        if not title:
            return
        desc = simpledialog.askstring(APP, "Descripción (opcional):", initialvalue=col.get("description", ""), parent=self.root) or ""
        old = self._folder_for(col["title"])
        new = self._folder_for(title)
        if old.exists() and not new.exists() and old != new:
            old.rename(new)
            self.folder.state["done"] = {k.replace(old.name + "/", new.name + "/", 1) if k.startswith(old.name + "/") else k: v
                                         for k, v in self.folder.state["done"].items()}
            self.folder.save()
        self.run(lambda: (self.gallery.edit_collection(col["id"], title, desc), self.events.put(("catalog", None))), f"Guardando «{title}»…")

    def move_collection(self, delta: int):
        col = self._current()
        if col:
            self.run(lambda: (self.gallery.move_collection(col["id"], delta), self.events.put(("catalog", None))), "")

    def delete_collection(self):
        col = self._current()
        if col and messagebox.askyesno(APP, f"¿Borrar la colección «{col['title']}» y sus {len(col['items'])} fondos de Signature?\n"
                                            "Las imágenes de tu carpeta no se tocan."):
            self.run(lambda: (self.gallery.delete_collection(col["id"]), self.events.put(("catalog", None))), f"Borrando «{col['title']}»…")

    def view_selected(self):
        items = self._visible_works()
        if items:
            first = next((item for item in items if item["id"] in self.selected_works), items[0])
            self.preview(first)

    def publish_phone_design(self, path: Path | None = None):
        """Publica en Signature («Con reloj») un diseño hecho en la app y compartido como .aura."""
        if not self.gallery:
            self.settings()
            return
        if path is None:
            picked = filedialog.askopenfilename(title="Elegí el diseño del celular", filetypes=[("Diseño de Aura", "*.aura"), ("Todos", "*")])
            if not picked:
                return
            path = Path(picked)
        try:
            design = phone_design.read(path)
        except Exception as error:  # noqa: BLE001 — cualquier archivo raro avisa, nunca falla en silencio
            messagebox.showerror(APP, f"No se pudo abrir el diseño: {error}", parent=self.root)
            return
        popup = tk.Toplevel(self.root)
        popup.title("Publicar diseño en Signature")
        popup.transient(self.root)
        popup.grab_set()
        popup.columnconfigure(1, weight=1)
        popup.configure(bg=PALETTE["bg"])
        preview = (design.preview or design.photo).copy()  # la miniatura de la app ya trae el reloj
        preview.thumbnail((180, 390))
        image = ImageTk.PhotoImage(preview)
        art = ttk.Label(popup, image=image, padding=12)
        art.image = image
        art.grid(row=0, column=0, rowspan=7, sticky="n")
        title = tk.StringVar(value=design.title)
        # La colección se elige sola: si la foto ya estaba publicada, queda donde estaba; si es nueva, va a
        # «Diseños de autor». Solo se publica en «Con reloj» (la foto sola no se agrega a «Solo fondo»).
        found = phone_design.existing_work(self.gallery, design)
        home = next((c["title"] for c in self._collections() if found is not None and any(w["id"] == found["id"] for w in c["items"])), None)
        col_name = home or DESIGNS_COLLECTION
        ttk.Label(popup, text="Título").grid(row=0, column=1, sticky="sw", padx=12, pady=(12, 2))
        ttk.Entry(popup, textvariable=title, width=34).grid(row=1, column=1, sticky="ew", padx=12)
        where = (f"La foto ya estaba publicada en «{home}»: le agrego el reloj ahí." if home
                 else f"Va a la colección «{col_name}».")
        ttk.Label(popup, text=where, wraplength=300).grid(row=2, column=1, rowspan=2, sticky="w", padx=12, pady=(10, 4))
        note = "Se publica en «Con reloj» tal como lo armaste en la app."
        if design.dropped_fonts:
            note += " Las fuentes que importaste en el celular no viajan: va la fuente de Aura."
        ttk.Label(popup, text=note, wraplength=300, style="Muted.TLabel").grid(row=5, column=1, sticky="w", padx=12)
        def go():
            # Todo lo de la ventana se lee acá (Tk no se puede tocar desde el hilo que publica).
            name, col, photo_too = " ".join(title.get().split()), col_name, False
            if not name:
                messagebox.showinfo(APP, "Poné un título.", parent=popup)
                return
            popup.destroy()
            def done(work):
                if work.get("updatedExisting"):
                    self.log(f"La foto ya estaba publicada: le agregué el reloj a «{work['title']}» (Con reloj).")
                else:
                    self.log(f"Publicado en Signature: «{work['title']}» (Con reloj).")
                self.refresh_catalog()
            def execute():
                work = phone_design.publish(self.gallery, design, name, col, photo_too)
                self._save_design_preview(work["id"], design.preview)
                return work
            self.background_job("Publicando el diseño…", execute, done)
        buttons = ttk.Frame(popup, padding=12)
        buttons.grid(row=6, column=1, sticky="e")
        ttk.Button(buttons, text="Cancelar", command=popup.destroy).pack(side="right")
        ttk.Button(buttons, text="Publicar", style="Accent.TButton", command=go).pack(side="right", padx=6)

    def rename_work(self):
        if len(self.selected_works) != 1:
            messagebox.showinfo(APP, "Elegí un fondo para renombrar.")
            return
        work_id = next(iter(self.selected_works))
        found = self.gallery.find(work_id)
        title = simpledialog.askstring(APP, "Nombre del fondo:", initialvalue=found[1]["title"] if found else "", parent=self.root)
        if title:
            self.run(lambda: (self.gallery.rename_work(work_id, title), self.events.put(("catalog", None))), f"Renombrando a «{title}»…")

    def move_works(self):
        if not self.selected_works:
            messagebox.showinfo(APP, "Elegí uno o más fondos (Ctrl + clic para varios).")
            return
        names = ", ".join(c["title"] for c in self._collections())
        title = simpledialog.askstring(APP, f"¿A qué colección? (existentes: {names})", parent=self.root)
        if title and title.strip():
            self._queue_move(title.strip())

    def _queue_move(self, title, collection_id=None):
        ids = list(self.selected_works)
        if collection_id is None:
            match = next((col for col in self._collections() if col["title"].casefold() == title.casefold()), None)
            collection_id = match["id"] if match else None

        def job():
            self.gallery.move_works(ids, title, collection_id=collection_id)
            self.events.put(("catalog", None))

        self.selected_works.clear()
        self._paint_selection()
        self.run(job, f"Moviendo {len(ids)} fondos a «{title}»…")

    def delete_works(self):
        if not self.selected_works:
            messagebox.showinfo(APP, "Elegí uno o más fondos (Ctrl + clic para varios).")
            return
        ids = list(self.selected_works)
        if messagebox.askyesno(APP, f"¿Quitar {len(ids)} fondos de Signature?\n\n"
                               f"Sus imágenes pasan de tu carpeta a «{self._discards_name()}» para que las revises."):
            self.selected_works.clear()
            self.run(lambda: self._remove_works(ids), f"Quitando {len(ids)} fondos…")

    def find_orphans(self):
        """Busca en la carpeta las imágenes que ya no están en Signature (quitadas con versiones anteriores)."""
        if not self.folder or not self.gallery:
            return

        def job():
            items = [i for c in self.gallery.collections() for i in c["items"]]
            self.events.put(("orphans", self.folder.orphans(items)))
        self.run(job, "Buscando en tu carpeta las imágenes que ya no están en Signature…")

    def _confirm_orphans(self, paths):
        if not paths:
            messagebox.showinfo(APP, "Tu carpeta está en orden: todas sus imágenes publicadas siguen en Signature.")
            return
        sample = "\n".join("· " + str(p.relative_to(self.folder.root)) for p in paths[:12])
        more = f"\n… y {len(paths) - 12} más" if len(paths) > 12 else ""
        if messagebox.askyesno(APP, f"{len(paths)} imágenes de tu carpeta ya no están en Signature:\n\n{sample}{more}\n\n"
                               f"¿Pasarlas a «{self._discards_name()}»?"):
            def job():
                moved = self.folder.discard(paths)
                self.events.put(("log", f"{len(moved)} imágenes movidas a «{self._discards_name()}»."))
            self.run(job, "Moviendo a Descartadas…")

    def _discards_name(self) -> str:
        return self.folder.discards().name if self.folder else "Descartadas"

    def _remove_works(self, ids):
        """Quita las obras de Signature y mueve sus archivos a la carpeta de descartadas."""
        works = [(found[0]["title"], found[1]) for found in (self.gallery.find(i) for i in ids) if found]
        files = self.folder.find_files(works) if self.folder else {}
        self.gallery.delete_works(ids)
        moved = self.folder.discard(list(files.values())) if self.folder else []
        missing = len(ids) - len(moved)
        note = f"{len(moved)} imágenes movidas a «{self._discards_name()}»"
        if missing:
            note += f"; {missing} no estaban en tu carpeta"
        self.events.put(("log", note + "."))
        self.events.put(("catalog", None))

    # ---------- estadísticas

    def statistics(self):
        cols = self._collections()
        items = [(c, i) for c in cols for i in c["items"]]
        win = tk.Toplevel(self.root)
        win.title("Estadísticas · Aura Signature")
        win.configure(bg=PALETTE["bg"])
        win.transient(self.root)
        # Contenido con barra para subir y bajar (con muchas colecciones no entraba en la pantalla).
        footer = tk.Frame(win, bg=PALETTE["bg"], padx=22, pady=12)
        footer.pack(side="bottom", fill="x")
        ttk.Button(footer, text="Cerrar", command=win.destroy).pack(side="right")
        holder = tk.Frame(win, bg=PALETTE["bg"])
        holder.pack(fill="both", expand=True)
        canvas = tk.Canvas(holder, bg=PALETTE["bg"], highlightthickness=0)
        scroll = ttk.Scrollbar(holder, orient="vertical", command=canvas.yview)
        canvas.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        canvas.pack(side="left", fill="both", expand=True)
        frame = tk.Frame(canvas, bg=PALETTE["bg"], padx=22, pady=18)
        canvas.create_window((0, 0), window=frame, anchor="nw")
        self.stats_canvas = canvas

        def wheel(event):
            step = -1 if getattr(event, "num", 0) == 4 or getattr(event, "delta", 0) > 0 else 1
            canvas.yview_scroll(step * 3, "units")
            return "break"

        for seq in ("<MouseWheel>", "<Button-4>", "<Button-5>"):
            win.bind(seq, wheel)
        dated = sorted((i.get("added", ""), c["title"], i["title"]) for c, i in items if i.get("added"))
        today = time.strftime("%Y-%m-%d")
        week_ago = time.strftime("%Y-%m-%d", time.localtime(time.time() - 7 * 86400))
        this_week = sum(1 for d, _, _ in dated if d >= week_ago)

        def label(text, size=10, color=PALETTE["text"], bold=False, **grid):
            tk.Label(frame, text=text, bg=PALETTE["bg"], fg=color, anchor="w", justify="left",
                     font=(UI_FONT, size, "bold" if bold else "normal")).grid(sticky="w", **grid)

        label(f"{len(items)} obras en {len(cols)} colecciones", 18, bold=True, row=0, column=0, columnspan=3)
        label(f"Esta semana: {this_week} nuevas · hoy: {sum(1 for d, _, _ in dated if d == today)}", 10, PALETTE["muted"],
              row=1, column=0, columnspan=3, pady=(2, 14))

        label("Por colección", 12, bold=True, row=2, column=0, columnspan=3, pady=(0, 6))
        biggest = max((len(c["items"]) for c in cols), default=1) or 1
        row = 3
        for c in sorted(cols, key=lambda c: -len(c["items"])):
            label(c["title"][:28], row=row, column=0, padx=(0, 12))
            bar = tk.Canvas(frame, width=240, height=12, bg=PALETTE["panel"], highlightthickness=0)
            bar.create_rectangle(0, 0, int(240 * len(c["items"]) / biggest), 12, fill=PALETTE["accent"], width=0)
            bar.grid(row=row, column=1, sticky="w")
            label(str(len(c["items"])), row=row, column=2, padx=(10, 0))
            row += 1

        label("Últimas publicadas", 12, bold=True, row=row, column=0, columnspan=3, pady=(16, 6))
        row += 1
        if dated:
            for d, col, title in reversed(dated[-12:]):
                label(f"{d[8:10]}/{d[5:7]}   {title}  ·  {col}", 10, row=row, column=0, columnspan=3)
                row += 1
        else:
            label("Las obras que publiques desde ahora van a mostrar su fecha acá.", 10, PALETTE["muted"],
                  row=row, column=0, columnspan=3)
            row += 1
        undated = len(items) - len(dated)
        if dated and undated:
            label(f"{undated} obras publicadas antes de esta versión no tienen fecha registrada.", 9, PALETTE["muted"],
                  row=row, column=0, columnspan=3, pady=(10, 0))
        frame.update_idletasks()
        canvas.configure(scrollregion=(0, 0, frame.winfo_reqwidth(), frame.winfo_reqheight()))
        width = frame.winfo_reqwidth() + scroll.winfo_reqwidth()
        height = min(frame.winfo_reqheight(), int(self.root.winfo_screenheight() * 0.75))
        canvas.configure(width=frame.winfo_reqwidth(), height=height)
        win.geometry(f"{width}x{height + footer.winfo_reqheight()}")

    def settings(self):
        win = tk.Toplevel(self.root)
        win.title("Configuración")
        win.transient(self.root)
        frame = ttk.Frame(win, padding=18)
        frame.pack(fill="both", expand=True)
        ttk.Label(frame, text="Token de GitHub", font=("Segoe UI Semibold", 11)).grid(row=0, column=0, sticky="w")
        ttk.Label(frame, style="Muted.TLabel", wraplength=460, justify="left", text=(
            "Creá uno en GitHub › Settings › Developer settings › Fine-grained tokens: «Only select repositories» → Aura, "
            "y en Permissions › Contents: «Read and write». Se guarda en el administrador de credenciales de Windows.")
        ).grid(row=1, column=0, columnspan=2, sticky="w", pady=(2, 6))
        token = tk.StringVar(value=self.cfg.token() or "")
        ttk.Entry(frame, textvariable=token, show="•", width=56).grid(row=2, column=0, sticky="we")
        ttk.Button(frame, text="Crear token…", command=lambda: webbrowser.open(TOKEN_URL)).grid(row=2, column=1, padx=6)

        ttk.Label(frame, text="Repositorio y rama", font=("Segoe UI Semibold", 11)).grid(row=3, column=0, sticky="w", pady=(14, 2))
        repo = tk.StringVar(value=self.cfg.values["repo"])
        branch = tk.StringVar(value=self.cfg.values["branch"])
        rb = ttk.Frame(frame)
        rb.grid(row=4, column=0, columnspan=2, sticky="w")
        ttk.Entry(rb, textvariable=repo, width=36).pack(side="left")
        ttk.Entry(rb, textvariable=branch, width=12).pack(side="left", padx=6)

        ttk.Label(frame, text="Carpeta sincronizada", font=("Segoe UI Semibold", 11)).grid(row=5, column=0, sticky="w", pady=(14, 2))
        folder = tk.StringVar(value=self.cfg.values["folder"])
        ttk.Entry(frame, textvariable=folder, width=56).grid(row=6, column=0, sticky="we")
        ttk.Button(frame, text="Elegir…", command=lambda: folder.set(filedialog.askdirectory() or folder.get())).grid(row=6, column=1, padx=6)

        auto = tk.BooleanVar(value=self.cfg.values.get("autostart", False))
        if IS_WINDOWS:
            ttk.Checkbutton(frame, text="Abrir con Windows (minimizada) para que la carpeta se sincronice siempre",
                            variable=auto).grid(row=7, column=0, columnspan=2, sticky="w", pady=(14, 0))
        if IS_WINDOWS:
            def shortcut():
                try:
                    link = create_desktop_shortcut()
                    result.configure(text=f"Listo: «{link.name}» en el escritorio.")
                except Exception as e:  # noqa: BLE001
                    result.configure(text=f"No se pudo crear: {e}")
            ttk.Button(frame, text="Crear acceso directo en el escritorio", command=shortcut).grid(row=10, column=0, sticky="w", pady=(12, 0))
        result = ttk.Label(frame, text="", style="Muted.TLabel", wraplength=460)
        result.grid(row=8, column=0, columnspan=2, sticky="w", pady=(10, 0))

        def save():
            t = token.get().strip()
            if not t:
                result.configure(text="Pegá el token.")
                return
            try:
                name = sync.GitHubRepo(t, repo.get().strip(), branch.get().strip()).check()
            except sync.GitHubError as e:
                result.configure(text=f"No funcionó: {e}")
                return
            self.cfg.set_token(t)
            self.cfg.values.update(repo=repo.get().strip(), branch=branch.get().strip(), folder=folder.get().strip(), autostart=auto.get())
            self.cfg.save()
            try:
                set_autostart(auto.get())
            except Exception as e:  # noqa: BLE001
                self.log(f"⚠ No se pudo configurar el inicio con Windows: {e}")
            self.log(f"Conectado a {name}.")
            win.destroy()
            self._connect()

        buttons = ttk.Frame(frame)
        buttons.grid(row=9, column=0, columnspan=2, sticky="e", pady=(16, 0))
        ttk.Button(buttons, text="Cancelar", command=win.destroy).pack(side="right", padx=4)
        ttk.Button(buttons, text="Guardar y conectar", style="Accent.TButton", command=save).pack(side="right", padx=4)


class Viewer:
    """Visor grande, con los atajos de Mirador: ← → pasar, rueda para el zoom, arrastrar para moverse,
    0 ajustar, 1 al 100 %, F11 o doble clic pantalla completa. Además, para decidir rápido:
    Supr borrar de Signature, F2 renombrar, M mover a otra colección."""

    BG = "#111114"
    BAR = "#212125"
    TEXT = "#F7F0E5"
    SOFT = "#C2BAB0"
    AMBER = "#FFAD32"

    def __init__(self, app: "ManagerApp", items: list[dict], index: int):
        self.app, self.items, self.index = app, items, index
        self.zoom = None  # None = ajustar a la ventana
        self.offset = [0.0, 0.0]
        self.is_fullscreen = False
        self.images: dict[str, Image.Image] = {}
        self.photo = None
        self.win = w = tk.Toplevel(app.root)
        w.title("Visor · Aura Signature")
        w.configure(bg=self.BG)
        sh = app.root.winfo_screenheight()
        w.geometry(f"{max(820, int(sh * 0.62))}x{int(sh * 0.9)}")
        w.minsize(720, 520)
        self.canvas = tk.Canvas(w, bg=self.BG, highlightthickness=0)
        self.canvas.pack(fill="both", expand=True)
        bar = self.bar = tk.Frame(w, bg=self.BAR, padx=14, pady=10)
        bar.pack(fill="x")
        self.title = tk.Label(bar, text="", bg=self.BAR, fg=self.TEXT, font=(UI_FONT, 13, "bold"), anchor="w")
        self.title.pack(fill="x")
        self.info = tk.Label(bar, text="", bg=self.BAR, fg=self.SOFT, font=(UI_FONT, 9), anchor="w", justify="left", wraplength=780)
        self.info.pack(fill="x")
        row = tk.Frame(bar, bg=self.BAR)
        row.pack(fill="x", pady=(8, 0))
        for text, cmd in (("←", lambda: self.go(-1)), ("→", lambda: self.go(1)), ("Renombrar (F2)", self.rename),
                          ("Mover (M)", self.move), ("−", lambda: self.zoom_by(0.8)),
                          ("Ajustar", lambda: self.set_zoom(None)), ("+", lambda: self.zoom_by(1.25)),
                          ("Pantalla completa (F11)", self.fullscreen)):
            ttk.Button(row, text=text, command=cmd).pack(side="left", padx=(0, 6))
        ttk.Button(row, text="Borrar (Supr)", command=self.delete).pack(side="right")

        w.bind("<Right>", lambda e: self.go(1))
        w.bind("<space>", lambda e: self.go(1))
        w.bind("<Next>", lambda e: self.go(1))
        w.bind("<Left>", lambda e: self.go(-1))
        w.bind("<BackSpace>", lambda e: self.go(-1))
        w.bind("<Prior>", lambda e: self.go(-1))
        w.bind("<Home>", lambda e: self.go(-len(self.items)))
        w.bind("<End>", lambda e: self.go(len(self.items)))
        w.bind("<Delete>", lambda e: self.delete())
        w.bind("<F2>", lambda e: self.rename())
        w.bind("<m>", lambda e: self.move())
        w.bind("<F11>", lambda e: self.fullscreen())
        w.bind("<Escape>", lambda e: self.fullscreen(False) if self.is_fullscreen else w.destroy())
        w.bind("<Key-0>", lambda e: self.set_zoom(None))
        w.bind("<Key-1>", lambda e: self.set_zoom(1.0))
        w.bind("<plus>", lambda e: self.zoom_by(1.25))
        w.bind("<minus>", lambda e: self.zoom_by(0.8))
        self.canvas.bind("<Configure>", lambda e: self.draw())
        self.canvas.bind("<Double-Button-1>", lambda e: self.fullscreen())
        self.canvas.bind("<MouseWheel>", lambda e: self.zoom_by(1.2 if e.delta > 0 else 1 / 1.2, (e.x, e.y)))
        self.canvas.bind("<Button-4>", lambda e: self.zoom_by(1.2, (e.x, e.y)))
        self.canvas.bind("<Button-5>", lambda e: self.zoom_by(1 / 1.2, (e.x, e.y)))
        self.canvas.bind("<ButtonPress-1>", self._drag_start)
        self.canvas.bind("<B1-Motion>", self._drag)
        w.focus_force()
        self.show()

    # ---------- carga

    def current(self) -> dict | None:
        return self.items[self.index] if 0 <= self.index < len(self.items) else None

    def _load(self, item: dict):
        def job():
            im = self.app.full_image(item)
            if im is not None:
                self.images[item["id"]] = im
                try:
                    self.win.after(0, self.draw)
                except tk.TclError:
                    pass
        threading.Thread(target=job, daemon=True).start()

    def show(self):
        item = self.current()
        if item is None:
            self.win.destroy()
            return
        self.zoom = None
        self.offset = [0.0, 0.0]
        col = self.app._current()
        self.title.configure(text=item["title"])
        self.info.configure(text=f"{self.index + 1} de {len(self.items)}" + (f" · {col['title']}" if col else "") +
                            "   ·   ← → pasar · rueda zoom · Supr borrar · F2 renombrar · M mover")
        for k in (self.index, self.index + 1, self.index - 1):  # la actual y las vecinas, por adelantado
            if 0 <= k < len(self.items) and self.items[k]["id"] not in self.images:
                self._load(self.items[k])
        # Fuera de la vista no se guardan más de 5 imágenes grandes.
        keep = {self.items[k]["id"] for k in range(max(0, self.index - 2), min(len(self.items), self.index + 3))}
        for key in list(self.images):
            if key not in keep:
                self.images.pop(key)
        self.draw()

    def draw(self):
        c = self.canvas
        c.delete("all")
        item = self.current()
        cw, ch = max(1, c.winfo_width()), max(1, c.winfo_height())
        im = self.images.get(item["id"]) if item else None
        if im is None:
            thumb = self.app.cache / item["thumb"] if item else None
            if thumb is not None and thumb.exists():
                im = Image.open(thumb).convert("RGB")  # mientras baja la grande
            else:
                c.create_text(cw / 2, ch / 2, text="Cargando…", fill=self.SOFT, font=(UI_FONT, 12))
                return
        fit = min(cw / im.width, ch / im.height)
        scale = fit if self.zoom is None else self.zoom
        w, h = max(1, int(im.width * scale)), max(1, int(im.height * scale))
        left = (cw - w) / 2 + self.offset[0]
        top = (ch - h) / 2 + self.offset[1]
        x0, y0 = max(0, int(left)), max(0, int(top))
        x1, y1 = min(cw, int(left + w)), min(ch, int(top + h))
        if x1 > x0 and y1 > y0:
            box = (max(0, (x0 - left) * im.width / w), max(0, (y0 - top) * im.height / h),
                   min(im.width, (x1 - left) * im.width / w), min(im.height, (y1 - top) * im.height / h))
            shown = im.resize((x1 - x0, y1 - y0), Image.LANCZOS if scale < 1 else Image.BILINEAR, box=box)
            self.photo = ImageTk.PhotoImage(shown)
            c.create_image(x0, y0, image=self.photo, anchor="nw")
        if self.zoom is not None:
            c.create_text(12, 12, anchor="nw", text=f"{int(scale * 100)} %", fill=self.AMBER, font=(UI_FONT, 10))

    # ---------- navegación y zoom

    def go(self, delta: int):
        if not self.items:
            return
        self.index = max(0, min(len(self.items) - 1, self.index + delta))
        self.show()

    def set_zoom(self, z):
        self.zoom = z
        self.offset = [0.0, 0.0]
        self.draw()

    def zoom_by(self, k: float, point=None):
        item = self.current()
        im = self.images.get(item["id"]) if item else None
        if im is None:
            return
        fit = min(self.canvas.winfo_width() / im.width, self.canvas.winfo_height() / im.height)
        old_zoom = self.zoom or fit
        self.zoom = max(fit, min(4.0, old_zoom * k))
        if point is not None and old_zoom > 0:
            ratio = self.zoom / old_zoom
            for axis, dimension in enumerate((self.canvas.winfo_width(), self.canvas.winfo_height())):
                position = point[axis] - dimension / 2
                self.offset[axis] = position + (self.offset[axis] - position) * ratio
        if abs(self.zoom - fit) < 1e-3:
            self.zoom, self.offset = None, [0.0, 0.0]
        self.draw()

    def _drag_start(self, e):
        self._last = (e.x, e.y)

    def _drag(self, e):
        if self.zoom is None:
            return
        item = self.current()
        im = self.images.get(item["id"]) if item else None
        if im is None:
            return
        for axis, new, length, viewport in (
            (0, e.x, im.width, self.canvas.winfo_width()),
            (1, e.y, im.height, self.canvas.winfo_height()),
        ):
            limit = max(0.0, (length * self.zoom - viewport) / 2)
            self.offset[axis] = max(-limit, min(limit, self.offset[axis] + new - self._last[axis]))
        self._last = (e.x, e.y)
        self.draw()

    def fullscreen(self, on: bool | None = None):
        self.is_fullscreen = not self.is_fullscreen if on is None else on
        self.win.attributes("-fullscreen", self.is_fullscreen)
        if self.is_fullscreen:
            self.bar.pack_forget()
        else:
            self.bar.pack(fill="x")

    # ---------- decidir

    def delete(self):
        item = self.current()
        if item is None:
            return
        app = self.app
        if not messagebox.askyesno(APP, f"¿Quitar «{item['title']}» de Signature?\nSu imagen pasa a «{app._discards_name()}».", parent=self.win):
            return
        app.run(lambda: app._remove_works([item["id"]]), f"Quitando «{item['title']}»…")
        self.items.pop(self.index)
        self.images.pop(item["id"], None)
        if not self.items:
            self.win.destroy()
            return
        self.index = min(self.index, len(self.items) - 1)
        self.show()

    def rename(self):
        item = self.current()
        if item is None:
            return
        title = simpledialog.askstring(APP, "Nombre del fondo:", initialvalue=item["title"], parent=self.win)
        if title and title.strip():
            item["title"] = " ".join(title.split())
            app = self.app
            app.run(lambda: (app.gallery.rename_work(item["id"], item["title"]), app.events.put(("catalog", None))), f"Renombrando a «{item['title']}»…")
            self.show()

    def move(self):
        item = self.current()
        if item is None:
            return
        names = ", ".join(c["title"] for c in self.app._collections())
        title = simpledialog.askstring(APP, f"¿A qué colección? (existentes: {names})", parent=self.win)
        if title and title.strip():
            app = self.app
            app.run(lambda: (app.gallery.move_work(item["id"], title.strip()), app.events.put(("catalog", None))), f"Moviendo a «{title.strip()}»…")
            self.items.pop(self.index)
            if not self.items:
                self.win.destroy()
                return
            self.index = min(self.index, len(self.items) - 1)
            self.show()


class Tray:
    """Ícono junto al reloj de Windows: abrir, sincronizar ahora o salir. Los clics llegan a la ventana
    por la cola de eventos (Tk solo se toca desde su propio hilo)."""

    def __init__(self, app: "ManagerApp"):
        self.app = app
        image = self._image()

        def send(value):
            return lambda *_: app.events.put(("tray", value))

        menu = pystray.Menu(
            pystray.MenuItem("Abrir Aura Signature", send("open"), default=True),
            pystray.MenuItem("Sincronizar ahora", send("sync")),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Salir", send("quit")),
        )
        self.icon = pystray.Icon("AuraSignature", image, "Aura Signature", menu)
        try:
            self.icon.run_detached()
        except Exception:
            self.icon = None

    @staticmethod
    def _image() -> Image.Image:
        base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
        for name in ("aura_signature.ico", "tools/aura_signature.ico"):
            try:
                return Image.open(base / name).convert("RGBA").resize((64, 64))
            except Exception:
                continue
        im = Image.new("RGBA", (64, 64), PALETTE["bg"])
        from PIL import ImageDraw
        ImageDraw.Draw(im).ellipse((10, 10, 54, 54), outline=PALETTE["accent"], width=6)
        return im

    def notify(self, text: str):
        try:
            if self.icon is not None:
                self.icon.notify(text, APP)
        except Exception:
            pass

    def stop(self):
        try:
            if self.icon is not None:
                self.icon.stop()
        except Exception:
            pass


def dark_title_bar(window) -> None:
    """Barra de título de Windows en grafito (Windows 11: color exacto; Windows 10: modo oscuro)."""
    if not IS_WINDOWS:
        return
    try:
        import ctypes
        window.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(window.winfo_id()) or window.winfo_id()
        dwm = ctypes.windll.dwmapi

        def attr(code: int, value: int) -> int:
            v = ctypes.c_int(value)
            return dwm.DwmSetWindowAttribute(hwnd, code, ctypes.byref(v), ctypes.sizeof(v))

        if attr(20, 1) != 0:  # DWMWA_USE_IMMERSIVE_DARK_MODE (Windows 10 anteriores usan el 19)
            attr(19, 1)

        def colorref(hex_color: str) -> int:
            r, g, b = int(hex_color[1:3], 16), int(hex_color[3:5], 16), int(hex_color[5:7], 16)
            return (b << 16) | (g << 8) | r

        attr(35, colorref(PALETTE["bg"]))    # DWMWA_CAPTION_COLOR (Windows 11)
        attr(36, colorref(PALETTE["text"]))  # DWMWA_TEXT_COLOR
        attr(34, colorref(PALETTE["bg"]))    # DWMWA_BORDER_COLOR
    except Exception:
        pass


# ---------- una sola ventana

def _single_port() -> int:
    """Puerto local fijo con el que se reconoce un gestor ya abierto (el canal de prueba usa otro)."""
    if os.environ.get("AURA_SINGLE_PORT"):
        return int(os.environ["AURA_SINGLE_PORT"])
    try:
        return 47614 if updater.is_test_channel() else 47613
    except Exception:
        return 47613


def claim_single_instance(show: bool = True):
    """Devuelve el socket que identifica a este gestor, o None si ya había uno abierto.

    Si ya había uno, le pide que muestre su ventana (salvo al arrancar con Windows, `show=False`).
    Si el puerto lo usa otro programa, devuelve «libre» (un socket falso) para no impedir el arranque.
    """
    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
        server.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
    else:  # Linux/macOS: sin esto, al reabrir enseguida el puerto sigue «ocupado» por conexiones viejas
        server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        server.bind(("127.0.0.1", _single_port()))
        server.listen(4)
        return server
    except OSError:
        server.close()
    try:
        with socket.create_connection(("127.0.0.1", _single_port()), timeout=2) as other:
            other.settimeout(2)
            other.sendall(b"AURA-SIGNATURE mostrar\n" if show else b"AURA-SIGNATURE nada\n")
            if other.recv(16).startswith(b"ok"):
                return None
    except OSError:
        pass
    return False  # el puerto es de otro programa: se abre igual


def listen_single_instance(server, on_show) -> None:
    """Atiende a los gestores que se abren después: les responde «ok» y llama on_show (desde otro hilo)."""
    def loop():
        while True:
            try:
                conn, _ = server.accept()
            except OSError:
                return
            try:
                conn.settimeout(2)
                msg = conn.recv(64)
                if msg.startswith(b"AURA-SIGNATURE"):
                    conn.sendall(b"ok")
                    if b"mostrar" in msg:
                        on_show()
            except OSError:
                pass
            finally:
                conn.close()
    threading.Thread(target=loop, daemon=True).start()


def main():
    # Primera vez desde Descargas (o cualquier otra carpeta): se copia a su carpeta fija y abre esa copia.
    try:
        if updater.install_self():
            return
    except Exception:
        pass  # si no se puede instalar, sigue funcionando desde donde está
    if IS_WINDOWS:
        try:
            import ctypes
            ctypes.windll.shcore.SetProcessDpiAwareness(1)  # nítida en pantallas con escala (antes de crear la ventana)
        except Exception:
            pass
    # Si ya está abierto (por ejemplo en la bandeja), se trae esa ventana al frente en vez de abrir otra.
    instance = claim_single_instance(show="--minimized" not in sys.argv)
    if instance is None:
        return
    root = TkinterDnD.Tk() if TkinterDnD is not None else tk.Tk()
    # Se arma oculta y con la barra de título en grafito antes de mostrarse (antes se veía blanca un momento).
    root.withdraw()
    root.configure(bg=PALETTE["bg"])
    dark_title_bar(root)
    # Todas las ventanas (la principal, el visor, Configuración y los diálogos) con la barra en grafito.
    root.bind_class("Toplevel", "<Map>", lambda e: dark_title_bar(e.widget) if e.widget.winfo_class() == "Toplevel" else None, add="+")
    app = ManagerApp(root, start_minimized="--minimized" in sys.argv)
    if instance:
        listen_single_instance(instance, lambda: app.events.put(("tray", "open")))
    root.mainloop()
    # Al salir se termina el proceso entero: si quedaba vivo un hilo (bandeja, descarga), el programa no se
    # podía reemplazar al actualizar y un clic en el ícono «encontraba» una ventana que ya no existía.
    if instance:
        instance.close()
    os._exit(0)


if __name__ == "__main__":
    main()
