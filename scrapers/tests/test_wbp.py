"""Adapter WBP Gdańsk (wbpg.org.pl) – testy offline na zapisanych stronach (`fixtures/wbp/`)."""
from __future__ import annotations

from datetime import date, datetime

import pytest

from scrapers.core.event import TZ, validate_event_dict
from scrapers.core.http import FetchError, HttpStats, Response
from scrapers.wbp.adapter import WbpAdapter
from scrapers.wbp.normalize import (
    detect_age_min, detect_languages, detect_registration, extract_price_text, map_category, normalize, parse_dmy,
    split_address,
)
from scrapers.wbp.parse import (
    LIST_URL, detect_page_type, parse_calendar, parse_event_page, parse_filia_page, url_key,
)

from .conftest import read_fixture

NOW = datetime(2026, 12, 1, 12, 0, tzinfo=TZ)
FX = "wbp/"
EV = "https://wbpg.org.pl/wydarzenia/"
FILIA = "https://wbpg.org.pl/filia/"

EVENT_FILES = {
    f"{EV}lets-talk-konwersacje-po-angielsku/": "event_lets-talk-konwersacje-po-angielsku.html",
    f"{EV}wystawa-fotografii-macieja-kosycarza-kioski/": "event_wystawa-fotografii-macieja-kosycarza-kioski.html",
    f"{EV}festiwal-euroshorts-w-naszych-bibliotekach-70-filmow-z-31-krajow/":
        "event_festiwal-euroshorts-w-naszych-bibliotekach-70-filmow-z-31-krajow.html",
    f"{EV}baletowe-demi-plie-w-bibliotece-ratuszowej-3/": "event_baletowe-demi-plie-w-bibliotece-ratuszowej-3.html",
    f"{EV}skrocone-godziny-dzialania-biblioteki-na-grobli-2/": "event_skrocone-godziny-dzialania-biblioteki-na-grobli-2.html",
    f"{EV}36383/": "event_36383.html",
    f"{EV}warsztaty-rysunkowo-ksiazkowe/": "event_warsztaty-rysunkowo-ksiazkowe.html",
    f"{EV}wyklad-malgorzata-miesiak/": "event_wyklad-malgorzata-miesiak.html",
    f"{EV}spotkania-z-pania-bajka/": "event_spotkania-z-pania-bajka.html",
}
FILIA_FILES = {
    f"{FILIA}biblioteka-oliwska/": "filia_biblioteka-oliwska.html",
    f"{FILIA}filia-gdanska/": "filia_filia-gdanska.html",
    f"{FILIA}biblioteka-chelm/": "filia_biblioteka-chelm.html",
}


def page(name: str) -> dict:
    return parse_event_page(read_fixture(FX + name))


def filia(name: str) -> dict:
    return parse_filia_page(read_fixture(FX + name))


def run(detail, filia_info=None, entry=None, window=None):
    warnings: list[tuple[str, str]] = []
    events, geo = normalize(detail, entry, filia_info, NOW, lambda k, m: warnings.append((k, m)), window)
    for e in events:
        assert validate_event_dict(e.to_dict()) == [], e.id
    return events, geo, warnings


def calendar_html(entries: list[tuple[str, str, str]]) -> str:
    """Minimalna lista w formacie źródła: `var data = {RRRR:{MM: {DD: [{text,link},],},},};`."""
    tree: dict = {}
    for d, title, url in entries:
        y, m, dd = d.split("-")
        tree.setdefault(y, {}).setdefault(m, {}).setdefault(dd, []).append(f"{{text:'{title}',link:'{url}',}}")
    js = "".join(
        f"{y}:{{" + "".join(f"{m}: {{" + "".join(f"{dd}: [{''.join(it)}]," for dd, it in ds.items()) + "},"
                            for m, ds in ms.items()) + "},"
        for y, ms in tree.items())
    return f"<html><body class='page nadchodzace-wydarzenia'><script>var data = {{\n\n{js}\n}};</script></body></html>"


