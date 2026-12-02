"""Normalizacja: karty z list dziennych + strona wydarzenia Trojmiasto.pl -> list[Event].

Źródłem prawdy o tym, KTÓREGO dnia wydarzenie się odbywa, są listy dzienne (`dzien,RRRR-MM-DD`):
karta z listy dnia D mówi „wydarzenie X jest w dniu D, godz. Y”. Strona wydarzenia daje pełną datę
z rokiem (zakresy, cykle), adres, opis, ceny i organizatora.

Wszystko deterministyczne. Czego nie da się jednoznacznie odczytać → null / timeKnown=false +
ostrzeżenie; nigdy nie dopisujemy danych, których nie ma w źródle.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta
from typing import Any

from ..core.audience import detect_audience, merge_audience
from ..core.event import Accessibility, Audience, Event, Price, Raw, Source, Venue, iso
from ..core.geocode import geocode_query
from ..core.hours import extract_opening_hours
from ..core.occurrences import (
    Occurrence, Warn, apply_description_rules, apply_description_schedule, apply_end_inference, build_occurrences,
)
from ..core.pl import (
    WEEKDAY_BY_NAME, TimeInfo, match_district, normalize_space, parse_date_span, parse_price_text, parse_time_text,
)
from ..core.text import booking_url, truncate

SOURCE_NAME = "Trojmiasto.pl"
SOURCE_URL = "https://www.trojmiasto.pl/imprezy/"

# --- kategorie ------------------------------------------------------------------
# Kategoria główna karty (`.event__item__category`) → enum. Dla „koncerty” i „film, kino” to wystarcza;
# dla pozostałych o enumie decyduje pierwszy pasujący podtyp z TYPE_PRIORITY, a gdy żaden – MAIN_DEFAULT.
MAIN_FIXED = {"koncerty": "muzyka", "film, kino": "film"}
MAIN_DEFAULT = {
    "spektakle": "teatr",
    "sport, rekreacja": "sport",
    "wystawy, spotkania": "spotkanie",
    "targi, konferencje": "spotkanie",
    "imprezy rozrywkowe": "inne",
    "okolicznościowe": "inne",
    "kulinaria": "inne",
}
# (podtyp ze źródła, enum) – kolejność = priorytet
TYPE_PRIORITY = [
    ("wernisaż", "wystawa"), ("wystawa", "wystawa"),
    ("balet", "taniec"), ("teatr tańca", "taniec"), ("kurs tańca", "taniec"), ("dancing", "taniec"),
    ("clubbing / disko", "taniec"),
    ("warsztaty", "warsztaty"), ("warsztat kulinarny", "warsztaty"),
    ("wieczór literacki", "literatura"),
    ("wykład / prezentacja", "nauka"), ("wykład", "nauka"), ("konferencja", "nauka"), ("debata", "nauka"),
    ("forum", "nauka"),
    ("spacer", "spacer"), ("gra miejska", "spacer"), ("rajd / wędrówka", "spacer"),
    ("muzyka na żywo", "muzyka"), ("recital", "muzyka"), ("opera / operetka", "muzyka"),
    ("projekcje filmowe", "film"),
    ("mecz", "sport"), ("turniej", "sport"), ("bieg", "sport"), ("trening", "sport"), ("joga", "sport"),
    ("zajęcia rekreacyjne", "sport"),
]
# slug kategorii z URL-a (/imprezy/<slug>/…) → nazwa kategorii jak na kartach listy
MAIN_BY_SLUG = {
    "koncerty": "koncerty", "film-kino": "film, kino", "spektakle": "spektakle",
    "wystawy-spotkania": "wystawy, spotkania", "sport-rekreacja": "sport, rekreacja",
    "imprezy-rozrywkowe": "imprezy rozrywkowe", "okolicznosciowe": "okolicznościowe",
    "targi-konferencje": "targi, konferencje", "kulinaria": "kulinaria",
}
KIDS_TYPES = {"teatr dla dzieci", "dla dzieci"}
# teksty ceny, które nie są ceną, ale też nie błędem parsowania (zostają tylko w price.raw)
PRICE_NON_NUMERIC = re.compile(r"^(na zaproszenie|szczegóły w opisie|bilety)$", re.I)
CITIES = {"gdańsk", "gdynia", "sopot"}
# Repertuar teatru (strona spektaklu, „Pozostałe terminy”): termin „Wtorek - Piątek, 1 grudnia - 4 grudnia,
# godz. 10:00” = przedstawienie każdego dnia o tej godzinie – portal dzieli serię na osobne terminy dokładnie tam,
# gdzie zmienia się godzina („Sobota - Niedziela, 5 - 6 grudnia, godz. 12:00” to osobny imp). Tylko krótkie serie.
SPECTACLE_RUN_MAX_DAYS = 14
_SPECTACLE_TIME = re.compile(r"^\s*(godz\.\s*\d{1,2}[:.]\d{2}(?:\s*(?:,|\bi\b)\s*\d{1,2}[:.]\d{2})*)", re.I)


def spectacle_time_text(text: str | None) -> str | None:
    """„godz. 10:00, 15:00 Teatr Miniatura - Wrzeszcz” → „godz. 10:00, 15:00” (w „Pozostałych terminach”
    portal dokleja do godziny nazwę sceny). Do parsowania; `raw.timeText` zostaje oryginalny."""
    m = _SPECTACLE_TIME.match(text or "")
    return m.group(1) if m else text


def map_category(main: str | None, types: list[str]) -> str:
    key = (main or "").strip().lower()
    if key in MAIN_FIXED:
        return MAIN_FIXED[key]
    low = {t.strip().lower() for t in types}
    for t, cat in TYPE_PRIORITY:
        if t in low:
            return cat
    return MAIN_DEFAULT.get(key, "inne")


# --- daty ---------------------------------------------------------------------
@dataclass
class DateShape:
    """Kształt daty ze źródła.

    kind: 'single' (jeden dzień), 'range' (od–do), 'weekly' („w każdą sobotę (od 05.12 do 26.12.2026)”),
          'unknown'.
    """
    kind: str
    start: date | None = None
    end: date | None = None
    weekdays: list[int] = field(default_factory=list)


_WEEKLY = re.compile(
    r"^w\s+każd\w*\s+(?P<days>.+?)\s*\(\s*(?:od\s+(?P<from>\d{1,2}\.\d{1,2}(?:\.\d{4})?)\s+)?"
    r"do\s+(?P<to>\d{1,2}\.\d{1,2}(?:\.\d{4})?)\s*\)$",
    re.I,
)
_WD_SPAN = re.compile(r"^(?P<a>[a-ząćęłńóśźż]+)\s*[-–]\s*(?P<b>[a-ząćęłńóśźż]+)$", re.I)


def _weekday(token: str) -> int | None:
    t = token.strip().lower()
    return WEEKDAY_BY_NAME.get(t) if len(t) > 3 else None


def _dm(text: str) -> tuple[int, int, int | None]:
    parts = [int(x) for x in text.split(".")]
    return parts[0], parts[1], (parts[2] if len(parts) > 2 else None)


def parse_weekly(text: str, ref: date | None, ld_end: date | None) -> DateShape | None:
    """„w każdy wtorek (do 15.12)”, „w każdą środę (od 02.12 do 09.12.2026)”, „w każdy wtorek i czwartek (…)”."""
    m = _WEEKLY.match(normalize_space(text))
    if not m:
        return None
    days: list[int] = []
    for tok in re.split(r"\s*(?:,|\bi\b|\boraz\b)\s*", m.group("days")):
        if not tok:
            continue
        wd = _weekday(tok)
        if wd is None:
            return None
        days.append(wd)
    if not days:
        return None
    d2, m2, y2 = _dm(m.group("to"))
    if y2 is None:
        # rok końca: z JSON-LD, jeśli dzień i miesiąc się zgadzają; inaczej najbliższy ≥ dzień listy
        if ld_end is not None and (ld_end.day, ld_end.month) == (d2, m2):
            y2 = ld_end.year
        elif ref is not None:
            y2 = ref.year if (m2, d2) >= (ref.month, ref.day) else ref.year + 1
        else:
            return None
    try:
        end = date(y2, m2, d2)
        start = None
        if m.group("from"):
            d1, m1, y1 = _dm(m.group("from"))
            start = date(y1 or y2, m1, d1)
            if y1 is None and start > end:
                start = date(y2 - 1, m1, d1)
    except ValueError:
        return None
    return DateShape("weekly", start, end, sorted(set(days)))


def parse_date_shape(text: str | None, ref: date | None, ld_end: date | None = None) -> DateShape:
    """Tekst daty ze strony wydarzenia albo z karty listy → DateShape.

    `ref` = dzień listy, z której pochodzi karta (karty mają tylko dzień tygodnia: „sobota”, „piątek - niedziela”).
    """
    t = normalize_space(text).rstrip(",").strip()
    if not t:
        return DateShape("unknown")
    w = parse_weekly(t, ref, ld_end)
    if w:
        return w
    span = parse_date_span(t)
    if span:
        return DateShape("single" if span[0] == span[1] else "range", span[0], span[1])
    if ref is not None:
        wd = _weekday(t)
        if wd is not None:
            return DateShape("single", ref, ref) if ref.weekday() == wd else DateShape("unknown")
        m = _WD_SPAN.match(t)
        if m and _weekday(m.group("a")) is not None and _weekday(m.group("b")) is not None:
            a, b = _weekday(m.group("a")), _weekday(m.group("b"))
            start = ref - timedelta(days=(ref.weekday() - a) % 7)  # type: ignore[operator]
            end = start + timedelta(days=(b - a) % 7)  # type: ignore[operator]
            if start <= ref <= end:
                return DateShape("range" if start != end else "single", start, end)
    return DateShape("unknown")


def _yearless_date(text: str, today: date) -> date | None:
    """„Wtorek, 1 grudnia” → najbliższa taka data nie wcześniejsza niż ~miesiąc przed `today`.

    Dzień tygodnia (jeśli jest) musi pasować do wyliczonej daty, inaczej None.
    """
    t = normalize_space(text).rstrip(",").strip()
    wd = None
    if "," in t:
        head, rest = t.split(",", 1)
        wd = _weekday(head.strip())
        if wd is not None:
            t = rest.strip()
    for year in (today.year, today.year + 1):
        span = parse_date_span(f"{t} {year}")
        if not span or span[0] != span[1]:
            return None
        d = span[0]
        if d < today - timedelta(days=31):
            continue
        return d if wd is None or d.weekday() == wd else None
    return None


def _ld_date(value: str | None) -> date | None:
    try:
        return datetime.fromisoformat(value).date() if value else None
    except ValueError:
        return None


# --- miejsce --------------------------------------------------------------------
def build_venue(detail: dict[str, Any], card: dict[str, Any] | None, warn: Warn) -> tuple[Venue, str | None]:
    """Adres ze strony („Gdańsk, Rajska 4C” + „(Oliwa)”) → (Venue, zapytanie geokodera | None)."""
    address = normalize_space(detail.get("addressText")) or None
    note = normalize_space(detail.get("addressNote")) or None
    city = None
    street = None
    if address:
        segs = [s.strip() for s in address.split(",") if s.strip()]
        if segs and segs[0].lower() in CITIES:
            city = segs[0]
            segs = segs[1:]
        street = ", ".join(segs) or None
    city = city or (card or {}).get("city")
    if city and city.lower() != "gdańsk":
        warn("city", f"miasto {city!r} – lista była filtrowana po Gdańsku")
    district = None
    if note:
        inner = note.strip("() ")
        district = match_district(inner)
    full = " ".join(x for x in (address, note) if x) or None
    name = detail.get("place") or (card or {}).get("place") or street or city
    if not name:
        raise ValueError("brak miejsca i adresu – nie da się ustalić venue.name")
    # geokodujemy tylko adres z numerem (nie „Trójmiejski Park Krajobrazowy”, nie „różne lokalizacje”)
    geo = geocode_query(street, district) if street and re.search(r"\d", street) else None
    return Venue(name=name, address=full, district=district), geo


# --- pozostałe pola ---------------------------------------------------------------
def pick_booking_url(detail: dict[str, Any]) -> str | None:
    """Jeden link do biletów/zapisów: znany serwis zapisów → jedyny link w „Informacji o biletach”
    → jedyny przycisk „Kup bilet”. Kilka różnych → null (niejednoznaczne)."""
    links = detail.get("ticketInfoLinks") or []
    known = booking_url(links)
    if known:
        return known
    hrefs = list(dict.fromkeys(link["href"] for link in links))
    if len(hrefs) == 1:
        return hrefs[0]
    if hrefs:
        return None
    buy = list(dict.fromkeys(detail.get("buyLinks") or []))
    return buy[0] if len(buy) == 1 else None


def _tags(*groups: list[str]) -> list[str]:
    out: list[str] = []
    for g in groups:
        for t in g:
            t = normalize_space(t).lower()
            if t and t not in out:
                out.append(t)
    return out


def _occ_in_window(o: Occurrence, window: tuple[date, date] | None) -> bool:
    if window is None:
        return True
    return not (o.start.date() > window[1] or (o.end or o.start).date() < window[0])


# --- główna funkcja ---------------------------------------------------------------
def normalize(
    imp_id: str,
    cards_by_day: dict[date, dict[str, Any]],
    detail: dict[str, Any] | None,
    fetched_at: datetime,
    warn: Warn,
    window: tuple[date, date] | None = None,
    outdoor: bool = False,
) -> tuple[list[Event], str | None]:
    """(id, karty z list dziennych, strona wydarzenia) → (wystąpienia w oknie, zapytanie geokodera).

    `detail` = wynik `parse_event_page` albo None, gdy strony nie było (landing bez szczegółów) –
    wtedy Event powstaje z samych kart. `outdoor` = wydarzenie jest na liście „Plenerowe”.
    """
    detail = detail or {}
    days = sorted(cards_by_day)
    card = cards_by_day[days[0]] if days else None
    # Strona spektaklu (kind="spectacle") ma ten sam zestaw pól co strona wydarzenia (data, godzina,
    # miejsce dla danego imp_id), więc traktujemy ją jako pełne źródło szczegółów - także bez karty z listy
    # (tryb --url / --html na pojedynczym spektaklu).
    is_imp_page = detail.get("kind") in ("event", "spectacle")
    if card is None and not is_imp_page:
        raise ValueError("brak karty z listy i strony wydarzenia")
    base_id = f"trojmiasto-{imp_id}"
    ld = detail.get("ld") or {}
    if "Cancelled" in (ld.get("eventStatus") or ""):
        warn("cancelled", "wydarzenie odwołane (JSON-LD eventStatus=EventCancelled) – pomijam")
        return [], None

    # --- kształt daty: strona wydarzenia (ma rok), inaczej karta ---
    ld_start, ld_end = _ld_date(ld.get("startDate")), _ld_date(ld.get("endDate"))
    shape = DateShape("unknown")
    date_text = time_text = None
    if is_imp_page and detail.get("dateText"):
        shape = parse_date_shape(detail["dateText"], days[0] if days else None, ld_end)
        date_text, time_text = detail["dateText"], detail.get("timeText")
        if shape.kind in ("single", "range") and ld_start:
            if (shape.start, shape.end) != (ld_start, ld_end or ld_start):
                warn("date-mismatch", f"data na stronie {detail['dateText']!r} ≠ JSON-LD {ld_start}–{ld_end} – używam tekstu")
    if shape.kind == "unknown" and card is not None:
        shape = parse_date_shape(card.get("dayText"), days[0], ld_end)
        date_text, time_text = card.get("dateText"), card.get("timeText")
        if shape.kind == "unknown" and detail.get("dateText") and is_imp_page:
            warn("date-unparsed", f"nierozpoznana data {detail['dateText']!r} / karta {card.get('dayText')!r}")
    if shape.kind == "unknown" and not days and detail.get("kind") == "spectacle" and detail.get("dateText"):
        # Harmonogram spektaklu podaje datę bez roku („Wtorek, 1 grudnia”), a karty z listy (która daje dzień)
        # nie ma. Rok ustalamy z daty pobrania i sprawdzamy zgodność dnia tygodnia - gdy się nie zgadza,
        # nie zgadujemy.
        d = _yearless_date(detail["dateText"], fetched_at.date())
        if d is not None:
            shape = DateShape("single", d, d)
    if shape.kind == "unknown" and not days:
        raise ValueError(f"nie da się ustalić daty: {detail.get('dateText')!r}")

    category_main = (card or {}).get("category")
    if not category_main and detail.get("typeMains"):
        category_main = MAIN_BY_SLUG.get(detail["typeMains"][0])
    types = list(dict.fromkeys(((card or {}).get("types") or []) + (detail.get("types") or [])))
    category = map_category(category_main, types)
    if category_main and category_main.lower() not in MAIN_FIXED and category_main.lower() not in MAIN_DEFAULT:
        warn("category-unknown", f"nieznana kategoria {category_main!r} → {category!r}")

    tinfo = parse_time_text(spectacle_time_text(time_text) if detail.get("kind") == "spectacle" else time_text)
    if tinfo.kind == "unknown" and tinfo.raw:
        warn("time-unparsed", f"nierozpoznana godzina {tinfo.raw!r} → timeKnown=false")

    occs: list[Occurrence] = []
    if shape.kind == "single":
        # Każdy dzień, w którym lista pokazuje wydarzenie, to osobne wystąpienie z godziną z karty tego dnia
        # (te same id „impNNN” bywają w kilku dniach, np. spektakl grany 5.12 i 14.02).
        for d in days or [shape.start]:  # type: ignore[list-item]
            c = cards_by_day.get(d)
            if c is not None and c.get("timeText"):
                ti = parse_time_text(c["timeText"])
            elif d == shape.start:
                ti = tinfo
            else:
                ti = TimeInfo("unknown")
            if ti.kind == "unknown" and ti.raw and ti.raw != tinfo.raw:
                warn("time-unparsed", f"nierozpoznana godzina {ti.raw!r} ({d}) → timeKnown=false")
            occs += build_occurrences("single", [d], ti, warn)
        if is_imp_page and days and shape.start not in days and window and window[0] <= shape.start <= window[1]:
            warn("list-mismatch", f"strona podaje {shape.start}, a lista pokazuje dni {', '.join(map(str, days))}")
    elif shape.kind == "range":
        dates = [shape.start, shape.end]
        run_days = (shape.end - shape.start).days + 1  # type: ignore[operator]
        if detail.get("kind") == "spectacle" and tinfo.kind == "slots" and run_days <= SPECTACLE_RUN_MAX_DAYS:
            every = [shape.start + timedelta(days=i) for i in range(run_days)]  # type: ignore[operator]
            occs = build_occurrences("list", every, tinfo, warn)
            warn("time-from-repertoire", f"termin z repertuaru {date_text!r}, {tinfo.raw!r} → przedstawienie "
                                         f"każdego dnia ({run_days} dni)")
        else:
            occs = build_occurrences("range", dates, tinfo, warn)  # type: ignore[arg-type]
            occs = apply_description_schedule(occs, "range", dates, tinfo, detail.get("description"),  # type: ignore[arg-type]
                                              category, warn)
            occs = apply_description_rules(occs, "range", dates, tinfo, detail.get("description"),  # type: ignore[arg-type]
                                           category, warn)
            if tinfo.kind == "slots" and len(occs) == 1 and not occs[0].time_known:
                warn("time-range-ambiguous", f"zakres {shape.start}–{shape.end} z godziną {tinfo.raw!r} bez dni "
                                             "tygodnia → jedno wydarzenie, timeKnown=false")
    elif shape.kind == "weekly":
        lo = shape.start or ld_start or (days[0] if days else None)
        hi = shape.end
        if window is not None:
            lo = max(lo, window[0]) if lo else window[0]
            hi = min(hi, window[1]) if hi else window[1]
        rule_days = []
        d = lo
        while d is not None and hi is not None and d <= hi:
            if d.weekday() in shape.weekdays:
                rule_days.append(d)
            d += timedelta(days=1)
        listed = [d for d in days if window is None or window[0] <= d <= window[1]]
        if days:
            # Wystąpienie = dzień, który potwierdza i reguła, i kalendarz portalu. Lista bywa uboższa
            # (np. lista „dziś” bez zajęć, które już były; „Coolturalna Domówka” 22:00 nieobecna 1.12
            # bez podanej przyczyny) – takich dni nie dopisujemy.
            both = [d for d in rule_days if d in set(listed)]
            if both != rule_days or set(listed) - set(rule_days):
                warn("list-mismatch", f"reguła {date_text!r} daje dni {[str(x) for x in rule_days]}, lista pokazuje "
                                      f"{[str(x) for x in listed]} – zostają tylko wspólne: {[str(x) for x in both]}")
            rule_days = both
        if rule_days:
            occs = build_occurrences("list", rule_days, tinfo, warn)
    else:
        for d in days:
            c = cards_by_day[d]
            warn("date-unparsed", f"nierozpoznana data {c.get('dateText')!r} ({d}) → timeKnown=false")
            occs += build_occurrences("single", [d], TimeInfo("unknown", raw=c.get("timeText")), warn)

    venue, geo = build_venue(detail, card, warn)

    price_text = detail.get("priceText") or (card or {}).get("priceText")
    p = parse_price_text(price_text)
    registration = p.registration
    if price_text and re.search(r"\brezerwacj", price_text, re.I):
        registration = True  # „wstęp wolny - wymagana rezerwacja”
    if price_text and p.min is None and p.isFree is None and not PRICE_NON_NUMERIC.match(price_text.strip()):
        warn("price-unparsed", f"nierozpoznana cena {price_text!r} → null")

    groups: list[str] = []
    if (card or {}).get("kids") or KIDS_TYPES & {t.lower() for t in types}:
        groups.append("dzieci")
    is_online = True if "Online" in (ld.get("attendanceMode") or "") else None
    # Kanoniczny adres spektaklu nie ma ?imp=, więc wskazywałby cały cykl zamiast tego przedstawienia -
    # dla spektaklu wolimy link z karty (ma ?imp=), a bez karty dokładamy imp_id sami.
    if detail.get("kind") == "event" and detail.get("url"):
        url = detail["url"]
    elif (card or {}).get("url"):
        url = card["url"]
    elif detail.get("kind") == "spectacle" and detail.get("url"):
        url = f"{detail['url']}?imp={imp_id}"
    else:
        url = detail.get("url")
    if not url:
        raise ValueError("brak URL wydarzenia")
    title = detail.get("title") or (card or {}).get("title")
    aud = merge_audience(groups, None, None, None, None, detect_audience(title, detail.get("description")))
    groups = aud.groups
    tags = _tags([category_main or ""], types, groups, ["plener"] if outdoor else []) + aud.tags
    occs = apply_end_inference(occs, detail.get("description"), warn, detail.get("durationText"))
    opening = None
    if category == "wystawa" and any(not o.time_known and o.id_suffix is None for o in occs):
        opening = extract_opening_hours(tinfo.slots if tinfo.kind == "slots" else None, tinfo.raw,
                                        detail.get("description"))
    occs = [o for o in occs if _occ_in_window(o, window)]
    series_id = base_id if len(occs) > 1 or shape.kind == "weekly" else None

    events = []
    for occ in occs:
        events.append(Event(
            id=f"{base_id}-{occ.id_suffix}" if occ.id_suffix else base_id,
            title=f"{title}{occ.title_suffix}",
            description=truncate(detail.get("description")),
            category=category,
            tags=list(tags),
            start=iso(occ.start),
            end=iso(occ.end) if occ.end else None,
            venue=Venue(**vars(venue)),
            price=Price(min=p.min, max=p.max, isFree=p.isFree, raw=p.raw),
            indoor=False if outdoor else None,
            audience=Audience(ageMin=aud.ageMin, familyFriendly=aud.familyFriendly, seniorFriendly=aud.seniorFriendly,
                              groups=list(groups)),
            languages=[],
            accessibility=Accessibility(signLanguage=aud.signLanguage),
            registrationRequired=registration,
            source=Source(SOURCE_NAME, SOURCE_URL),
            url=url,
            fetchedAt=iso(fetched_at),
            timeKnown=occ.time_known,
            seriesId=series_id,
            raw=Raw(dateText=date_text, timeText=time_text),
            sourceCategory=category_main,
            organizer=detail.get("organizer"),
            imageUrl=detail.get("imageUrl") or (card or {}).get("imageUrl"),
            isOnline=is_online,
            bookingUrl=pick_booking_url(detail),
            openingHours=dict(opening) if opening and not occ.time_known and occ.id_suffix is None else None,
        ))
    return events, geo
