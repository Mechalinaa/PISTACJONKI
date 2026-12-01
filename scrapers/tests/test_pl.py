"""Parsery polskich tekstów: daty, godziny, ceny, dzielnice."""
from datetime import date, time

import pytest

from scrapers.core.pl import (
    extract_schedule, match_district, month_from_name, parse_price_text, parse_short_date, parse_time_text,
)


@pytest.mark.parametrize("name,num", [
    ("styczeń", 1), ("luty", 2), ("marzec", 3), ("kwiecień", 4), ("maj", 5), ("czerwiec", 6),
    ("lipiec", 7), ("sierpień", 8), ("wrzesień", 9), ("październik", 10), ("listopad", 11),
    ("grudzień", 12), ("Grudzień", 12), ("grudnia", 12), ("pazdziernik", 10), (" stycznia ", 1),
])
def test_month_names(name, num):
    assert month_from_name(name) == num


def test_month_unknown():
    assert month_from_name("smarzec") is None


@pytest.mark.parametrize("text,expected", [
    ("28.01.26 środa", date(2026, 1, 28)),
    ("28.01.26 | środa", date(2026, 1, 28)),
    ("05.12.2026", date(2026, 12, 5)),
    ("1.2.27", date(2027, 2, 1)),
    ("31.02.26", None),
    ("", None),
    ("środa", None),
])
def test_short_date(text, expected):
    assert parse_short_date(text) == expected


def _slots(ti):
    return [(s.start, s.end) for s in ti.slots]


@pytest.mark.parametrize("text,slots", [
    ("18:00", [(time(18), None)]),
    ("godz. 18:00", [(time(18), None)]),
    ("18.00", [(time(18), None)]),
    ("od 10:00", [(time(10), None)]),
    ("18:00-20:00", [(time(18), time(20))]),
    ("17:00–19:00", [(time(17), time(19))]),
    ("17:00 — 19:00", [(time(17), time(19))]),
    ("12:00, 13:00 i 17:30", [(time(12), None), (time(13), None), (time(17, 30), None)]),
    ("17:30–18:30 oraz 19:00–20:00", [(time(17, 30), time(18, 30)), (time(19), time(20))]),
    ("start o 19:00", [(time(19), None)]),
])
def test_time_slots(text, slots):
    ti = parse_time_text(text)
    assert ti.kind == "slots"
    assert _slots(ti) == slots
    assert ti.raw == text


@pytest.mark.parametrize("text,weekdays,slots", [
    ("środy 15:30", [2], [(time(15, 30), None)]),
    ("w środy 15:30", [2], [(time(15, 30), None)]),
    ("każdą środę 15:30", [2], [(time(15, 30), None)]),
    ("wtorki i czwartki 17:00", [1, 3], [(time(17), None)]),
    ("poniedziałki, środy 10:00–12:00", [0, 2], [(time(10), time(12))]),
    ("soboty od 11:00", [5], [(time(11), None)]),
])
def test_time_weekly(text, weekdays, slots):
    ti = parse_time_text(text)
    assert ti.kind == "weekly"
    assert ti.weekdays == weekdays
    assert _slots(ti) == slots


def test_time_per_date():
    ti = parse_time_text("14:45 | 18:00")
    assert ti.kind == "per_date"
    assert [[(x.start, x.end) for x in slots] for slots in ti.per_date] == [[(time(14, 45), None)], [(time(18), None)]]
    assert parse_time_text("14:45 | wieczorem").kind == "unknown"


@pytest.mark.parametrize("text", ["wernisaż 18:00", "wernisaż: 18:00", "Wernisaż 18.00"])
def test_time_vernissage(text):
    ti = parse_time_text(text)
    assert ti.kind == "vernissage"
    assert _slots(ti) == [(time(18), None)]


@pytest.mark.parametrize("text", [
    "", None, "różne godziny", "do 18:00", "rano", "18:00-17:00", "co drugi poniedziałek 17:00",
    "środy i inne dni 15:30", "25:00", "wernisaż 18:00 i 19:00", "całą dobę", "brak wyznaczonych godzin",
    "film: 18:00, spacery: 13:00 i 15:00",
])
def test_time_unknown_never_guesses(text):
    ti = parse_time_text(text)
    assert ti.kind == "unknown"
    assert ti.slots == []