class FakeHttp:
    """Serwuje fixtures WBP; nieznany URL → FetchError (jak 404)."""

    def __init__(self, list_html: str, extra: dict[str, str] | None = None, fail: set[str] | None = None):
        self.raw = {LIST_URL: list_html}
        for url, name in {**EVENT_FILES, **FILIA_FILES, **(extra or {})}.items():
            self.raw[url] = read_fixture(FX + name)
        self.fail = fail or set()
        self.requested: list[str] = []
        self.stats = HttpStats()

    def get(self, url: str, params: dict | None = None) -> Response:
        self.requested.append(url)
        if url in self.fail or url not in self.raw:
            raise FetchError(f"{url}: HTTP 404 (fake)")
        return Response(url, 200, self.raw[url], True, 0.0)


def adapter(http, **kw) -> WbpAdapter:
    a = WbpAdapter(http=http, **kw)
    a.now = staticmethod(lambda: NOW)  # type: ignore[method-assign]
    return a


# --- parse: lista -----------------------------------------------------------------
def test_calendar_from_saved_list():
    html = read_fixture(FX + "list_nadchodzace_trimmed.html")
    assert detect_page_type(html) == "list"
    entries = parse_calendar(html)
    assert len(entries) > 200
    assert {"date": "2026-12-03", "title": "Let’s talk! Konwersacje po angielsku",
            "url": f"{EV}lets-talk-konwersacje-po-angielsku/"} in entries
    # emoji w slugu zostaje percent-encoded, jak w źródle
    assert any(e["url"].startswith(f"{EV}%F0%9F") or e["url"].startswith(f"{EV}%f0%9f") for e in entries)
    assert all(e["date"][:4] == "2026" for e in entries)


def test_calendar_missing_script():
    assert parse_calendar("<html><body>brak</body></html>") == []


def test_calendar_unescapes_quotes():
    html = calendar_html([("2026-12-05", "Bajka o Jasiu i Małgosi", f"{EV}x/")]).replace(
        "Bajka o Jasiu", "Bajka o \\'Jasiu\\'")
    assert parse_calendar(html)[0]["title"] == "Bajka o 'Jasiu' i Małgosi"


# --- parse: strona wydarzenia i filii -------------------------------------------------
def test_event_page_fields():
    d = page("event_lets-talk-konwersacje-po-angielsku.html")
    assert d["postId"] == "31093"
    assert d["url"] == f"{EV}lets-talk-konwersacje-po-angielsku/"
    assert d["title"] == "Let’s talk! Konwersacje po angielsku"
    assert d["audienceLabels"] == ["Wydarzenia dla dorosłych", "Wydarzenia dla młodzieży", "Wydarzenia dla seniorów"]
    assert d["filia"] == {"name": "Biblioteka Oliwska", "url": f"{FILIA}biblioteka-oliwska/"}
    assert (d["dateText"], d["timeText"], d["endDateText"]) == ("03.12.2026", "17:30", "03/12/2026")
    assert "*protected email*" not in d["description"]  # <noscript> z zaciemnionym mailem usunięty
    assert "💰Bezpłatnie" in d["description"]


def test_event_page_without_time_and_end():
    kioski = page("event_wystawa-fotografii-macieja-kosycarza-kioski.html")
    assert (kioski["dateText"], kioski["timeText"], kioski["endDateText"]) == ("01.12.2026", None, "31/12/2026")
    grobla = page("event_skrocone-godziny-dzialania-biblioteki-na-grobli-2.html")
    assert grobla["endDateText"] is None and grobla["audienceLabels"] == []


def test_filia_page_address_and_coords():
    assert filia("filia_biblioteka-oliwska.html") == {
        "name": "Biblioteka Oliwska", "address": "ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa",
        "coords": [54.4099275, 18.5642134]}
    assert detect_page_type(read_fixture(FX + "filia_filia-gdanska.html")) == "filia"


def test_url_key_variants():
    assert url_key("https://wbpg.org.pl/wydarzenia/36383") == url_key("http://www.wbpg.org.pl/wydarzenia/36383/")


# --- reguły pól -------------------------------------------------------------------------
@pytest.mark.parametrize("text,expected", [
    ("03.12.2026", date(2026, 12, 3)), ("31/12/2026", date(2026, 12, 31)), ("1.2.2027", date(2027, 2, 1)),
    ("31.02.2026", None), ("grudzień", None), (None, None),
])
def test_parse_dmy(text, expected):
    assert parse_dmy(text) == expected


