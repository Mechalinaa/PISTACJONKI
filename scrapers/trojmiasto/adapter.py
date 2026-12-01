"""Adapter Trojmiasto.pl: listy dzienne (Gdańsk) -> strony wydarzeń -> Event.

Przebieg:
1. Dla każdego dnia zakresu: `/imprezy/miasto,gdańsk,dzien,RRRR-MM-DD.html?offset=30` (+ `&strona=K`).
   Kompletność: suma unikalnych kart = „Znaleziono N imprez”; każda strona ma `eventCount ≥ pageCount`.
2. Ten sam dzień z filtrem „Plenerowe” → zbiór id z `indoor: false` (błąd tej listy nie gubi wydarzeń,
   tylko zostawia `indoor: null`).
3. Dla każdego unikalnego id: strona z linku karty (`…-impNNN.html`, strona spektaklu albo landing).
"""
from __future__ import annotations

import logging
import math
import time
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any

from ..core.base import BaseAdapter, FetchResult
from ..core.event import TZ, Event
from ..core.http import FetchError
from .normalize import SOURCE_NAME, SOURCE_URL, normalize
from .parse import (
    PAGE_SIZE, ParseError, detect_page_type, imp_id_from_url, list_url, parse_event_page, parse_list_page,
)

log = logging.getLogger("scrapers.trojmiasto")


def days_between(d_from: date, d_to: date) -> list[date]:
    return [d_from + timedelta(days=i) for i in range((d_to - d_from).days + 1)]


