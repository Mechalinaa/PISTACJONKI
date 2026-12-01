"""Wspólne CLI dla adapterów: `python -m scrapers.<źródło> [opcje]`.

Kody wyjścia:
  0 – OK
  1 – błąd użycia / przebiegu
  2 – brak konfiguracji backendu (BACKEND_URL / IMPORT_TOKEN)
  3 – odmowa --push (wynik niekompletny / zawężony; użyj --force-push)
  4 – wysyłka nieudana (sieć, 401, 5xx)
"""
from __future__ import annotations

import argparse
import json
import logging
import sys
import time
from datetime import date, timedelta
from pathlib import Path
from typing import Any, Callable

from .base import BaseAdapter, FetchResult
from .event import CATEGORIES, TZ
from .geocode import Geocoder
from .http import REPO_ROOT, CachedHttp
from .push import PushError, load_config, prepare_payload, push
from .report import diff_payloads, events_table, quality_report
from .venues import enrich as enrich_venues

log = logging.getLogger("scrapers")


def _err(*a: Any) -> None:
    print(*a, file=sys.stderr)


def parse_args(argv: list[str] | None, prog: str) -> argparse.Namespace:
    p = argparse.ArgumentParser(
        prog=prog,
        description="Scraper wydarzeń → JSON zgodny z data/EVENT_SCHEMA.md (+ opcjonalny import do backendu).",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    g = p.add_argument_group("zakres dat (domyślnie: dziś + 7 dni)")
    g.add_argument("--from", dest="date_from", type=date.fromisoformat, help="RRRR-MM-DD (włącznie)")
    g.add_argument("--to", dest="date_to", type=date.fromisoformat, help="RRRR-MM-DD (włącznie)")
    g.add_argument("--today", action="store_true", help="tylko dziś")
    g.add_argument("--tomorrow", action="store_true", help="tylko jutro")
    g.add_argument("--days", type=int, metavar="N", help="od dziś przez N dni (dziś = 1)")
    g.add_argument("--month", metavar="MM-RRRR", help="cały miesiąc, np. 12-2026")

    g = p.add_argument_group("wyjście")
    g.add_argument("--out", metavar="PLIK", help="zapis JSON {source, fetchedAt, range, events, meta}")
    g.add_argument("--stdout", action="store_true", help="wypisz JSON na stdout")
    g.add_argument("--table", action="store_true", help="tabela wydarzeń (stderr)")
    g.add_argument("--report", action="store_true", help="raport jakości danych (stderr)")
    g.add_argument("--debug", action="store_true", help="= --table --report + szczegółowe logi (URL-e, cache, czasy)")
    g.add_argument("-v", "--verbose", action="store_true", help="logi INFO")
    g.add_argument("--diff", metavar="STARY.json", help="porównaj wynik z wcześniejszym plikiem")

    g = p.add_argument_group("debug pojedynczych stron")
    g.add_argument("--url", help="sparsuj jedną stronę wydarzenia: surowe pola + znormalizowane Event")
    g.add_argument("--html", nargs="+", metavar="PLIK", help="offline: zapisane strony (lista i/lub wydarzenia)")
    g.add_argument("--save-fixtures", metavar="KATALOG", help="zapisz surowy HTML pobranych stron (do testów)")

    g = p.add_argument_group("filtry (blokują --push, bo wynik jest niepełny)")
    g.add_argument("--limit", type=int, metavar="N", help="maks. N stron wydarzeń")
    g.add_argument("--category", action="append", metavar="KAT",
                   help=f"kategoria ({', '.join(CATEGORIES)}) lub oryginalna kategoria źródła; można powtarzać")
    g.add_argument("--free", action="store_true", help="tylko bezpłatne (price.isFree = true)")
    g.add_argument("--audience", metavar="GRUPA", help="np. seniorzy, dzieci, rodziny")
    g.add_argument("--time-known", action="store_true", help="tylko ze znaną godziną")

    g = p.add_argument_group("sieć")
    g.add_argument("--no-cache", action="store_true", help="nie czytaj i nie zapisuj cache HTTP")
    g.add_argument("--refresh", action="store_true", help="ignoruj cache przy czytaniu (zapisuje świeże)")
    g.add_argument("--cache-max-age", type=float, default=6.0, metavar="H", help="ważność cache w godzinach (domyślnie 6)")
    g.add_argument("--no-geocode", action="store_true", help="bez geokodowania (lat/lng = null)")
    g.add_argument("--no-venues", action="store_true",
                   help="bez słownika miejsc OSM (data/venues.json): indoor/wheelchair/accessibleToilet tylko ze źródła")

    g = p.add_argument_group("backend")
    g.add_argument("--push", action="store_true", help="wyślij wynik do POST {BACKEND_URL}/api/admin/events/import")
    g.add_argument("--push-file", metavar="PLIK", help="wyślij wcześniej zapisany plik (bez scrapowania)")
    g.add_argument("--dry-run", action="store_true", help="z --push/--push-file: pokaż paczkę, nic nie wysyłaj")
    g.add_argument("--force-push", action="store_true", help="wyślij mimo niekompletnego/zawężonego wyniku (UWAGA: backend usunie brakujące)")
    a = p.parse_args(argv)
    if a.days is not None and a.days < 1:
        p.error("--days musi być >= 1")
    if a.month:
        try:
            a.month_first = parse_month(a.month)
        except ValueError:
            p.error(f"--month: oczekiwano MM-RRRR (np. 12-2026), jest {a.month!r}")
    if a.debug:
        a.table = a.report = True
    if a.dry_run and not (a.push or a.push_file):
        p.error("--dry-run działa tylko z --push / --push-file")
    return a


def parse_month(text: str) -> date:
    """'12-2026' -> date(2026, 12, 1); ValueError przy złym formacie."""
    import re
    m = re.fullmatch(r"(\d{1,2})-(\d{4})", text.strip())
    if not m:
        raise ValueError(text)
    return date(int(m.group(2)), int(m.group(1)), 1)


def resolve_range(a: argparse.Namespace, today: date) -> tuple[date, date]:
    if a.today:
        return today, today
    if a.tomorrow:
        return today + timedelta(days=1), today + timedelta(days=1)
    if a.days is not None:
        return today, today + timedelta(days=a.days - 1)
    if a.month:
        first = parse_month(a.month)
        nxt = date(first.year + (first.month == 12), first.month % 12 + 1, 1)
        return first, nxt - timedelta(days=1)
    d_from = a.date_from or today
    d_to = a.date_to or (d_from + timedelta(days=7))
    if d_to < d_from:
        raise SystemExit("--to jest wcześniej niż --from")
    return d_from, d_to


def apply_filters(result: FetchResult, a: argparse.Namespace) -> None:
    ev = result.events
    if a.category:
        cats = {c.lower() for c in a.category}
        ev = [e for e in ev if e.category in cats or (e.sourceCategory or "") in cats]
        result.narrowing.append(f"--category {','.join(sorted(cats))}")
    if a.free:
        ev = [e for e in ev if e.price.isFree is True]
        result.narrowing.append("--free")
    if a.audience:
        ev = [e for e in ev if a.audience in e.audience.groups]
        result.narrowing.append(f"--audience {a.audience}")
    if a.time_known:
        ev = [e for e in ev if e.timeKnown]
        result.narrowing.append("--time-known")
    result.events = ev


def write_json(path: str, payload: dict[str, Any]) -> None:
    p = Path(path)
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", "utf-8")


def show_inspection(result: FetchResult) -> None:
    """--url / --html: surowe pola ze źródła obok znormalizowanych Event."""
    for url, item in result.raw_items.items():
        _err(f"\n##### {url}")
        if item.get("card"):
            _err("--- karta z listy:")
            _err(json.dumps(item["card"], ensure_ascii=False, indent=1))
        else:
            _err("--- karta z listy: brak")
        if item.get("detail"):
            d = dict(item["detail"])
            if d.get("description"):
                d["description"] = d["description"][:300] + ("…" if len(d["description"]) > 300 else "")
            _err("--- strona wydarzenia (surowe pola):")
            _err(json.dumps(d, ensure_ascii=False, indent=1))
        for i in item.get("issues", []):
            _err(f"  ! {i}")
    _err(f"\n--- znormalizowane Event ({len(result.events)}):")
    print(json.dumps([e.to_dict() for e in result.events], ensure_ascii=False, indent=2))


def do_push(payload: dict[str, Any], a: argparse.Namespace, complete: bool, reasons: list[str]) -> int:
    prepared = prepare_payload(payload)
    for eid, errs in prepared.invalid:
        _err(f"  pominięty (walidacja): {eid}: {'; '.join(errs)}")
    if prepared.invalid:
        # pominięty event = brak w paczce = backend usunie go z bazy → to też niekompletny wynik
        complete = False
        reasons = list(reasons) + [f"{len(prepared.invalid)} eventów nie przeszło walidacji i nie zostałoby wysłanych"]
    if not complete and not a.force_push:
        label = "UWAGA (dry-run): prawdziwy --push odmówiłby" if a.dry_run else "ODMOWA --push"
        _err(f"{label}: wynik nie zawiera wszystkich wydarzeń z zakresu, a backend usuwa z tego zakresu")
        _err("wydarzenia, których nie ma w paczce. Powody:")
        for r in reasons:
            _err(f"  - {r}")
        if not a.dry_run:
            _err("Użyj --force-push, jeśli na pewno chcesz wysłać.")
            return 3
    body = prepared.body
    try:
        config = load_config()
    except PushError as e:
        if a.dry_run:
            config = None
            _err(f"(dry-run) uwaga: {e}")
        else:
            _err(f"BŁĄD: {e}")
            return 2
    endpoint = config.endpoint if config else "<BACKEND_URL>/api/admin/events/import"
    _err(f"paczka: source={body['source']} range={body['range']['from']}..{body['range']['to']} "
         f"events={len(body['events'])} (pominięte: {len(prepared.invalid)}) → POST {endpoint}")
    if a.dry_run:
        _err("(dry-run) nic nie wysłano. Pierwsze eventy:")
        for e in body["events"][:5]:
            _err(f"  {e['id']}  {e['start']}  {e['title'][:60]}")
        return 0 if complete or a.force_push else 3  # 3 = prawdziwy --push by odmówił
    try:
        resp = push(body, config)  # type: ignore[arg-type]
    except PushError as e:
        _err(f"BŁĄD wysyłki: {e}")
        return 4
    _err(f"backend: inserted={resp.get('inserted')} updated={resp.get('updated')} removed={resp.get('removed')} "
         f"rejected={len(resp.get('rejected') or [])}")
    for rej in resp.get("rejected") or []:
        _err(f"  odrzucony: {rej.get('id')}: {rej.get('reason')}")
    return 0


def main(adapter_factory: Callable[..., BaseAdapter], argv: list[str] | None = None, prog: str | None = None) -> int:
    a = parse_args(argv, prog or "scraper")
    level = logging.DEBUG if a.debug else logging.INFO if a.verbose else logging.WARNING
    logging.basicConfig(level=level, stream=sys.stderr,
                        format="%(asctime)s %(levelname)-7s %(name)s: %(message)s", datefmt="%H:%M:%S")
    logging.getLogger("urllib3").setLevel(logging.WARNING)
    t0 = time.monotonic()

    # --- tylko wysyłka pliku ---
    if a.push_file:
        payload = json.loads(Path(a.push_file).read_text("utf-8"))
        if not isinstance(payload, dict):
            _err("BŁĄD: plik musi zawierać obiekt {source, fetchedAt, range, events} (nie gołą listę)")
            return 1
        meta = payload.get("meta") or {}
        complete = meta.get("complete", True)
        try:
            return do_push(payload, a, complete, meta.get("incompleteReasons") or ["meta.complete = false"])
        except PushError as e:
            _err(f"BŁĄD: {e}")
            return 1

    http = CachedHttp(use_cache=not a.no_cache, refresh=a.refresh, max_age=a.cache_max_age * 3600,
                      save_dir=a.save_fixtures)
    adapter_kwargs = {"limit": a.limit} if a.limit else {}
    adapter = adapter_factory(http=http, **adapter_kwargs)

    if a.url or a.html:
        result = adapter.inspect_url(a.url) if a.url else adapter.parse_files(a.html)
        if a.url and not a.no_geocode:
            Geocoder().apply(result.events, result.geo_queries)
        show_inspection(result)
        if a.report:
            _err(quality_report(result))
        return 0 if result.events else 1

    today = __import__("datetime").datetime.now(TZ).date()
    d_from, d_to = resolve_range(a, today)
    log.info("zakres %s..%s", d_from, d_to)
    result = adapter.fetch(d_from, d_to)
    apply_filters(result, a)

    if not a.no_geocode and result.events:
        geocoder = Geocoder()
        n = geocoder.apply(result.events, result.geo_queries)
        log.info("geokodowanie: %d/%d eventów ze współrzędnymi (%d nowych zapytań)", n, len(result.events), geocoder.misses)

    venue_stats = None
    if not a.no_venues and result.events:
        # po geokodowaniu (dopasowanie po współrzędnych); uzupełnia tylko pola null, ślad w tags
        venue_stats = enrich_venues(result.events)
        log.info("%s", venue_stats.summary())

    payload = result.to_payload()
    out = a.out
    if a.push and not out:
        out = str(REPO_ROOT / "data" / f"events_{adapter.key}.json")
    if out:
        write_json(out, payload)
        _err(f"zapisano {len(result.events)} wydarzeń → {out}")
    if a.stdout or not (out or a.table or a.report or a.diff):
        print(json.dumps(payload, ensure_ascii=False, indent=2))
    if a.table:
        _err(events_table(result.events))
    if a.report:
        _err(quality_report(result))
        if venue_stats:
            _err(venue_stats.summary())
        s = http.stats
        _err(f"\nHTTP: {s.requests} zapytań, {s.cache_hits} z cache, {s.errors} błędów, "
             f"{s.bytes / 1024:.0f} KiB; czas całkowity {time.monotonic() - t0:.1f}s")
    if a.diff:
        _err(diff_payloads(json.loads(Path(a.diff).read_text("utf-8")), payload))
    if not a.report:
        _err(f"{len(result.events)} wydarzeń, {len(result.issues)} ostrzeżeń, kompletny: {'tak' if result.complete else 'NIE'}"
             f" ({time.monotonic() - t0:.1f}s)")

    if a.push:
        return do_push(result.to_payload(include_meta=False), a, result.complete, result.incomplete_reasons())
    return 0