@pytest.mark.parametrize("address,expected", [
    ("ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa", ("ul. Opata J. Rybińskiego 9", "Oliwa")),
    ("ul. Mariacka 42 80-833 Gdańsk Śródmieście", ("ul. Mariacka 42", "Śródmieście")),
    ("ul. Dragana 26, 80-807 Gdańsk", ("ul. Dragana 26", None)),
    ("Targ Rakowy 5/6", ("Targ Rakowy 5/6", None)),
    (None, (None, None)),
])
def test_split_address(address, expected):
    assert split_address(address) == expected


@pytest.mark.parametrize("text,raw", [
    ("Wstęp wolny!", "Wstęp wolny!"),
    ("Spotkanie potrwa godzinę. Zajęcia są bezpłatne. Zapraszamy!", "Zajęcia są bezpłatne."),
    ("Do wygrania jest 500 zł w konkursie.\nWstęp jest wolny", "Wstęp jest wolny"),
    ("Bilety: 20 zł, ulgowe 15 zł.", "Bilety: 20 zł, ulgowe 15 zł."),
    ("Zapraszamy na spotkanie z autorem.", None),
])
def test_extract_price_text(text, raw):
    assert extract_price_text(text) == raw


@pytest.mark.parametrize("title,text,expected", [
    ("Let’s talk! Konwersacje po angielsku", "", ["en"]),
    ("Klub", "Spotkania w języku ukraińskim dla dorosłych", ["uk"]),
    ("Казки", "Запрошуємо дітей та батьків на читання казок українською мовою в бібліотеці. Ласкаво просимо!", ["uk"]),
    ("Festiwal", "film o inwazji na Ukrainę i dorastaniu bez domu", []),
    ("Spotkanie autorskie", "Zapraszamy!", []),
])
def test_detect_languages(title, text, expected):
    assert detect_languages(title, text) == expected


@pytest.mark.parametrize("texts,expected", [
    (["Zabawa świąteczna dla dzieci w wieku 7-12 lat"], 7),
    (["Młodzież w wieku powyżej 7 lat zapraszamy"], 7),
    (["Zapraszamy młodzież od lat 16 i dorosłych"], 16),
    (["W każdą środę zapraszamy osoby 50+ na gimnastykę"], 50),
    (["dla dzieci 3-7 lat", "warsztaty dla dzieci w wieku 8-11 lat"], None),  # sprzeczne → null
    (["Spotkanie autorskie"], None),
])
def test_detect_age_min(texts, expected):
    assert detect_age_min(texts) == expected


@pytest.mark.parametrize("title,text,expected", [
    ("Wykład", "Obowiązują zapisy pod numerem telefonu", True),
    ("KONIEC ZAPISÓW/ Warsztaty", "", True),
    ("Gimnastyka", "Prosimy o telefoniczną deklarację udziału", True),
    ("Koncert", "Wstęp wolny, bez zapisów", False),
    ("Koncert", "Wstęp wolny!", None),
])
def test_detect_registration(title, text, expected):
    assert detect_registration(title, text) is expected


@pytest.mark.parametrize("title,labels,expected", [
    ("Spotkanie z Darią Kaszubowską", ["Wydarzenia dla dorosłych", "Wydarzenia literackie"], "literatura"),
    ("Wystawa fotografii Macieja Kosycarza – „Kioski”", [], "wystawa"),
    ("W obiektywie seniora – WERNISAŻ WYSTAWY", [], "wystawa"),
    ("Koncert świąteczny solistów", [], "muzyka"),
    ("Spektakl teatru Bajki Agi „Świąteczny psikus”", [], "teatr"),
    ("Festiwal EUROSHORTS w naszych bibliotekach", [], "film"),
    ("Baletowe demi-plié w Bibliotece Ratuszowej", [], "sport"),
    ("Koło szachowe – cykl zajęć", [], "sport"),
    ("Kreatywne warsztaty dla dzieci 8-11 lat", [], "warsztaty"),
    ("Za drzwiami prosektorium: Kryminał vs. Rzeczywistość. Wykład", [], "nauka"),
    ("Let’s talk! Konwersacje po angielsku", [], "nauka"),
    ("Gratka dla gracza – gry planszowe", [], "spotkanie"),
    ("Prezent z półki Mikołaja", [], "spotkanie"),
    ("Ozdoby choinkowe", [], "inne"),
])
def test_map_category(title, labels, expected):
    assert map_category(title, labels) == expected


