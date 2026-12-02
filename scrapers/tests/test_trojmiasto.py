"""Adapter Trojmiasto.pl – testy offline na zapisanych stronach (`fixtures/trojmiasto/`)."""
from __future__ import annotations

import re
from datetime import date, datetime

import pytest
from bs4 import BeautifulSoup

from scrapers.core.event import TZ, validate_event_dict
from scrapers.core.pl import parse_date_span
from scrapers.trojmiasto.adapter import TrojmiastoAdapter
from scrapers.trojmiasto.normalize import map_category, normalize, parse_date_shape
from scrapers.trojmiasto.parse import detect_page_type, imp_id_from_url, list_url, parse_event_page, parse_list_page

from .conftest import FakeHttp, read_fixture

NOW = datetime(2026, 12, 1, 12, 0, tzinfo=TZ)
FX = "trojmiasto/"


def page(name: str, imp_id: str | None = None) -> dict:
    return parse_event_page(read_fixture(FX + name), imp_id)


def card(imp_id: str, day_text: str, time_text: str | None = None, **kw) -> dict:
    c = {
        "id": imp_id, "url": f"https://www.trojmiasto.pl/imprezy/x-imp{imp_id}.html", "title": "Karta",
        "dayText": day_text, "timeText": time_text,
        "dateText": ", ".join(x for x in (day_text, time_text) if x),
        "category": "koncerty", "types": [], "priceText": None, "place": None, "city": "Gdańsk",
        "kids": False, "imageUrl": None,
    }
    c.update(kw)
    return c


def run(imp_id, cards_by_day, detail, window=None, outdoor=False):
    warnings: list[tuple[str, str]] = []
    events, geo = normalize(imp_id, cards_by_day, detail, NOW, lambda k, m: warnings.append((k, m)), window, outdoor)
    for e in events:
        assert validate_event_dict(e.to_dict()) == [], e.id
    return events, geo, warnings


# --- core: daty słownie ---------------------------------------------------------
@pytest.mark.parametrize("text,expected", [
    ("5 grudnia 2026", (date(2026, 12, 5), date(2026, 12, 5))),
    ("28 listopada - 5 grudnia 2026", (date(2026, 11, 28), date(2026, 12, 5))),
    ("5 - 6 grudnia 2026", (date(2026, 12, 5), date(2026, 12, 6))),
    ("5 grudnia 2026 - 2 lutego 2027", (date(2026, 12, 5), date(2027, 2, 2))),
    ("20 grudnia - 6 stycznia 2027", (date(2026, 12, 20), date(2027, 1, 6))),
    ("30 listopada  - 6 grudnia 2026", (date(2026, 11, 30), date(2026, 12, 6))),
    ("5 grudnia", None),                # bez roku – nie zgadujemy
    ("Wtorek, 1 grudnia", None),
    ("31 lutego 2026", None),
    ("6 - 5 grudnia 2026", None),
])
def test_parse_date_span(text, expected):
    assert parse_date_span(text) == expected


# --- daty specyficzne dla Trojmiasto.pl ---------------------------------------------
def test_date_shapes():
    ref = date(2026, 12, 5)  # sobota
    assert parse_date_shape("sobota", ref).kind == "single"
    assert parse_date_shape("niedziela", ref).kind == "unknown"  # karta z innego dnia tygodnia niż lista
    s = parse_date_shape("piątek - niedziela", ref)
    assert (s.kind, s.start, s.end) == ("range", date(2026, 12, 4), date(2026, 12, 6))
    w = parse_date_shape("w każdy wtorek (do 15.12)", date(2026, 12, 1))
    assert (w.kind, w.start, w.end, w.weekdays) == ("weekly", None, date(2026, 12, 15), [1])
    w = parse_date_shape("w każdą środę (od 02.12 do 09.12.2026)", None)
    assert (w.start, w.end, w.weekdays) == (date(2026, 12, 2), date(2026, 12, 9), [2])
    w = parse_date_shape("w każdy wtorek i czwartek (do 15.01)", date(2026, 12, 20))
    assert (w.end, w.weekdays) == (date(2027, 1, 15), [1, 3])  # „do 15.01” po 20.12 → rok następny
    assert parse_date_shape("codziennie", ref).kind == "unknown"