class TrojmiastoAdapter(BaseAdapter):
    key = "trojmiasto"
    source_name = SOURCE_NAME
    source_url = SOURCE_URL

    def __init__(self, http=None, limit: int | None = None):
        super().__init__(http)
        self.limit = limit

    @staticmethod
    def now() -> datetime:
        """Zegar (podmieniany w testach)."""
        return datetime.now(TZ)

    # --- listy -------------------------------------------------------------
    def fetch_day(self, day: date, result: FetchResult, outdoor: bool = False) -> list[dict[str, Any]] | None:
        """Wszystkie karty jednego dnia; None = nie udało się pobrać kompletnej listy."""
        label = f"{day}{' (plenerowe)' if outdoor else ''}"
        critical = not outdoor  # brak listy głównej = brak wydarzeń w paczce; brak „plenerowych” = indoor null

        def fail(kind: str, msg: str, url: str) -> None:
            result.warn(kind, msg, url, drops_event=critical)

        cards: dict[str, dict[str, Any]] = {}
        page, pages = 0, 1
        total = None
        while page < pages:
            url = list_url(day.isoformat(), page, outdoor)
            try:
                resp = self.http.get(url)
                data = parse_list_page(resp.text)
            except (FetchError, ParseError) as e:
                fail("list-fetch", f"nie pobrano listy {label}: {e}", url)
                return None
            if page == 0:
                total = data["total"]
                if total is None:
                    if data["cards"]:
                        fail("list-parse", f"lista {label}: brak licznika „Znaleziono N”", url)
                        return None
                    if critical:
                        fail("list-parse", f"lista {label}: brak licznika i kart – nie wiadomo, czy dzień jest pusty", url)
                        return None
                    return []
                pages = max(1, math.ceil(total / PAGE_SIZE))
            if data["invalidCards"]:
                fail("list-parse", f"lista {label} s.{page}: {data['invalidCards']} kart bez linku – pominięte", url)
            if data["eventCount"] is not None and data["pageCount"] is not None \
                    and data["eventCount"] < data["pageCount"]:
                fail("list-incomplete", f"lista {label} s.{page}: wyrenderowano {data['eventCount']} z "
                                        f"{data['pageCount']} kart", url)
            for c in data["cards"]:
                cards.setdefault(c["id"], c)
            log.info("lista %s s.%d: %d kart (%s)", label, page, len(data["cards"]),
                     "cache" if resp.from_cache else f"{resp.elapsed:.2f}s")
            page += 1
        if total is not None and len(cards) != total:
            fail("list-incomplete", f"lista {label}: {len(cards)} unikalnych kart, a strona podaje {total}",
                 list_url(day.isoformat(), 0, outdoor))
        return list(cards.values())

    # --- jedno wydarzenie --------------------------------------------------
    def process(self, imp_id: str, cards_by_day: dict[date, dict[str, Any]], window, result: FetchResult,
                outdoor: bool = False, html: str | None = None, page_url: str | None = None) -> list[Event]:
        t0 = time.monotonic()
        first = cards_by_day[min(cards_by_day)] if cards_by_day else None
        url = page_url or (first or {}).get("url")
        detail: dict[str, Any] | None = None
        item_issues: list[str] = []

        def warn(kind: str, msg: str) -> None:
            item_issues.append(f"[{kind}] {msg}")
            result.warn(kind, msg, url)

        try:
            if html is None:
                html = self.http.get(url).text  # type: ignore[arg-type]
            detail = parse_event_page(html, imp_id)
            if detail["kind"] == "other":
                # landing festiwalu bez szczegółów / przekierowanie na listę – Event tylko z kart
                if not cards_by_day:
                    raise ParseError("strona bez szczegółów wydarzenia")
                warn("no-detail", f"strona {detail.get('url')} nie ma szczegółów wydarzenia – dane tylko z listy")
            elif detail.get("id") and detail["id"] != imp_id:
                raise ParseError(f"strona dotyczy imp{detail['id']}, a karta imp{imp_id}")
        except (FetchError, ParseError) as e:
            result.warn("detail-fetch" if isinstance(e, FetchError) else "parse", str(e), url, drops_event=True)
            result.raw_items[url or imp_id] = {"card": first, "detail": detail, "issues": item_issues + [str(e)]}
            return []
        try:
            events, geo = normalize(imp_id, cards_by_day, detail, result.fetched_at, warn, window, outdoor)
        except Exception as e:  # jeden zepsuty event nie może wywalić przebiegu
            result.warn("parse", f"normalizacja nieudana: {e}", url, drops_event=True)
            result.raw_items[url or imp_id] = {"card": first, "detail": detail, "issues": item_issues + [str(e)]}
            return []
        valid = []
        for ev in events:
            errs = ev.validate()
            if errs:
                result.warn("validation", f"{ev.id}: {'; '.join(errs)}", url, drops_event=True)
                continue
            result.geo_queries[ev.id] = geo
            valid.append(ev)
        result.raw_items[url or imp_id] = {
            "card": {"days": {str(d): c.get("dateText") for d, c in sorted(cards_by_day.items())}, **(first or {})},
            "detail": detail, "issues": item_issues, "eventIds": [e.id for e in valid],
        }
        log.debug("wydarzenie %s -> %d wystąpień (%.2fs)", url, len(valid), time.monotonic() - t0)
        return valid

    # --- główny przebieg ---------------------------------------------------
    def fetch(self, date_from: date, date_to: date) -> FetchResult:
        result = FetchResult(self.key, date_from, date_to, self.now())
        listed: dict[str, dict[date, dict[str, Any]]] = {}
        outdoor_ids: set[str] = set()
        for day in days_between(date_from, date_to):
            cards = self.fetch_day(day, result)
            for c in cards or []:
                listed.setdefault(c["id"], {})[day] = c
            outdoor = self.fetch_day(day, result, outdoor=True)
            outdoor_ids |= {c["id"] for c in outdoor or []}

        todo = list(listed)
        log.info("wydarzeń: %d unikalnych w zakresie %s..%s (plenerowych: %d)", len(todo), date_from, date_to,
                 len(outdoor_ids))
        if self.limit is not None and len(todo) > self.limit:
            todo = todo[: self.limit]
            result.narrowing.append(f"--limit {self.limit}")

        seen: set[str] = set()
        for imp_id in todo:
            for ev in self.process(imp_id, listed[imp_id], (date_from, date_to), result, imp_id in outdoor_ids):
                if ev.id in seen:
                    result.warn("duplicate-id", f"powtórzone id {ev.id} – pomijam kolejne", ev.url)
                    continue
                seen.add(ev.id)
                result.events.append(ev)
        result.events.sort(key=lambda e: (e.start, e.id))
        return result

    # --- tryby debug -------------------------------------------------------
    def _single(self, imp_id: str | None, html: str, url: str | None) -> FetchResult:
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--url/--html (pojedyncza strona)")
        if not imp_id:
            try:
                imp_id = parse_event_page(html).get("id")
            except ParseError:
                imp_id = None
        if not imp_id:
            result.warn("parse", "nie rozpoznano id wydarzenia (impNNN)", url, drops_event=True)
            return result
        # bez listy dziennej: daty tylko ze strony wydarzenia (dla zakresu/cyklu – całe wystąpienia)
        result.events = self.process(imp_id, {}, None, result, html=html, page_url=url)
        if result.events:
            result.date_from = min(date.fromisoformat(e.start[:10]) for e in result.events)
            result.date_to = max(date.fromisoformat((e.end or e.start)[:10]) for e in result.events)
        return result

    def inspect_url(self, url: str) -> FetchResult:
        try:
            html = self.http.get(url).text
        except FetchError as e:
            now = self.now()
            result = FetchResult(self.key, now.date(), now.date(), now)
            result.warn("detail-fetch", str(e), url, drops_event=True)
            return result
        return self._single(imp_id_from_url(url), html, url)

    def parse_files(self, paths: list[str]) -> FetchResult:
        """Offline: listy dzienne i/lub strony wydarzeń. Z listami – wystąpienia z list (dzień = data
        z karty), bez list – tylko z dat na stronie wydarzenia."""
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--html (pliki offline)")
        listed: dict[str, dict[date, dict[str, Any]]] = {}
        pages: list[tuple[str, str]] = []
        for p in paths:
            html = Path(p).read_text("utf-8")
            kind = detect_page_type(html)
            if kind == "list":
                data = parse_list_page(html)
                for c in data["cards"]:
                    if c.get("listDate"):
                        listed.setdefault(c["id"], {})[date.fromisoformat(c["listDate"])] = c
                log.info("%s: lista (%s), %d kart", p, data["filterLabel"], len(data["cards"]))
            elif kind == "event":
                pages.append((p, html))
            else:
                result.warn("parse", "nie rozpoznano typu strony", p)
        for p, html in pages:
            d = parse_event_page(html)
            imp_id = d.get("id") or imp_id_from_url(p)
            if not imp_id:
                result.warn("parse", "nie rozpoznano id wydarzenia", p, drops_event=True)
                continue
            result.events += self.process(imp_id, listed.get(imp_id, {}), None, result, html=html,
                                          page_url=d.get("url") or p)
        if not pages:
            for imp_id, by_day in listed.items():
                result.raw_items[imp_id] = {"card": by_day[min(by_day)], "detail": None, "issues": []}
        if result.events:
            result.date_from = min(date.fromisoformat(e.start[:10]) for e in result.events)
            result.date_to = max(date.fromisoformat((e.end or e.start)[:10]) for e in result.events)
        return result
