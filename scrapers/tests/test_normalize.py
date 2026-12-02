"""Normalizacja GAK: lata dla dat z listy, wystąpienia, adresy, grupy, placówki."""
from datetime import date, datetime

import pytest

from scrapers.core.event import TZ
from scrapers.core.pl import parse_time_text
from scrapers.gak.normalize import (
    booking_url, build_occurrences, geocode_query, normalize, organizer_from_logo, parse_audience,
    parse_venue, resolve_card_dates,
)
from scrapers.gak.parse import parse_event_page, parse_list_page, url_key

from .conftest import read_fixture

FETCHED = datetime(2026, 12, 1, 12, 0, tzinfo=TZ)


def collect():
    issues = []
    return issues, lambda kind, msg: issues.append((kind, msg))


def card(shape, parts, text="x"):
    return {"shape": shape, "parts": parts, "text": text}


# --- lata ------------------------------------------------------------------
def test_range_across_new_year_anchored_by_detail_date():
    _, warn = collect()
    shape, dates = resolve_card_dates(card("range", [(5, 11), (3, 1)]), date(2026, 11, 5), (2026, 12), warn)
    assert shape == "range"
    assert dates == [date(2026, 11, 5), date(2027, 1, 3)]


def test_range_year_from_listing_month_when_no_detail():
    _, warn = collect()
    # lista styczeń 2027, wydarzenie od listopada → listopad 2026
    assert resolve_card_dates(card("range", [(26, 11), (28, 2)]), None, (2027, 1), warn)[1] == [
        date(2026, 11, 26), date(2027, 2, 28)]
    # lista grudzień 2026, zakres styczeń–grudzień → 2026
    assert resolve_card_dates(card("range", [(28, 1), (31, 12)]), None, (2026, 12), warn)[1] == [
        date(2026, 1, 28), date(2026, 12, 31)]


def test_date_list_rolls_over_year():
    _, warn = collect()
    shape, dates = resolve_card_dates(card("list", [(14, 12), (28, 12), (11, 1)]), date(2026, 12, 14), None, warn)
    assert shape == "list"
    assert dates == [date(2026, 12, 14), date(2026, 12, 28), date(2027, 1, 11)]


def test_detail_date_mismatch_warns_and_uses_listing_month():
    issues, warn = collect()
    _, dates = resolve_card_dates(card("single", [(5, 12)]), date(2026, 12, 6), (2026, 12), warn)
    assert dates == [date(2026, 12, 5)]
    assert issues and issues[0][0] == "date-mismatch"


def test_no_card_falls_back_to_detail_date():
    _, warn = collect()
    assert resolve_card_dates(None, date(2026, 1, 28), None, warn) == ("single", [date(2026, 1, 28)])


def test_unknown_everything():
    _, warn = collect()
    assert resolve_card_dates(card("unknown", []), None, None, warn) == ("unknown", [])


# --- wystąpienia ------------------------------------------------------------
def test_weekly_rule_expands_only_matching_weekdays():
    _, warn = collect()
    occ = build_occurrences("range", [date(2026, 12, 1), date(2026, 12, 15)], parse_time_text("środy 15:30"), warn)
    assert [o.start.isoformat() for o in occ] == ["2026-12-02T15:30:00+01:00", "2026-12-09T15:30:00+01:00"]
    assert all(o.time_known for o in occ)


def test_range_with_plain_time_is_one_untimed_event():
    _, warn = collect()
    occ = build_occurrences("range", [date(2026, 3, 4), date(2026, 12, 16)], parse_time_text("18:00-20:00"), warn)
    assert len(occ) == 1
    o = occ[0]
    assert not o.time_known
    assert o.start.isoformat() == "2026-03-04T00:00:00+01:00"
    assert o.end.isoformat() == "2026-12-16T23:59:00+01:00"
    assert o.id_suffix is None


def test_vernissage_on_range():
    _, warn = collect()
    occ = build_occurrences("range", [date(2026, 11, 5), date(2027, 1, 3)], parse_time_text("wernisaż 18:00"), warn)
    assert len(occ) == 2
    assert occ[0].start.isoformat() == "2026-11-05T18:00:00+01:00" and occ[0].time_known
    assert occ[0].title_suffix == " – wernisaż"
    assert not occ[1].time_known and occ[1].end.date() == date(2027, 1, 3)


