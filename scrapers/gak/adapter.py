"""Adapter GAK: lista miesięcy -> karty -> strony wydarzeń -> Event."""
from __future__ import annotations

import logging
import time
from datetime import date, datetime
from pathlib import Path
from typing import Any

from ..core.base import BaseAdapter, FetchResult
from ..core.event import TZ, Event
from ..core.http import FetchError
from ..core.pl import parse_short_date
from .normalize import SOURCE_NAME, SOURCE_URL, normalize, resolve_card_dates
from .parse import ParseError, clean_url, detect_page_type, parse_event_page, parse_list_page, url_key

log = logging.getLogger("scrapers.gak")
LIST_URL = "https://gak.gda.pl/kalendarz-wydarzen/"


def months_between(d_from: date, d_to: date) -> list[tuple[int, int]]:
    out, y, m = [], d_from.year, d_from.month
    while (y, m) <= (d_to.year, d_to.month):
        out.append((y, m))
        y, m = (y + 1, 1) if m == 12 else (y, m + 1)
    return out


def card_may_overlap(card: dict[str, Any], listing_month: tuple[int, int], d_from: date, d_to: date) -> bool:
    """Wstępny filtr przed pobraniem strony wydarzenia (oszczędza zapytania).

    Rok wnioskujemy z miesiąca listy. Przy wątpliwościach zwracamy True (lepiej pobrać za dużo).
    """
    shape, dates = resolve_card_dates(card.get("date"), None, listing_month, lambda *_: None)
    if shape == "unknown" or not dates:
        return True
    if shape == "range":
        return dates[0] <= d_to and dates[1] >= d_from
    return any(d_from <= d <= d_to for d in dates)