@pytest.mark.parametrize("main,types,expected", [
    ("koncerty", ["wystawa"], "muzyka"),
    ("film, kino", ["warsztaty"], "film"),
    ("wystawy, spotkania", ["warsztaty", "wystawa"], "wystawa"),
    ("wystawy, spotkania", ["wieczór literacki"], "literatura"),
    ("wystawy, spotkania", ["spotkanie"], "spotkanie"),
    ("targi, konferencje", ["konferencja"], "nauka"),
    ("spektakle", ["balet"], "taniec"),
    ("spektakle", ["teatr dla dzieci"], "teatr"),
    ("imprezy rozrywkowe", ["stand up"], "inne"),
    ("okolicznościowe", ["spacer"], "spacer"),
    ("sport, rekreacja", ["mecz"], "sport"),
    ("coś nowego", [], "inne"),
])
def test_category_mapping(main, types, expected):
    assert map_category(main, types) == expected


# --- parsowanie list ---------------------------------------------------------------
def test_list_url_uses_full_page_offset_not_ajax():
    assert list_url("2026-12-05") == \
        "https://www.trojmiasto.pl/imprezy/miasto,gda%C5%84sk,dzien,2026-12-05.html?offset=30"
    assert list_url("2026-12-05", 2, outdoor=True) == \
        "https://www.trojmiasto.pl/imprezy/miasto,gda%C5%84sk,dzien,2026-12-05,plenerowe,1.html?strona=2&offset=30"


def test_parse_saved_list_page():
    html = read_fixture(FX + "list_koncerty_saved.html")
    assert detect_page_type(html) == "list"
    data = parse_list_page(html)
    assert data["total"] == 229
    # zapisana zwykła strona ma tylko 20 z 50 kart (resztę doładowuje JS) → adapter używa offset=30
    assert (data["eventCount"], data["pageCount"], len(data["cards"])) == (20, 50, 20)
    c = next(c for c in data["cards"] if c["id"] == "603144")
    assert c["url"] == "https://www.trojmiasto.pl/imprezy/W-samo-poludnie-Juli-Deak-imp603144.html"
    assert (c["listDate"], c["dayText"], c["timeText"]) == ("2026-12-06", "niedziela", "Godz. 12:00")
    assert (c["category"], c["place"], c["city"], c["priceText"]) == ("koncerty", "Fundacja Palma", "Gdańsk", "bilety 50 zł")
    assert c["types"] == ["jazz", "muzyka alternatywna"]
    assert all("Podobne" not in x["title"] for x in data["cards"])


def test_parse_full_day_list():
    data = parse_list_page(read_fixture(FX + "list_2026-12-01_p0.html"))
    assert data["total"] == 78
    assert len(data["cards"]) == data["eventCount"] == data["pageCount"] == 50
    assert all(c["listDate"] == "2026-12-01" for c in data["cards"])
    assert all(c["city"] for c in data["cards"])
    p1 = parse_list_page(read_fixture(FX + "list_2026-12-01_p1.html"))
    assert len(p1["cards"]) == p1["eventCount"] == p1["pageCount"] == 28 and p1["pageOffset"] == 50
    cards = data["cards"] + p1["cards"]
    assert len({c["id"] for c in cards}) == 78  # = „Znaleziono 78”
    cyclic = [c for c in cards if c["cyclic"]]
    assert cyclic and all(c["dayText"].startswith("w każd") for c in cyclic)
    spect = [c for c in cards if "/kultura/" in c["url"]]
    assert spect and all(imp_id_from_url(c["url"]) == c["id"] for c in spect)


# --- parsowanie stron wydarzeń -------------------------------------------------------
def test_parse_event_page_saved():
    d = page("event_juli-deak_saved.html")
    assert d["kind"] == "event" and d["id"] == "603144"
    assert d["title"] == "W samo południe: Juli Deák"
    assert (d["dayName"], d["dateText"], d["timeText"]) == ("niedziela", "6 grudnia 2026", "godz. 12:00")
    assert (d["place"], d["addressText"], d["priceText"]) == ("Fundacja Palma", "Gdańsk, Jaśkowa Dolina 4/11", "50 zł")
    assert d["ticketInfoLinks"] == [{"href": "https://fpalma.pl/produkt/juli-deak/", "text": "https://fpalma.pl/produkt/juli-deak/"}]
    assert d["ld"]["startDate"] == "2026-12-06T00:00:00+01:00"  # JSON-LD ma zawsze 00:00 – godzina tylko w HTML
    assert d["typeMains"][0] == "koncerty"
    assert d["description"].startswith("W muzyce Juli Deák")