# --- normalizacja na prawdziwych stronach ------------------------------------------------
def test_lets_talk_single_occurrence():
    entry = {"date": "2026-12-03", "title": "x", "url": f"{EV}lets-talk-konwersacje-po-angielsku/"}
    (e,), geo, warnings = run(page("event_lets-talk-konwersacje-po-angielsku.html"),
                              filia("filia_biblioteka-oliwska.html"), entry)
    assert e.id == "wbp-31093-2026-12-03"
    # pole „godzina” = 17:30, opis „17:30-18:30” → koniec z treści strony
    assert (e.start, e.end, e.timeKnown) == ("2026-12-03T17:30:00+01:00", "2026-12-03T18:30:00+01:00", True)
    assert e.seriesId is None
    assert e.languages == ["en"]
    assert (e.price.isFree, e.price.min, e.price.max) == (True, 0, 0)
    assert "Bezpłatnie" in e.price.raw
    assert e.registrationRequired is True
    assert e.bookingUrl == "https://nc.wbpg.org.pl/index.php/apps/forms/SSq6FGZoS6gdw5Tm"
    assert e.indoor is True
    assert e.audience.groups == ["dorosli", "mlodziez", "seniorzy"]
    assert (e.audience.seniorFriendly, e.audience.familyFriendly, e.audience.ageMin) == (True, None, 16)
    assert e.venue.name == "Biblioteka Oliwska"
    assert e.venue.address == "ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa"
    assert e.venue.district == "Oliwa"
    assert (e.venue.lat, e.venue.lng) == (54.409928, 18.564213)  # ze strony filii, bez Nominatim
    assert geo is None
    assert e.raw.dateText == "03.12.2026 – 03/12/2026" and e.raw.timeText == "17:30"
    assert e.sourceCategory == "Wydarzenia dla dorosłych, Wydarzenia dla młodzieży, Wydarzenia dla seniorów"
    assert e.category == "nauka"
    assert e.accessibility.wheelchair is None and e.accessibility.raw is None
    assert e.url == f"{EV}lets-talk-konwersacje-po-angielsku/"
    assert not [w for w in warnings if w[0] == "date-mismatch"]


def test_exhibition_span_without_time():
    (e,), geo, warnings = run(page("event_wystawa-fotografii-macieja-kosycarza-kioski.html"),
                              filia("filia_biblioteka-chelm.html"))
    assert e.id == "wbp-37104"  # przedział: bez sufiksu daty
    assert (e.start, e.end, e.timeKnown) == ("2026-12-01T00:00:00+01:00", "2026-12-31T23:59:00+01:00", False)
    assert e.category == "wystawa" and e.indoor is True
    assert e.price.raw is None and e.price.isFree is None  # strona nie mówi nic o cenie
    assert e.raw.timeText is None


def test_range_with_hour_is_one_untimed_event():
    (e,), _, warnings = run(page("event_festiwal-euroshorts-w-naszych-bibliotekach-70-filmow-z-31-krajow.html"),
                            filia("filia_filia-gdanska.html"))
    assert e.id == "wbp-36846"
    assert (e.start[:10], e.end[:10], e.timeKnown) == ("2026-12-02", "2026-12-04", False)
    assert ("time-range-ambiguous" in {k for k, _ in warnings})
    assert e.price.isFree is True and "500" not in (e.price.raw or "")  # nagroda w konkursie to nie cena
    assert e.category == "film"


def test_dot_time_and_seniors():
    (e,), geo, _ = run(page("event_baletowe-demi-plie-w-bibliotece-ratuszowej-3.html"))
    assert e.start == "2026-12-02T11:45:00+01:00" and e.timeKnown
    assert e.category == "sport"
    assert e.audience.seniorFriendly is True and e.audience.ageMin == 50
    assert e.price.isFree is True
    assert e.registrationRequired is True  # „telefoniczna deklaracja udziału”
    # bez strony filii: nazwa z paska bocznego, brak adresu i współrzędnych
    assert e.venue.name == "Biblioteka Ratuszowa" and e.venue.address is None and geo is None


