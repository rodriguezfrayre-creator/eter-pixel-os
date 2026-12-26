#!/usr/bin/env python3
"""Estado y cola segura de lectura/escritura NFC para .eter OS (Pixel 1)."""

import secrets
import threading
import time

LOCK = threading.Lock()
TTL_SECONDS = 120
VALID_TYPES = ("uri", "text", "wifi")

_STATE = {
    "last_tag": None,
    "pending_write": None,
    "last_write": None,
}


def _prune_locked(now):
    job = _STATE["pending_write"]
    if job and (now - job["armed_at"]) > TTL_SECONDS:
        _STATE["pending_write"] = None


def get_state():
    now = time.time()
    with LOCK:
        _prune_locked(now)
        return {
            "last_tag": _STATE["last_tag"],
            "pending_write": _STATE["pending_write"],
            "last_write": _STATE["last_write"],
        }


def arm_write(data):
    records = data.get("records")
    if not isinstance(records, list) or not 1 <= len(records) <= 8:
        raise ValueError("Se requiere entre 1 y 8 registros NDEF")
    clean = []
    for rec in records:
        if not isinstance(rec, dict):
            raise ValueError("Registro inválido")
        rtype = rec.get("type", "text")
        value = rec.get("value", "")
        if rtype not in VALID_TYPES or not isinstance(value, str) or not value or len(value) > 1024:
            raise ValueError("Tipo o valor NDEF inválido")
        entry = {"type": rtype, "value": value}
        if rtype == "text":
            lang = rec.get("language", "es")
            entry["language"] = lang if isinstance(lang, str) and 2 <= len(lang) <= 5 else "es"
        clean.append(entry)

    now = time.time()
    job = {
        "id": secrets.token_hex(6),
        "records": clean,
        "armed_at": round(now, 3),
        "expires_at": round(now + TTL_SECONDS, 3),
    }
    with LOCK:
        _STATE["pending_write"] = job
    return {"ok": True, "job": job}


def cancel_write():
    with LOCK:
        _STATE["pending_write"] = None
    return {"ok": True}


def record_event(data):
    now = round(time.time(), 3)
    event = dict(data)
    event["ts"] = now
    kind = event.get("kind")
    with LOCK:
        if kind == "write":
            _STATE["last_write"] = event
            pending = _STATE["pending_write"]
            if pending and (not event.get("job_id") or pending.get("id") == event.get("job_id")):
                _STATE["pending_write"] = None
        if event.get("uid"):
            _STATE["last_tag"] = event
    return {"ok": True}


def handle_post(path, data):
    if path == "/api/nfc/arm":
        return arm_write(data)
    if path == "/api/nfc/cancel":
        return cancel_write()
    if path == "/api/nfc/event":
        return record_event(data)
    raise ValueError("Ruta NFC no válida")
