#!/data/data/com.termux/files/usr/bin/python3
"""Launcher de .eter OS en sailfish. Solo biblioteca estándar de Python."""
import http.client
import http.server
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import socket
import subprocess
import threading
import time
import urllib.parse

PORT = 8090
BASE = Path(__file__).resolve().parent
ASSETS = BASE / "assets"
WALLPAPER = BASE / "wallpaper.jpg"
ORIGINAL = BASE / "original.jpg"
SELECTION = BASE / "selection.json"
WALLS = {"original": "Sailfish", "marea": "Marea", "neon": "Neón",
         "ocaso": "Ocaso", "aura": "Aura", "ruinas": "Ruinas"}
ANDROID_PATH = "/system/bin:/system/xbin:/sbin:/vendor/bin"
TERMUX = "/data/data/com.termux/files"
POWER = Path("/sys/class/power_supply/battery")


def run_root(cmd, timeout=5, *, check=False):
    env = os.environ.copy()
    env.pop("LD_LIBRARY_PATH", None)
    env.pop("LD_PRELOAD", None)
    env["PATH"] = ANDROID_PATH
    shell = "/system/bin/sh" if os.geteuid() == 0 else "/sbin/su"
    try:
        out = subprocess.check_output([shell, "-c", cmd], stderr=subprocess.STDOUT,
                                      timeout=timeout, env=env)
        return out.decode("utf-8", "replace").strip()
    except (OSError, subprocess.SubprocessError):
        if check:
            raise
        return ""


def _read_txt(path, default=""):
    try:
        return Path(path).read_text().strip()
    except OSError:
        return default


def cached(seconds):
    """Un solo lector incluso si el kiosco y la LAN consultan a la vez."""
    def wrap(fn):
        lock = threading.Lock()
        stamp, value = float("-inf"), None

        def get(force=False):
            nonlocal stamp, value
            with lock:
                if force or time.monotonic() - stamp >= seconds:
                    value = fn()
                    stamp = time.monotonic()
                return value
        return get
    return wrap


@cached(45)
def system_info():
    raw = run_root(
        "settings get system screen_brightness; echo '|'; "
        "settings get global wifi_on; echo '|'; "
        "settings get global bluetooth_on; echo '|'; "
        "df -h /data | awk 'NR==2 {print $4 \" libres de \" $2}'; echo '|'; "
        "ip -4 addr show wlan0 2>/dev/null | awk '/inet / {print $2}' | cut -d/ -f1"
    )
    brightness, wifi, bt, storage, ip = (raw + "||||").split("|")[:5]
    return dict(brightness=int(brightness) if brightness.strip().isdigit() else None,
                wifi=wifi.strip() == "1", bluetooth=bt.strip() == "1",
                storage=storage.strip() or "—", ip=ip.strip() or "Sin Wi-Fi")


@cached(35)
def sound_info():
    raw = run_root("dumpsys audio | grep -A6 '^- STREAM_MUSIC:'")
    volume = re.search(r"streamVolume:\s*(\d+)", raw)
    maximum = re.search(r"Max:\s*(\d+)", raw)
    return dict(volume=int(volume[1]) if volume else None,
                maximum=int(maximum[1]) if maximum else 15)


@cached(30)
def services():
    status = {}
    for key, port in (("swarm", 7700), ("cameras", 1984), ("ssh", 2222)):
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=.35):
                status[key] = True
        except OSError:
            status[key] = False
    return status


@cached(30)
def swarm_summary():
    # Misma proyección que Squad.js. No reenviar mensajes ni configuración.
    conn = http.client.HTTPConnection("127.0.0.1", 7700, timeout=1.5)
    try:
        conn.request("GET", "/api/state")
        response = conn.getresponse()
        if response.status != 200:
            return {}
        data = json.loads(response.read(2**21))
        agents = [a for a in data.get("slots", []) + data.get("external_units", []) if a]
        online = sum(((a.get("runtime") or {}).get("auth") or {}).get(
            "logged_in", a.get("logged_in")) is True for a in agents)
        flow = data.get("orchestration") or {}
        pending = len(data.get("pending_approvals") or []) or int(flow.get("state") == "WAITING_APPROVAL")
        return dict(total=len(agents), online=online, pending=pending, busy=bool(flow.get("busy")))
    except (OSError, http.client.HTTPException, ValueError, TypeError, AttributeError):
        return {}
    finally:
        conn.close()


