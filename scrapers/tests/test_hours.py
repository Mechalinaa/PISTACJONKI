"""Godziny: format godzin, reguły z opisu, rozwijanie zakresów, koniec, godziny otwarcia, zmiana czasu.

Każda reguła ma przypadki negatywne – gdy tekst nie mówi wprost, kiedy wydarzenie się odbywa, nic nie rozwijamy.
"""
from __future__ import annotations

from datetime import date, datetime, time

import pytest

from scrapers.core.event import TZ, validate_event_dict
from scrapers.core.hours import end_from_description, extract_day_rules, extract_opening_hours, parse_duration
from scrapers.core.occurrences import (
    Occurrence, apply_description_rules, apply_description_schedule, apply_end_inference, build_occurrences,
    resolve_schedule,
)
from scrapers.core.pl import extract_schedule, parse_time_text
from scrapers.trojmiasto.normalize import normalize as tm_normalize
from scrapers.trojmiasto.normalize import spectacle_time_text

NOW = datetime(2026, 12, 1, 12, 0, tzinfo=TZ)


def collect():
    issues: list[tuple[str, str]] = []
    return issues, lambda kind, msg: issues.append((kind, msg))


def _slots(ti):
    return [(s.start, s.end) for s in ti.slots]


# --- format godzin ---------------------------------------------------------------
@pytest.mark.parametrize("text,slots", [
    ("17.30", [(time(17, 30), None)]),
    ("godz. 17.30", [(time(17, 30), None)]),
    ("godz. 10:00 - 17:00", [(time(10), time(17))]),
    ("Godz. 10:00 -21:00", [(time(10), time(21))]),
    ("godz. 9:00 - 18:00", [(time(9), time(18))]),
    ("9.00-15.00", [(time(9), time(15))]),
    ("godz. 11:00, i 15:00", [(time(11), None), (time(15), None)]),
    # impreza przez północ: koniec następnego dnia
    ("godz. 19:00 - 02:00", [(time(19), time(2))]),
    ("21:00-00:00", [(time(21), time(0))]),
])
def test_time_formats(text, slots):
    ti = parse_time_text(text)
    assert ti.kind == "slots" and _slots(ti) == slots


@pytest.mark.parametrize("text", ["18:00-17:00", "20:00 - 07:00", "10:00-10:00", "17.30-25.00"])
def test_backwards_range_is_not_guessed(text):
    # koniec przed startem i nie „w nocy” (≤ 06:00) → błąd źródła, nie zgadujemy
    assert parse_time_text(text).kind == "unknown"


def test_weekly_header_and_weekday_forms():
    ti = parse_time_text("środy 15:30")
    assert (ti.kind, ti.weekdays, _slots(ti)) == ("weekly", [2], [(time(15, 30), None)])
    # „wtorek - piątek” bez godziny to nie reguła godzinowa
    assert parse_time_text("wtorek - piątek").kind == "unknown"


def test_overnight_occurrence_ends_next_day():
    (o,) = build_occurrences("single", [date(2026, 12, 5)], parse_time_text("godz. 19:00 - 02:00"), lambda *_: None)
    assert (o.start.isoformat(), o.end.isoformat(), o.time_known) == (
        "2026-12-05T19:00:00+01:00", "2026-12-06T02:00:00+01:00", True)


# --- reguły z opisu ------------------------------------------------------------------
def _rules(text):
    return [(sorted(r.weekdays), [(s.start, s.end) for s in r.slots], r.labelled) for r in extract_day_rules(text)]


@pytest.mark.parametrize("text,expected", [
    ("Koncert odbywa się codziennie o 19:00. Miejsce: SARP", [(list(range(7)), [(time(19), None)], False)]),
    ("W każdą środę i piątek o godzinie 12:00 zapraszamy", [([2, 4], [(time(12), None)], False)]),
    ("Kiedy: 1-20 grudnia, od wtorku do niedzieli (wtorek-piątek, godz. 17.30; sobota-niedziela, godz. 14.30)",
     [([1, 2, 3, 4], [(time(17, 30), None)], False), ([5, 6], [(time(14, 30), None)], False)]),
    ("Kiedy: każdy poniedziałek od 28 września 2026, godz. 17:00 Gdzie: Studio",
     [([0], [(time(17), None)], True)]),
    ("Treningi będą się odbywać w każdą środę do 16 grudnia 2026 w godzinach 18:00-20:00 (czasem do 21:00)",
     [([2], [(time(18), time(20))], False)]),
    ("Sobota: 9:00 - 21:00 Niedziela: 10:00 - 20:00", [([5], [(time(9), time(21))], False),
                                                       ([6], [(time(10), time(20))], False)]),
    ("Zajęcia w soboty godz. 18.00 - 20.00", [([5], [(time(18), time(20))], False)]),
    ("Data i czas: każdy czwartek, 12:00-22:00", [([3], [(time(12), time(22))], True)]),
    ("Kiedy: Każdy piątek, godz. 21:00-00:00", [([4], [(time(21), time(0))], True)]),
])
def test_day_rules(text, expected):
    assert _rules(text) == expected