def test_multiple_sessions_same_day_get_time_suffix():
    _, warn = collect()
    occ = build_occurrences("single", [date(2026, 12, 14)], parse_time_text("17:30–18:30 oraz 19:00–20:00"), warn)
    assert [o.id_suffix for o in occ] == ["2026-12-14-1730", "2026-12-14-1900"]
    assert occ[1].end.isoformat() == "2026-12-14T20:00:00+01:00"


def test_per_date_times_pair_with_listed_dates():
    _, warn = collect()
    occ = build_occurrences("list", [date(2026, 10, 24), date(2026, 10, 27)], parse_time_text("14:45 | 18:00"), warn)
    assert [o.start.isoformat() for o in occ] == ["2026-10-24T14:45:00+02:00", "2026-10-27T18:00:00+01:00"]


def test_per_date_count_mismatch_is_not_guessed():
    issues, warn = collect()
    occ = build_occurrences("list", [date(2026, 10, 24), date(2026, 10, 27), date(2026, 10, 30)],
                            parse_time_text("14:45 | 18:00"), warn)
    assert all(not o.time_known for o in occ) and len(occ) == 3 and issues


def test_weekly_rule_on_wrong_weekday_is_not_guessed():
    issues, warn = collect()
    occ = build_occurrences("single", [date(2026, 12, 3)], parse_time_text("środy 15:30"), warn)  # czwartek
    assert len(occ) == 1 and not occ[0].time_known
    assert occ[0].start.isoformat() == "2026-12-03T00:00:00+01:00"
    assert issues


def test_summer_time_offset():
    _, warn = collect()
    occ = build_occurrences("single", [date(2026, 7, 1)], parse_time_text("18:00"), warn)
    assert occ[0].start.isoformat() == "2026-07-01T18:00:00+02:00"


# --- adres / venue ----------------------------------------------------------
@pytest.mark.parametrize("address,name,district,geo", [
    ("GAK. Plama, ul. Pilotów 11, Gdańsk-Zaspa", "GAK Plama", "Zaspa", "Pilotów 11, Zaspa, Gdańsk"),
    ("Orunia, Dworcowa 9", "GAK Stacja Orunia", "Orunia", "Dworcowa 9, Orunia, Gdańsk"),
    ("Gama GAK, ul. Starowiejska 15/16", "GAK Gama", "Letnica", "Starowiejska 15/16, Letnica, Gdańsk"),
    ("Park Oruński, Nowiny 2B", "Park Oruński", "Orunia", "Nowiny 2B, Orunia, Gdańsk"),
    ("Stryjewskiego 25, Stogi", "GAK Dom Sztuki", "Stogi", "Stryjewskiego 25, Stogi, Gdańsk"),
    ("ul. Starowiejska 15/16 [wejście od Uczniowskiej 10], Letnica", "GAK Gama", "Letnica",
     "Starowiejska 15/16, Letnica, Gdańsk"),
    ("Dom Literatury, ul. Długa 35, Gdańsk", "Dom Literatury", None, "Długa 35, Gdańsk"),
    ("Stara Wędzarnia, Nadwiślańska 79, Wyspa Sobieszewska", "Stara Wędzarnia", "Wyspa Sobieszewska",
     "Nadwiślańska 79, Wyspa Sobieszewska, Gdańsk"),
])
def test_parse_venue(address, name, district, geo):
    _, warn = collect()
    venue, q = parse_venue(address, warn)
    assert (venue.name, venue.district, q) == (name, district, geo)
    assert venue.address == address  # oryginał zostaje


@pytest.mark.parametrize("address", [
    "GAK Plama, GAK Gama, GAK Winda",
    "domy kultury GAK: Zaspa, Orunia, Wrzeszcz, Brzeźno, Letnica, Stogi",
])
def test_multi_venue_is_not_geocoded(address):
    _, warn = collect()
    venue, q = parse_venue(address, warn)
    assert venue.name == address and venue.district is None and q is None


def test_geocode_query_strips_prefixes():
    assert geocode_query("ul. Racławicka 17 (wejście od Klonowicza)", "Wrzeszcz") == "Racławicka 17, Wrzeszcz, Gdańsk"
    assert geocode_query("al. Grunwaldzka 5", None) == "aleja Grunwaldzka 5, Gdańsk"
    assert geocode_query(None, "Zaspa") is None