def get_status():
    cap = int(_read_txt(POWER / "capacity", "0"))
    enabled = _read_txt(POWER / "battery_charging_enabled")
    mem = dict(re.findall(r"^(MemTotal|MemAvailable):\s+(\d+)", _read_txt("/proc/meminfo"), re.M))
    seconds = int(float(_read_txt("/proc/uptime", "0").split()[0]))
    version = _read_txt("/data/local/debian/etc/debian_version")
    return {
        **system_info(), **services(),
        "battery": cap,
        "charging": enabled != "0" and _read_txt(POWER / "status") == "Charging",
        "limited80": enabled == "0" and cap >= 72,
        "ram_pct": round((1 - int(mem.get("MemAvailable", 0)) / int(mem.get("MemTotal", 1))) * 100),
        "load": _read_txt("/proc/loadavg", "—").split()[0],
        "uptime": f"{seconds//3600} h {seconds//60%60:02d} min",
        "debian": bool(version), "version": version,
    }


def media_state():
    raw = run_root("dumpsys media_session")
    for block in raw.split("package=")[1:]:
        state = re.search(r"PlaybackState \{state=(\d+)", block)
        if not state or "active=true" not in block or state[1] == "0":
            continue
        meta = re.search(r"metadata:.*?description=(.*)", block)
        fields = meta[1].split(", ") if meta else []
        return dict(active=True, playing=state[1] == "3",
                    title=fields[0] if fields and fields[0] != "null" else "Tu música",
                    artist=fields[1] if len(fields) > 1 and fields[1] != "null" else "")
    return dict(active=False, playing=False)


# Se consulta solo al volver a Inicio o al interactuar con el transporte.
media_cached = cached(30)(media_state)

LABELS = {
    "com.android.chrome": ("Chrome", "public"),
    "com.android.settings": ("Ajustes", "settings"),
    "com.android.vending": ("Play Store", "shopping_bag"),
    "com.android.documentsui": ("Archivos", "folder"),
    "com.termux": ("Termux", "terminal"),
    "com.termux.x11": ("Termux:X11", "desktop_windows"),
    "com.termux.api": ("Termux:API", "terminal"),
    "com.termux.boot": ("Termux:Boot", "terminal"),
    "com.topjohnwu.magisk": ("Magisk", "settings"),
    "md.obsidian": ("Obsidian", "image"),
    "com.github.catfriend1.syncthingandroid": ("Syncthing", "refresh"),
    "com.openai.chatgpt": ("ChatGPT", "chat"),
    "com.anthropic.claude": ("Claude", "chat"),
    "com.whatsapp": ("WhatsApp", "chat"),
    "com.twitter.android": ("X", "public"),
    "com.edenred.eq.smarter": ("Edenred", "shopping_bag"),
}
LABELS.update({"com.google.android." + key: value for key, value in {
    "apps.photos": ("Google Fotos", "photo_library"), "apps.maps": ("Maps", "map"),
    "apps.messaging": ("Mensajes", "chat"), "GoogleCamera": ("Cámara", "photo_camera"),
    "calculator": ("Calculadora", "calculate"), "calendar": ("Calendario", "calendar_month"),
    "contacts": ("Contactos", "person"), "deskclock": ("Reloj", "schedule"),
    "dialer": ("Teléfono", "call"), "gm": ("Gmail", "mail"), "youtube": ("YouTube", "smart_display"),
    "googlequicksearchbox": ("Google", "search"), "apps.wallpaper": ("Fondos de Android", "wallpaper"),
    "apps.fireball": ("Allo", "chat"), "apps.walletnfcrel": ("Wallet", "shopping_bag"),
    "apps.subscriptions.red": ("Google One", "storage"), "vr.home": ("Daydream", "devices"),
}.items()})


@cached(45)
def activities():
    raw = run_root("cmd package query-activities --components -a android.intent.action.MAIN "
                   "-c android.intent.category.LAUNCHER")
    result = {}
    for component in raw.splitlines():
        if re.fullmatch(r"[\w.]+/[\w.$]+", component) and "webviewkiosk" not in component:
            result.setdefault(component.split("/")[0], component)
    return result


