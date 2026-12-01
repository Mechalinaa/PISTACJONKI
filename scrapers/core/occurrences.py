"""Wystąpienia wydarzeń: (kształt dat + godzina) -> lista `Occurrence`. Wspólne dla adapterów.

Przeniesione z adaptera GAK – reguły są ogólne (patrz „Zmiany v2/v3” w data/EVENT_SCHEMA.md):
- pojedyncza data / lista dat + konkretne godziny → wystąpienie na każdą datę i godzinę,
- zakres + reguła tygodniowa („środy 15:30”) → wystąpienie na każdy pasujący dzień,
- zakres bez jednoznacznej reguły → JEDNO wydarzenie od–do z `timeKnown=false`,
- harmonogram z opisu („1 grudnia 2026, godz. 12:00”) tylko tam, gdzie pola strony nie dają godziny.

`warn(kind, message)` – callback adaptera (ostrzeżenia trafiają do raportu z URL-em).
"""
from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
from typing import Callable

from .event import TZ
from .pl import ScheduleEntry, Slot, TimeInfo, extract_schedule

Warn = Callable[[str, str], None]


@dataclass
class Occurrence:
    start: datetime
    end: datetime | None
    time_known: bool
    id_suffix: str | None      # None = brak sufiksu (wydarzenie-przedział)
    title_suffix: str = ""


def dt_at(d: date, t: time) -> datetime:
    return datetime.combine(d, t, tzinfo=TZ)


def slot_occurrence(d: date, slot: Slot, multi: bool) -> Occurrence:
    suffix = d.isoformat() + (f"-{slot.start.strftime('%H%M')}" if multi else "")
    return Occurrence(dt_at(d, slot.start), dt_at(d, slot.end) if slot.end else None, True, suffix)


def untimed_occurrence(d: date) -> Occurrence:
    return Occurrence(dt_at(d, time(0, 0)), None, False, d.isoformat())


