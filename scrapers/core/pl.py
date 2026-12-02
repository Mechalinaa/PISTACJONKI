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
    0: ("poniedziałek", "poniedziałki", "poniedziałków", "poniedziałku", "pon"),
    1: ("wtorek", "wtorki", "wtorków", "wtorku", "wt"),
    2: ("środa", "środy", "środę", "śr"),
    3: ("czwartek", "czwartki", "czwartków", "czwartku", "czw"),
    4: ("piątek", "piątki", "piątków", "piątku", "pt"),
    5: ("sobota", "soboty", "sobotę", "sobotach", "sob"),
    6: ("niedziela", "niedziele", "niedzielę", "niedzieli", "niedzielach", "niedz", "nd"),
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


_MONTH_ALT = "|".join(sorted({re.escape(n) for n in MONTH_BY_NAME if len(n) > 3}, key=len, reverse=True))
_FULL_DATE = rf"(\d{{1,2}})(?:\s+({_MONTH_ALT}))?(?:\s+(\d{{4}}))?"
_DATE_SPAN = re.compile(rf"^{_FULL_DATE}(?:\s*–\s*{_FULL_DATE})?$", re.I)


def parse_date_span(text: str | None) -> tuple[date, date] | None:
    """Słowny zapis daty lub zakresu z rokiem → (od, do); od == do dla jednej daty.

    '5 grudnia 2026' · '28 listopada - 5 grudnia 2026' · '5 - 6 grudnia 2026' · '5 grudnia 2026 - 2 lutego 2027'.
    Brakujący miesiąc/rok początku bierzemy z końca; gdy początek wypada „po” końcu (zakres przez Nowy Rok,
    '20 grudnia - 6 stycznia 2027') – rok wcześniej. Cały tekst musi pasować – inaczej None (nie zgadujemy).
    """
    t = normalize_dashes(normalize_space(text).rstrip(",").strip())
    m = _DATE_SPAN.match(t)
    if not m:
        return None
    d1, m1, y1, d2, m2, y2 = m.groups()
    if d2 is None:  # jedna data – wymaga miesiąca i roku
        if not (m1 and y1):
            return None
        try:
            one = date(int(y1), month_from_name(m1), int(d1))  # type: ignore[arg-type]
        except (TypeError, ValueError):
            return None
        return one, one
    if not (m2 and y2):
        return None
    try:
        end = date(int(y2), month_from_name(m2), int(d2))  # type: ignore[arg-type]
        mon1 = month_from_name(m1) if m1 else end.month
        start = date(int(y1) if y1 else end.year, mon1, int(d1))  # type: ignore[arg-type]
        if not y1 and m1 and start > end:
            start = date(end.year - 1, mon1, int(d1))  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return None
    return (start, end) if start <= end else None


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
    """Godzina startu i (opcjonalnie) końca. `end < start` = koniec następnego dnia („19:00 - 02:00”)."""
    start: time
    end: time | None = None

    @property
    def overnight(self) -> bool:
        return self.end is not None and self.end < self.start


# Najpóźniejszy koniec, który przy `end < start` czytamy jako „po północy” (impreza 19:00 - 02:00).
# „18:00 - 17:00” (koniec 17:00) to błąd źródła, nie noc – wtedy nie zgadujemy.
OVERNIGHT_END_MAX = time(6, 0)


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
        if end is not None and end <= start and not (end < start and end <= OVERNIGHT_END_MAX):
            return None  # „18:00-17:00” / „18:00-18:00” – błąd w źródle, nie zgadujemy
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


# --- harmonogram z opisu ---------------------------------------------------
# Opisy zawierają terminy w stylu:
#   „Kiedy: 24 marca 2026, godz. 12:00–14:00”, „17 i 24 listopada 2026, godz. 12:00–14:00”,
#   „„Rzepka” 28 października, godz. 17:30”, „5 maja i 12 maja 2026, godz. 12:00–14:00”,
#   „5 i 6 grudnia w godzinach 12:00-20:00”, „07.12 20:00 …, 14.12 20:30 …”, „Sobota, 5 grudnia, 10:00 lub 13:30”.
# Bierzemy TYLKO pary „data → godzina” stojące bezpośrednio obok siebie (między nimi co najwyżej „r.”,
# dzień tygodnia w nawiasie, przecinek i „godz.” / „o” / „w godzinach”) oraz kolejne godziny dopisane do tej
# samej daty przez „i” / „lub” / „,”. Osobno: program dnia po dniu (`_PROGRAM_*`).
_MONTH_WORDS = "|".join(sorted({re.escape(n) for n in MONTH_BY_NAME if len(n) > 3}, key=len, reverse=True))
_WD_WORDS = "|".join(sorted({re.escape(n) for n in WEEKDAY_BY_NAME if len(n) > 3}, key=len, reverse=True))
# godzina (opcjonalnie przedział); „12:0020:00” = przedział bez myślnika (źródło gubi znak „–”).
# Nie łapiemy fragmentów dat („16.10.2026”) ani numerów („1.20”) – stąd warunki przed i po.
_SCHED_TIME = re.compile(rf"(?<![\d.:])({_T})(?:\s*–\s*({_T})|({_T}))?(?![.:]?\d)")
_DAY_ITEM = rf"\d{{1,2}}(?:\s+(?:{_MONTH_WORDS}))?"
_NUM_DATE = r"(?<![\d.])(?P<nd>\d{1,2})\.(?P<nm>\d{1,2})(?:\.(?P<ny>\d{4}))?\.?"
# łącznik daty z godziną: „, godz. ” / „ o godz. ” / „ w godzinach ” / „ (sobota), ” / „ r., ” / „ | ” / „ · ”
_SCHED_GLUE = (rf"\s*(?:r\.)?\s*(?:\(\s*(?P<gwd>{_WD_WORDS})\s*\))?\s*[,|·]?\s*"
               r"(?:(?:w\s+)?godz(?:in[aęy]|inach|inie|\.)?\s*:?\s*(?:od\s+)?|o\s+(?:godz(?:inie|\.)?\s*)?|od\s+)?$")
