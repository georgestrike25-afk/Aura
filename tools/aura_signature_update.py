"""Instalación y actualización automática del gestor de Aura Signature (Windows).

- Instalación: el .exe se copia a «%LOCALAPPDATA%\\Programs\\Aura Signature\\AuraSignature.exe» y desde ahí
  corre siempre (acceso directo, inicio con Windows). La copia descargada se borra sola.
- Actualización: compara la compilación propia (archivo «AuraSignature.version» embebido) con la publicada en la
  versión «aura-signature-pc» de GitHub; si hay una nueva, la baja y la reemplaza al reiniciar.
"""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

STABLE_RELEASE = "aura-signature-pc"
TEST_RELEASE = "aura-signature-studio-windows-test"
EXE_NAME = "AuraSignature.exe"
IS_WINDOWS = sys.platform == "win32"
FROZEN = bool(getattr(sys, "frozen", False))
NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)
DETACHED = getattr(subprocess, "DETACHED_PROCESS", 0)


def install_dir() -> Path:
    base = os.environ.get("LOCALAPPDATA") or str(Path.home() / "AppData" / "Local")
    return Path(base) / "Programs" / install_name()


def is_test_channel() -> bool:
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    try:
        return (base / "AuraSignature.channel").read_text(encoding="utf-8").strip() == TEST_RELEASE
    except OSError:
        return False


def install_name() -> str:
    return "Aura Signature Prueba" if is_test_channel() else "Aura Signature"


def release_url() -> str:
    tag = TEST_RELEASE if is_test_channel() else STABLE_RELEASE
    return f"https://github.com/georgestrike25-afk/Aura/releases/download/{tag}/"


def installed_exe() -> Path:
    return install_dir() / EXE_NAME


def current_exe() -> Path:
    return Path(sys.executable).resolve()


def build_id() -> str:
    """Identificador de esta compilación (commit). «dev» si se ejecuta desde el código."""
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    try:
        return (base / "AuraSignature.version").read_text(encoding="utf-8").strip() or "dev"
    except OSError:
        return "dev"


APP_ZIP = "AuraSignature-app.zip"


def is_folder_build() -> bool:
    """True en la versión «carpeta» (arranca enseguida: no descomprime nada al abrir). La de un solo .exe se
    descomprime entera en una carpeta temporal cada vez que se abre (lo que hacía lento el arranque)."""
    meipass = getattr(sys, "_MEIPASS", None)
    return FROZEN and meipass is not None and Path(meipass).resolve().parent == current_exe().parent


def _app_zip(progress=lambda done, total: None) -> Path | None:
    """La versión carpeta: junto a este .exe (si vino con él) o bajada de GitHub. None si no se consigue."""
    local = current_exe().parent / APP_ZIP
    if local.is_file():
        return local
    target = install_dir() / APP_ZIP
    target.parent.mkdir(parents=True, exist_ok=True)
    try:
        return _download(release_url() + APP_ZIP, target, progress, minimum=5_000_000)
    except Exception:
        return None


def _download(url: str, target: Path, progress, minimum: int) -> Path:
    req = urllib.request.Request(url + "?t=" + str(int(time.time())), headers={"User-Agent": "AuraSignatureManager"})
    tmp = target.with_suffix(".part")
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as out:
        total = int(r.headers.get("Content-Length") or 0)
        done = 0
        while True:
            chunk = r.read(256 * 1024)
            if not chunk:
                break
            out.write(chunk)
            done += len(chunk)
            progress(done, total)
    if tmp.stat().st_size < minimum:
        tmp.unlink(missing_ok=True)
        raise IOError("La descarga quedó incompleta")
    os.replace(tmp, target)
    return target


def _stage(zip_path: Path) -> Path:
    """Descomprime la versión carpeta al lado de la instalada (se cambia cuando el gestor se cierra)."""
    import zipfile
    staging = install_dir() / ".nueva"
    shutil.rmtree(staging, ignore_errors=True)
    with zipfile.ZipFile(zip_path) as z:
        for name in z.namelist():
            if name.startswith(("/", "\\")) or ".." in Path(name).parts:
                raise IOError("Archivo de actualización inválido")
        z.extractall(staging)
    if not (staging / EXE_NAME).is_file():
        raise IOError("La actualización no trae el programa")
    return staging