def test_parse_event_details_variants():
    d = page("event_katedra_organizer.html")
    assert (d["organizer"], d["addressText"]) == ("Polski Chór Kameralny", "Gdańsk, bp. Edmunda Nowickiego 5")
    d = page("event_lechia_club.html")
    assert (d["organizer"], d["club"], d["addressNote"]) == (None, "Lechia Gdańsk", "(Letnica)")
    d = page("event_gadauly_no-place.html")
    assert (d["place"], d["addressText"]) == (None, "Gdańsk, Sopocka 14")
    d = page("event_maseli_district.html")
    assert d["priceText"] == "60 zł, ulgowy 30 zł"
    assert d["tickets"] == [{"label": "Bilet normalny", "value": "60 zł"}, {"label": "Bilet ulgowy", "value": "30 zł"}]


def test_parse_spectacle_and_other_pages():
    d = page("spectacle_bursztyn.html", "601794")
    assert d["kind"] == "spectacle"
    assert (d["title"], d["place"], d["addressText"]) == ("Bursztyn przynosi szczęście, ale", "GAK. Plama", "Gdańsk, Pilotów 11")
    assert (d["dateText"], d["timeText"], d["organizer"]) == ("Wtorek, 1 grudnia", "godz. 17:00", "Gdański Archipelag Kultury")
    # landing bez szczegółów (imp607004 przekierowuje na listę imprez)
    assert page("other_iluminacje_redirect.html")["kind"] == "other"


# --- normalizacja ----------------------------------------------------------------------
def test_single_event_from_saved_page():
    d = page("event_juli-deak_saved.html")
    ev, geo, w = run("603144", {date(2026, 12, 6): card("603144", "niedziela", "Godz. 12:00")}, d)
    assert w == [] and len(ev) == 1
    e = ev[0]
    assert (e.id, e.start, e.end, e.timeKnown) == ("trojmiasto-603144-2026-12-06", "2026-12-06T12:00:00+01:00", None, True)
    assert (e.price.min, e.price.max, e.price.isFree, e.price.raw) == (50, 50, False, "50 zł")
    assert e.url == "https://www.trojmiasto.pl/imprezy/W-samo-poludnie-Juli-Deak-imp603144.html"
    assert e.bookingUrl == "https://fpalma.pl/produkt/juli-deak/"
    assert (e.venue.name, e.venue.address) == ("Fundacja Palma", "Gdańsk, Jaśkowa Dolina 4/11")
    assert geo == "Jaśkowa Dolina 4/11, Gdańsk"
    # czego źródło nie podaje – null / []
    assert e.languages == [] and e.indoor is None and e.isOnline is None and e.audience.groups == []
    assert e.accessibility.wheelchair is None and e.registrationRequired is None
    assert (e.raw.dateText, e.raw.timeText, e.sourceCategory) == ("6 grudnia 2026", "godz. 12:00", "koncerty")


def test_without_list_card_category_from_type_links():
    ev, _, _ = run("603144", {}, page("event_juli-deak_saved.html"))
    assert ev[0].category == "muzyka" and ev[0].sourceCategory == "koncerty"


def test_several_hours_one_day():
    d = page("event_szaleni-naukowcy_3-hours.html")
    ev, _, _ = run("592351", {}, d)
    assert [e.id for e in ev] == [f"trojmiasto-592351-2026-12-01-{h}" for h in ("0900", "1100", "1700")]
    assert all(e.seriesId == "trojmiasto-592351" for e in ev)
    assert ev[0].venue.address == "Gdańsk, Rajska 6 (I piętro)" and ev[0].venue.district is None


def test_dot_hour_and_district_and_price_range():
    ev, _, _ = run("606998", {}, page("event_karaoke_dot-hour.html"))
    assert ev[0].start == "2026-12-01T20:00:00+01:00"  # „godz. 20.00”
    ev, geo, _ = run("599864", {}, page("event_maseli_district.html"))
    e = ev[0]
    assert (e.venue.district, geo) == ("Oliwa", "Opata Jacka Rybińskiego 25, Oliwa, Gdańsk")
    assert (e.price.min, e.price.max, e.price.isFree) == (30, 60, False)