@pytest.mark.parametrize("text", [
    "W środę 2 grudnia o 18:00 w Filii Gdańskiej zobaczymy seans",   # jeden termin, nie reguła
    "spektakl w niedzielę o 19:00",                                   # pojedynczy dzień bez „każdą”
    "Terminy pokazów: poniedziałek–piątek: godz. 20:00 i 21:45, sobota: godz. 20:00 i 22:15. "
    "Harmonogram może ulegać zmianom.",                               # źródło zastrzega zmiany
    "Wtorek - Piątek, 1 grudnia - 4 grudnia godz. 10:00",             # data między dniami a godziną
    "Codziennie w godzinach otwarcia biblioteki.",                    # bez godziny
    "",
    None,
])
def test_day_rules_negative(text):
    assert extract_day_rules(text) == []


def _span(lo, hi, tinfo):
    return build_occurrences("range", [lo, hi], tinfo, lambda *_: None)


def test_rule_expands_range_when_header_agrees():
    lo, hi = date(2026, 12, 1), date(2026, 12, 4)
    ti = parse_time_text("godz. 17:30")
    issues, warn = collect()
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti,
                                   "Kiedy: 1-20 grudnia (wtorek-piątek, godz. 17.30; sobota-niedziela, godz. 14.30)",
                                   "teatr", warn)
    assert [(o.start.isoformat(), o.id_suffix, o.time_known) for o in occs] == [
        (f"2026-12-0{d}T17:30:00+01:00", f"2026-12-0{d}", True) for d in (1, 2, 3, 4)]
    assert [k for k, _ in issues] == ["time-from-rule"]


def test_rule_with_other_hour_than_header_is_not_used():
    # nagłówek 20:00, a reguła daje niedzielę 19:30 → sprzeczne źródło, nie rozwijamy
    lo, hi = date(2026, 12, 5), date(2026, 12, 6)
    ti = parse_time_text("godz. 20:00")
    issues, warn = collect()
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti,
                                   "Pokazy: sobota: godz. 20:00, niedziela: godz. 19:30", "inne", warn)
    assert len(occs) == 1 and not occs[0].time_known and occs[0].id_suffix is None
    assert [k for k, _ in issues] == ["rule-mismatch"]


def test_unlabelled_rule_without_header_hour_is_not_used():
    # „codziennie o godz. 18:00 otwieranie okienek” – część programu jarmarku, a nie godzina jarmarku
    lo, hi = date(2026, 11, 20), date(2026, 12, 23)
    ti = parse_time_text(None)
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti,
                                   "Od 1 do 23 grudnia codziennie o godz. 18:00 przy ul. Bogusławskiego odbywać się "
                                   "będzie otwieranie okienek adwentowych.", "inne", lambda *_: None)
    assert len(occs) == 1 and not occs[0].time_known


def test_header_pointing_to_description_allows_weekday_table():
    lo, hi = date(2026, 12, 5), date(2026, 12, 6)
    ti = parse_time_text("Godz. różne - sprawdź w opisie")
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti,
                                   "5 i 6 grudnia (sobota i niedziela) Sobota: 9:00 - 21:00 Niedziela: 10:00 - 20:00",
                                   "warsztaty", lambda *_: None)
    assert [(o.start.isoformat(), o.end.isoformat()) for o in occs] == [
        ("2026-12-05T09:00:00+01:00", "2026-12-05T21:00:00+01:00"),
        ("2026-12-06T10:00:00+01:00", "2026-12-06T20:00:00+01:00")]