@pytest.mark.parametrize("text,mn,mx,free,reg", [
    ("bezpłatny", 0, 0, True, None),
    ("bezpłatny, zapisy", 0, 0, True, True),
    ("bezpłatny, bez zapisów", 0, 0, True, False),
    ("bezpłany, zapisy", 0, 0, True, True),     # literówka w źródle
    ("wstęp wolny", 0, 0, True, None),
    ("bilety 10 zł", 10, 10, False, None),
    ("30 zł", 30, 30, False, None),
    ("0–15 zł", 0, 15, None, None),          # mieszane: część darmowa → isFree nieznane
    ("10-15 zł", 10, 15, False, None),
    ("25,50 zł", 25.5, 25.5, False, None),
    ("bezpłatny / 20 zł", 0, 20, None, None),
    ("0 zł", 0, 0, True, None),
    ("cegiełka", None, None, None, None),     # nic nie wymyślamy
    ("", None, None, None, None),
])
def test_price(text, mn, mx, free, reg):
    p = parse_price_text(text)
    assert (p.min, p.max, p.isFree, p.registration) == (mn, mx, free, reg)
    assert p.raw == (text or None)


@pytest.mark.parametrize("seg,expected", [
    ("Orunia", "Orunia"),
    ("Gdańsk-Zaspa", "Zaspa"),
    ("Gdańsk Orunia", "Orunia"),
    ("Zaspa Młyniec", "Zaspa Młyniec"),
    ("Wrzeszcz Dolny", "Wrzeszcz Dolny"),
    ("Wyspa Sobieszewska", "Wyspa Sobieszewska"),
    ("Brzezno", "Brzezno"),
    ("Park Oruński", None),
    ("GAK. Plama", None),
    ("Gdańsk", None),
])
def test_district(seg, expected):
    assert match_district(seg) == expected


def _sched(text):
    return [(e.day, e.month, e.year, e.slot.start, e.slot.end) for e in extract_schedule(text)]


@pytest.mark.parametrize("text,expected", [
    ("Kiedy: 24 marca 2026, godz. 12:00–14:00 Gdzie: Gama", [(24, 3, 2026, time(12), time(14))]),
    ("Kiedy: 5 maja i 12 maja 2026, godz. 12:00–14:00",
     [(5, 5, 2026, time(12), time(14)), (12, 5, 2026, time(12), time(14))]),
    ("Kiedy: 17 i 24 listopada 2026, godz. 12:00–14:00",
     [(17, 11, 2026, time(12), time(14)), (24, 11, 2026, time(12), time(14))]),
    ("„Rzepka”\n28 października, godz. 17:30\nWnuczek", [(28, 10, None, time(17, 30), None)]),
    ("1 grudnia 2026, godzina 18.00", [(1, 12, 2026, time(18), None)]),
    ("Termin: 5 maja 2026, godz. 12:00", [(5, 5, 2026, time(12), None)]),
    ("Terminy: 17 i 24 listopada 2026, godz. 12:00-14:00",
     [(17, 11, 2026, time(12), time(14)), (24, 11, 2026, time(12), time(14))]),
])
def test_extract_schedule(text, expected):
    assert _sched(text) == expected


@pytest.mark.parametrize("text", [
    "Zapisy do 10 września, godz. 12:00 przez formularz",
    "Termin zgłoszeń: 3 grudnia 2026, godz. 23:59",
    "Termin zapisów: 3 grudnia 2026, godz. 12:00",
    "Termin nadsyłania prac: 3 grudnia 2026, godz. 12:00",
    "Spotkanie zaczyna się o godz. 18:00 w sali",          # brak daty
    "Zajęcia 12, godz. 18:00",                              # dzień bez miesiąca
    "5 grudnia 2026, godz. 20:00–18:00",                     # przedział wstecz
    "",
])
def test_extract_schedule_ignores(text):
    assert _sched(text) == []