class GakAdapter(BaseAdapter):
    key = "gak"
    source_name = SOURCE_NAME
    source_url = SOURCE_URL

    def __init__(self, http=None, limit: int | None = None):
        super().__init__(http)
        self.limit = limit

    @staticmethod
    def now() -> datetime:
        """Zegar (podmieniany w testach)."""
        return datetime.now(TZ)

    # --- lista -------------------------------------------------------------
    def fetch_list(self, year: int, month: int, result: FetchResult) -> dict[str, Any] | None:
        msc = f"{month:02d}-{year}"
        try:
            resp = self.http.get(LIST_URL, {"msc": msc})
        except FetchError as e:
            result.warn("list-fetch", f"nie pobrano listy {msc}: {e}", LIST_URL, drops_event=True)
            return None
        page = parse_list_page(resp.text)
        if page["month"] != msc:
            result.warn("list-parse", f"lista zwróciła miesiąc {page['month']!r} zamiast {msc}", resp.url, drops_event=True)
            return None
        if page.get("invalidCards"):
            result.warn("list-parse", f"lista {msc}: {page['invalidCards']} kart bez poprawnego linku – pominięte",
                        resp.url, drops_event=True)
        log.info("lista %s: %d kart (%s)", msc, len(page["cards"]), "cache" if resp.from_cache else f"{resp.elapsed:.2f}s")
        return page

    # --- jedno wydarzenie --------------------------------------------------
    def process(self, url: str, card: dict[str, Any] | None, listing_month, window, result: FetchResult,
                html: str | None = None) -> list[Event]:
        t0 = time.monotonic()
        try:
            if html is None:
                html = self.http.get(url).text
            detail = parse_event_page(html)
        except (FetchError, ParseError) as e:
            result.warn("detail-fetch" if isinstance(e, FetchError) else "parse", str(e), url, drops_event=True)
            return []
        item_issues: list[str] = []

        def warn(kind: str, msg: str) -> None:
            item_issues.append(f"[{kind}] {msg}")
            result.warn(kind, msg, url)

        try:
            events, geo = normalize(detail, card, result.fetched_at, warn, listing_month, window, page_url=url)
        except Exception as e:  # jeden zepsuty event nie może wywalić przebiegu
            result.warn("parse", f"normalizacja nieudana: {e}", url, drops_event=True)
            result.raw_items[url] = {"card": card, "detail": detail, "issues": item_issues + [str(e)]}
            return []
        valid = []
        for ev in events:
            errs = ev.validate()
            if errs:
                result.warn("validation", f"{ev.id}: {'; '.join(errs)}", url, drops_event=True)
                continue
            result.geo_queries[ev.id] = geo
            valid.append(ev)
        result.raw_items[url] = {"card": card, "detail": detail, "issues": item_issues,
                                 "eventIds": [e.id for e in valid]}
        log.debug("wydarzenie %s -> %d wystąpień (%.2fs)", url, len(valid), time.monotonic() - t0)
        return valid

    # --- główny przebieg ---------------------------------------------------
    def fetch(self, date_from: date, date_to: date) -> FetchResult:
        result = FetchResult(self.key, date_from, date_to, self.now())
        cards: dict[str, tuple[dict[str, Any], tuple[int, int]]] = {}
        for y, m in months_between(date_from, date_to):
            page = self.fetch_list(y, m, result)
            if page is None:
                continue
            for card in page["cards"]:
                cards.setdefault(card["url"], (card, (y, m)))

        todo = [(u, c, lm) for u, (c, lm) in cards.items() if card_may_overlap(c, lm, date_from, date_to)]
        log.info("kart: %d unikalnych, %d w zakresie %s..%s", len(cards), len(todo), date_from, date_to)
        if self.limit is not None and len(todo) > self.limit:
            todo = todo[: self.limit]
            result.narrowing.append(f"--limit {self.limit}")

        seen: set[str] = set()
        for url, card, lm in todo:
            for ev in self.process(url, card, lm, (date_from, date_to), result):
                if ev.id in seen:
                    result.warn("duplicate-id", f"powtórzone id {ev.id} – pomijam kolejne", url)
                    continue
                seen.add(ev.id)
                result.events.append(ev)
        result.events.sort(key=lambda e: (e.start, e.id))
        return result

    # --- tryby debug -------------------------------------------------------
    def inspect_url(self, url: str) -> FetchResult:
        """Jedna strona wydarzenia (+ karta z listy jej miesiąca, żeby znać kształt dat)."""
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--url (pojedyncza strona)")
        try:
            html = self.http.get(url).text
            detail = parse_event_page(html)
        except (FetchError, ParseError) as e:
            result.warn("detail-fetch", str(e), url, drops_event=True)
            return result
        card, lm = None, None
        d = parse_short_date(detail.get("dateText") or "")
        months = [(d.year, d.month)] if d else []
        if (now.year, now.month) not in months:
            months.append((now.year, now.month))
        canonical = detail.get("url") or clean_url(url)
        keys = {url_key(url), url_key(canonical)}
        for y, m in months:
            page = self.fetch_list(y, m, result)
            hit = next((c for c in (page or {}).get("cards", []) if url_key(c["url"]) in keys), None)
            if hit:
                card, lm = hit, (y, m)
                break
        result.events = self.process(canonical, card, lm, None, result, html=html)
        if result.events:
            result.date_from = min(date.fromisoformat(e.start[:10]) for e in result.events)
            result.date_to = max(date.fromisoformat((e.end or e.start)[:10]) for e in result.events)
        return result

    def parse_files(self, paths: list[str]) -> FetchResult:
        """Tryb offline: zapisane strony listy i/lub wydarzeń (bez sieci)."""
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--html (pliki offline)")
        cards: dict[str, tuple[dict[str, Any], tuple[int, int] | None]] = {}
        events_html: list[tuple[str, str]] = []
        for p in paths:
            html = Path(p).read_text("utf-8")
            kind = detect_page_type(html)
            if kind == "list":
                page = parse_list_page(html)
                lm = None
                if page["month"]:
                    mm, yy = page["month"].split("-")
                    lm = (int(yy), int(mm))
                for c in page["cards"]:
                    cards.setdefault(url_key(c["url"]), (c, lm))
                log.info("%s: lista %s, %d kart", p, page["month"], len(page["cards"]))
            elif kind == "event":
                events_html.append((p, html))
            else:
                result.warn("parse", "nie rozpoznano typu strony", p)
        for p, html in events_html:
            try:
                url = parse_event_page(html)["url"] or p
            except ParseError as e:
                result.warn("parse", str(e), p, drops_event=True)
                continue
            card, lm = cards.get(url_key(url), (None, None))
            result.events += self.process(url, card, lm, None, result, html=html)
        if not events_html:  # same listy: pokaż karty jako surowe dane
            for url, (c, _) in cards.items():
                result.raw_items[url] = {"card": c, "detail": None, "issues": []}
        if result.events:
            result.date_from = min(date.fromisoformat(e.start[:10]) for e in result.events)
            result.date_to = max(date.fromisoformat((e.end or e.start)[:10]) for e in result.events)
        return result