_SCHED_DATE = re.compile(
    rf"(?:(?P<days>{_DAY_ITEM}(?:\s*(?:,|\bi\b|\boraz\b)\s*{_DAY_ITEM})*)"
    rf"\s+(?P<month>{_MONTH_WORDS})?(?:\s+(?P<year>\d{{4}}))?|{_NUM_DATE}){_SCHED_GLUE}",
    re.I,
)
# kolejna godzina tej samej daty: „10:00 lub 13:30”, „11:00, i 15:00”, „17:00 i 19:00”
_SCHED_MORE = re.compile(r"^\s*(?:,\s*)?(?:\bi\b|\boraz\b|\blub\b|,)\s*(?:godz\.?\s*)?$", re.I)
# słowa, przy których data NIE jest terminem wydarzenia (zapisy, terminy zgłoszeń…)
# Samo „Termin:” / „Terminy:” to zwykle data wydarzenia – wykluczamy tylko terminy zapisów/zgłoszeń
# (łapane przez „zapis”/„zgłosz”/„nadsył”).
# „w każdą środę do 16 grudnia 2026 w godzinach 18:00-20:00”, „każdy poniedziałek od 28 września, godz. 17:00” –
# data jest granicą cyklu, a nie terminem (reguły cykliczne obsługuje core.hours)
_SCHED_RANGE_END = re.compile(r"\d\.?–$")  # data jest końcem zakresu „29.11–1.12”, „5–6 grudnia”
_SCHED_BOUND = re.compile(r"\b(?:do|od|po|aż\s+do)\s*$", re.I)
_SCHED_EXCLUDE = re.compile(r"(zapis|zgłosz|rejestr|nadsył|do dnia|deadline|nabór|przyjmujemy)\w*\s*[^.\n]{0,25}$", re.I)

# Program dzień po dniu: nagłówek dnia Z DNIEM TYGODNIA („4 grudnia (piątek)”, „Sobota, 5 grudnia 2026 r.”),
# a po nim pozycje „16:15 – tytuł”, „godz. 12:30 - tytuł”, „10:00-11:00 - tytuł”. Dzień tygodnia jest warunkiem –
# bez niego to zwykły tekst, a nie program; resolve_schedule sprawdza też, że pasuje do daty.
_PROGRAM_HEAD = re.compile(
    rf"(?:\b(?P<wd1>{_WD_WORDS})\s*,?\s+)?\b(?P<d>\d{{1,2}})\s+(?P<m>{_MONTH_WORDS})(?:\s+(?P<y>\d{{4}}))?"
    rf"(?:\s*r\.)?(?:\s*\(\s*(?P<wd2>{_WD_WORDS})\s*\))?",
    re.I,
)
_PROGRAM_ITEM = re.compile(rf"(?<![\d.:])(?:godz\.?\s*|od\s+)?({_T})(?:–({_T}))?\s*–\s*(?=[^\d\s])", re.I)
_PROGRAM_GAP = 250  # maks. odległość pozycji od nagłówka / poprzedniej pozycji


@dataclass
class ScheduleEntry:
    day: int
    month: int
    year: int | None
    slot: Slot
    text: str  # fragment źródła (do debugowania)
    weekday: int | None = None  # dzień tygodnia podany przy dacie (program) – musi się zgadzać z datą
    # godzina przy końcu zakresu dat („29.11-1.12.2026, 10:00”, „5-6 grudnia, godz. 10:00”): nie wiemy, czy
    # dotyczy każdego dnia – taki wpis unieważnia cały harmonogram (inaczej zgubilibyśmy dni ze środka zakresu)
    ambiguous: bool = False


def _sched_slot(m: re.Match) -> Slot | None:
    start = _to_time(m.group(1))
    end_s = m.group(2) or (m.group(3) if m.re.groups >= 3 else None)
    end = _to_time(end_s) if end_s else None
    if end is not None and end <= start:
        return None
    return Slot(start, end)


