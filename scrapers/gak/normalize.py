"""Normalizacja: surowe dane GAK (karta z listy + strona wydarzenia) -> list[Event].

Wszystko deterministyczne. Gdy czegoś nie da się jednoznacznie odczytać → null /
timeKnown=false + ostrzeżenie; nigdy nie dopisujemy danych, których nie ma w źródle.
"""
from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
from typing import Any, Callable
from urllib.parse import urlsplit

from ..core.event import (
    Accessibility, Audience, Event, Price, Raw, Source, TZ, Venue, iso,
)
from ..core.pl import (
    ScheduleEntry, Slot, TimeInfo, extract_schedule, match_district, normalize_space, parse_price_text, parse_short_date,
    parse_time_text,
)

SOURCE_NAME = "Gdański Archipelag Kultury"
SOURCE_URL = "https://gak.gda.pl/kalendarz-wydarzen/"

# kategoria GAK (klasa CSS) -> enum EVENT_SCHEMA; „online” to flaga isOnline, nie kategoria
CATEGORY_MAP = {
    "kino": "film",
    "literatura": "literatura",
    "muzyka": "muzyka",
    "online": "inne",
    "spotkanie": "spotkanie",
    "taniec": "taniec",
    "teatr": "teatr",
    "warsztat": "warsztaty",
    "warsztaty": "warsztaty",
    "wystawa": "wystawa",
    "konkurs": "inne",
}

# „dla kogo?” -> audience.groups (literówki ze źródła: „Famillijne”, „osoby-g-gluche”)
AUDIENCE_MAP = {
    "dorośli": "dorosli", "dorosli": "dorosli",
    "młodzież": "mlodziez", "mlodziez": "mlodziez",
    "seniorzy": "seniorzy", "seniorki": "seniorzy", "seniorzy i seniorki": "seniorzy",
    "dzieci": "dzieci",
    "familijne": "rodziny", "famillijne": "rodziny", "familijny": "rodziny", "rodziny": "rodziny",
    "rodzinne": "rodziny",
    "osoby g/głuche": "gluchi", "osoby g/gluche": "gluchi", "osoby g gluche": "gluchi",
    "osoby głuche": "gluchi", "głusi": "gluchi", "osoby-g-gluche": "gluchi",
}

# Placówki GAK. Adresy pochodzą z pól „adres” na stronach wydarzeń gak.gda.pl
# (np. „GAK. Plama, ul. Pilotów 11, Gdańsk-Zaspa”) – używamy ich tylko, gdy wydarzenie
# podaje sam adres bez nazwy miejsca (np. „Pilotów 11, Zaspa”).
# (nazwa kanoniczna, wzorzec ulicy, dzielnica, wzorzec nazwy w źródle)
KNOWN_VENUES = [
    ("GAK Plama", re.compile(r"pilotów\s+11\b", re.I), "Zaspa", re.compile(r"\bplama\b", re.I)),
    ("GAK Stacja Orunia", re.compile(r"dworcowa\s+9\b", re.I), "Orunia", re.compile(r"\bstacja orunia\b", re.I)),
    ("GAK Scena Muzyczna", re.compile(r"nowiny\s+2\s*b\b", re.I), "Orunia", re.compile(r"\bscena muzyczna\b", re.I)),
    ("GAK Gama", re.compile(r"starowiejska\s+15", re.I), "Letnica", re.compile(r"\bgama\b", re.I)),
    ("GAK Projektornia", re.compile(r"dworska\s+29\s*a\b", re.I), "Brzeźno", re.compile(r"\bprojektornia\b", re.I)),
    ("GAK Winda", re.compile(r"racławicka\s+17\b", re.I), "Wrzeszcz", re.compile(r"\bwinda\b", re.I)),
    ("GAK Studio", re.compile(r"szpaki\s+1\b", re.I), "Stogi", re.compile(r"\bstudio\b", re.I)),
    ("GAK Dom Sztuki", re.compile(r"stryjewskiego\s+25\b", re.I), "Stogi", re.compile(r"\bdom sztuki\b", re.I)),
]