def get_installed_apps():
    apps = []
    for pkg in activities():
        name, ico = LABELS.get(pkg, (pkg.split(".")[-1].replace("_", " ").capitalize(), "android"))
        apps.append(dict(pkg=pkg, name=name, ico=ico))
    return apps


def launch_linux(app):
    if app == "termux":
        return start("-n com.termux/.app.TermuxActivity")
    if app not in ("desktop", "btop", "debian"):
        raise ValueError
    if not Path(TERMUX + "/usr/tmp/.X11-unix/X0").exists():
        raise RuntimeError("Inicia el servidor de Termux:X11")
    if app != "desktop":
        # La biblioteca de Termux solo pertenece al emulador de terminal.
        # El hijo entra directamente al chroot con el entorno de Android.
        cmd = "btop" if app == "btop" else "exec /bin/bash -l"
        terminal = (
            f"export HOME={TERMUX}/home PREFIX={TERMUX}/usr TMPDIR={TERMUX}/usr/tmp "
            f"PATH={TERMUX}/usr/bin:{ANDROID_PATH} DISPLAY=:0 GDK_SCALE=2; "
            f"export LD_LIBRARY_PATH={TERMUX}/usr/lib; exec {TERMUX}/usr/bin/xfce4-terminal "
            "--disable-server --hide-menubar --hide-borders --font='Monospace 8' "
            f"-x /system/bin/env -u LD_LIBRARY_PATH PATH={ANDROID_PATH} "
            f"/data/local/bin/debian {shlex.quote(cmd)}"
        )
        run_root(f"({terminal}) </dev/null >>{BASE}/terminal.log 2>&1 &", check=True)
    start("-n com.termux.x11/.MainActivity")


def start(args):
    result = run_root("am start " + args, check=True)
    if "Error" in result or "Exception" in result:
        raise RuntimeError("Android no pudo abrir la aplicación")


wall_lock = threading.Lock()


def select_wall(key):
    if key not in WALLS:
        raise ValueError
    with wall_lock:
        if not ORIGINAL.exists():
            shutil.copyfile(WALLPAPER, BASE / "original.tmp")
            os.replace(BASE / "original.tmp", ORIGINAL)
        src = ORIGINAL if key == "original" else ASSETS / (key + ".jpg")
        shutil.copyfile(src, BASE / "wallpaper.tmp")
        os.replace(BASE / "wallpaper.tmp", WALLPAPER)
        (BASE / "selection.tmp").write_text(json.dumps({"id": key}))
        os.replace(BASE / "selection.tmp", SELECTION)


def android_theme(dark):
    if (BASE / "sync-android").exists() and isinstance(dark, bool):
        run_root("cmd uimode night " + ("yes" if dark else "no"), check=True)


def action(path, data):
    if path == "/api/brightness":
        val = max(10, min(255, int(data["value"])))
        run_root(f"settings put system screen_brightness_mode 0 && settings put system screen_brightness {val}", check=True)
        system_info()["brightness"] = val
    elif path == "/api/volume":
        val = max(0, min(sound_info()["maximum"], int(data["value"])))
        run_root(f"media volume --stream 3 --set {val}", check=True)
        sound_info()["volume"] = val
    elif path == "/api/toggle":
        kind, enable = data["kind"], data["enable"]
        if kind not in ("wifi", "bluetooth") or type(enable) is not bool:
            raise ValueError
        run_root(f"svc {kind} {'enable' if enable else 'disable'}", check=True)
        system_info()[kind] = enable
        if kind == "wifi":
            system_info()["ip"] = "Conectando…" if enable else "Sin Wi-Fi"
    elif path == "/api/media":
        code = {"prev": 88, "play": 85, "next": 87}[data["key"]]
        run_root(f"input keyevent {code}", check=True)
        time.sleep(.25)
        return media_cached(force=True)
    elif path == "/api/system":
        run_root({"lock": "input keyevent KEYCODE_SLEEP",
                  "notifications": "cmd activity start-activity --user 0 -n "
                                   "os.eter.home/.ShadeActivity --ez notifications true"}[data["key"]], check=True)
    elif path == "/api/open-url":
        url = data["url"]
        if url not in ("http://127.0.0.1:7700", "http://127.0.0.1:1984"):
            raise ValueError
        start(f"-a android.intent.action.VIEW -d {url} com.android.chrome")
    elif path == "/api/launch-android":
        start("-n " + shlex.quote(activities()[data["pkg"]]))
    elif path == "/api/launch-linux":
        launch_linux(data["app"])
    elif path == "/api/appearance":
        android_theme(data["dark"])
    elif path == "/api/wallpaper":
        key = data["id"]
        select_wall(key)
        if (BASE / "sync-android").exists():
            android_theme(data.get("dark"))
            reply = run_root("am broadcast --user 0 --include-stopped-packages "
                             "-n os.eter.wall/.Wall --es id " + shlex.quote(key), timeout=25)
            return {"ok": True, "android": "result=1" in reply}
    else:
        raise ValueError
    return {"ok": True}