def test_window_filters_occurrences():
    events, _, _ = run(page("event_lets-talk-konwersacje-po-angielsku.html"), window=(date(2026, 12, 4), date(2026, 12, 8)))
    assert events == []
    events, _, _ = run(page("event_wystawa-fotografii-macieja-kosycarza-kioski.html"),
                       window=(date(2026, 12, 20), date(2026, 12, 21)))
    assert [e.id for e in events] == ["wbp-37104"]  # wystawa trwa w oknie


def test_date_mismatch_with_calendar_uses_page():
    entry = {"date": "2026-12-10", "title": "x", "url": "x"}
    (e,), _, warnings = run(page("event_36383.html"), entry=entry)
    assert e.start.startswith("2026-12-03")
    assert ("date-mismatch" in {k for k, _ in warnings})


def test_free_ticket_and_registration_from_lecture():
    (e,), _, _ = run(page("event_wyklad-malgorzata-miesiak.html"))
    assert e.price.isFree is True
    assert e.registrationRequired is True
    assert e.timeKnown and e.start.endswith("T18:00:00+01:00")


def test_children_workshop_with_closed_registration():
    (e,), _, _ = run(page("event_warsztaty-rysunkowo-ksiazkowe.html"), filia("filia_biblioteka-oliwska.html"))
    assert e.audience.groups == ["dzieci", "mlodziez"]
    assert e.audience.ageMin == 7
    assert e.registrationRequired is True
    assert e.category == "warsztaty"


# --- adapter ------------------------------------------------------------------------------
def _calendar_for(*names: tuple[str, str]) -> str:
    return calendar_html([(d, "t", url) for d, url in names])


def test_fetch_complete_run_and_skips():
    cal = _calendar_for(
        ("2026-12-03", f"{EV}lets-talk-konwersacje-po-angielsku/"),
        ("2026-12-01", f"{EV}wystawa-fotografii-macieja-kosycarza-kioski/"),
        ("2026-12-02", f"{EV}skrocone-godziny-dzialania-biblioteki-na-grobli-2/"),  # komunikat
        ("2026-12-02", f"{EV}baletowe-demi-plie-w-bibliotece-ratuszowej-3/"),
        ("2026-09-01", f"{EV}spotkania-z-pania-bajka/"),  # w lookbacku, ale strona mówi 02.12 → w zakresie
        ("2026-06-01", f"{EV}36383/"),  # poza lookbackiem – nie pobieramy
        ("2027-01-10", f"{EV}wyklad-malgorzata-miesiak/"),  # po zakresie
    )
    http = FakeHttp(cal)
    result = adapter(http).fetch(date(2026, 12, 1), date(2026, 12, 8))
    ids = [e.id for e in result.events]
    assert ids == ["wbp-37104", "wbp-32610-2026-12-02", "wbp-35428-2026-12-02", "wbp-31093-2026-12-03"]
    assert result.complete, result.incomplete_reasons()
    assert {i.kind for i in result.issues} >= {"not-event", "date-mismatch"}
    assert f"{EV}36383/" not in http.requested and f"{EV}wyklad-malgorzata-miesiak/" not in http.requested
    # strona filii pobrana raz, mimo dwóch wydarzeń w tej samej filii
    assert http.requested.count(f"{FILIA}biblioteka-oliwska/") == 1
    # geokodowanie tylko tam, gdzie nie ma współrzędnych ze strony filii
    assert result.geo_queries["wbp-31093-2026-12-03"] is None
    payload = result.to_payload()
    assert payload["source"] == "wbp" and payload["range"] == {"from": "2026-12-01", "to": "2026-12-08"}
    for ev in payload["events"]:
        assert validate_event_dict(ev) == []


def test_lookback_finds_running_exhibition():
    cal = _calendar_for(("2026-12-01", f"{EV}wystawa-fotografii-macieja-kosycarza-kioski/"))
    result = adapter(FakeHttp(cal)).fetch(date(2026, 12, 20), date(2026, 12, 22))
    assert [e.id for e in result.events] == ["wbp-37104"]
    result = adapter(FakeHttp(cal), lookback_days=5).fetch(date(2026, 12, 20), date(2026, 12, 22))
    assert result.events == []