def test_weekly_rule_expanded_in_window():
    d = page("event_joga_weekly.html")
    days = {date(2026, 12, 1): card("606639", "w każdy wtorek (do 15.12)", "Godz. 19:00"),
            date(2026, 12, 8): card("606639", "w każdy wtorek (do 15.12)", "Godz. 19:00")}
    ev, _, w = run("606639", days, d, window=(date(2026, 12, 1), date(2026, 12, 8)))
    assert [e.start for e in ev] == ["2026-12-01T19:00:00+01:00", "2026-12-08T19:00:00+01:00"]
    assert all(e.seriesId == "trojmiasto-606639" and e.timeKnown for e in ev)
    # opis: „01, 08, 15 grudnia | 19:00-20:00” → koniec z treści strony
    assert [e.end for e in ev] == ["2026-12-01T20:00:00+01:00", "2026-12-08T20:00:00+01:00"]
    assert [k for k, _ in w] == ["end-from-description"]
    # bez okna (tryb --url) – wszystkie wystąpienia z reguły: od daty z JSON-LD do 15.12
    ev, _, _ = run("606639", {}, d)
    assert [e.id[-10:] for e in ev] == ["2026-12-01", "2026-12-08", "2026-12-15"]


def test_weekly_with_explicit_start():
    ev, _, _ = run("606640", {}, page("event_pub-quiz_weekly-od-do.html"))
    assert [e.start for e in ev] == ["2026-12-02T18:30:00+01:00", "2026-12-09T18:30:00+01:00"]


def test_weekly_list_mismatch_is_reported():
    d = page("event_christmas-jazz_weekly.html")  # w każdą sobotę (od 05.12 do 26.12.2026)
    # reguła: soboty 5.12 i 12.12; lista portalu pokazuje tylko 12.12 → zostaje tylko dzień potwierdzony przez oba
    days = {date(2026, 12, 12): card("607147", "w każdą sobotę (od 05.12 do 26.12.2026)", "Godz. 17:00")}
    ev, _, w = run("607147", days, d, window=(date(2026, 12, 5), date(2026, 12, 12)))
    assert [e.start for e in ev] == ["2026-12-12T17:00:00+01:00"]
    assert [k for k, _ in w] == ["list-mismatch", "end-from-description"]


def test_range_without_hour_is_one_span():
    ev, _, w = run("606086", {}, page("event_konkurs_range.html"))
    assert len(ev) == 1
    e = ev[0]
    assert (e.id, e.timeKnown, e.start, e.end) == (
        "trojmiasto-606086", False, "2026-11-28T00:00:00+01:00", "2026-12-05T23:59:00+01:00")
    assert (e.price.isFree, e.price.min) == (True, 0)


def test_range_with_hour_is_not_expanded():
    ev, _, w = run("597907", {}, page("event_i-like-chopin_range-hour.html"))
    assert len(ev) == 1 and ev[0].timeKnown is False and ev[0].raw.timeText == "godz. 19:00"
    assert ev[0].start == "2026-05-26T00:00:00+02:00"  # czas letni
    assert [k for k, _ in w] == ["time-range-ambiguous"]


def test_various_hours_text():
    ev, _, w = run("606119", {}, page("event_pikkuli_rozne.html"))
    assert len(ev) == 1 and ev[0].timeKnown is False
    assert ev[0].raw.timeText == "Godz. różne - sprawdź w opisie"
    assert ("time-unparsed" in {k for k, _ in w})


def test_free_with_reservation_and_forms_link():
    ev, _, _ = run("606761", {}, page("event_piknik_forms.html"))
    e = ev[0]
    assert (e.price.isFree, e.price.min, e.price.max) == (True, 0, 0)
    assert e.registrationRequired is True
    assert e.bookingUrl == "https://forms.gle/dg7t9PiwpamF9bKf7"


def test_invitation_price_stays_null_without_warning():
    ev, _, w = run("606733", {}, page("event_borusewicz_zaproszenie.html"))
    p = ev[0].price
    assert (p.min, p.max, p.isFree, p.raw) == (None, None, None, "na zaproszenie")
    assert w == []