def _sched_dates(dm: re.Match) -> list[tuple[int, int]]:
    """Dopasowanie `_SCHED_DATE` → [(dzień, miesiąc)]; dni bez miesiąca dziedziczą pierwszy miesiąc po nich."""
    if dm.group("nd"):
        return [(int(dm.group("nd")), int(dm.group("nm")))]
    items = re.findall(rf"(\d{{1,2}})(?:\s+({_MONTH_WORDS}))?", dm.group("days"), re.I)
    trailing = dm.group("month")
    if trailing is None and items and items[-1][1]:
        trailing = items[-1][1]
    if trailing is None:
        return []  # sam numer dnia bez miesiąca – nie zgadujemy
    resolved: list[tuple[int, int]] = []
    pending: list[int] = []
    for day_s, mon_s in items:
        pending.append(int(day_s))
        if mon_s:
            resolved += [(d, month_from_name(mon_s)) for d in pending]  # type: ignore[misc]
            pending = []
    if pending:
        resolved += [(d, month_from_name(trailing)) for d in pending]  # type: ignore[misc]
    return [(d, mo) for d, mo in resolved if mo and 1 <= d <= 31 and 1 <= mo <= 12]


def _program_entries(t: str) -> list[ScheduleEntry]:
    heads = [h for h in _PROGRAM_HEAD.finditer(t) if h.group("wd1") or h.group("wd2")]
    out: list[ScheduleEntry] = []
    for i, h in enumerate(heads):
        wd_name = (h.group("wd2") or h.group("wd1")).lower()
        wd = WEEKDAY_BY_NAME.get(wd_name)
        if h.group("wd1") and h.group("wd2") and WEEKDAY_BY_NAME.get(h.group("wd1").lower()) != wd:
            continue
        stop = heads[i + 1].start() if i + 1 < len(heads) else len(t)
        pos = h.end()
        while True:
            m = _PROGRAM_ITEM.search(t, pos, stop)
            if m is None or m.start() - pos > _PROGRAM_GAP:
                break
            slot = _sched_slot(m)
            if slot is not None:
                year = int(h.group("y")) if h.group("y") else None
                out.append(ScheduleEntry(int(h.group("d")), month_from_name(h.group("m")),  # type: ignore[arg-type]
                                         year, slot, normalize_space(h.group(0) + " " + m.group(0)), wd))
            pos = m.end()
    return out


def extract_schedule(text: str | None) -> list[ScheduleEntry]:
    """Wyciąga z wolnego tekstu terminy postaci „<dzień/dni> <miesiąc> [rok], godz. HH:MM[–HH:MM]”.

    Rok bywa pominięty („28 października, godz. 17:30”) – wtedy `year=None`, a ustala go adapter
    na podstawie zakresu dat wydarzenia. Dni bez miesiąca biorą najbliższy następny („17 i 24 listopada”).
    Daty liczbowe („07.12 20:00”) i program dnia po dniu – patrz komentarz nad `_SCHED_TIME`.
    """
    out: list[ScheduleEntry] = []
    if not text:
        return out
    t = normalize_dashes(text.replace("\xa0", " "))
    prev_end = -1
    prev_dates: list[tuple[int, int]] = []
    prev_year: int | None = None
    prev_frag = ""
    prev_wd: int | None = None
    prev_amb = False
    for tm in _SCHED_TIME.finditer(t):
        slot = _sched_slot(tm)
        between = t[prev_end:tm.start()] if prev_end >= 0 else None
        if between is not None and prev_dates and _SCHED_MORE.match(between):
            # „Sobota, 5 grudnia, 10:00 lub 13:30” – druga godzina tej samej daty
            if slot is not None:
                frag = normalize_space(prev_frag + between + tm.group(0))
                out += [ScheduleEntry(d, mo, prev_year, slot, frag, prev_wd, prev_amb) for d, mo in prev_dates]
            prev_end = tm.end()
            continue
        prev_dates, prev_end = [], tm.end()
        if slot is None:
            continue
        prefix = t[max(0, tm.start() - 90):tm.start()]
        dm = _SCHED_DATE.search(prefix)
        if not dm:
            continue
        if _SCHED_EXCLUDE.search(prefix[: dm.start()]) or _SCHED_BOUND.search(prefix[: dm.start()]):
            continue
        dates = _sched_dates(dm)
        if not dates:
            continue
        year = int(dm.group("ny") or dm.group("year")) if (dm.group("ny") or dm.group("year")) else None
        frag = normalize_space(t[max(0, tm.start() - len(dm.group(0))):tm.end()])
        ambiguous = bool(_SCHED_RANGE_END.search(prefix[: dm.start()]))
        wd = WEEKDAY_BY_NAME.get(dm.group("gwd").lower()) if dm.group("gwd") else None
        out += [ScheduleEntry(d, mo, year, slot, frag, wd, ambiguous) for d, mo in dates]
        prev_dates, prev_year, prev_frag, prev_wd, prev_amb = dates, year, frag, wd, ambiguous
    out += _program_entries(t)
    return out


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