def test_detail_failure_blocks_push():
    cal = _calendar_for(("2026-12-03", f"{EV}lets-talk-konwersacje-po-angielsku/"),
                        ("2026-12-04", f"{EV}nie-istnieje/"))
    result = adapter(FakeHttp(cal)).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert [e.id for e in result.events] == ["wbp-31093-2026-12-03"]
    assert not result.complete
    assert any("nie-istnieje" in r for r in result.incomplete_reasons())


def test_list_failure_blocks_push():
    http = FakeHttp("<html></html>", fail={LIST_URL})
    result = adapter(http).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert result.events == [] and not result.complete
    result = adapter(FakeHttp("<html>brak kalendarza</html>")).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert not result.complete and result.issues[0].kind == "list-parse"


def test_limit_narrows_result():
    cal = _calendar_for(("2026-12-03", f"{EV}lets-talk-konwersacje-po-angielsku/"),
                        ("2026-12-02", f"{EV}baletowe-demi-plie-w-bibliotece-ratuszowej-3/"))
    result = adapter(FakeHttp(cal), limit=1).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert len(result.events) == 1 and not result.complete
    assert result.narrowing == ["--limit 1"]


def test_cancelled_event_skipped():
    html = read_fixture(FX + "event_36383.html").replace(
        "Spotkanie autorskie z Martą Nowicką-Gawior</h1>", "WYDARZENIE ODWOŁANE. Spotkanie autorskie</h1>")
    cal = _calendar_for(("2026-12-03", f"{EV}odwolane/"))
    http = FakeHttp(cal)
    http.raw[f"{EV}odwolane/"] = html
    result = adapter(http).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert result.events == [] and result.complete
    assert [i.kind for i in result.issues] == ["cancelled"]


def test_filia_failure_keeps_event_without_coords():
    cal = _calendar_for(("2026-12-03", f"{EV}lets-talk-konwersacje-po-angielsku/"))
    http = FakeHttp(cal, fail={f"{FILIA}biblioteka-oliwska/"})
    result = adapter(http).fetch(date(2026, 12, 1), date(2026, 12, 8))
    (e,) = result.events
    assert e.venue.name == "Biblioteka Oliwska" and e.venue.lat is None
    assert result.complete  # brak adresu nie gubi wydarzenia
    assert "filia-fetch" in {i.kind for i in result.issues}


def test_parse_files_offline(tmp_path):
    paths = []
    for name in ("list_nadchodzace_trimmed.html", "event_lets-talk-konwersacje-po-angielsku.html"):
        p = tmp_path / name
        p.write_text(read_fixture(FX + name), "utf-8")
        paths.append(str(p))
    http = FakeHttp("<html></html>")
    result = adapter(http).parse_files(paths)
    assert [e.id for e in result.events] == ["wbp-31093-2026-12-03"]
    assert not result.complete  # tryb --html nigdy nie jest „kompletny”


# --- reguły dodane po przebiegu na żywo (2026-12-01) -------------------------------------
from scrapers.wbp.normalize import clean_time_text, find_branch  # noqa: E402
from scrapers.wbp.parse import parse_branch_names  # noqa: E402

BRANCHES = {"Biblioteka Babie Lato": f"{FILIA}biblioteka-babie-lato/", "Biblioteka Ratuszowa": None,
            "Biblioteka Główna": None, "Filia Gdańska": f"{FILIA}filia-gdanska/", "American Corner Gdańsk": None}


def test_branch_names_from_list_filter():
    names = parse_branch_names(read_fixture(FX + "list_nadchodzace_trimmed.html"))
    assert "Biblioteka Babie Lato" in names and "Biblioteka pod Kotem i Myszą" in names
    assert not any("(" in n for n in names)


@pytest.mark.parametrize("title,text,expected", [
    ("Kamishibai", "przyjmujemy zapisy w siedzibie Biblioteki Babie Lato.", "Biblioteka Babie Lato"),
    ("Wystawa", "Serdecznie zapraszamy do Biblioteki Ratuszowej!", "Biblioteka Ratuszowa"),
    ("Spotkanie w Filii Gdańskiej", "potem w Bibliotece Głównej", "Filia Gdańska"),  # tytuł ma pierwszeństwo
    ("Spotkanie", "w Bibliotece Głównej i w Bibliotece Ratuszowej", None),  # dwie filie → nie zgadujemy
    ("Spotkanie", "w bibliotece", None),
])
def test_find_branch(title, text, expected):
    found = find_branch(title, text, BRANCHES)
    assert (found or {}).get("name") == expected