class EterHandler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send_bytes(self, code, mime, body, cache="no-store"):
        self.send_response(code)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache)
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def reply(self, data, code=200):
        self.send_bytes(code, "application/json", json.dumps(data).encode())

    def file(self, file):
        types = {".html": "text/html; charset=utf-8", ".css": "text/css",
                 ".js": "text/javascript", ".jpg": "image/jpeg", ".woff2": "font/woff2",
                 ".json": "application/json"}
        cache = "private, max-age=86400" if file.suffix in (".jpg", ".woff2") and file != WALLPAPER else "no-store"
        try:
            self.send_bytes(200, types[file.suffix], file.read_bytes(), cache)
        except (KeyError, OSError):
            self.send_error(404)

    def do_GET(self):
        path = urllib.parse.urlsplit(self.path).path
        if path in ("/", "/index.html"):
            self.file(ASSETS / "index.html")
        elif path == "/manifest.json":
            self.reply(dict(name=".eter OS", short_name=".eter OS", display="fullscreen",
                            orientation="portrait", start_url="/"))
        elif path == "/wallpaper.jpg":
            self.file(WALLPAPER)
        elif path == "/original.jpg":
            self.file(ORIGINAL if ORIGINAL.exists() else WALLPAPER)
        elif re.fullmatch(r"/assets/[a-zA-Z0-9_-]+\.[a-z0-9]+", path):
            self.file(ASSETS / path.split("/")[-1])
        elif path == "/api/status":
            self.reply(get_status())
        elif path == "/api/apps":
            self.reply(get_installed_apps())
        elif path == "/api/wallpapers":
            self.reply(dict(items=WALLS, current=json.loads(_read_txt(SELECTION, '{}')).get("id", "original"),
                            theme=json.loads((ASSETS / "theme.json").read_text())))
        elif path == "/api/swarm":
            self.reply(swarm_summary())
        elif path == "/api/sound":
            self.reply(sound_info())
        elif path == "/api/media" and self.client_address[0] == "127.0.0.1":
            self.reply(media_cached())
        else:
            self.send_error(404)

    def do_POST(self):
        # Solo el launcher local puede ejecutar acciones como root.
        host = self.headers.get("Host")
        if (self.client_address[0] != "127.0.0.1" or host not in (f"127.0.0.1:{PORT}", f"localhost:{PORT}")
                or self.headers.get("Origin", "http://" + host) != "http://" + host
                or self.headers.get_content_type() != "application/json"):
            return self.reply({"error": "Usa el launcher del Pixel"}, 403)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 2048:
                raise ValueError
            data = json.loads(self.rfile.read(size))
            if not isinstance(data, dict):
                raise ValueError
            self.reply(action(self.path, data))
        except (ValueError, TypeError, KeyError, OverflowError):
            self.reply({"error": "Acción no válida"}, 400)
        except RuntimeError as error:
            self.reply({"error": str(error)}, 503)
        except (OSError, subprocess.SubprocessError):
            self.reply({"error": "No se pudo completar la acción"}, 503)


if __name__ == "__main__":
    http.server.ThreadingHTTPServer(("0.0.0.0", PORT), EterHandler).serve_forever()