def test_spectacle_page_uses_list_card_for_date():
    c = card("601794", "wtorek", "Godz. 17:00", category="spektakle", types=["spektakl teatralny", "teatr dla dzieci"],
             url="https://www.trojmiasto.pl/kultura/Bursztyn-przynosi-szczescie-ale-s4651.html?imp=601794", kids=True)
    ev, geo, _ = run("601794", {date(2026, 12, 1): c}, page("spectacle_bursztyn.html", "601794"))
    e = ev[0]
    assert (e.id, e.start, e.category) == ("trojmiasto-601794-2026-12-01", "2026-12-01T17:00:00+01:00", "teatr")
    assert e.url.endswith("?imp=601794")
    assert (e.venue.name, e.venue.address, geo) == ("GAK. Plama", "Gdańsk, Pilotów 11", "Pilotów 11, Gdańsk")
    assert (e.organizer, e.audience.groups, e.audience.familyFriendly) == ("Gdański Archipelag Kultury", ["dzieci"], None)


def test_card_only_event_when_page_has_no_details():
    c = card("607004", "5 grudnia 2026 - 2 lutego 2027", None, category="okolicznościowe", types=["pokaz"],
             url="https://www.trojmiasto.pl/odpalamy-swieta/", priceText="Wstęp wolny", place=None)
    ev, geo, _ = run("607004", {date(2026, 12, 5): c}, page("other_iluminacje_redirect.html"),
                     window=(date(2026, 12, 5), date(2026, 12, 5)), outdoor=True)
    e = ev[0]
    assert (e.id, e.timeKnown, e.end) == ("trojmiasto-607004", False, "2027-02-02T23:59:00+01:00")
    assert (e.venue.name, e.venue.address, geo) == ("Gdańsk", None, None)
    assert e.url == "https://www.trojmiasto.pl/odpalamy-swieta/"
    assert e.indoor is False and "plener" in e.tags


def test_card_weekday_span_and_per_day_hours():
    # „sobota - niedziela, Godz. 10:00, 15:00” bez strony szczegółów → zakres, timeKnown=false
    days = {date(2026, 12, 5): card("1", "sobota - niedziela", "Godz. 10:00, 15:00"),
            date(2026, 12, 6): card("1", "sobota - niedziela", "Godz. 10:00, 15:00")}
    ev, _, w = run("1", days, {"kind": "other"})
    assert len(ev) == 1 and (ev[0].start, ev[0].end) == ("2026-12-05T00:00:00+01:00", "2026-12-06T23:59:00+01:00")
    # ten sam spektakl na dwóch listach dziennych z różnymi godzinami
    days = {date(2026, 12, 5): card("2", "sobota", "Godz. 15:30, 19:00"),
            date(2026, 12, 6): card("2", "niedziela", "Godz. 18:00")}
    ev, _, _ = run("2", days, {"kind": "other"})
    assert [e.id for e in ev] == ["trojmiasto-2-2026-12-05-1530", "trojmiasto-2-2026-12-05-1900",
                                  "trojmiasto-2-2026-12-06"]


def test_card_with_unparseable_date_is_untimed():
    ev, _, w = run("3", {date(2026, 12, 5): card("3", "dziwny tekst", "Godz. 12:00")}, {"kind": "other"})
    assert ev[0].timeKnown is False and ev[0].start == "2026-12-05T00:00:00+01:00"
    assert "date-unparsed" in {k for k, _ in w}


def test_cancelled_event_is_skipped():
    d = page("event_juli-deak_saved.html")
    d["ld"]["eventStatus"] = "https://schema.org/EventCancelled"
    ev, _, w = run("603144", {}, d)
    assert ev == [] and w[0][0] == "cancelled"


# --- adapter (FakeHttp, bez sieci) --------------------------------------------------------
def _day_list(card_ids: list[str], total: int | None = None) -> str:
    """Lista dnia 2026-12-01 okrojona do wybranych kart (licznik „Znaleziono” = total)."""
    html = read_fixture(FX + "list_2026-12-01_p0.html")
    soup = BeautifulSoup(html, "lxml")
    for art in soup.select("#events-wrap article.event__item__container"):
        if art.select_one("[data-imp-id]")["data-imp-id"] not in card_ids:
            art.decompose()
    page_el = soup.select_one("[data-event-page]")
    page_el["data-event-count"] = page_el["data-page-count"] = str(len(card_ids))
    out = str(soup)
    return re.sub(r"Znaleziono\s*<strong>\d+</strong>", f"Znaleziono <strong>{total if total is not None else len(card_ids)}</strong>", out)