def build_occurrences(shape: str, dates: list[date], tinfo: TimeInfo, warn: Warn) -> list[Occurrence]:
    """Zamienia (kształt dat, godzina) na wystąpienia. Bez filtrowania po zakresie."""
    occs: list[Occurrence] = []
    if tinfo.kind == "per_date":
        # „14:45 | 18:00” przy liście dat: GAK podaje godzinę dla każdej daty po kolei.
        # Tylko gdy liczba godzin = liczba dat; inaczej nie wiadomo, co do czego pasuje.
        if shape in ("single", "list") and len(tinfo.per_date) == len(dates):
            for d, slots in zip(dates, tinfo.per_date):
                occs += [slot_occurrence(d, s, len(slots) > 1) for s in slots]
            return occs
        warn("time-unparsed", f"{len(tinfo.per_date)} godzin {tinfo.raw!r} dla {len(dates)} dat ({shape}) → timeKnown=false")
        tinfo = TimeInfo("unknown", raw=tinfo.raw)
    if shape in ("single", "list"):
        for i, d in enumerate(dates):
            if tinfo.kind == "slots":
                occs += [slot_occurrence(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
            elif tinfo.kind == "weekly":
                if d.weekday() in tinfo.weekdays:
                    occs += [slot_occurrence(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
                else:
                    warn("time-unparsed", f"reguła {tinfo.raw!r} nie pasuje do dnia tygodnia daty {d.isoformat()}")
                    occs.append(untimed_occurrence(d))
            elif tinfo.kind == "vernissage" and i == 0:
                occ = slot_occurrence(d, tinfo.slots[0], False)
                if shape == "list":
                    occ.title_suffix = " – wernisaż"
                occs.append(occ)
            else:
                occs.append(untimed_occurrence(d))
        return occs

    if shape == "range":
        start, end = dates
        if start == end:
            return build_occurrences("single", [start], tinfo, warn)
        if tinfo.kind == "weekly":
            d = start
            while d <= end:
                if d.weekday() in tinfo.weekdays:
                    occs += [slot_occurrence(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
                d += timedelta(days=1)
            if occs:
                return occs
            # żaden dzień zakresu nie pasuje do reguły – nie gubimy wydarzenia, tylko nie znamy godziny
            warn("time-unparsed", f"reguła {tinfo.raw!r} nie pasuje do żadnego dnia zakresu {start}–{end} → timeKnown=false")
        if tinfo.kind == "vernissage":
            occ = slot_occurrence(start, tinfo.slots[0], False)
            occ.title_suffix = " – wernisaż"
            occs.append(occ)
        # zakres bez jednoznacznej reguły: jedno wydarzenie trwające od..do, godzina nieznana
        occs.append(Occurrence(dt_at(start, time(0, 0)), dt_at(end, time(23, 59)), False, None))
        return occs
    return occs


def resolve_schedule(entries: list[ScheduleEntry], lo: date, hi: date,
                     skipped: list[str] | None = None) -> list[tuple[date, Slot, str]]:
    """Daty z harmonogramu w opisie → konkretne dni w zakresie [lo, hi] (rok z zakresu, jeśli go brak).

    Terminy spoza zakresu karty trafiają do `skipped` (źródło bywa niespójne: karta „do 06.12”,
    a opis wymienia warsztat 8.12) – zakres z karty wygrywa, bo to on steruje kalendarzem GAK.
    """
    out: list[tuple[date, Slot, str]] = []
    for e in entries:
        years = [e.year] if e.year else sorted({lo.year, hi.year})
        hits = []
        for y in years:
            try:
                d = date(y, e.month, e.day)
            except ValueError:
                continue
            if lo <= d <= hi:
                hits.append(d)
        if not hits and skipped is not None:
            skipped.append(f"{e.day:02d}.{e.month:02d}{'.' + str(e.year) if e.year else ''} {e.slot.start:%H:%M}")
        if len(hits) == 1:  # 0 = poza zakresem wydarzenia, 2 = niejednoznaczny rok → pomijamy
            key = (hits[0], e.slot.start, e.slot.end)
            if key not in {(d, s.start, s.end) for d, s, _ in out}:
                out.append((hits[0], e.slot, e.text))
    return sorted(out, key=lambda x: (x[0], x[1].start))


def _entry_after(e: ScheduleEntry, hi: date) -> bool:
    """Czy termin z opisu wypada po końcu zakresu (rok jak w `hi`, jeśli nie podany)."""
    try:
        return date(e.year or hi.year, e.month, e.day) > hi
    except ValueError:
        return False


def apply_description_schedule(
    occs: list[Occurrence], shape: str, dates: list[date], tinfo: TimeInfo,
    description: str | None, source_category: str | None, warn: Warn,
) -> list[Occurrence]:
    """Uzupełnia godziny z harmonogramu w opisie („Kiedy: 1 grudnia 2026, godz. 12:00–14:00”).

    Tylko tam, gdzie pola strony nie dają godziny (wystąpienia z timeKnown=false). Pomijamy wystawy
    (godzina w opisie to wernisaż, a wystawa trwa cały okres) i jednoznaczne reguły z pola „godzina”.
    """
    if source_category == "wystawa" or tinfo.kind in ("weekly", "vernissage") or not dates:
        return occs
    if all(o.time_known for o in occs):
        return occs
    lo, hi = min(dates), max(dates)
    entries = extract_schedule(description)
    skipped: list[str] = []
    sched = resolve_schedule(entries, lo, hi, skipped)
    if skipped:
        warn("schedule-out-of-range",
             f"opis podaje terminy spoza zakresu karty {lo}–{hi}: {', '.join(skipped)} – pominięte")
    if not sched:
        return occs
    is_span = shape == "range" and len(occs) == 1 and occs[0].id_suffix is None
    if is_span:
        # Harmonogram musi pokrywać CAŁY zakres karty: zaczynać się w dniu startu i dochodzić do końca
        # (albo wychodzić poza koniec – źródło bywa niespójne). Inaczej to pewnie tylko „pierwsze
        # spotkanie” albo wybrany dzień, a zamiana usunęłaby pozostałe terminy cyklu.
        after_end = any(_entry_after(e, hi) for e in entries)
        if sched[0][0] != lo or (sched[-1][0] != hi and not after_end):
            warn("schedule-partial",
                 f"opis podaje {len(sched)} terminów ({sched[0][0]}…{sched[-1][0]}), ale nie pokrywają zakresu "
                 f"karty {lo}–{hi} → bez zmian, timeKnown=false")
            return occs
    else:
        # Każda godzina z pola „godzina” musi być w harmonogramie – inaczej coś byśmy zgubili
        # („film: 18:00, spacery: 13:00 i 15:00”, a opis podaje tylko film).
        header_times = {t.replace(".", ":").zfill(5) for t in re.findall(r"\b\d{1,2}[:.]\d{2}\b", tinfo.raw or "")}
        sched_times = {f"{sl.start:%H:%M}" for _, sl, _ in sched} | {f"{sl.end:%H:%M}" for _, sl, _ in sched if sl.end}
        if header_times - sched_times:
            warn("schedule-partial",
                 f"pole „godzina” {tinfo.raw!r} ma godziny, których nie ma w harmonogramie z opisu → bez zmian")
            return occs
    per_day: dict[date, list[tuple[Slot, str]]] = {}
    for d, slot, frag in sched:
        per_day.setdefault(d, []).append((slot, frag))

    def occs_for(d: date) -> list[Occurrence]:
        slots = per_day[d]
        return [slot_occurrence(d, s, len(slots) > 1) for s, _ in slots]

    if is_span:
        new = [o for d in sorted(per_day) for o in occs_for(d)]
    else:
        new = []
        for o in occs:
            d = o.start.date()
            new += occs_for(d) if not o.time_known and d in per_day else [o]
    frags = "; ".join(dict.fromkeys(f for _, _, f in sched))
    warn("time-from-description",
         f"godzina z pola {tinfo.raw!r} niejednoznaczna → {len(sched)} terminów z opisu: {frags[:300]}")
    return new