def test_audience_with_source_typos():
    issues, warn = collect()
    groups, unknown = parse_audience("Dzieci , Famillijne , Młodzież , osoby g/Głuche , Kosmici", warn)
    assert groups == ["dzieci", "rodziny", "mlodziez", "gluchi"]
    assert unknown == ["Kosmici"] and issues


@pytest.mark.parametrize("logo,expected", [
    ("plama-full-logo.svg", "GAK Plama"),
    ("gakplama-full-logo.svg", "GAK Plama"),
    ("gamaplamawinda-full-logo.svg", "GAK Gama, GAK Plama, GAK Winda"),
    ("stacjaoruniazdolnaorunia-full-logo.svg", "GAK Stacja Orunia"),
    ("domsztukistudiogak-full-logo.svg", "GAK Dom Sztuki, GAK Studio"),
    ("wilnowgdańsku-full-logo.svg", None),
    (None, None),
])
def test_organizer_from_logo(logo, expected):
    assert organizer_from_logo(logo) == expected


def test_booking_url_only_when_unambiguous():
    assert booking_url([{"href": "https://forms.gle/abc"}, {"href": "mailto:x@gak.gda.pl"}]) == "https://forms.gle/abc"
    assert booking_url([{"href": "https://forms.office.com/e/a"}, {"href": "https://forms.office.com/e/b"}]) is None
    assert booking_url([{"href": "https://gak.gda.pl/inne/"}]) is None


# --- całe wydarzenia z fixtures -------------------------------------------
def _card_for(url):
    cards = {url_key(c["url"]): c for c in parse_list_page(read_fixture("list_2026-12.html"))["cards"]}
    return cards[url_key(url)]


def run(fixture, window=None):
    issues, warn = collect()
    d = parse_event_page(read_fixture(fixture))
    events, geo = normalize(d, _card_for(d["url"]), FETCHED, warn, (2026, 12), window)
    return events, issues


def test_zdolna_orunia_weekly_series_in_window():
    events, _ = run("event_dolacz-do-zdolnej-oruni_saved.html", (date(2026, 12, 1), date(2026, 12, 14)))
    assert [e.id for e in events] == ["gak-29563-2026-12-02", "gak-29563-2026-12-09"]
    e = events[0]
    assert e.start == "2026-12-02T15:30:00+01:00" and e.timeKnown and e.end is None
    assert e.seriesId == "gak-29563"
    assert e.category == "spotkanie" and e.sourceCategory == "spotkanie"
    assert e.price.isFree is True and e.price.min == 0 and e.price.raw == "bezpłatny"
    assert e.registrationRequired is None  # źródło nie mówi o zapisach
    assert e.audience.groups == ["dorosli", "mlodziez", "seniorzy"] and e.audience.seniorFriendly is True
    assert e.audience.familyFriendly is None
    assert e.raw.timeText == "środy 15:30" and e.raw.dateText == "28 styczeń - 31 grudzień"
    assert e.url == "https://gak.gda.pl/dolacz-do-zdolnej-oruni/"
    assert e.languages == [] and e.indoor is None  # GAK tego nie podaje
    assert not e.validate()


def test_zdolna_orunia_whole_series_has_wednesdays_only():
    events, _ = run("event_dolacz-do-zdolnej-oruni_saved.html")
    assert len(events) == 49  # środy od 28.01.2026 do 30.12.2026
    assert all(datetime.fromisoformat(e.start).weekday() == 2 for e in events)


def test_piatki_z_klasyka_explicit_dates():
    events, _ = run("event_piatki-z-klasyka.html")
    assert [e.start for e in events] == [
        "2026-09-04T18:00:00+02:00", "2026-10-02T18:00:00+02:00", "2026-10-09T18:00:00+02:00",
        "2026-10-23T18:00:00+02:00", "2026-11-27T18:00:00+01:00", "2026-12-04T18:00:00+01:00"]
    assert {e.seriesId for e in events} == {"gak-32529"}
    assert events[0].registrationRequired is True
    assert events[0].category == "muzyka"
    assert events[0].venue.name == "GAK Scena Muzyczna"


def test_zgielk_exhibition_with_vernissage_across_year():
    events, _ = run("event_zgielk.html")
    assert [(e.id, e.timeKnown) for e in events] == [("gak-33421-2026-11-05", True), ("gak-33421", False)]
    assert events[0].title.endswith("– wernisaż")
    assert events[1].end == "2027-01-03T23:59:00+01:00"
    assert events[1].category == "wystawa"


