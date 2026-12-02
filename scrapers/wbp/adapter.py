"""Adapter WBP Gdańsk: kalendarz z listy -> strony wydarzeń (+ strony filii) -> Event."""
from __future__ import annotations

import logging
import time
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any

from ..core.audience import detect_audience
from ..core.base import BaseAdapter, FetchResult
from ..core.event import TZ, Event
from ..core.http import FetchError
from .normalize import CANCELLED, ID_PREFIX, NOTICE, SOURCE_NAME, SOURCE_URL, NoVenue, find_branch, normalize
from .parse import (
    LIST_URL, ParseError, clean_url, detect_page_type, parse_branch_names, parse_calendar, parse_event_page,
    parse_filia_page, url_key,
)

log = logging.getLogger("scrapers.wbp")

# Kalendarz WBP podaje każde wydarzenie tylko pod datą ROZPOCZĘCIA. Wystawy i cykle trwające w zakresie,
# a rozpoczęte wcześniej, znajdziemy tylko, cofając się z datą startu – o tyle dni.
LOOKBACK_DAYS = 92


class WbpAdapter(BaseAdapter):
    key = ID_PREFIX
    source_name = SOURCE_NAME
    source_url = SOURCE_URL

    def __init__(self, http=None, limit: int | None = None, lookback_days: int = LOOKBACK_DAYS):
        super().__init__(http)
        self.limit = limit
        self.lookback_days = lookback_days
        self._filie: dict[str, dict[str, Any] | None] = {}
        # spis filii: nazwa -> URL strony filii (None = znamy tylko nazwę z filtra listy)
        self.branches: dict[str, str | None] = {}

    @staticmethod
    def now() -> datetime:
        """Zegar (podmieniany w testach)."""
        return datetime.now(TZ)

    # --- lista -------------------------------------------------------------
    def fetch_calendar(self, result: FetchResult) -> list[dict[str, str]] | None:
        try:
            resp = self.http.get(LIST_URL)
        except FetchError as e:
            result.warn("list-fetch", f"nie pobrano listy: {e}", LIST_URL, drops_event=True)
            return None
        entries = parse_calendar(resp.text)
        for name in parse_branch_names(resp.text):
            self.branches.setdefault(name, None)
        if not entries:
            result.warn("list-parse", "brak skryptu kalendarza (var data) na liście – zmiana strony?", LIST_URL,
                        drops_event=True)
            return None
        log.info("kalendarz: %d pozycji (%s)", len(entries), "cache" if resp.from_cache else f"{resp.elapsed:.2f}s")
        return entries

    # --- filia ---------------------------------------------------------------
    def filia_info(self, filia: dict[str, Any] | None, result: FetchResult, event_url: str) -> dict[str, Any] | None:
        url = (filia or {}).get("url")
        if not url:
            return None
        if url not in self._filie:
            try:
                info = parse_filia_page(self.http.get(url).text)
            except FetchError as e:
                result.warn("filia-fetch", f"nie pobrano strony filii {url}: {e}", event_url)
                info = None
            self._filie[url] = info
        return self._filie[url]

    # --- jedno wydarzenie --------------------------------------------------
    def load(self, url: str, result: FetchResult, html: str | None = None) -> dict[str, Any] | None:
        """Pobiera i parsuje stronę wydarzenia; zapisuje filię z paska bocznego w spisie filii."""
        try:
            if html is None:
                html = self.http.get(url).text
            detail = parse_event_page(html)
        except (FetchError, ParseError) as e:
            result.warn("detail-fetch" if isinstance(e, FetchError) else "parse", str(e), url, drops_event=True)
            return None
        filia = detail.get("filia") or {}
        if filia.get("name") and filia.get("url") and "/filia/" in filia["url"]:
            self.branches[filia["name"]] = filia["url"]
        return detail

    def process(self, url: str, entry: dict[str, Any] | None, window: tuple[date, date] | None,
                result: FetchResult, html: str | None = None, detail: dict[str, Any] | None = None) -> list[Event]:
        t0 = time.monotonic()
        if detail is None:
            detail = self.load(url, result, html)
            if detail is None:
                return []
        item_issues: list[str] = []

        def warn(kind: str, msg: str) -> None:
            item_issues.append(f"[{kind}] {msg}")
            result.warn(kind, msg, url)

        title = detail.get("title") or ""
        if CANCELLED.search(title):
            warn("cancelled", f"wydarzenie odwołane wg tytułu: {title[:80]!r} – pomijam")
            result.raw_items[url] = {"card": entry, "detail": detail, "issues": item_issues, "eventIds": []}
            return []
        text_groups = detect_audience(title, detail.get("description")).groups
        if (not detail.get("audienceLabels") and not text_groups) or NOTICE.search(title):
            # Wpisy bez żadnej taksonomii i bez jawnej grupy odbiorców w tekście to komunikaty (skrócone godziny
            # otwarcia, ankiety, akcje wypożyczeń), a nie wydarzenia – planner nie powinien ich proponować.
            # Wpis bez taksonomii, ale z frazą „warsztaty dla dzieci 10+” jest wydarzeniem.
            warn("not-event", f"wpis bez grupy odbiorców (komunikat, nie wydarzenie): {title[:80]!r} – pomijam")
            result.raw_items[url] = {"card": entry, "detail": detail, "issues": item_issues, "eventIds": []}
            return []

        if not detail.get("filia"):
            found = find_branch(title, detail.get("description") or "", self.branches)
            if found:
                detail = {**detail, "filia": found}
                warn("venue-from-text", f"brak pola „Filia” – filia z treści: {found['name']!r}")
        filia = detail.get("filia") or {}
        if filia.get("url") and "/filia/" not in filia["url"] and self.branches.get(filia.get("name", "")):
            # link roboczy (`?post_type=filia&p=N`, 404) – właściwy adres strony filii znamy z innych wydarzeń
            detail = {**detail, "filia": {**filia, "url": self.branches[filia["name"]]}}
        filia_info = self.filia_info(detail.get("filia"), result, url)
        try:
            events, geo = normalize(detail, entry, filia_info, result.fetched_at, warn, window, page_url=url)
        except NoVenue as e:
            # strona nie mówi, gdzie – nie zgadujemy; trwały brak w źródle, więc nie blokuje --push
            warn("no-venue", f"{e} – pomijam")
            result.raw_items[url] = {"card": entry, "detail": detail, "issues": item_issues}
            return []
        except Exception as e:  # jeden zepsuty event nie może wywalić przebiegu
            result.warn("parse", f"normalizacja nieudana: {e}", url, drops_event=True)
            result.raw_items[url] = {"card": entry, "detail": detail, "issues": item_issues + [str(e)]}
            return []
        valid = []
        for ev in events:
            errs = ev.validate()
            if errs:
                result.warn("validation", f"{ev.id}: {'; '.join(errs)}", url, drops_event=True)
                continue
            result.geo_queries[ev.id] = geo
            valid.append(ev)
        result.raw_items[url] = {"card": entry, "detail": detail, "issues": item_issues,
                                 "eventIds": [e.id for e in valid]}
        log.debug("wydarzenie %s -> %d wystąpień (%.2fs)", url, len(valid), time.monotonic() - t0)
        return valid

    # --- główny przebieg ---------------------------------------------------
    def fetch(self, date_from: date, date_to: date) -> FetchResult:
        result = FetchResult(self.key, date_from, date_to, self.now())
        entries = self.fetch_calendar(result)
        if entries is None:
            return result
        lo = (date_from - timedelta(days=self.lookback_days)).isoformat()
        hi_in, lo_in = date_to.isoformat(), date_from.isoformat()
        # najpierw wydarzenia startujące w zakresie, potem wcześniejsze (mogą trwać w zakresie)
        todo: dict[str, dict[str, str]] = {}
        for e in sorted(entries, key=lambda e: (not (lo_in <= e["date"] <= hi_in), e["date"])):
            if lo <= e["date"] <= hi_in:
                todo.setdefault(url_key(e["url"]), e)
        items = list(todo.values())
        n_in = sum(1 for e in items if e["date"] >= lo_in)
        log.info("kalendarz: %d pozycji startuje w zakresie %s..%s, %d wcześniej (lookback %d dni)",
                 n_in, date_from, date_to, len(items) - n_in, self.lookback_days)
        if self.limit is not None and len(items) > self.limit:
            items = items[: self.limit]
            result.narrowing.append(f"--limit {self.limit}")

        # dwa przebiegi: najpierw wszystkie strony (spis filii z pasków bocznych), potem normalizacja
        loaded = [(e, self.load(e["url"], result)) for e in items]
        seen: set[str] = set()
        for e, detail in loaded:
            if detail is None:
                continue
            for ev in self.process(e["url"], e, (date_from, date_to), result, detail=detail):
                if ev.id in seen:
                    result.warn("duplicate-id", f"powtórzone id {ev.id} – pomijam kolejne", e["url"])
                    continue
                seen.add(ev.id)
                result.events.append(ev)
        result.events.sort(key=lambda e: (e.start, e.id))
        return result

    # --- tryby debug -------------------------------------------------------
    def _set_range(self, result: FetchResult) -> None:
        if result.events:
            result.date_from = min(date.fromisoformat(e.start[:10]) for e in result.events)
            result.date_to = max(date.fromisoformat((e.end or e.start)[:10]) for e in result.events)

    def inspect_url(self, url: str) -> FetchResult:
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--url (pojedyncza strona)")
        url = clean_url(url) or url
        entries = self.fetch_calendar(result) or []
        entry = next((e for e in entries if url_key(e["url"]) == url_key(url)), None)
        result.events = self.process(url, entry, None, result)
        self._set_range(result)
        return result

    def parse_files(self, paths: list[str]) -> FetchResult:
        """Tryb offline: zapisana lista i/lub strony wydarzeń (strony filii pobierane przez http/cache)."""
        now = self.now()
        result = FetchResult(self.key, now.date(), now.date(), now)
        result.narrowing.append("--html (pliki offline)")
        entries: dict[str, dict[str, str]] = {}
        events_html: list[tuple[str, str]] = []
        for p in paths:
            html = Path(p).read_text("utf-8")
            kind = detect_page_type(html)
            if kind == "list":
                for e in parse_calendar(html):
                    entries.setdefault(url_key(e["url"]), e)
            elif kind == "event":
                events_html.append((p, html))
            else:
                result.warn("parse", f"nie rozpoznano typu strony ({kind})", p)
        for p, html in events_html:
            try:
                url = parse_event_page(html)["url"] or p
            except ParseError as e:
                result.warn("parse", str(e), p, drops_event=True)
                continue
            result.events += self.process(url, entries.get(url_key(url)), None, result, html=html)
        if not events_html:
            for k, e in entries.items():
                result.raw_items[e["url"]] = {"card": e, "detail": None, "issues": []}
        self._set_range(result)
        return result
