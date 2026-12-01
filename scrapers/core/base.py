"""Wspólny interfejs adapterów źródeł.

Każde źródło implementuje `BaseAdapter`:
    fetch(date_from, date_to) -> FetchResult

Podział warstw (wzór dla kolejnych adapterów):
    http (CachedHttp)  ->  parse (czyste funkcje: HTML -> dict, testowalne offline)
                       ->  normalize (dict -> list[Event])  ->  FetchResult
"""
from __future__ import annotations

import logging
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from datetime import date, datetime
from typing import Any

from .event import Event, TZ
from .http import CachedHttp

log = logging.getLogger("scrapers")


@dataclass
class Issue:
    """Ostrzeżenie z przebiegu – zawsze z URL-em, żeby dało się je odtworzyć (`--url`)."""
    level: str          # 'warning' | 'error'
    kind: str           # np. 'list-fetch', 'detail-fetch', 'parse', 'time-unparsed', 'validation'
    message: str
    url: str | None = None
    drops_event: bool = False  # czy przez ten problem jakieś wydarzenie wypadło z wyniku

    def __str__(self) -> str:
        return f"[{self.kind}] {self.message}" + (f" ({self.url})" if self.url else "")


@dataclass
class FetchResult:
    source: str
    date_from: date
    date_to: date
    fetched_at: datetime
    events: list[Event] = field(default_factory=list)
    issues: list[Issue] = field(default_factory=list)
    # surowe dane per URL (do --debug / --url / raportu)
    raw_items: dict[str, dict[str, Any]] = field(default_factory=dict)
    # parametry, które zawężają wynik (np. --limit, --category) – blokują --push
    narrowing: list[str] = field(default_factory=list)
    # event.id -> zapytanie do geokodera (wypełnia adapter, zużywa opcjonalny krok geocode)
    geo_queries: dict[str, str | None] = field(default_factory=dict)

    def warn(self, kind: str, message: str, url: str | None = None, drops_event: bool = False) -> None:
        issue = Issue("warning", kind, message, url, drops_event)
        self.issues.append(issue)
        log.warning("%s", issue)

    @property
    def complete(self) -> bool:
        """True = wynik zawiera WSZYSTKIE wydarzenia źródła z zakresu.

        Tylko kompletny wynik wolno wysłać do backendu bez --force-push, bo backend
        usuwa wydarzenia z zakresu, których nie ma w paczce.
        """
        return not self.narrowing and not any(i.drops_event for i in self.issues)

    def incomplete_reasons(self) -> list[str]:
        reasons = [f"zawężenie wyniku: {n}" for n in self.narrowing]
        reasons += [str(i) for i in self.issues if i.drops_event]
        return reasons

    def to_payload(self, include_meta: bool = True) -> dict[str, Any]:
        """Kształt = body importu backendu: {source, fetchedAt, range, events} (+ meta)."""
        payload: dict[str, Any] = {
            "source": self.source,
            "fetchedAt": self.fetched_at.astimezone(TZ).replace(microsecond=0).isoformat(),
            "range": {"from": self.date_from.isoformat(), "to": self.date_to.isoformat()},
            "events": [e.to_dict() for e in self.events],
        }
        if include_meta:
            payload["meta"] = {
                "complete": self.complete,
                "incompleteReasons": self.incomplete_reasons(),
                "warnings": len(self.issues),
            }
        return payload


class BaseAdapter(ABC):
    #: klucz źródła = prefiks id i `source` w paczce importu
    key: str = ""
    source_name: str = ""
    source_url: str = ""

    def __init__(self, http: CachedHttp | None = None):
        self.http = http or CachedHttp()

    @abstractmethod
    def fetch(self, date_from: date, date_to: date) -> FetchResult:
        """Pobiera WSZYSTKIE wydarzenia źródła trwające w [date_from, date_to] (włącznie)."""

    # Tryby debug – opcjonalne, ale zalecane dla każdego adaptera.
    def inspect_url(self, url: str) -> FetchResult:  # pragma: no cover - domyślnie brak
        raise NotImplementedError

    def parse_files(self, paths: list[str]) -> FetchResult:  # pragma: no cover
        raise NotImplementedError