def test_conflicting_rules_and_exhibitions_are_not_expanded():
    lo, hi = date(2026, 12, 1), date(2026, 12, 9)
    ti = parse_time_text("godz. 12:00")
    issues, warn = collect()
    text = "W każdą środę o godz. 12:00. Codziennie o 12:00 i 15:00."
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti, text, "spotkanie", warn)
    assert len(occs) == 1 and not occs[0].time_known and [k for k, _ in issues] == ["rule-conflict"]
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti, "Wystawa czynna codziennie o 12:00",
                                   "wystawa", lambda *_: None)
    assert len(occs) == 1 and not occs[0].time_known


def test_range_with_one_hour_and_no_rule_stays_one_span():
    # „I like Chopin”: 26 maja - 31 grudnia, godz. 19:00, opis nie mówi, w które dni → bez zmian
    lo, hi = date(2026, 5, 26), date(2026, 12, 31)
    ti = parse_time_text("godz. 19:00")
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti,
                                   "Koncerty przy świecach I like Chopin to niezwykła okazja …", "muzyka",
                                   lambda *_: None)
    assert len(occs) == 1 and occs[0].id_suffix is None and not occs[0].time_known


@pytest.mark.parametrize("lo,hi,before,after,switch", [
    # marzec 2026: zmiana na czas letni w nocy 28/29.03
    (date(2026, 3, 27), date(2026, 3, 31), "+01:00", "+02:00", date(2026, 3, 29)),
    # październik 2026: powrót do czasu zimowego w nocy 24/25.10
    (date(2026, 10, 23), date(2026, 10, 27), "+02:00", "+01:00", date(2026, 10, 25)),
])
def test_daily_rule_across_dst_change(lo, hi, before, after, switch):
    ti = parse_time_text("godz. 19:00")
    occs = apply_description_rules(_span(lo, hi, ti), "range", [lo, hi], ti, "Koncert odbywa się codziennie o 19:00.",
                                   "muzyka", lambda *_: None)
    assert len(occs) == (hi - lo).days + 1
    for o in occs:
        assert o.start.strftime("%H:%M") == "19:00"
        assert o.start.isoformat().endswith(before if o.start.date() < switch else after)


def test_duration_across_dst_change_is_real_time():
    # 25.10.2026 01:00 czasu letniego + 3 h = 03:00 czasu zimowego (o 03:00 CEST zegar cofa się na 02:00 CET);
    # dodanie do „godziny na zegarze” dałoby błędne 04:00
    o = Occurrence(datetime(2026, 10, 25, 1, 0, tzinfo=TZ), None, True, "2026-10-25")
    apply_end_inference([o], "Czas trwania: 3 godziny", lambda *_: None)
    assert o.start.isoformat() == "2026-10-25T01:00:00+02:00"
    assert o.end.isoformat() == "2026-10-25T03:00:00+01:00"


# --- harmonogram z opisu -------------------------------------------------------------
def _entries(text):
    return [(e.day, e.month, e.year, e.slot.start, e.slot.end, e.ambiguous) for e in extract_schedule(text)]


@pytest.mark.parametrize("text,expected", [
    ("Repertuar: 07.12 20:00 „La Gradiva” … 14.12 20:30 „Odwilż”",
     [(7, 12, None, time(20), None, False), (14, 12, None, time(20, 30), None, False)]),
    ("Daty pokazów: 15.11 11:00 06.12 12:00 Bilety",
     [(15, 11, None, time(11), None, False), (6, 12, None, time(12), None, False)]),
    ("W sobotę i niedzielę 5 i 6 grudnia w godzinach 12:0020:00 Mikołaj będzie czekał",
     [(5, 12, None, time(12), time(20), False), (6, 12, None, time(12), time(20), False)]),
    ("Sobota, 5 grudnia, 10:00 lub 13:30 Niedziela, 6 grudnia, 11:00",
     [(5, 12, None, time(10), None, False), (5, 12, None, time(13, 30), None, False),
      (6, 12, None, time(11), None, False)]),
    ("Kiedy? 5.12.2026 r., godz. 11:00-12:30 Gdzie?", [(5, 12, 2026, time(11), time(12, 30), False)]),
    ("Program: 28.11.2026, 17:00 - Koncert 29.11-1.12.2026, 10:00 i 16:00 - I etap",
     [(28, 11, 2026, time(17), None, False), (1, 12, 2026, time(10), None, True), (1, 12, 2026, time(16), None, True)]),
])
def test_schedule_entries(text, expected):
    assert _entries(text) == expected