def test_window_keeps_spanning_exhibition_but_not_past_vernissage():
    events, _ = run("event_zgielk.html", (date(2026, 12, 1), date(2026, 12, 7)))
    assert [e.id for e in events] == ["gak-33421"]


def test_pierniki_two_sessions():
    events, _ = run("event_pierniki-w-plamie.html")
    assert [(e.id, e.start, e.end) for e in events] == [
        ("gak-33809-2026-12-14-1730", "2026-12-14T17:30:00+01:00", "2026-12-14T18:30:00+01:00"),
        ("gak-33809-2026-12-14-1900", "2026-12-14T19:00:00+01:00", "2026-12-14T20:00:00+01:00")]
    assert events[0].seriesId == "gak-33809"


def test_mixed_price_and_booking():
    events, issues = run("event_weekend-mikolajkowy.html")
    e = events[0]
    assert (e.price.min, e.price.max, e.price.isFree) == (0, 15, None)
    assert e.category == "film" and e.sourceCategory == "kino"
    assert e.bookingUrl and "bilety24.pl" in e.bookingUrl
    assert e.accessibility.raw.startswith("Na zewnątrz budynku")
    # pole „godzina” puste, ale opis ma program dzień po dniu („4 grudnia (piątek) 16:15 – …”) → 8 wystąpień
    assert e.raw.timeText is None and all(x.timeKnown for x in events)
    assert [x.start[5:16] for x in events] == [
        "12-04T16:15", "12-05T12:30", "12-05T15:00", "12-05T16:00",
        "12-06T11:00", "12-06T13:00", "12-06T14:15", "12-06T15:50"]
    assert events[1].id == "gak-33876-2026-12-05-1230" and {x.seriesId for x in events} == {"gak-33876"}
    assert any(k == "time-from-description" for k, _ in issues)


def test_unparsed_time_uses_schedule_from_description():
    # pole „godzina”: „różne godziny”; opis: „3 października 2026, godz. 10:00–13:00” itd.
    events, issues = run("event_kultura-laczy.html")
    assert len(events) == 12 and all(e.timeKnown for e in events)
    assert events[0].start == "2026-10-03T10:00:00+02:00" and events[0].end == "2026-10-03T13:00:00+02:00"
    # „17 i 24 października 2026” → dwa dni
    assert {"gak-33209-2026-10-17", "gak-33209-2026-10-24"} <= {e.id for e in events}
    # dwa terminy 6 grudnia → sufiksy godzin
    assert [e.id for e in events if "2026-12-06" in e.id] == ["gak-33209-2026-12-06-1000", "gak-33209-2026-12-06-1300"]
    assert {e.seriesId for e in events} == {"gak-33209"}
    assert events[0].raw.timeText == "różne godziny"  # oryginał pola zostaje
    kinds = [k for k, _ in issues]
    assert "time-unparsed" in kinds and "time-from-description" in kinds


def test_misleading_header_time_replaced_by_description_schedule():
    # pole „godzina”: „od 10:00”, a opis: „Kiedy: 1 grudnia 2026, godz. 12:00–14:00”
    events, _ = run("event_seniorki.html", (date(2026, 12, 1), date(2026, 12, 31)))
    assert [(e.id, e.start, e.end) for e in events] == [
        ("gak-30551-2026-12-01", "2026-12-01T12:00:00+01:00", "2026-12-01T14:00:00+01:00"),
        ("gak-30551-2026-12-15", "2026-12-15T12:00:00+01:00", "2026-12-15T14:00:00+01:00")]
    assert events[0].raw.timeText == "od 10:00"


def test_schedule_without_year_and_out_of_range_dates():
    # Tuwim: „16 września, godz. 17:30”… (bez roku); opis ma też 8.12, ale karta kończy się 06.12
    events, issues = run("event_tuwim.html")
    assert events[0].start == "2026-09-16T17:30:00+02:00"
    assert "gak-32590-2026-10-19" in {e.id for e in events} and events[3].start.endswith("17:00:00+02:00")
    assert not any("2026-12-08" in e.id for e in events)
    assert any(k == "schedule-out-of-range" and "08.12" in m for k, m in issues)


