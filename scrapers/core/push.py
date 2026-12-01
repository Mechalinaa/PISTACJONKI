"""Wysyłka paczki do backendu: POST {BACKEND_URL}/api/admin/events/import.

Kontrakt: docs/BACKEND_EVENTS_SPEC.md §2. Scraper nie pisze do bazy.
"""
from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import requests

from .event import validate_event_dict
from .http import REPO_ROOT

IMPORT_PATH = "/api/admin/events/import"


class PushError(Exception):
    """Błąd wysyłki – CLI kończy się kodem != 0."""


@dataclass
class PushConfig:
    backend_url: str
    token: str

    @property
    def endpoint(self) -> str:
        return self.backend_url.rstrip("/") + IMPORT_PATH


def load_config(env_file: Path | None = REPO_ROOT / ".env") -> PushConfig:
    """BACKEND_URL i IMPORT_TOKEN ze zmiennych środowiskowych lub `.env` w katalogu repo."""
    try:
        from dotenv import load_dotenv
        if env_file and env_file.exists():
            load_dotenv(env_file, override=False)
    except ImportError:  # pragma: no cover
        pass
    url, token = os.environ.get("BACKEND_URL", "").strip(), os.environ.get("IMPORT_TOKEN", "").strip()
    missing = [k for k, v in (("BACKEND_URL", url), ("IMPORT_TOKEN", token)) if not v]
    if missing:
        raise PushError(f"brak zmiennych: {', '.join(missing)} – ustaw je w środowisku lub w .env (wzór: .env.example)")
    if not url.startswith(("http://", "https://")):
        raise PushError(f"BACKEND_URL musi zaczynać się od http(s)://, jest {url!r}")
    return PushConfig(url, token)


@dataclass
class PreparedPayload:
    body: dict[str, Any]
    invalid: list[tuple[str, list[str]]] = field(default_factory=list)  # (id, błędy) – nie wysłane


def prepare_payload(payload: dict[str, Any]) -> PreparedPayload:
    """Sprawdza kształt {source, fetchedAt, range{from,to}, events} i odfiltrowuje niepoprawne eventy."""
    for key in ("source", "fetchedAt", "range", "events"):
        if key not in payload:
            raise PushError(f"paczka bez pola {key!r} (plik musi mieć kształt {{source, fetchedAt, range, events}})")
    rng = payload["range"]
    if not isinstance(rng, dict) or not rng.get("from") or not rng.get("to"):
        raise PushError("range musi mieć pola from i to")
    valid, invalid = [], []
    for e in payload["events"]:
        errs = validate_event_dict(e)
        if errs:
            invalid.append((e.get("id", "?"), errs))
        else:
            valid.append(e)
    body = {"source": payload["source"], "fetchedAt": payload["fetchedAt"],
            "range": {"from": rng["from"], "to": rng["to"]}, "events": valid}
    return PreparedPayload(body, invalid)


def push(body: dict[str, Any], config: PushConfig, timeout: float = 60.0) -> dict[str, Any]:
    try:
        r = requests.post(
            config.endpoint,
            data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
            headers={"X-Import-Token": config.token, "Content-Type": "application/json; charset=utf-8"},
            timeout=timeout,
        )
    except requests.RequestException as e:
        raise PushError(f"błąd sieci przy wysyłce do {config.endpoint}: {e}") from e
    if r.status_code == 401:
        raise PushError("401 Unauthorized – sprawdź IMPORT_TOKEN")
    if r.status_code >= 500:
        raise PushError(f"backend zwrócił {r.status_code}: {r.text[:300]}")
    if r.status_code != 200:
        raise PushError(f"nieoczekiwany status {r.status_code}: {r.text[:300]}")
    try:
        data = r.json()
    except ValueError as e:
        raise PushError(f"odpowiedź backendu nie jest JSON-em: {r.text[:200]}") from e
    return data
