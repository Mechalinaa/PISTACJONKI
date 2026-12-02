"""Godziny z treści strony (poza polem „godzina”): reguły dni tygodnia, koniec wydarzenia, godziny otwarcia.

Wszystko deterministyczne i zachowawcze – zwracamy wynik tylko wtedy, gdy tekst mówi to wprost:
- `extract_day_rules` – „codziennie o 19:00”, „w każdą środę i piątek o godzinie 12:00”,
  „wtorek-piątek, godz. 17.30; sobota-niedziela, godz. 14.30”, „Kiedy: każdy poniedziałek …, godz. 17:00”,
- `end_from_description` – „17:00-19:00” w opisie przy wydarzeniu o 17:00 (koniec zgubiony w nagłówku),
- `parse_duration` – „Czas trwania: 90 min”, „czas trwania: 2 godziny (z przerwą)”,
- `extract_opening_hours` – godziny otwarcia wystawy („Wystawa czynna: …, od poniedziałku do piątku,
  godz. 12:00–20:00”, nagłówek „godz. 10:00 - 17:00” przy wystawie trwającej miesiącami).
Jak te wyniki zamieniają się w wystąpienia – `core.occurrences`.
"""
from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import time, timedelta

from .event import WEEKDAY_CODES
from .pl import (
    _MONTH_WORDS, _T, _WD_WORDS, WEEKDAY_BY_NAME, Slot, _parse_slots, _to_time, normalize_dashes, normalize_space,
)

ALL_DAYS = frozenset(range(7))

# przedział „12:00–20:00” albo sklejony przez źródło „12:0020:00” (myślnik zgubiony w HTML-u)
_RANGE = rf"(?<![\d.:])({_T})(?:–({_T})|({_T}))(?![.:]?\d)"
_RANGE_RE = re.compile(_RANGE)
_TIME_TOKEN = re.compile(rf"(?<![\d.:])({_T})(?![.:]?\d)")
_TIMES = rf"{_T}(?:–{_T}|{_T})?(?:\s*(?:,|\bi\b|\boraz\b|\blub\b)\s*{_T}(?:–{_T})?)*"
_TIME_GLUE = r"\s*[:,|]?\s*(?:(?:w\s+)?godz\w*\.?\s*:?\s*(?:od\s+)?|o\s+(?:godz\w*\.?\s*)?|od\s+)?"
_DATE_BOUND = rf"(?:\s*,?\s*(?:do|od)\s+\d{{1,2}}(?:\s+(?:{_MONTH_WORDS})|\.\d{{1,2}})(?:\.?\s*\d{{4}})?(?:\s*r\.)?)?"
_PLURAL_WD = {"poniedziałki": 0, "wtorki": 1, "środy": 2, "czwartki": 3, "piątki": 4, "soboty": 5, "niedziele": 6}
# „Harmonogram może ulegać zmianom” – źródło samo mówi, że reguła nie jest pewna
_HEDGE = re.compile(r"(?:może|mogą)\s+(?:ulec|ulegać|się\s+zmieni)|ulega\w*\s+zmian", re.I)
_LABEL = re.compile(r"(?:kiedy|termin\w*|data\s+i\s+(?:czas|godzina|godziny)|godziny|gdzie\s+i\s+kiedy)\s*[?:]?\s*$",
                    re.I)

_DAILY = re.compile(
    rf"\b(?:codziennie|każdego\s+dnia|7\s+dni\s+w\s+tygodniu)\b(?:\s*\([^)]{{0,30}}\))?{_TIME_GLUE}(?P<times>{_TIMES})",
    re.I)
_EVERY = re.compile(
    rf"\b(?:(?:w|we)\s+)?(?P<kazd>każd\w+\s+)?(?P<days>(?:{_WD_WORDS})(?:\s*(?:,|\bi\b|\boraz\b)\s*(?:{_WD_WORDS}))*)\b"
    rf"(?P<colon>\s*:)?{_DATE_BOUND}{_TIME_GLUE}(?P<times>{_TIMES})",
    re.I)
_SPAN = re.compile(
    rf"\b(?:od\s+)?(?P<a>{_WD_WORDS})\s*(?:–|\bdo\b)\s*(?P<b>{_WD_WORDS})\b{_TIME_GLUE}(?P<times>{_TIMES})",
    re.I)


@dataclass
class DayRule:
    weekdays: frozenset[int]
    slots: list[Slot]
    labelled: bool  # poprzedzona „Kiedy:”, „Termin:”, „Data i czas:” … (reguła o samym wydarzeniu)
    text: str


def _wd(name: str) -> int | None:
    n = name.lower()
    return WEEKDAY_BY_NAME.get(n) if len(n) > 3 else None