def test_exhibition_is_not_replaced_by_vernissage_from_description():
    events, issues = run("event_laka-siedmiu-kolorow.html")
    assert [(e.id, e.timeKnown) for e in events] == [("gak-33707-2026-11-26", True), ("gak-33707", False)]
    assert not any(k == "time-from-description" for k, _ in issues)


def test_weekly_rule_from_description_expands_range():
    # „04 marzec - 16 grudzień”, godzina „18:00-20:00”, opis: „w każdą środę do 16 grudnia 2026 w godzinach
    # 18:00-20:00” – reguła z opisu zgodna z nagłówkiem → środy w zakresie
    events, issues = run("event_cyrk.html", (date(2026, 12, 1), date(2026, 12, 14)))
    assert [(e.id, e.start, e.end) for e in events] == [
        ("gak-30067-2026-12-02", "2026-12-02T18:00:00+01:00", "2026-12-02T20:00:00+01:00"),
        ("gak-30067-2026-12-09", "2026-12-09T18:00:00+01:00", "2026-12-09T20:00:00+01:00")]
    assert {e.seriesId for e in events} == {"gak-30067"}
    assert any(k == "time-from-rule" for k, _ in issues)
    assert not any(k == "time-range-ambiguous" for k, _ in issues)
    # cały cykl: tylko środy, w czasie letnim offset +02:00
    events, _ = run("event_cyrk.html")
    assert {date.fromisoformat(e.start[:10]).weekday() for e in events} == {2}
    assert events[0].start == "2026-03-04T18:00:00+01:00"
    assert any(e.start == "2026-06-03T18:00:00+02:00" for e in events)


def test_paid_single_event():
    events, _ = run("event_bursztyn.html")
    (e,) = events
    assert e.price.min == 10 and e.price.isFree is False and e.price.raw == "bilety 10 zł"
    assert e.timeKnown and e.start.endswith("18:00:00+01:00")


def test_online_event():
    events, _ = run("event_radio-stogi.html")
    assert all(e.isOnline is True for e in events)
    assert all(e.category == "inne" and e.sourceCategory == "online" for e in events)


def test_kino_per_date_times_from_october_list():
    issues, warn = collect()
    d = parse_event_page(read_fixture("event_kino-kaszpirowski.html"))
    cards = {url_key(c["url"]): c for c in parse_list_page(read_fixture("list_2026-10.html"))["cards"]}
    events, _ = normalize(d, cards[url_key(d["url"])], FETCHED, warn, (2026, 10))
    assert [(e.start, e.timeKnown) for e in events] == [
        ("2026-10-24T14:45:00+02:00", True), ("2026-10-27T18:00:00+01:00", True)]
    assert events[0].price.min == 15 and events[0].category == "film"
    assert not issues


def test_labelled_weekly_rule_without_header_time():
    # Radio Stogi: zakres 28.09–07.12, pole „godzina” puste, opis: „Kiedy: każdy poniedziałek od 28 września 2026,
    # godz. 17:00” – „od 28 września” to granica cyklu (nie pojedynczy termin), reguła stoi przy „Kiedy:”
    events, issues = run("event_radio-stogi.html", (date(2026, 12, 1), date(2026, 12, 9)))
    assert [(e.id, e.start) for e in events] == [("gak-33169-2026-12-07", "2026-12-07T17:00:00+01:00")]
    assert not any(k == "schedule-partial" for k, _ in issues)


def test_header_times_missing_from_schedule_block_replacement():
    from scrapers.gak.normalize import apply_description_schedule
    issues = []
    tinfo = parse_time_text("film: 18:00, spacery: 13:00 i 15:00")
    occs = build_occurrences("single", [date(2026, 10, 16)], tinfo, lambda *a: None)
    out = apply_description_schedule(occs, "single", [date(2026, 10, 16)], tinfo,
                                     "Kiedy: 16 października 2026, godz. 18:00 – film", "kino",
                                     lambda k, m: issues.append(k))
    assert out == occs and not out[0].time_known
    assert issues == ["schedule-partial"]
    # gdy harmonogram ma wszystkie godziny z pola – zamiana
    out = apply_description_schedule(occs, "single", [date(2026, 10, 16)], tinfo,
                                     "16 października 2026, godz. 18:00; 16 października 2026, godz. 13:00; "
                                     "16 października 2026, godz. 15:00", "kino", lambda *a: None)
    assert [o.start.strftime("%H:%M") for o in out] == ["13:00", "15:00", "18:00"]