# Fragmenty nazw plików logo placówek (np. „gamaplamawinda-full-logo.svg”)
LOGO_TOKENS = [
    ("stacjaorunia", "GAK Stacja Orunia"),
    ("scenamuzyczna", "GAK Scena Muzyczna"),
    ("domsztuki", "GAK Dom Sztuki"),
    ("projektornia", "GAK Projektornia"),
    ("studiogak", "GAK Studio"),
    ("gakplama", "GAK Plama"),
    ("plama", "GAK Plama"),
    ("gama", "GAK Gama"),
    ("winda", "GAK Winda"),
]

# porównanie z domeną (dokładnie albo subdomena), nie z całym URL-em
BOOKING_HOSTS = ("forms.office.com", "forms.cloud.microsoft", "forms.gle", "bilety24.pl",
                 "docs.google.com", "eventbrite.com", "eventbrite.pl", "evenea.pl", "biletyna.pl")

DESCRIPTION_MAX = 700

Warn = Callable[[str, str], None]


@dataclass
class Occurrence:
    start: datetime
    end: datetime | None
    time_known: bool
    id_suffix: str | None      # None = brak sufiksu (wydarzenie-przedział)
    title_suffix: str = ""


# --- daty -----------------------------------------------------------------
def resolve_card_dates(
    card_date: dict[str, Any] | None,
    detail_date: date | None,
    listing_month: tuple[int, int] | None,
    warn: Warn,
) -> tuple[str, list[date]]:
    """Dokleja lata do dat z karty (karta nie ma roku).

    Kotwica: data ze strony wydarzenia („28.01.26”) – jeśli zgadza się z pierwszą datą
    karty. Inaczej: miesiąc listy, z której pochodzi karta (wydarzenie musi go dotykać).
    Kolejne daty: rok rośnie, gdy miesiąc/dzień się „cofa” (zakres przez Nowy Rok).
    Zwraca (shape, daty) – dla 'range' dokładnie [początek, koniec].
    """
    shape = (card_date or {}).get("shape", "unknown")
    parts: list[tuple[int, int]] = [tuple(p) for p in (card_date or {}).get("parts", [])]  # type: ignore[misc]
    if shape == "unknown" or not parts:
        if detail_date is None:
            return "unknown", []
        if card_date is not None:
            warn("date-unparsed", f"nieznany format daty na liście: {card_date.get('text')!r} – używam daty ze strony")
        return "single", [detail_date]

    d0, m0 = parts[0]
    if detail_date is not None and (detail_date.day, detail_date.month) == (d0, m0):
        year = detail_date.year
    elif listing_month is not None:
        ly, lm = listing_month
        year = ly if m0 <= lm else ly - 1
        if detail_date is not None:
            warn("date-mismatch",
                 f"data na stronie {detail_date.isoformat()} ≠ pierwsza data na liście {d0:02d}.{m0:02d} – rok z miesiąca listy")
    elif detail_date is not None:
        year = detail_date.year
        warn("date-mismatch", f"data na stronie {detail_date.isoformat()} ≠ pierwsza data na liście {d0:02d}.{m0:02d}")
    else:
        return "unknown", []

    out: list[date] = []
    prev: tuple[int, int] | None = None
    for d, m in parts:
        if prev is not None and (m, d) < (prev[1], prev[0]):
            year += 1
        try:
            out.append(date(year, m, d))
        except ValueError:
            warn("date-unparsed", f"niepoprawna data {d:02d}.{m:02d}.{year}")
            return "unknown", []
        prev = (d, m)
    return shape, out


def _dt(d: date, t: time) -> datetime:
    return datetime.combine(d, t, tzinfo=TZ)


def _slot_occ(d: date, slot: Slot, multi: bool) -> Occurrence:
    suffix = d.isoformat() + (f"-{slot.start.strftime('%H%M')}" if multi else "")
    return Occurrence(_dt(d, slot.start), _dt(d, slot.end) if slot.end else None, True, suffix)


def _untimed(d: date) -> Occurrence:
    return Occurrence(_dt(d, time(0, 0)), None, False, d.isoformat())