def _span_days(a: int, b: int) -> frozenset[int]:
    return frozenset((a + i) % 7 for i in range((b - a) % 7 + 1))


def _slots(times: str) -> list[Slot] | None:
    # „12:0020:00” → „12:00–20:00”
    fixed = re.sub(rf"({_T})(?=(?:[01]?\d|2[0-3])[:.][0-5]\d)", r"\1–", times)
    return _parse_slots(fixed)


def extract_day_rules(text: str | None) -> list[DayRule]:
    """Reguły „dni tygodnia → godziny” z opisu. Pusta lista, gdy brak albo źródło zastrzega zmiany."""
    if not text or _HEDGE.search(text):
        return []
    t = normalize_dashes(normalize_space(text))
    rules: list[DayRule] = []
    taken: list[tuple[int, int]] = []

    def add(m: re.Match, days: frozenset[int]) -> None:
        if any(m.start() < e and s < m.end() for s, e in taken):
            return
        slots = _slots(m.group("times"))
        if not slots or not days:
            return
        labelled = bool(_LABEL.search(t[max(0, m.start() - 30):m.start()]))
        rules.append(DayRule(days, slots, labelled, m.group(0)))
        taken.append((m.start(), m.end()))

    for m in _SPAN.finditer(t):
        a, b = _wd(m.group("a")), _wd(m.group("b"))
        if a is not None and b is not None:
            add(m, _span_days(a, b))
    for m in _DAILY.finditer(t):
        add(m, ALL_DAYS)
    for m in _EVERY.finditer(t):
        names = [x for x in re.split(r"\s*(?:,|\bi\b|\boraz\b)\s*", m.group("days")) if x]
        days = [_wd(x) for x in names]
        if None in days:
            continue
        # tylko jawna cykliczność: „każdy/każdą …”, liczba mnoga („w środy”), albo tabela „Sobota: 9:00-21:00”;
        # „w niedzielę o 19:00” to pojedynczy termin, nie reguła
        plural = all(x.lower() in _PLURAL_WD for x in names) and re.match(r"(?i)\s*we?\s", m.group(0))
        if m.group("kazd") or plural or m.group("colon"):
            add(m, frozenset(days))  # type: ignore[arg-type]
    return rules


# --- koniec wydarzenia ---------------------------------------------------------------
def end_from_description(text: str | None, start: time) -> time | None:
    """Koniec z opisu: jedyny przedział „start–koniec” zaczynający się o godzinie wydarzenia.

    Zachowawczo: gdy w opisie jest jakakolwiek godzina późniejsza niż ten koniec (program „13:00-16:00 …,
    16:30-19:00 …”), nie wiemy, czy przedział dotyczy całego wydarzenia → None. Koniec po północy – None.
    """
    if not text:
        return None
    t = normalize_dashes(normalize_space(text))
    ends = {_to_time(m.group(2) or m.group(3)) for m in _RANGE_RE.finditer(t) if _to_time(m.group(1)) == start}
    if len(ends) != 1:
        return None
    end = ends.pop()
    if end <= start:
        return None
    times = {_to_time(x) for x in _TIME_TOKEN.findall(re.sub(rf"({_T})(?={_T})", r"\1 ", t))}
    if any(x > end for x in times):
        return None
    return end


_DURATION = re.compile(
    r"czas\s+trwania(?:\s+(?:pokazu|spektaklu|filmu|koncertu|seansu|wydarzenia|warsztatów|zajęć|wystawy))?\s*[:\-–]?\s*"
    r"(?P<n>\d+(?:[.,]\d+)?)\s*(?P<u>min\w*\.?|h\b|godz\w*\.?)(?:\s*(?:i|,)?\s*(?P<m>\d+)\s*min\w*)?",
    re.I)
_DURATION_MORE = re.compile(r"^\W{0,3}\s*\w*\s*\w*\s*\d+(?:[.,]\d+)?\s*(?:min|godz|h\b)", re.I)


def parse_duration(*texts: str | None) -> timedelta | None:
    """Jedyny jawny czas trwania („Czas trwania: 90 min”, „2 godziny (z przerwą)”, „3 godziny i 15 minut”).

    Kilka różnych („2 godziny dla dorosłych 1,5 godziny dla dzieci”, lista filmów) albo przybliżony
    („około 60 minut” – liczba nie stoi zaraz po etykiecie) → None.
    """
    found: set[timedelta] = set()
    for text in texts:
        if not text:
            continue
        t = normalize_space(text)
        for m in _DURATION.finditer(t):
            if _DURATION_MORE.match(t[m.end():m.end() + 30]):
                return None
            n = float(m.group("n").replace(",", "."))
            minutes = n if m.group("u").lower().startswith("min") else n * 60
            minutes += int(m.group("m") or 0)
            found.add(timedelta(minutes=round(minutes)))
    if len(found) != 1:
        return None
    d = found.pop()
    return d if timedelta(minutes=10) <= d <= timedelta(hours=12) else None


