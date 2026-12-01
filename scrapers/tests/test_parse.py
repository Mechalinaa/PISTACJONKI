"""Parsery HTML GAK na zapisanych stronach (z zadania + własne fixtures)."""
import collections

import pytest

from scrapers.gak.parse import ParseError, detect_page_type, parse_event_page, parse_list_page

from .conftest import read_fixture


def test_saved_list_page_from_task():
    page = parse_list_page(read_fixture("list_2026-12_saved.html"))
    assert page["month"] == "12-2026"
    assert len(page["cards"]) == 43
    first = page["cards"][0]
    assert first["url"] == "https://gak.gda.pl/dolacz-do-zdolnej-oruni/"
    assert first["title"] == "Dołącz do ZDolnej Oruni"
    assert first["sourceCategory"] == "spotkanie"
    assert first["imageUrl"].startswith("https://gak.gda.pl/wp-content/uploads/")
    assert first["date"] == {"shape": "range", "parts": [(28, 1), (31, 12)], "text": "28 styczeń - 31 grudzień"}
    shapes = collections.Counter(c["date"]["shape"] for c in page["cards"])
    assert shapes["unknown"] == 0
    assert set(shapes) <= {"single", "list", "range"}
    # każda karta ma URL absolutny i kategorię
    assert all(c["url"].startswith("https://gak.gda.pl/") for c in page["cards"])
    assert all(c["sourceCategory"] for c in page["cards"])


def test_list_page_date_list_shape():
    page = parse_list_page(read_fixture("list_2026-12.html"))
    card = next(c for c in page["cards"] if "piatki-z-klasyka" in c["url"])
    assert card["date"]["shape"] == "list"
    assert card["date"]["parts"] == [(4, 9), (2, 10), (9, 10), (23, 10), (27, 11), (4, 12)]


def test_list_pages_other_months_parse_without_unknown_shapes():
    for name, month, n in (("list_2026-10.html", "10-2026", 61), ("list_2027-01.html", "01-2027", 4)):
        page = parse_list_page(read_fixture(name))
        assert page["month"] == month
        assert len(page["cards"]) == n
        assert all(c["date"]["shape"] != "unknown" for c in page["cards"])


def test_saved_event_page_from_task():
    d = parse_event_page(read_fixture("event_dolacz-do-zdolnej-oruni_saved.html"))
    assert d["postId"] == 29563
    assert d["url"] == "https://gak.gda.pl/dolacz-do-zdolnej-oruni/"
    assert d["title"] == "Dołącz do ZDolnej Oruni"
    assert d["sourceCategory"] == "spotkanie"
    assert d["logo"] == "stacjaoruniazdolnaorunia-full-logo.svg"
    assert d["dateText"] == "28.01.26 środa"
    assert d["timeText"] == "środy 15:30"
    assert d["priceText"] == "bezpłatny"          # element <div>, nie <li>
    assert d["addressText"] == "Orunia, Dworcowa 9"
    assert d["audienceText"] == "Dorośli , Młodzież , Seniorzy"
    assert d["description"].startswith("ZDolna Orunia Spotkania z pasją")
    assert "w każdą środę od godziny 15:30" in d["description"]
    assert d["extraText"] is None                 # „—” = brak
    assert d["imageUrl"] == "https://gak.gda.pl/wp-content/uploads/2026/01/ZDolna-Orunia-1.png"


def test_event_page_extra_info_sections_and_links():
    d = parse_event_page(read_fixture("event_weekend-mikolajkowy.html"))
    assert d["timeText"] == ""                    # pole jest, ale puste
    assert d["priceText"] == "0–15 zł"
    assert "Dostępność" in d["extraInfo"]
    assert any("bilety24.pl" in link["href"] for link in d["links"])


def test_event_page_empty_time():
    d = parse_event_page(read_fixture("event_radio-stogi.html"))
    assert d["sourceCategory"] == "online"
    assert d["timeText"] == ""


@pytest.mark.parametrize("name", [
    "event_bursztyn.html", "event_cyrk.html", "event_grupa-tworzymy.html", "event_kultura-laczy.html",
    "event_laka-siedmiu-kolorow.html", "event_piatki-z-klasyka.html", "event_pierniki-w-plamie.html",
    "event_seniorki.html", "event_spotkania-wilenskie.html", "event_tuwim.html", "event_zgielk.html",
])
def test_all_event_fixtures_have_core_fields(name):
    d = parse_event_page(read_fixture(name))
    assert isinstance(d["postId"], int)
    assert d["url"].startswith("https://gak.gda.pl/")
    assert d["title"]
    assert d["dateText"]
    assert d["addressText"]
    assert d["priceText"]
    assert d["sourceCategory"]


def test_not_an_event_page():
    with pytest.raises(ParseError):
        parse_event_page(read_fixture("list_2026-12.html"))


def test_detect_page_type():
    assert detect_page_type(read_fixture("list_2026-12.html")) == "list"
    assert detect_page_type(read_fixture("event_cyrk.html")) == "event"
    assert detect_page_type("<html></html>") == "unknown"
