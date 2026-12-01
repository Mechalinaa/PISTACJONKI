"""Deterministyczne parsery polskich tekstów: miesiące, dni tygodnia, godziny, ceny, dzielnice.

Zasada: parser zwraca wynik tylko, gdy cały tekst został jednoznacznie rozpoznany.
Jeśli zostaje cokolwiek nierozpoznanego → wynik „unknown” (nigdy nie zgadujemy).
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass, field
from datetime import date, time

# --- miesiące -------------------------------------------------------------
_MONTHS = {
    1: ("styczeń", "stycznia", "sty"),
    2: ("luty", "lutego", "lut"),
    3: ("marzec", "marca", "mar"),
    4: ("kwiecień", "kwietnia", "kwi"),
    5: ("maj", "maja"),
    6: ("czerwiec", "czerwca", "cze"),
    7: ("lipiec", "lipca", "lip"),
    8: ("sierpień", "sierpnia", "sie"),
    9: ("wrzesień", "września", "wrz"),
    10: ("październik", "października", "paź"),
    11: ("listopad", "listopada", "lis"),
    12: ("grudzień", "grudnia", "gru"),
}
MONTH_BY_NAME = {name: num for num, names in _MONTHS.items() for name in names}


def strip_accents(s: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", s) if not unicodedata.combining(c)).replace("ł", "l").replace("Ł", "L")


_MONTH_BY_ASCII = {strip_accents(k): v for k, v in MONTH_BY_NAME.items()}


def month_from_name(name: str) -> int | None:
    n = name.strip().lower().rstrip(".")
    return MONTH_BY_NAME.get(n) or _MONTH_BY_ASCII.get(strip_accents(n))


# --- dni tygodnia (0 = poniedziałek) --------------------------------------
_WEEKDAY_FORMS = {
    0: ("poniedziałek", "poniedziałki", "poniedziałków", "pon"),
    1: ("wtorek", "wtorki", "wtorków", "wt"),
    2: ("środa", "środy", "środę", "śr"),
    3: ("czwartek", "czwartki", "czwartków", "czw"),
    4: ("piątek", "piątki", "piątków", "pt"),
    5: ("sobota", "soboty", "sobotę", "sob"),
    6: ("niedziela", "niedziele", "niedzielę", "niedz", "nd"),
}
WEEKDAY_BY_NAME = {f: d for d, forms in _WEEKDAY_FORMS.items() for f in forms}


def normalize_space(s: str | None) -> str:
    return re.sub(r"\s+", " ", (s or "").replace("\xa0", " ")).strip()


def normalize_dashes(s: str) -> str:
    return re.sub(r"\s*[-‐‑‒–—]\s*", "–", s)


# --- daty -----------------------------------------------------------------
_SHORT_DATE = re.compile(r"(\d{1,2})\.(\d{1,2})\.(\d{2}|\d{4})\b")


def parse_short_date(text: str) -> date | None:
    """'28.01.26' / '28.01.2026' (+ ewentualny dzień tygodnia) -> date."""
    m = _SHORT_DATE.search(text or "")
    if not m:
        return None
    d, mo, y = int(m.group(1)), int(m.group(2)), int(m.group(3))
    if y < 100:
        y += 2000
    try:
        return date(y, mo, d)
    except ValueError:
        return None


def weekday_from_text(text: str) -> int | None:
    for token in re.findall(r"[a-ząćęłńóśźż]+", (text or "").lower()):
        if token in WEEKDAY_BY_NAME and len(token) > 3:
            return WEEKDAY_BY_NAME[token]
    return None


# --- godziny --------------------------------------------------------------
_T = r"(?:[01]?\d|2[0-3])[:.][0-5]\d"
_TIME_RE = re.compile(_T)


def _to_time(s: str) -> time:
    h, m = re.split(r"[:.]", s)
    return time(int(h), int(m))


@dataclass
class Slot:
    start: time
    end: time | None = None


@dataclass
class TimeInfo:
    """Wynik parsowania pola „godzina”.

    kind:
      - 'slots'      – jedna lub kilka konkretnych godzin/przedziałów tego samego dnia
      - 'weekly'     – reguła cotygodniowa: `weekdays` + `slots` („środy 15:30”)
      - 'vernissage' – „wernisaż 18:00”: godzina dotyczy tylko pierwszego dnia
      - 'per_date'   – „14:45 | 18:00”: osobne godziny dla kolejnych dat (w `per_date`)
      - 'unknown'    – brak / nie da się jednoznacznie odczytać
    """
    kind: str
    slots: list[Slot] = field(default_factory=list)
    weekdays: list[int] = field(default_factory=list)
    raw: str | None = None
    per_date: list[list[Slot]] = field(default_factory=list)


_SLOT = rf"(?:od\s+)?({_T})(?:\s*–\s*({_T}))?"
_SLOT_RE = re.compile(rf"^{_SLOT}$")
_SEP = re.compile(r"\s*(?:,|;|\bi\b|\boraz\b|/)\s*")


def _parse_slots(text: str) -> list[Slot] | None:
    parts = [p for p in _SEP.split(text) if p]
    slots: list[Slot] = []
    for p in parts:
        m = _SLOT_RE.match(p.strip())
        if not m:
            return None
        start = _to_time(m.group(1))
        end = _to_time(m.group(2)) if m.group(2) else None
        if end is not None and end <= start:
            return None  # przedział przez północ / błąd w źródle – nie zgadujemy
        slots.append(Slot(start, end))
    return slots or None


def parse_time_text(text: str | None) -> TimeInfo:
    raw = normalize_space(text) or None
    if not raw:
        return TimeInfo("unknown", raw=raw)
    t = normalize_dashes(raw.lower())
    t = re.sub(r"\b(godzina|godz\.?|g\.)\s*:?\s*", "", t).strip()  # dłuższe najpierw
    t = re.sub(r"(\d)\s*h\b", r"\1", t)  # „18.00h”
    t = t.rstrip(".").strip()
    t = re.sub(r"^(start|początek|rozpoczęcie)\s*(o\s+|:\s*)?", "", t).strip()

    if "|" in t:
        parts = [_parse_slots(x.strip()) for x in t.split("|")]
        if all(parts):
            return TimeInfo("per_date", per_date=parts, raw=raw)  # type: ignore[arg-type]
        return TimeInfo("unknown", raw=raw)

    slots = _parse_slots(t)
    if slots:
        return TimeInfo("slots", slots=slots, raw=raw)

    m = re.match(r"^wernisa[żz]\s*:?\s*(.+)$", t)
    if m:
        s = _parse_slots(m.group(1))
        if s and len(s) == 1:
            return TimeInfo("vernissage", slots=s, raw=raw)
        return TimeInfo("unknown", raw=raw)

    # reguła cotygodniowa: [w/we/każd*] <dni tygodnia połączone i/,/oraz> <godziny>
    m = re.match(rf"^(.*?)\s*(?:od\s+)?({_T}.*)$", t)
    if m:
        day_part, time_part = m.group(1), m.group(2)
        tokens = [x for x in re.split(r"[\s,]+", day_part) if x]
        days: list[int] = []
        ok = bool(tokens)
        for tok in tokens:
            if tok in ("w", "we", "i", "oraz", "co", "każdy", "każdą", "każda", "każde", "w każdy", "w każdą"):
                continue
            if tok in WEEKDAY_BY_NAME and len(tok) > 3:
                days.append(WEEKDAY_BY_NAME[tok])
            else:
                ok = False
                break
        s = _parse_slots(time_part)
        if ok and days and s:
            return TimeInfo("weekly", slots=s, weekdays=sorted(set(days)), raw=raw)
    return TimeInfo("unknown", raw=raw)


# --- ceny -----------------------------------------------------------------
@dataclass
class PriceInfo:
    min: float | None = None
    max: float | None = None
    isFree: bool | None = None
    registration: bool | None = None  # „zapisy” / „bez zapisów”
    raw: str | None = None


_FREE = re.compile(r"\b(bezpłatn\w*|bezpłan\w*|wstęp\s+wolny|wstęp\s+bezpłatny|darmow\w*|free)\b", re.I)
_NUM = r"\d+(?:[.,]\d{1,2})?"
_AMOUNT = re.compile(rf"({_NUM})(?:\s*–\s*({_NUM}))?\s*(?:zł|pln)\b", re.I)


def _num(s: str) -> float:
    v = float(s.replace(",", "."))
    return int(v) if v.is_integer() else v  # type: ignore[return-value]


def parse_price_text(text: str | None) -> PriceInfo:
    raw = normalize_space(text) or None
    info = PriceInfo(raw=raw)
    if not raw:
        return info
    t = normalize_dashes(raw.lower())
    if re.search(r"\bbez\s+zapis", t):
        info.registration = False
    elif re.search(r"\bzapis\w*|\brejestracj\w*|\bobowiązkowe zgłosz", t):
        info.registration = True

    amounts: list[float] = []
    for m in _AMOUNT.finditer(t):
        amounts.append(_num(m.group(1)))
        if m.group(2):
            amounts.append(_num(m.group(2)))
    free = bool(_FREE.search(t))
    if amounts:
        info.min, info.max = min(amounts), max(amounts)
        if free:  # „bezpłatny / 20 zł” – źródło mówi, że jest opcja darmowa
            info.min = 0
        if info.max == 0:
            info.isFree = True
        elif not free and info.min > 0:
            info.isFree = False
        # „0–15 zł” albo „bezpłatny / 20 zł” → mieszane: isFree zostaje null
    elif free:
        info.min, info.max, info.isFree = 0, 0, True
    return info


# --- dzielnice Gdańska ----------------------------------------------------
# Oficjalne dzielnice + potoczne nazwy osiedli spotykane w źródłach.
GDANSK_DISTRICTS = [
    "Aniołki", "Brętowo", "Brzeźno", "Chełm", "Jasień", "Kokoszki", "Krakowiec-Górki Zachodnie",
    "Letnica", "Matarnia", "Młyniec", "Nowy Port", "Oliwa", "Olszynka", "Orunia Górna-Gdańsk Południe",
    "Orunia-Św. Wojciech-Lipce", "Osowa", "Piecki-Migowo", "Przeróbka", "Przymorze Małe",
    "Przymorze Wielkie", "Rudniki", "Siedlce", "Stogi", "Strzyża", "Suchanino", "Śródmieście",
    "Ujeścisko-Łostowice", "VII Dwór", "Wrzeszcz Dolny", "Wrzeszcz Górny", "Wyspa Sobieszewska",
    "Wzgórze Mickiewicza", "Zaspa-Młyniec", "Zaspa-Rozstaje", "Żabianka-Wejhera-Jelitkowo-Tysiąclecia",
    # potoczne
    "Orunia", "Wrzeszcz", "Zaspa", "Przymorze", "Żabianka", "Jelitkowo", "Morena", "Dolne Miasto",
    "Stare Miasto", "Główne Miasto", "Biskupia Górka", "Sobieszewo", "Zaspa Młyniec", "Lipce",
    "Św. Wojciech", "Ujeścisko", "Łostowice", "Piecki", "Migowo", "Górki Zachodnie", "Wejhera",
]
_DISTRICT_KEYS = {strip_accents(d).lower().replace("-", " "): d for d in GDANSK_DISTRICTS}


def match_district(segment: str) -> str | None:
    """Zwraca dzielnicę, jeśli CAŁY segment to (opcjonalnie „Gdańsk-”) + nazwa dzielnicy.

    Zwracamy tekst ze źródła (bez „Gdańsk-”), nie kanoniczną nazwę – nie przepisujemy danych.
    """
    s = normalize_space(segment)
    s = re.sub(r"^gdańsk\s*[-–]?\s*", "", s, flags=re.I).strip()
    if not s:
        return None
    key = strip_accents(s).lower().replace("-", " ")
    return s if key in _DISTRICT_KEYS else None