@pytest.mark.parametrize("text,expected", [("12;00", "12:00"), ("18: 00", "18:00"), ("17.30", "17.30"), (None, None)])
def test_clean_time_text(text, expected):
    assert clean_time_text(text) == expected


@pytest.mark.parametrize("text,raw,free", [
    ("Wstęp: Wolny!\n#Koncert #WstępWolny", "Wstęp: Wolny!", True),
    ("Wstęp jest wolny, ale obowiązują zapisy.", "Wstęp jest wolny, ale obowiązują zapisy.", True),
    ("poprzedzone krótkim wstępem na temat projektu", None, None),
    ("ile kosztuje kremacja świnki morskiej?", None, None),
    ("zgoda na nieodpłatne fotografowanie uczestników", None, None),
])
def test_price_sentences_after_live_run(text, raw, free):
    from scrapers.wbp.normalize import FREE_ENTRY
    from scrapers.core.pl import parse_price_text
    assert extract_price_text(text) == raw
    if raw:
        assert parse_price_text(FREE_ENTRY.sub(r"wstęp \1", raw)).isFree is free


def test_language_only_for_the_activity_not_the_collection():
    d = page("event_festiwal-filmowy-euroshorts.html")
    assert "książki po angielsku" in d["description"]
    (e, *_), _, _ = run(d)
    assert e.languages == []
    assert detect_languages("Klub", "Spotkania klubu prowadzone są w języku angielskim.") == ["en"]


def test_venue_from_text_when_sidebar_has_no_branch():
    cal = _calendar_for(("2026-12-07", f"{EV}kamishibai/"))
    http = FakeHttp(cal, extra={f"{EV}kamishibai/": "event_kamishibai-bez-filii.html"})
    a = adapter(http)
    a.branches = dict(BRANCHES)
    result = a.fetch(date(2026, 12, 1), date(2026, 12, 8))
    (e,) = result.events
    assert e.venue.name == "Biblioteka Babie Lato" and e.timeKnown and e.start.endswith("T17:00:00+01:00")
    assert "venue-from-text" in {i.kind for i in result.issues}
    assert result.complete


def test_page_without_branch_outside_window_does_not_block():
    # Roszpunka (23.09) – w lookbacku, bez pola „Filia” i bez nazwy filii w treści: poza oknem → po prostu brak
    cal = _calendar_for(("2026-09-23", f"{EV}roszpunka/"))
    http = FakeHttp(cal, extra={f"{EV}roszpunka/": "event_teatrzyk-roszpunka-bez-filii.html"})
    result = adapter(http).fetch(date(2026, 12, 1), date(2026, 12, 8))
    assert result.events == [] and result.complete
    # ta sama strona w oknie: pomijamy z ostrzeżeniem no-venue, ale bez blokady --push
    result = adapter(FakeHttp(cal, extra={f"{EV}roszpunka/": "event_teatrzyk-roszpunka-bez-filii.html"})).fetch(
        date(2026, 9, 20), date(2026, 9, 25))
    assert result.events == [] and result.complete
    assert [i.kind for i in result.issues] == ["no-venue"]


@pytest.mark.parametrize("title,notice", [
    ("Ankieta – Kogo chcielibyście/chciałybyście spotkać w Bibliotece Oliwskiej?", True),
    ("Przerwa świąteczno-noworoczna w pracy biblioteki", True),
    ("Skrócone godziny działania Biblioteki na Grobli", True),
    ("31 sierpnia Biblioteka Lawendowa będzie nieczynna", True),
    ("31.08.2026 – biblioteka zamknięta", True),
    ("Spotkanie autorskie z Pauliną Hendel", False),
    ("Gratka dla gracza – gry planszowe", False),
])
def test_notice_titles(title, notice):
    from scrapers.wbp.normalize import NOTICE
    assert bool(NOTICE.search(title)) is notice