def _close_stuck(target: Path) -> str:
    """A los 5 s, si otra copia abierta (colgada o en la bandeja) sigue trabando el programa, se cierra."""
    ps = (f"Get-Process -Name '{Path(EXE_NAME).stem}' -ErrorAction SilentlyContinue | "
          f"Where-Object {{ $_.Path -eq '{target}' }} | Stop-Process -Force")
    return f'if %n% equ 5 powershell -NoProfile -WindowStyle Hidden -Command "{ps}" >nul 2>&1\r\n'


def _swap_script(staging: Path, after_args: str = "") -> None:
    """Espera a que se cierre el gestor, pone la versión nueva en la carpeta fija y la abre."""
    target = installed_exe()
    folder = install_dir()
    name = "aura_signature_test_swap.cmd" if is_test_channel() else "aura_signature_swap.cmd"
    script = Path(tempfile.gettempdir()) / name
    script.write_text(
        "@echo off\r\n"
        "set n=0\r\n"
        ":wait\r\n"
        "ping -n 2 127.0.0.1 >nul\r\n"
        f'move /y "{staging / EXE_NAME}" "{target}" >nul 2>&1 && goto files\r\n'
        "set /a n+=1\r\n"
        + _close_stuck(target) +
        "if %n% lss 60 goto wait\r\n"
        "goto open\r\n"
        ":files\r\n"
        f'if exist "{folder / "_internal"}" rmdir /s /q "{folder / "_internal"}"\r\n'
        f'move /y "{staging / "_internal"}" "{folder / "_internal"}" >nul\r\n'
        f'rmdir /s /q "{staging}"\r\n'
        f'del /q "{folder / APP_ZIP}" >nul 2>&1\r\n'
        ":open\r\n"
        f'start "" "{target}" {after_args}\r\n'
        'del "%~f0"\r\n',
        encoding="mbcs" if IS_WINDOWS else "utf-8",
    )
    _launch(["cmd", "/c", str(script)])


def is_installed() -> bool:
    try:
        return current_exe() == installed_exe().resolve()
    except OSError:
        return False


def clean_env(env: dict[str, str] | None = None) -> dict[str, str]:
    """Entorno para abrir otra copia del .exe. Sin esto, la copia nueva hereda las rutas de la carpeta temporal
    de esta (_MEIxxxx), que se borra al cerrarse, y falla con «Failed to load Python DLL … python312.dll»."""
    env = dict(os.environ if env is None else env)
    for key in list(env):
        if key.startswith("_PYI_") or key in ("_MEIPASS2", "TCL_LIBRARY", "TK_LIBRARY", "TCLLIBPATH"):
            del env[key]
    env["PYINSTALLER_RESET_ENVIRONMENT"] = "1"  # PyInstaller ≥ 6.9: la copia nueva arranca de cero
    return env


def _launch(args: list[str]) -> None:
    # Los scripts .cmd van con consola oculta (CREATE_NO_WINDOW): con DETACHED_PROCESS cada comando de consola
    # que corrían (la espera de 1 s) abría su propia ventana negra, una y otra vez.
    script = bool(args) and args[0].lower() == "cmd"
    flags = (NO_WINDOW if script else DETACHED | NO_WINDOW) if IS_WINDOWS else 0
    subprocess.Popen(args, close_fds=True, env=clean_env(), creationflags=flags)


