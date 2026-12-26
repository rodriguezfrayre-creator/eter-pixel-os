#!/usr/bin/env python3
"""Cola de lectura y escritura NFC de .eter OS (Pixel 1).

El launcher habla por loopback en JSON plano. Desde la red solo se aceptan
sobres cifrados y firmados con la clave compartida, y las respuestas también
van en un sobre: la clave Wi-Fi nunca cruza la LAN en claro.
"""
from collections import deque
import hashlib
import hmac
import json
from pathlib import Path
import secrets
import threading
import time

BASE = Path(__file__).resolve().parent
TOKEN = BASE / "nfc-token"
STATION = BASE / "nfc-station"
TTL_SECONDS = 90
CLAIM_SECONDS = 12
QUIET_SECONDS = 4
SKEW_SECONDS = 90
MAX_BODY = 16384
MAX_WAITERS = 6
BOOT = secrets.token_hex(4)
LOOPBACK = ("127.0.0.1:8090", "localhost:8090")

COND = threading.Condition()
_events = deque(maxlen=32)
_seen = {}
_cards = {}
_state = {"seq": 0, "job": None, "quiet": ("", 0), "pc": 0.0, "waiters": 0}
wake = None  # El servidor enciende la pantalla al preparar una escritura.


class Refused(Exception):
    def __init__(self, message, code=409):
        super().__init__(message)
        self.code = code


# --- Sobres -----------------------------------------------------------------
def _keys(token):
    return [hmac.new(token, name, hashlib.sha256).digest() for name in (b"cifrar", b"firmar")]


def _stream(key, nonce, data):
    out = bytearray()
    for block in range(0, len(data), 32):
        pad = hmac.new(key, nonce + block.to_bytes(4, "big"), hashlib.sha256).digest()
        out += bytes(a ^ b for a, b in zip(data[block:block + 32], pad))
    return bytes(out)


def seal(token, context, data):
    enc, mac = _keys(token)
    nonce = secrets.token_bytes(16)
    body = _stream(enc, nonce, json.dumps(data).encode())
    sign = hmac.new(mac, context.encode() + b"\n" + nonce + body, hashlib.sha256).hexdigest()
    return {"n": nonce.hex(), "c": body.hex(), "m": sign}


def unseal(token, context, box):
    enc, mac = _keys(token)
    nonce, body = bytes.fromhex(box["n"]), bytes.fromhex(box["c"])
    sign = hmac.new(mac, context.encode() + b"\n" + nonce + body, hashlib.sha256).hexdigest()
    if len(nonce) != 16 or not hmac.compare_digest(sign, str(box["m"])):
        raise Refused("Firma NFC no válida", 403)
    return json.loads(_stream(enc, nonce, body))


def _open_request(path, box):
    try:
        token = TOKEN.read_bytes().strip()
    except OSError:
        token = b""
    if len(token) < 32:
        raise Refused("NFC sin emparejar con el PC", 403)
    data = unseal(token, path, box)
    now = time.time()
    if abs(now - float(data.get("ts", 0))) > SKEW_SECONDS:
        raise Refused("El reloj del PC y el del Pixel no coinciden", 403)
    with COND:
        for nonce in [n for n, at in _seen.items() if now - at > 2 * SKEW_SECONDS]:
            del _seen[nonce]
        if box["n"] in _seen:
            raise Refused("Petición NFC repetida", 403)
        _seen[box["n"]] = now
    return token, data


# --- Estado (con COND tomado) ------------------------------------------------
def _publish(event):
    _state["seq"] += 1
    _events.append({**event, "seq": _state["seq"], "ts": round(time.time(), 3)})
    COND.notify_all()


def _live_job():
    job, now = _state["job"], time.time()
    if job and job["claimed"] and now - job["claimed"] > CLAIM_SECONDS:
        job["claimed"] = 0
    if job and not job["claimed"] and now > job["expires_at"]:
        _state["job"] = None
        _publish({"kind": "expired", "job_id": job["id"], "uid": job["uid"]})
        return None
    return job


def _public_job(job):
    return job and {key: job[key] for key in
                    ("id", "uid", "label", "number", "summary", "bytes", "armed_at", "expires_at", "error")}


def _snapshot(since=None):
    return {"boot": BOOT, "seq": _state["seq"], "now": time.time(), "job": _public_job(_live_job()),
            "station": STATION.exists(),
            "events": [] if since is None else [e for e in _events if e["seq"] > since]}


def _records(items):
    if not isinstance(items, list) or not 1 <= len(items) <= 8:
        raise ValueError
    clean = []
    for item in items:
        kind, value = item["type"], item["value"]
        if kind not in ("uri", "text", "wifi", "raw") or not isinstance(value, str) or not value or len(value) > 1800:
            raise ValueError
        if kind in ("wifi", "raw"):
            bytes.fromhex(value)
            if " " in value or (kind == "raw" and len(items) > 1):
                raise ValueError
        lang = str(item.get("language", "es"))
        clean.append({"type": kind, "value": value,
                      "language": lang if lang.isascii() and 2 <= len(lang) <= 5 else "es"})
    return clean