def build_occurrences(shape: str, dates: list[date], tinfo: TimeInfo, warn: Warn) -> list[Occurrence]:
    """Zamienia (kształt dat, godzina) na wystąpienia. Bez filtrowania po zakresie."""
    occs: list[Occurrence] = []
    if tinfo.kind == "per_date":
        # „14:45 | 18:00” przy liście dat: GAK podaje godzinę dla każdej daty po kolei.
        # Tylko gdy liczba godzin = liczba dat; inaczej nie wiadomo, co do czego pasuje.
        if shape in ("single", "list") and len(tinfo.per_date) == len(dates):
            for d, slots in zip(dates, tinfo.per_date):
                occs += [_slot_occ(d, s, len(slots) > 1) for s in slots]
            return occs
        warn("time-unparsed", f"{len(tinfo.per_date)} godzin {tinfo.raw!r} dla {len(dates)} dat ({shape}) → timeKnown=false")
        tinfo = TimeInfo("unknown", raw=tinfo.raw)
    if shape in ("single", "list"):
        for i, d in enumerate(dates):
            if tinfo.kind == "slots":
                occs += [_slot_occ(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
            elif tinfo.kind == "weekly":
                if d.weekday() in tinfo.weekdays:
                    occs += [_slot_occ(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
                else:
                    warn("time-unparsed", f"reguła {tinfo.raw!r} nie pasuje do dnia tygodnia daty {d.isoformat()}")
                    occs.append(_untimed(d))
            elif tinfo.kind == "vernissage" and i == 0:
                occ = _slot_occ(d, tinfo.slots[0], False)
                if shape == "list":
                    occ.title_suffix = " – wernisaż"
                occs.append(occ)
            else:
                occs.append(_untimed(d))
        return occs

    if shape == "range":
        start, end = dates
        if start == end:
            return build_occurrences("single", [start], tinfo, warn)
        if tinfo.kind == "weekly":
            d = start
            while d <= end:
                if d.weekday() in tinfo.weekdays:
                    occs += [_slot_occ(d, s, len(tinfo.slots) > 1) for s in tinfo.slots]
                d += timedelta(days=1)
            if occs:
                return occs
            # żaden dzień zakresu nie pasuje do reguły – nie gubimy wydarzenia, tylko nie znamy godziny
            warn("time-unparsed", f"reguła {tinfo.raw!r} nie pasuje do żadnego dnia zakresu {start}–{end} → timeKnown=false")
        if tinfo.kind == "vernissage":
            occ = _slot_occ(start, tinfo.slots[0], False)
            occ.title_suffix = " – wernisaż"
            occs.append(occ)
        # zakres bez jednoznacznej reguły: jedno wydarzenie trwające od..do, godzina nieznana
        occs.append(Occurrence(_dt(start, time(0, 0)), _dt(end, time(23, 59)), False, None))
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
        return [_slot_occ(d, s, len(slots) > 1) for s, _ in slots]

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


# --- pozostałe pola ---------------------------------------------------------
def parse_venue(address: str | None, warn: Warn) -> tuple[Venue | None, str | None]:
    """Adres GAK -> (Venue, zapytanie do geokodera | None)."""
    raw = normalize_space(address) or None
    if not raw:
        return None, None
    segments = [normalize_space(s) for s in raw.split(",") if normalize_space(s)]
    streets, districts, names = [], [], []
    for seg in segments:
        if re.match(r"^gdańsk$", seg, re.I):
            continue
        if re.search(r"\d", seg) or re.match(r"^(ul|al|pl|os)\.\s", seg, re.I):
            streets.append(seg)
        elif match_district(seg):
            districts.append(match_district(seg))
        else:
            names.append(seg)

    multi = len(names) > 1 or len(districts) > 1 or len(streets) > 1 or (names and ":" in names[0])
    if multi:
        return Venue(name=raw, address=raw), None

    name = re.sub(r"^GAK\.\s+", "GAK ", names[0]) if names else None
    district = districts[0] if districts else None
    if streets:
        for vname, street_re, vdistrict, name_re in KNOWN_VENUES:
            if street_re.search(streets[0]):
                # sam adres placówki albo jej nazwa w innym zapisie („Gama GAK”) → nazwa kanoniczna;
                # inna nazwa pod tym adresem (np. „Park Oruński, Nowiny 2B”) zostaje bez zmian
                if name is None or name_re.search(name):
                    name = vname
                district = district or vdistrict
                break
    return Venue(name=name or raw, address=raw, district=district), geocode_query(streets[0] if streets else None, district)


def geocode_query(street: str | None, district: str | None) -> str | None:
    """Zapytanie do Nominatim: „Pilotów 11, Zaspa, Gdańsk”.

    Nominatim nie znajduje adresów z prefiksem „ul.”; dzielnica rozstrzyga ulice
    o tej samej nazwie (w Gdańsku są np. dwie Starowiejskie).
    """
    if not street:
        return None
    s = re.sub(r"\[.*?\]|\(.*?\)", "", street)
    s = re.sub(r"^(ul|ulica)\.?\s+", "", s.strip(), flags=re.I)
    s = re.sub(r"^al\.\s+", "aleja ", s, flags=re.I)
    s = re.sub(r"^pl\.\s+", "plac ", s, flags=re.I)
    s = normalize_space(s)
    return ", ".join(x for x in (s, district, "Gdańsk") if x)


def parse_audience(text: str | None, warn: Warn) -> tuple[list[str], list[str]]:
    """'Dorośli , Młodzież' -> (['dorosli','mlodziez'], nieznane etykiety)."""
    groups: list[str] = []
    unknown: list[str] = []
    for part in re.split(r"\s*,\s*", normalize_space(text)):
        if not part:
            continue
        key = part.lower()
        g = AUDIENCE_MAP.get(key)
        if g is None:
            unknown.append(part)
            warn("audience-unknown", f"nieznana grupa „dla kogo”: {part!r}")
        elif g not in groups:
            groups.append(g)
    return groups, unknown


def organizer_from_logo(logo: str | None) -> str | None:
    if not logo:
        return None
    stem = logo.lower().split("-full-logo")[0].split(".")[0]
    names: list[str] = []
    i = 0
    while i < len(stem):
        for token, name in LOGO_TOKENS:
            if stem.startswith(token, i):
                if name not in names:
                    names.append(name)
                i += len(token)
                break
        else:
            i += 1
    return ", ".join(names) or None


def accessibility_text(extra: dict[str, str], extra_text: str | None) -> str | None:
    for heading, text in extra.items():
        if heading.lower().startswith("dostępność"):
            return text
    if extra_text:
        m = re.search(r"Dostępność\s*:?\s*(.+)$", extra_text)
        if m:
            return m.group(1).strip()
    return None


def booking_url(links: list[dict[str, str]]) -> str | None:
    found = []
    for link in links:
        href = link.get("href", "")
        parts = urlsplit(href)
        host = parts.netloc.lower().split(":")[0]
        if not href.startswith("http"):
            continue
        if host == "docs.google.com" and not parts.path.startswith("/forms/"):
            continue
        if any(host == h or host.endswith("." + h) for h in BOOKING_HOSTS):
            if href not in found:
                found.append(href)
    return found[0] if len(found) == 1 else None  # kilka różnych linków → niejednoznaczne


def truncate(text: str | None, limit: int = DESCRIPTION_MAX) -> str | None:
    if not text:
        return None
    if len(text) <= limit:
        return text
    cut = text[:limit].rsplit(" ", 1)[0]
    return cut.rstrip(" ,;:") + "…"


def slug_from_url(url: str) -> str:
    return urlsplit(url).path.strip("/").split("/")[-1][:80] or "unknown"


# --- główna funkcja ---------------------------------------------------------
def normalize(
    detail: dict[str, Any],
    card: dict[str, Any] | None,
    fetched_at: datetime,
    warn: Warn,
    listing_month: tuple[int, int] | None = None,
    window: tuple[date, date] | None = None,
    page_url: str | None = None,
) -> tuple[list[Event], str | None]:
    """Zwraca (wystąpienia w oknie, zapytanie geokodera).

    page_url – URL, pod którym pobrano stronę; ostatni fallback, gdy strona nie ma canonical/og:url.
    """
    url = detail.get("url") or (card or {}).get("url") or page_url
    if not url:
        raise ValueError("brak URL wydarzenia")
    base_id = f"gak-{detail['postId']}" if detail.get("postId") else f"gak-{slug_from_url(url)}"

    detail_date = parse_short_date(detail.get("dateText") or "")
    shape, dates = resolve_card_dates((card or {}).get("date"), detail_date, listing_month, warn)
    if shape == "unknown" or not dates:
        raise ValueError(f"nie da się ustalić daty: lista={((card or {}).get('date') or {}).get('text')!r}, "
                         f"strona={detail.get('dateText')!r}")
    if card is None and detail_date is not None:
        warn("no-list-card", "brak karty z listy – nie wiadomo, czy to cykl; użyto tylko daty ze strony")

    tinfo = parse_time_text(detail.get("timeText"))
    if tinfo.kind == "unknown" and tinfo.raw:
        warn("time-unparsed", f"nierozpoznana godzina {tinfo.raw!r} → timeKnown=false")
    if shape == "range" and tinfo.kind == "slots" and dates[0] != dates[1]:
        warn("time-range-ambiguous",
             f"zakres {dates[0]}–{dates[1]} z godziną {tinfo.raw!r} bez dni tygodnia → jedno wydarzenie, timeKnown=false")
    occs = build_occurrences(shape, dates, tinfo, warn)

    src_cat = detail.get("sourceCategory") or (card or {}).get("sourceCategory")
    occs = apply_description_schedule(occs, shape, dates, tinfo, detail.get("description"), src_cat, warn)
    category = CATEGORY_MAP.get(src_cat or "", "inne")
    if src_cat and src_cat not in CATEGORY_MAP:
        warn("category-unknown", f"nieznana kategoria GAK {src_cat!r} → 'inne'")
    is_online = True if src_cat == "online" else None

    venue, geo_query = parse_venue(detail.get("addressText"), warn)
    organizer = organizer_from_logo(detail.get("logo"))
    if venue is None:
        if is_online:
            venue, geo_query = Venue(name="online"), None
        elif organizer:
            venue = Venue(name=organizer)  # placówka z logo na stronie wydarzenia, bez adresu
        else:
            raise ValueError("brak adresu i placówki – nie da się ustalić venue.name")

    p = parse_price_text(detail.get("priceText"))
    if detail.get("priceText") and p.min is None and p.isFree is None:
        warn("price-unparsed", f"nierozpoznana cena {detail.get('priceText')!r} → null")

    groups, unknown_groups = parse_audience(detail.get("audienceText"), warn)
    acc_raw = accessibility_text(detail.get("extraInfo") or {}, detail.get("extraText"))
    tags = [t for t in [src_cat] if t] + groups + [u.lower() for u in unknown_groups]

    total = len(occs)
    series_id = base_id if total > 1 or shape == "list" or (shape == "range" and tinfo.kind == "weekly") else None
    title = detail.get("title") or (card or {}).get("title")
    date_text = ((card or {}).get("date") or {}).get("text") or detail.get("dateText")

    events: list[Event] = []
    for occ in occs:
        if window is not None:
            w_from, w_to = window
            occ_end_day = (occ.end or occ.start).date()
            if occ.start.date() > w_to or occ_end_day < w_from:
                continue
        events.append(Event(
            id=f"{base_id}-{occ.id_suffix}" if occ.id_suffix else base_id,
            title=f"{title}{occ.title_suffix}",
            description=truncate(detail.get("description")),
            category=category,
            tags=tags,
            start=iso(occ.start),
            end=iso(occ.end) if occ.end else None,
            venue=Venue(**vars(venue)),
            price=Price(min=p.min, max=p.max, isFree=p.isFree, raw=p.raw),
            indoor=None,
            audience=Audience(
                familyFriendly=True if "rodziny" in groups else None,
                seniorFriendly=True if "seniorzy" in groups else None,
                groups=groups,
            ),
            languages=[],
            accessibility=Accessibility(signLanguage=True if "gluchi" in groups else None, raw=acc_raw),
            registrationRequired=p.registration,
            source=Source(SOURCE_NAME, SOURCE_URL),
            url=url,
            fetchedAt=iso(fetched_at),
            timeKnown=occ.time_known,
            seriesId=series_id,
            raw=Raw(dateText=date_text, timeText=detail.get("timeText") or None),
            sourceCategory=src_cat,
            organizer=organizer,
            imageUrl=detail.get("imageUrl") or (card or {}).get("imageUrl"),
            isOnline=is_online,
            bookingUrl=booking_url(detail.get("links") or []),
        ))
    return events, geo_query