class _Http(FakeHttp):
    def __init__(self, raw: dict[str, str], fail: set[str] | None = None):
        super().__init__(pages={}, fail=fail)
        self.raw = raw

    def get(self, url, params=None):
        from scrapers.core.http import FetchError, Response
        self.requested.append(url)
        if url in self.fail or url not in self.raw:
            raise FetchError(f"{url}: HTTP 404 (fake)")
        return Response(url, 200, self.raw[url], True, 0.0)


def _adapter(fail=None, total=None, extra_ids=()):
    ids = ["606998", "592351", *extra_ids]
    lst = _day_list(ids, total)
    cards = {c["id"]: c for c in parse_list_page(lst)["cards"]}
    raw = {
        list_url("2026-12-01"): lst,
        list_url("2026-12-01", outdoor=True): _day_list([], 0),
        cards["606998"]["url"]: read_fixture(FX + "event_karaoke_dot-hour.html"),
        cards["592351"]["url"]: read_fixture(FX + "event_szaleni-naukowcy_3-hours.html"),
    }
    a = TrojmiastoAdapter(http=_Http(raw, {cards[i]["url"] for i in (fail or [])}))
    a.now = staticmethod(lambda: NOW)  # type: ignore[method-assign]
    return a


def test_adapter_complete_run():
    a = _adapter()
    r = a.fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert r.complete, r.incomplete_reasons()
    assert [e.id for e in r.events] == ["trojmiasto-592351-2026-12-01-0900", "trojmiasto-592351-2026-12-01-1100",
                                        "trojmiasto-592351-2026-12-01-1700", "trojmiasto-606998-2026-12-01"]
    assert not any("/_ajax/" in u for u in a.http.requested)
    karaoke = r.events[-1]
    assert (karaoke.category, karaoke.sourceCategory) == ("taniec", "imprezy rozrywkowe")
    payload = r.to_payload()
    assert payload["source"] == "trojmiasto" and payload["range"] == {"from": "2026-12-01", "to": "2026-12-01"}


def test_adapter_failed_detail_page_blocks_push():
    r = _adapter(fail=["606998"]).fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert not r.complete
    assert any(i.kind == "detail-fetch" and i.drops_event for i in r.issues)
    assert {e.id[:21] for e in r.events} == {"trojmiasto-592351-202"}  # reszta przebiegu poszła dalej


def test_adapter_count_mismatch_blocks_push():
    r = _adapter(total=3).fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert not r.complete and any(i.kind == "list-incomplete" for i in r.issues)


def test_adapter_failed_list_blocks_push_but_outdoor_list_does_not():
    a = _adapter()
    a.http.fail.add(list_url("2026-12-01", outdoor=True))
    r = a.fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert r.complete and r.events and all(e.indoor is None for e in r.events)
    a = _adapter()
    a.http.fail.add(list_url("2026-12-01"))
    r = a.fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert not r.complete and r.events == []


def test_adapter_limit_narrows():
    a = _adapter()
    a.limit = 1
    r = a.fetch(date(2026, 12, 1), date(2026, 12, 1))
    assert not r.complete and "--limit 1" in r.narrowing


def test_parse_files_offline_mode(tmp_path):
    from .conftest import FIXTURES
    r = TrojmiastoAdapter(http=_Http({})).parse_files([str(FIXTURES / FX / "event_joga_weekly.html")])
    assert len(r.events) == 3 and r.date_from == date(2026, 12, 1)


def test_spectacle_page_without_list_card():
    # tryb --url / --html: sama strona spektaklu, bez karty z listy dziennej
    ev, geo, _ = run("601794", {}, page("spectacle_bursztyn.html", "601794"))
    assert ev, "strona spektaklu powinna dać wydarzenie także bez karty"
    e = ev[0]
    assert e.url.endswith("?imp=601794")
    assert (e.venue.name, geo) == ("GAK. Plama", "Pilotów 11, Gdańsk")