# --- Operaciones -------------------------------------------------------------
def arm(data):
    uid = str(data.get("uid", "")).upper()
    now = time.time()
    job = {"id": secrets.token_hex(6), "uid": uid, "records": _records(data.get("records")),
           "label": str(data.get("label", ""))[:60], "summary": str(data.get("summary", ""))[:80],
           "number": int(data.get("number") or 0), "bytes": int(data.get("bytes") or 0),
           "armed_at": now, "expires_at": now + TTL_SECONDS, "claimed": 0, "error": ""}
    with COND:
        if _live_job():
            raise Refused("Ya hay una escritura preparada. Cancélala primero.")
        _state["job"] = job
        COND.notify_all()
    if wake:
        threading.Thread(target=wake, daemon=True).start()
    return {"ok": True, "job": _public_job(job)}


def cancel(data):
    with COND:
        job = _live_job()
        if job and data.get("id") in (None, job["id"]):
            if job["claimed"]:
                raise Refused("La tarjeta ya se está grabando")
            _state["job"] = None
            _publish({"kind": "cancelled", "job_id": job["id"], "uid": job["uid"]})
    return {"ok": True}


def claim(data):
    """Decide de forma atómica qué hacer con la tarjeta que acaba de llegar."""
    uid = str(data.get("uid", "")).upper()
    with COND:
        job = _live_job()
        quiet, until = _state["quiet"]
        if not job:
            return {"action": "ignore" if uid == quiet and time.time() < until else "read"}
        if job["claimed"]:
            return {"action": "ignore"}
        if job["uid"] and job["uid"] != uid:
            _publish({"kind": "mismatch", "uid": uid, "expected": job["uid"]})
            return {"action": "refuse", "expected": job["label"] or job["uid"]}
        job["claimed"] = time.time()
        job["error"] = ""
        return {"action": "write", "job": job}


def event(data):
    kind, uid = data.get("kind"), str(data.get("uid", "")).upper()
    if kind not in ("read", "write", "error") or not uid:
        raise ValueError
    with COND:
        if kind == "write":
            job = _state["job"]
            mine = job and job["id"] == data.get("job_id")
            if mine and data.get("retry"):
                job.update(claimed=0, error=str(data.get("error", "")))
            elif mine:
                _state["job"] = None
            if data.get("ok"):
                _state["quiet"] = (uid, time.time() + QUIET_SECONDS)
        _publish({**data, "uid": uid})
        return {"ok": True, "pc": time.time() - _state["pc"] < 40, "card": _cards.get(uid)}


def wait(data, remote):
    since, timeout = data.get("since"), min(25, max(0, float(data.get("timeout", 25))))
    if data.get("boot") != BOOT:
        # Otro arranque: el cliente reconoce la situación sin repetir toques.
        since, timeout = (None if since is None else 0), 0
    known = data.get("job", "")
    end = time.monotonic() + timeout
    with COND:
        if _state["waiters"] >= MAX_WAITERS:
            raise Refused("Demasiados clientes NFC", 503)
        _state["waiters"] += 1
        try:
            while True:
                if remote:
                    _state["pc"] = time.time()
                job = _live_job()
                mark = (job["id"] + job["error"] if job else "") + ("+" if STATION.exists() else "")
                left = end - time.monotonic()
                if since is None or _state["seq"] > since or mark != known or left <= 0:
                    return {**_snapshot(since), "mark": mark}
                # Despierta a tiempo para retirar una orden vencida.
                COND.wait(min(left, 1 if job else 25))
        finally:
            _state["waiters"] -= 1


def cards(data):
    items = data["cards"]
    if not isinstance(items, dict) or len(items) > 64:
        raise ValueError
    fresh = {str(uid).upper(): {"label": str(c["label"])[:40], "number": int(c["number"])} for uid, c in items.items()}
    with COND:
        _cards.clear()
        _cards.update(fresh)
    return {"ok": True}


def station(data):
    if data["on"] is True:
        STATION.touch()
    elif data["on"] is False:
        STATION.unlink(missing_ok=True)
    with COND:
        COND.notify_all()
    return {"ok": True, "station": STATION.exists()}


LOCAL = {"claim": claim, "event": event, "cancel": cancel}
REMOTE = {"arm": arm, "cancel": cancel, "cards": cards, "station": station}


def public_state():
    """Sin UID, contenido ni destino: cualquiera en la red puede leerlo."""
    with COND:
        return {"online": True, "pending": bool(_live_job())}


def http(handler):
    """Atiende un POST /api/nfc/*. Devuelve (respuesta, código)."""
    path, local = handler.path, handler.client_address[0] == "127.0.0.1"
    name = path.rsplit("/", 1)[-1]
    token = None
    try:
        size = int(handler.headers.get("Content-Length", "0"))
        if handler.headers.get_content_type() != "application/json" or not 0 < size <= MAX_BODY:
            raise ValueError
        data = json.loads(handler.rfile.read(size))
        nonce = data.get("n")
        if nonce is not None:
            local = False
            token, data = _open_request(path, data)
        elif not local or handler.headers.get("Host") not in LOOPBACK or handler.headers.get("Origin"):
            raise Refused("No autorizado para NFC", 403)
        if name == "wait":
            reply, code = wait(data, not local), 200
        else:
            reply, code = (LOCAL if local else REMOTE)[name](data), 200
    except Refused as error:
        reply, code = {"error": str(error)}, error.code
    except (ValueError, TypeError, KeyError, AttributeError, OverflowError, RecursionError):
        reply, code = {"error": "Petición NFC no válida"}, 400
    except OSError:
        reply, code = {"error": "Petición NFC incompleta"}, 408
        handler.close_connection = True
    return (seal(token, path + "\n" + nonce, reply) if token else reply), code