@pytest.mark.parametrize("text", [
    "w każdą środę do 16 grudnia 2026 w godzinach 18:00-20:00",   # „do <data>” to granica cyklu
    "Czas trwania: 16.10.20263.01.2027 Miejsce: GCSW",            # daty sklejone, nie godzina
    "Zapisy do 1 grudnia, godz. 12:00",                           # termin zapisów
    "1 grudnia - Nowy Port, godz. 17.00, plac",                   # miejsce między datą a godziną
])
def test_schedule_negative(text):
    assert extract_schedule(text) == []


def test_program_day_by_day_with_weekday_check():
    text = ("Program wydarzenia 4 grudnia (piątek) 16:15 – „Asteriks” – pokaz filmowy 5 grudnia (sobota) "
            "12:30 – „Skarpetki” 15:00 – warsztaty 6 grudnia (niedziela) 11:00 – spektakl")
    entries = extract_schedule(text)
    # „4 grudnia (piątek) 16:15” łapie też zwykły wzorzec „data → godzina”; duplikaty usuwa resolve_schedule
    assert sorted({(e.day, e.slot.start, e.weekday) for e in entries}) == [
        (4, time(16, 15), 4), (5, time(12, 30), 5), (5, time(15), 5), (6, time(11), 6)]
    sched = resolve_schedule(entries, date(2026, 12, 1), date(2026, 12, 9))
    assert [(d.day, s.start) for d, s, _ in sched] == [(4, time(16, 15)), (5, time(12, 30)), (5, time(15)),
                                                         (6, time(11))]
    # dzień tygodnia niezgodny z datą (5.12.2027 to niedziela, a nie sobota) → termin odrzucony
    sched = resolve_schedule(entries, date(2027, 12, 1), date(2027, 12, 9))
    assert [d for d, _, _ in sched] == []


def test_schedule_with_ambiguous_date_range_keeps_span():
    lo, hi = date(2026, 11, 28), date(2026, 12, 5)
    ti = parse_time_text(None)
    issues, warn = collect()
    text = ("Program: 28.11.2026, 17:00 - Koncert Inauguracyjny 29.11-1.12.2026, 10:00 i 16:00 - I etap "
            "2-3.12.2026, 10:00 i 16:00 - II etap 4.12.2026, 17:00 - Finał 5.12.2026, 17:00 - Gala")
    occs = apply_description_schedule(_span(lo, hi, ti), "range", [lo, hi], ti, text, "muzyka", warn)
    assert len(occs) == 1 and not occs[0].time_known
    assert [k for k, _ in issues] == ["schedule-partial"]


# --- koniec --------------------------------------------------------------------------
@pytest.mark.parametrize("text,start,end", [
    ("Czas trwania : 17:00-19:00 Koszt : 35 zł", time(17), time(19)),
    ("Kiedy? Sobota, 5 grudnia 2026, 9:00-17:30 Gdzie?", time(9), time(17, 30)),
    ("w godzinach 12:0020:00 na mostku", time(12), time(20)),
    # program dłuższy niż pierwszy blok – nie wiemy, czy przedział to całe wydarzenie
    ("Program: 13:00-16:00 - Aktywności 16:00 - Zumba 16:30-19:00 - Maraton", time(13), None),
    # dwa różne końce dla tej samej godziny startu
    ("5.12 10:00-13:00, 12.12 10:00-14:00", time(10), None),
    # przedział nie zaczyna się o godzinie wydarzenia
    ("Data i czas: każdy piątek, 18:00 - 21:00", time(19), None),
    ("brak godzin", time(19), None),
])
def test_end_from_description(text, start, end):
    assert end_from_description(text, start) == end