def install_self() -> bool:
    """Si este .exe no está en su carpeta fija, se copia ahí, abre la copia instalada y devuelve True
    (quien llama tiene que cerrarse). La copia instalada borra después el archivo descargado."""
    if not (IS_WINDOWS and FROZEN) or (is_installed() and is_folder_build()):
        return False
    # Primero la versión carpeta (arranca rápido). El .exe de un solo archivo queda como instalador y como
    # actualización de las versiones viejas: al abrirse, se pasa solo a la carpeta.
    zip_path = _app_zip()
    if zip_path is not None:
        try:
            staging = _stage(zip_path)
            after = "" if is_installed() else f'--instalado-desde "{current_exe()}"'
            _swap_script(staging, after)
            return True
        except Exception:
            pass
    if is_installed():
        return False  # sin la versión carpeta, sigue como está
    target = installed_exe()
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(".new")
    data = current_exe().read_bytes()
    tmp.write_bytes(data)
    for _ in range(20):  # si una copia instalada vieja sigue abierta, esperar a que se cierre
        try:
            os.replace(tmp, target)
            break
        except PermissionError:
            time.sleep(0.5)
    else:
        return False
    _launch([str(target), "--instalado-desde", str(current_exe())])
    return True


def remove_old_copy(argv: list[str]) -> Path | None:
    """Llamado por la copia instalada: borra el .exe desde el que se instaló (cuando ya se cerró)."""
    if "--instalado-desde" not in argv:
        return None
    i = argv.index("--instalado-desde")
    if i + 1 >= len(argv):
        return None
    old = Path(argv[i + 1])
    if old.resolve() == current_exe():
        return None
    for _ in range(20):
        try:
            old.unlink()
            return old
        except FileNotFoundError:
            return old
        except PermissionError:
            time.sleep(0.5)
    return None


def latest_build(timeout: float = 15) -> str | None:
    """Compilación publicada en GitHub, o None si no hay conexión."""
    req = urllib.request.Request(release_url() + "AuraSignature.version?t=" + str(int(time.time())), headers={"User-Agent": "AuraSignatureManager"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.read(200).decode("utf-8", errors="replace").strip() or None
    except Exception:
        return None


def update_available() -> str | None:
    """La compilación nueva, si la publicada es distinta de la propia (y esta es un .exe instalado)."""
    mine = build_id()
    if mine == "dev":
        return None
    latest = latest_build()
    return latest if latest and latest != mine else None


def download_update(progress=lambda done, total: None) -> Path:
    """Baja la versión nueva: la carpeta comprimida si esta ya es la versión carpeta; si no, el .exe."""
    if is_folder_build():
        target = install_dir() / APP_ZIP
        return _download(release_url() + APP_ZIP, target, progress, minimum=5_000_000)
    target = install_dir() / "AuraSignature.update.exe"
    req = urllib.request.Request(release_url() + EXE_NAME + "?t=" + str(int(time.time())), headers={"User-Agent": "AuraSignatureManager"})
    tmp = target.with_suffix(".part")
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as out:
        total = int(r.headers.get("Content-Length") or 0)
        done = 0
        while True:
            chunk = r.read(256 * 1024)
            if not chunk:
                break
            out.write(chunk)
            done += len(chunk)
            progress(done, total)
    if tmp.stat().st_size < 1_000_000:
        tmp.unlink(missing_ok=True)
        raise IOError("La descarga quedó incompleta")
    os.replace(tmp, target)
    return target


def apply_update_and_restart(new_exe: Path) -> None:
    """Deja un script que espera a que se cierre el gestor, reemplaza el programa y lo vuelve a abrir.
    Quien llama tiene que cerrarse enseguida."""
    if new_exe.suffix == ".zip":
        _swap_script(_stage(new_exe))
        return
    target = installed_exe()
    name = "aura_signature_test_update.cmd" if is_test_channel() else "aura_signature_update.cmd"
    script = Path(tempfile.gettempdir()) / name
    script.write_text(
        "@echo off\r\n"
        "set n=0\r\n"
        ":wait\r\n"
        "ping -n 2 127.0.0.1 >nul\r\n"
        f'move /y "{new_exe}" "{target}" >nul 2>&1 && goto done\r\n'
        "set /a n+=1\r\n"
        + _close_stuck(target) +
        "if %n% lss 60 goto wait\r\n"
        ":done\r\n"
        f'start "" "{target}"\r\n'
        'del "%~f0"\r\n',
        encoding="mbcs" if IS_WINDOWS else "utf-8",
    )
    _launch(["cmd", "/c", str(script)])