# --- godziny otwarcia wystaw ---------------------------------------------------------
_OPEN_LABEL = re.compile(
    r"(?:wystawa\s+(?:jest\s+)?czynna|czas\s+trwania\s+wystawy|wystawę\s+można\s+(?:oglądać|zwiedzać)|godziny\s+otwarcia|czynna|"
    r"zwiedzani[ae]|wystawa\s*:)", re.I)
_OPEN_WINDOW = 160
_NOT_DAYS = re.compile(r"(?:z\s+wyłączeniem|oprócz|poza|bez)\s+(?P<wd>" + _WD_WORDS + r"|poniedziałków|wtorków|"
                       r"czwartków|piątków|sobót|niedziel)", re.I)
_EXCL_FORMS = {"poniedziałków": 0, "wtorków": 1, "śród": 2, "czwartków": 3, "piątków": 4, "sobót": 5, "niedziel": 6}


def _days_phrase(fragment: str) -> frozenset[int] | None:
    f = fragment.lower()
    m = re.search(rf"\bod\s+({_WD_WORDS})\s+do\s+({_WD_WORDS})\b", f) or \
        re.search(rf"\b({_WD_WORDS})\s*–\s*({_WD_WORDS})\b", f)
    days: frozenset[int] | None = None
    if m and _wd(m.group(1)) is not None and _wd(m.group(2)) is not None:
        days = _span_days(_wd(m.group(1)), _wd(m.group(2)))  # type: ignore[arg-type]
    elif re.search(r"\b(?:codziennie|7\s+dni\s+w\s+tygodniu|każdego\s+dnia)\b", f):
        days = ALL_DAYS
    elif re.search(r"\bw\s+dni\s+powszednie\b", f):
        days = frozenset(range(5))
    ex = _NOT_DAYS.search(f)
    if ex:
        wd = _EXCL_FORMS.get(ex.group("wd").lower(), _wd(ex.group("wd")))
        if wd is None:
            return days
        days = (days or ALL_DAYS) - {wd}
    return days


def _codes(days: frozenset[int] | None) -> list[str] | None:
    return [WEEKDAY_CODES[d] for d in sorted(days)] if days is not None else None


def extract_opening_hours(header_slots: list[Slot] | None, header_raw: str | None,
                          description: str | None) -> dict | None:
    """Godziny otwarcia wystawy: {from, to, days: ["mon", …] | null, text}. None, gdy strona ich nie podaje.

    Nagłówek „godz. 10:00 - 17:00” (jeden przedział) albo jedyny przedział w opisie przy „Wystawa czynna:”,
    „Godziny otwarcia:”, „Wystawa: … (codziennie w godz. 10:00-21:00)”. Dni tylko z jawnej frazy („od
    poniedziałku do piątku”, „codziennie”, „z wyłączeniem poniedziałków”); inaczej `days: null`.
    Nagłówek i opis sprzeczne → nagłówek bez dni. Różne godziny w różne dni → None (nie spłaszczamy).
    """
    head = None
    if header_slots and len(header_slots) == 1 and header_slots[0].end and not header_slots[0].overnight:
        head = (header_slots[0].start, header_slots[0].end)
    desc = None
    if description:
        t = normalize_dashes(normalize_space(description))
        found: dict[tuple[time, time], str] = {}
        for lm in _OPEN_LABEL.finditer(t):
            win = t[lm.start():lm.end() + _OPEN_WINDOW]
            for rm in _RANGE_RE.finditer(win):
                a, b = _to_time(rm.group(1)), _to_time(rm.group(2) or rm.group(3))
                if b <= a:
                    continue
                tail = re.match(r"\s*\([^)]{0,60}\)", win[rm.end():])
                frag = win[: rm.end() + (tail.end() if tail else 0)]
                found.setdefault((a, b), frag)
        if len(found) == 1:
            (rng, frag), = found.items()
            desc = (rng, frag)
    if head and desc:
        if desc[0] == head:
            return {"from": f"{head[0]:%H:%M}", "to": f"{head[1]:%H:%M}", "days": _codes(_days_phrase(desc[1])),
                    "text": normalize_space(desc[1])}
        return {"from": f"{head[0]:%H:%M}", "to": f"{head[1]:%H:%M}", "days": None, "text": header_raw}
    if head:
        return {"from": f"{head[0]:%H:%M}", "to": f"{head[1]:%H:%M}", "days": None, "text": header_raw}
    if desc:
        (a, b), frag = desc
        return {"from": f"{a:%H:%M}", "to": f"{b:%H:%M}", "days": _codes(_days_phrase(frag)),
                "text": normalize_space(frag)}
    return None