@pytest.mark.parametrize("text,minutes", [
    ("Czas trwania pokazu 109 min. Kategoria wiekowa od 7 lat", 109),
    ("czas trwania: 2 godziny (z przerwą)", 120),
    ("Czas trwania: 3 godziny i 15 minut, w tym jedna przerwa", 195),
    ("Czas trwania: 120 min. Liczba uczestników: 16 osób.", 120),
    ("Czas trwania: około 60 minut", None),                       # przybliżony – pomijamy
    ("Czas trwania zajęć to ok. 60 minut.", None),
    ("Czas trwania: 2 godziny dla dorosłych 1,5 godziny dla dzieci", None),
    ("„A” czas trwania: 145 min. „B” czas trwania: 108 min.", None),  # kilka filmów
    ("Czas trwania: 25.07-13.12.2026", None),                     # daty wystawy, nie czas trwania
    (None, None),
])
def test_parse_duration(text, minutes):
    d = parse_duration(text)
    assert (d.total_seconds() // 60 if d else None) == minutes


def test_end_inference_prefers_description_range_and_skips_known_ends():
    o1 = Occurrence(datetime(2026, 12, 6, 12, 30, tzinfo=TZ), None, True, "a")
    o2 = Occurrence(datetime(2026, 12, 6, 15, 0, tzinfo=TZ), datetime(2026, 12, 6, 16, 0, tzinfo=TZ), True, "b")
    o3 = Occurrence(datetime(2026, 12, 6, 0, 0, tzinfo=TZ), None, False, "c")
    apply_end_inference([o1, o2, o3], "termin | 6 grudnia 2026, godz. 12.30-13.30 czas trwania: 90 min",
                        lambda *_: None)
    assert o1.end.isoformat() == "2026-12-06T13:30:00+01:00"
    assert o2.end.isoformat() == "2026-12-06T16:00:00+01:00"
    assert o3.end is None  # bez godziny nie liczymy końca


# --- godziny otwarcia ----------------------------------------------------------------------
def test_opening_hours_from_header_without_days():
    ti = parse_time_text("godz. 10:00 - 17:00")
    assert extract_opening_hours(ti.slots, ti.raw, "Wystawa o dawnych gdańszczanach.") == {
        "from": "10:00", "to": "17:00", "days": None, "text": "godz. 10:00 - 17:00"}


@pytest.mark.parametrize("text,days", [
    ("Wystawa czynna: od 24 listopada 2026 do 29 stycznia 2027, od poniedziałku do piątku, godz. 12:00–20:00 Gdzie",
     ["mon", "tue", "wed", "thu", "fri"]),
    ("Wystawa czynna: 24.11.2026-10.01.2027, godz. 12:00-18:00 (z wyłączeniem poniedziałków) Przerwa",
     ["tue", "wed", "thu", "fri", "sat", "sun"]),
    ("Wystawa: 6.11 - 6.12.2026 (codziennie w godz. 10:00-21:00) Wstęp wolny", ["mon", "tue", "wed", "thu", "fri",
                                                                               "sat", "sun"]),
    ("Wystawa: 6.11 - 6.12.2026, godz. 10:00 - 21:00 Galeria Żak", None),
])
def test_opening_hours_from_description(text, days):
    oh = extract_opening_hours(None, None, text)
    assert oh is not None and oh["days"] == days
    assert (oh["from"], oh["to"]) in {("12:00", "20:00"), ("12:00", "18:00"), ("10:00", "21:00")}
    assert oh["text"].split()[0] in text  # fragment oryginału (od etykiety do przedziału godzin)


@pytest.mark.parametrize("text", [
    # różne godziny w różne dni – nie spłaszczamy do jednego przedziału
    "Godziny otwarcia: wtorek 10:00 - 17:00 środa 13:00 - 17:00 czwartek - niedziela 10:00 - 17:00",
    # sam wernisaż to nie godziny otwarcia
    "Wernisaż: 5 listopada 2026, godz. 18:00 Wystawa czynna: do 3 stycznia 2027 w dni powszednie do godz. 16:00",
    "Wystawę będzie można oglądać do 10 grudnia, w godzinach otwarcia Domu Sąsiedzkiego",
    None,
])
def test_opening_hours_negative(text):
    assert extract_opening_hours(None, None, text) is None


def test_opening_hours_header_conflicting_with_description_keeps_header_without_days():
    ti = parse_time_text("godz. 10:00 - 17:00")
    oh = extract_opening_hours(ti.slots, ti.raw, "Wystawa czynna od wtorku do niedzieli, godz. 11:00-18:00")
    assert oh == {"from": "10:00", "to": "17:00", "days": None, "text": "godz. 10:00 - 17:00"}


def test_opening_hours_validation():
    base = {
        "id": "x-1", "title": "t", "category": "wystawa", "start": "2026-12-01T00:00:00+01:00",
        "end": "2026-12-31T23:59:00+01:00", "url": "https://example.org/x", "fetchedAt": "2026-12-01T10:00:00+01:00",
        "timeKnown": False, "tags": [], "languages": [], "venue": {"name": "v"}, "price": {"currency": "PLN"},
        "source": {"name": "s", "url": "https://example.org/"}, "audience": {"groups": []}, "accessibility": {},
    }
    ok = dict(base, openingHours={"from": "10:00", "to": "17:00", "days": ["tue", "sun"], "text": "godz. 10-17"})
    assert validate_event_dict(ok) == []
    assert validate_event_dict(dict(base, openingHours=None)) == []
    bad_days = dict(base, openingHours={"from": "10:00", "to": "17:00", "days": ["pon"], "text": "x"})
    assert any("days" in e for e in validate_event_dict(bad_days))
    reversed_ = dict(base, openingHours={"from": "17:00", "to": "10:00", "days": None, "text": "x"})
    assert validate_event_dict(reversed_)
    timed = dict(base, timeKnown=True, start="2026-12-01T10:00:00+01:00", openingHours=ok["openingHours"])
    assert any("timeKnown" in e for e in validate_event_dict(timed))


# --- Trojmiasto.pl: repertuar teatru -----------------------------------------------------------
def _spectacle(date_text, time_text, kind="spectacle", description=None):
    return {"kind": kind, "id": "604228", "url": "https://www.trojmiasto.pl/kultura/Tonja-s3792.html",
            "title": "Tonja z Glimmerdalen", "types": ["teatr dla dzieci"], "dateText": date_text,
            "timeText": time_text, "place": None, "addressText": None, "addressNote": None, "organizer": None,
            "priceText": "50 zł", "description": description, "ld": None, "typeMains": ["spektakle"],
            "durationText": "czas trwania: 2 godziny (z przerwą)", "ticketInfoLinks": [], "buyLinks": []}


def _card(day_text, time_text):
    return {"id": "604228", "url": "https://www.trojmiasto.pl/kultura/Tonja-s3792.html?imp=604228",
            "title": "Tonja", "dayText": day_text, "timeText": time_text, "dateText": day_text,
            "category": "spektakle", "types": [], "priceText": None, "place": "Teatr Miniatura", "city": "Gdańsk",
            "kids": True, "imageUrl": None}


def test_spectacle_time_text_strips_stage_name():
    assert spectacle_time_text("godz. 10:00, 15:00 Teatr Miniatura - Wrzeszcz") == "godz. 10:00, 15:00"
    assert spectacle_time_text("godz. 19:00") == "godz. 19:00"
    assert spectacle_time_text(None) is None


def test_spectacle_run_expands_every_day_with_duration():
    days = {date(2026, 12, d): _card("wtorek - piątek", "Godz. 10:00") for d in (2, 3, 4)}
    issues, warn = collect()
    ev, _ = tm_normalize("604228", days,
                         _spectacle("Wtorek - Piątek, 1 grudnia - 4 grudnia", "godz. 10:00 Teatr Miniatura - Wrzeszcz"),
                         NOW, warn, (date(2026, 12, 2), date(2026, 12, 9)))
    assert [(e.id, e.start, e.end) for e in ev] == [
        (f"trojmiasto-604228-2026-12-0{d}", f"2026-12-0{d}T10:00:00+01:00", f"2026-12-0{d}T12:00:00+01:00")
        for d in (2, 3, 4)]
    assert all(e.timeKnown and e.seriesId == "trojmiasto-604228" for e in ev)
    # data ze strony („Wtorek - Piątek, 1 grudnia - …” bez roku) nie wystarcza – kształt i godzina z karty listy
    assert ev[0].raw.timeText == "Godz. 10:00"
    assert {k for k, _ in issues} >= {"time-from-repertoire", "end-from-description"}
    for e in ev:
        assert validate_event_dict(e.to_dict()) == []


def test_long_spectacle_run_and_event_pages_are_not_expanded():
    days = {date(2026, 12, 2): _card("1 - 20 grudnia 2026", "Godz. 10:00")}
    # > 14 dni – to nie jest krótka seria przedstawień
    ev, _ = tm_normalize("604228", days, _spectacle("1 - 20 grudnia 2026", "godz. 10:00"), NOW, lambda *_: None,
                         (date(2026, 12, 2), date(2026, 12, 9)))
    assert len(ev) == 1 and not ev[0].timeKnown and ev[0].id == "trojmiasto-604228"
    # zwykła strona wydarzenia z zakresem i jedną godziną – bez potwierdzenia, że codziennie
    ev, _ = tm_normalize("604228", days, _spectacle("1 - 4 grudnia 2026", "godz. 10:00", kind="event"), NOW,
                         lambda *_: None, (date(2026, 12, 2), date(2026, 12, 9)))
    assert len(ev) == 1 and not ev[0].timeKnown
