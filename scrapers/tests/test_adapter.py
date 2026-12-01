"""Cały przebieg adaptera offline (FakeHttp z fixtures) + walidacja schematu."""
import copy
import json
from datetime import date
from pathlib import Path

from scrapers.core.event import validate_event_dict
from scrapers.gak.adapter import GakAdapter, months_between

from .conftest import FIXTURES, PAGES, FakeHttp

REPO = Path(__file__).resolve().parents[2]
WEEK = (date(2026, 12, 1), date(2026, 12, 7))


def test_months_between():
    assert months_between(date(2026, 11, 20), date(2027, 1, 3)) == [(2026, 11), (2026, 12), (2027, 1)]


def test_fetch_week_from_fixtures_is_valid_and_skips_out_of_range_cards():
    http = FakeHttp()
    result = GakAdapter(http).fetch(*WEEK)
    assert result.events, "brak wydarzeń"
    for e in result.events:
        assert validate_event_dict(e.to_dict()) == [], e.id
        # każde wydarzenie trwa w żądanym zakresie
        assert e.start[:10] <= "2026-12-07" and (e.end or e.start)[:10] >= "2026-12-01"
    # strony spoza zakresu (np. 14.12 – pierniki) nie są w ogóle pobierane
    assert not any("pierniki-w-plamie" in u for u in http.requested)
    ids = [e.id for e in result.events]
    assert len(ids) == len(set(ids))
    assert "gak-29563-2026-12-02" in ids         # środy 15:30
    assert "gak-32529-2026-12-04" in ids         # lista dat
    assert "gak-33421" in ids                    # wystawa-przedział
    assert "gak-33636-2026-12-01" in ids         # lista dat 01/08/15.12


def test_missing_detail_pages_make_result_incomplete():
    # karty z 1–7.12, których stron nie ma w fixtures → FetchError → wynik niekompletny
    result = GakAdapter(FakeHttp()).fetch(*WEEK)
    assert not result.complete
    assert any(i.kind == "detail-fetch" for i in result.issues)
    assert all(i.url for i in result.issues)


def test_complete_when_all_pages_available():
    # tylko karty, dla których mamy strony: wycinamy resztę z listy
    from scrapers.gak.parse import parse_list_page  # noqa: F401  (dokumentacja zależności)
    pages = {u: f for u, f in PAGES.items() if "msc=12-2026" in u or f.startswith("event_")}
    http = FakeHttp(pages)
    adapter = GakAdapter(http)
    # podmieniamy listę na wersję zawierającą tylko karty z fixtures
    original = adapter.fetch_list

    def filtered(y, m, result):
        page = original(y, m, result)
        if page:
            page["cards"] = [c for c in page["cards"] if c["url"] in pages]
        return page

    adapter.fetch_list = filtered
    result = adapter.fetch(date(2026, 12, 1), date(2026, 12, 31))
    assert result.complete, result.incomplete_reasons()
    payload = result.to_payload()
    assert payload["range"] == {"from": "2026-12-01", "to": "2026-12-31"}
    assert payload["meta"]["complete"] is True


def test_list_fetch_failure_marks_incomplete():
    http = FakeHttp(fail={"https://gak.gda.pl/kalendarz-wydarzen/?msc=11-2026"})
    result = GakAdapter(http).fetch(date(2026, 11, 30), date(2026, 12, 1))
    assert not result.complete
    assert any(i.kind == "list-fetch" for i in result.issues)


def test_broken_event_page_does_not_crash_run():
    pages = dict(PAGES)
    pages["https://gak.gda.pl/dolacz-do-zdolnej-oruni/"] = "list_2027-01.html"  # zła treść
    result = GakAdapter(FakeHttp(pages)).fetch(*WEEK)
    assert any(i.kind == "parse" and "dolacz-do-zdolnej-oruni" in i.url for i in result.issues)
    assert result.events  # reszta przeszła


def test_ids_are_stable_between_runs():
    a = [e.to_dict() for e in GakAdapter(FakeHttp()).fetch(*WEEK).events]
    b = [e.to_dict() for e in GakAdapter(FakeHttp()).fetch(*WEEK).events]
    assert [e["id"] for e in a] == [e["id"] for e in b]
    strip = lambda evs: [{k: v for k, v in e.items() if k != "fetchedAt"} for e in evs]  # noqa: E731
    assert strip(a) == strip(b)


def test_limit_narrows_result():
    result = GakAdapter(FakeHttp(), limit=2).fetch(*WEEK)
    assert "--limit 2" in result.narrowing and not result.complete


def test_parse_files_offline_with_list_and_event():
    adapter = GakAdapter(FakeHttp(pages={}))
    result = adapter.parse_files([str(FIXTURES / "list_2026-12_saved.html"),
                                  str(FIXTURES / "event_dolacz-do-zdolnej-oruni_saved.html")])
    assert len(result.events) == 49
    assert not any(i.kind == "no-list-card" for i in result.issues)


def test_parse_files_event_only_uses_page_date():
    result = GakAdapter(FakeHttp(pages={})).parse_files([str(FIXTURES / "event_dolacz-do-zdolnej-oruni_saved.html")])
    assert [e.id for e in result.events] == ["gak-29563-2026-01-28"]
    assert any(i.kind == "no-list-card" for i in result.issues)


def test_inspect_url_finds_card_for_cyrillic_url(monkeypatch):
    from datetime import datetime
    from scrapers.core.event import TZ
    monkeypatch.setattr(GakAdapter, "now", staticmethod(lambda: datetime(2026, 12, 1, 12, tzinfo=TZ)))
    http = FakeHttp()
    url = "https://gak.gda.pl/radio-stogi-wlacza-radio-stogi-connects-%d1%80%d0%b0%d0%b4%d1%96%d0%be-%d1%81%d1%82%d0%be%d0%b3%d0%b8-%d0%be%d0%b1%d1%94%d0%b4%d0%bd%d1%83%d1%94/"
    http.pages[url] = "event_radio-stogi.html"
    http.pages["https://gak.gda.pl/kalendarz-wydarzen/?msc=09-2026"] = "list_2026-12.html"  # wrong month → odrzucona
    result = GakAdapter(http).inspect_url(url)
    item = next(iter(result.raw_items.values()))
    assert item["card"] is not None  # znaleziona na liście bieżącego miesiąca
    assert result.events and all(e.isOnline for e in result.events)


# --- schemat ---------------------------------------------------------------
def _valid_event():
    result = GakAdapter(FakeHttp()).fetch(*WEEK)
    return result.events[0].to_dict()


def test_validation_catches_errors():
    good = _valid_event()
    assert validate_event_dict(good) == []
    cases = {
        "start": ("start", "2026-12-01T18:00:00"),          # bez offsetu
        "url": ("url", "/dolacz/"),                          # nie absolutny
        "category": ("category", "kino"),                    # spoza enumu
        "timeKnown": ("timeKnown", None),
        "title": ("title", ""),
    }
    for expect, (key, value) in cases.items():
        bad = copy.deepcopy(good)
        bad[key] = value
        errs = validate_event_dict(bad)
        assert any(e.startswith(expect) for e in errs), (key, errs)
    bad = copy.deepcopy(good)
    bad["end"] = "2020-01-01T00:00:00+01:00"
    assert any("end" in e for e in validate_event_dict(bad))
    bad = copy.deepcopy(good)
    bad["venue"]["lat"], bad["venue"]["lng"] = 52.2, 21.0  # Warszawa
    assert any("Gdańsk" in e for e in validate_event_dict(bad))
    bad = copy.deepcopy(good)
    bad["price"]["min"], bad["price"]["max"] = 20, 10
    assert any("min > " in e for e in validate_event_dict(bad))


def test_saved_output_file_if_present_is_valid():
    """data/events_gak.json (jeśli istnieje) musi mieć kształt paczki importu i przechodzić walidację."""
    path = REPO / "data" / "events_gak.json"
    if not path.exists():
        return
    payload = json.loads(path.read_text("utf-8"))
    assert {"source", "fetchedAt", "range", "events"} <= payload.keys()
    for e in payload["events"]:
        assert validate_event_dict(e) == [], e["id"]
