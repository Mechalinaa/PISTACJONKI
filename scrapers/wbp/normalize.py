"""Normalizacja: surowe dane WBP (pozycja kalendarza + strona wydarzenia + adres filii) -> list[Event].

Wszystko deterministyczne. Gdy czegoś nie da się jednoznacznie odczytać → null / timeKnown=false
+ ostrzeżenie. Reguły pól (patrz też scrapers/README.md, sekcja WBP):

- data/godzina: pola paska bocznego „Data wydarzenia” (DD.MM.RRRR), „Godzina wydarzenia”,
  „Data zakończenia wydarzenia” (DD/MM/RRRR); godzin z opisu NIE zgadujemy (wyjątek: wspólny
  `apply_description_schedule` dla przedziałów bez godziny, tak jak w GAK),
- kategoria: źródło ma tylko taksonomię „Wydarzenia literackie”; poza nią kategorię bierzemy
  ze słów kluczowych TYTUŁU (np. „wystawa” → wystawa, „warsztaty” → warsztaty), inaczej „inne”,
- odbiorcy: taksonomia „Wydarzenia dla dzieci/młodzieży/dorosłych/seniorów”,
- cena: tylko zdania opisu o cenie/wstępie („Wstęp wolny”, „Zajęcia są bezpłatne”, „20 zł”),
- język: tylko gdy źródło mówi o języku wydarzenia („po angielsku”, „w języku ukraińskim”)
  albo podaje opis po ukraińsku,
- indoor: True, gdy miejscem jest filia biblioteki (sala w budynku) i opis nie wskazuje na
  plener ani innego miejsca; w pozostałych przypadkach null.
"""
from __future__ import annotations

import re
from datetime import date, datetime
from typing import Any

from ..core.audience import detect_audience, merge_audience
from ..core.event import GDANSK_BBOX, Accessibility, Audience, Event, Price, Raw, Source, Venue, iso
from ..core.geocode import geocode_query
from ..core.hours import extract_opening_hours
from ..core.occurrences import (
    Warn, apply_description_rules, apply_description_schedule, apply_end_inference, build_occurrences,
)
from ..core.pl import match_district, normalize_space, parse_price_text, parse_time_text
from ..core.text import booking_url, truncate

SOURCE_NAME = "Wojewódzka i Miejska Biblioteka Publiczna w Gdańsku"
SOURCE_URL = "https://wbpg.org.pl/nadchodzace-wydarzenia/"
ID_PREFIX = "wbp"
# formularze zapisów WBP (Nextcloud Forms) – obok wspólnej listy hostów z core/text.py
BOOKING_EXTRA_HOSTS = ("nc.wbpg.org.pl",)

# taksonomia „grupa docelowa” -> audience.groups
AUDIENCE_MAP = {
    "wydarzenia dla dzieci": "dzieci",
    "wydarzenia dla młodzieży": "mlodziez",
    "wydarzenia dla dorosłych": "dorosli",
    "wydarzenia dla seniorów": "seniorzy",
}
# taksonomie, które nie są grupą odbiorców, tylko kategorią
TAXONOMY_CATEGORY = {"wydarzenia literackie": "literatura"}

# słowa kluczowe tytułu -> kategoria (pierwsze trafienie wygrywa; kolejność ma znaczenie)
TITLE_CATEGORY: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\bwernisa[żz]|\bfinisa[żz]|\bwystaw", re.I), "wystawa"),
    (re.compile(r"\bkoncert|\bmuzyk|\bśpiew|\bkolęd", re.I), "muzyka"),
    (re.compile(r"\bspektakl|\bteatr|\bkamishibai|\bprzedstawieni", re.I), "teatr"),
    (re.compile(r"\bfilm|\bseans|\bkino\b|\bkinow|\bprojekcj|\beuroshorts", re.I), "film"),
    (re.compile(r"\bspacer|\bgra miejska", re.I), "spacer"),
    (re.compile(r"\bgimnasty|\bjog[ai]\b|\bćwicze|\bfitness|\bszach|\bdemi-pli|\bzumb|\bnordic", re.I), "sport"),
    (re.compile(r"\btaniec|\btańc|\btaneczn", re.I), "taniec"),
    (re.compile(r"\bwarsztat|\bzajęcia plastyczne|\bkreatywn|\borigami|\brękodzie", re.I), "warsztaty"),
    (re.compile(r"\bspotkanie autorskie|\bdyskusyjn\w* klub\w* książki|\bdkk\b|\bpoezj|\bpoety|\bgłośne czytanie"
                r"|\bczytan|\bliterac|\bbajk|\bksiążk", re.I), "literatura"),
    (re.compile(r"\bwykład|\bprelekcj|\bkonsultacj|\bkurs\b|\bszkoleni|\bporady|\bkonwersacj|\bjęzyk", re.I), "nauka"),
    (re.compile(r"\bspotkani|\bklub\b|\bplanszów|\bgry planszowe|\bgratka dla gracza|\bpiknik|\bmikołaj", re.I), "spotkanie"),
]

CANCELLED = re.compile(r"\bodwołan[ey]\b", re.I)
# komunikaty biblioteki publikowane jako „wydarzenia” (ankiety, godziny otwarcia, przerwy, zamknięcia)
NOTICE = re.compile(r"^ankieta\b|\bgodzin\w* (?:otwarcia|działania|pracy)\b|\bprzerwa\b.*\bw pracy\b"
                    r"|\bbędzie nieczynn|\bbiblioteka (?:będzie )?(?:zamknięta|nieczynna)\b", re.I)

# --- język ---------------------------------------------------------------------
LANG_PATTERNS = {
    "en": re.compile(r"\bpo angielsku\b|\bw języku angielskim\b|\bin english\b|\benglish conversation", re.I),
    "uk": re.compile(r"\bpo ukraińsku\b|\bw języku ukraińskim\b|українською|українській мові", re.I),
}
_ACT = r"(?:konwersacj|zajęci|spotkani|spotykam|warsztat|czytani|czytam|rozmaw|prowadzon|odbywa|klub)\w*[^.\n]{0,40}"
LANG_ACTIVITY = {
    "en": re.compile(_ACT + r"(?:po angielsku|w języku angielskim)|\b(?:talk|held|conducted|speak)\w*\b[^.\n]{0,30}\bin english",
                     re.I),
    "uk": re.compile(_ACT + r"(?:po ukraińsku|w języku ukraińskim)", re.I),
}
_UK_LETTERS = re.compile(r"[іїєґІЇЄҐ]")
_CYRILLIC = re.compile(r"[Ѐ-ӿ]")

# --- miejsce / indoor ------------------------------------------------------------
OUTDOOR = re.compile(r"\bplener|\bna zewnątrz|\bna świeżym powietrzu|\bspacer|\bwycieczk|\bw parku\b|\bw ogrodzie\b|\bogród\b"
                     r"|\bna placu\b|\bna skwerze|\bgra miejska|\bna plaży|\bpiknik", re.I)
PLACE_LINE = re.compile(r"^\s*(?:📍|📌|miejsce\s*:)", re.I)
ONLINE = re.compile(r"\bonline\b|\bna platformie zoom|\btransmisj\w* na żywo", re.I)

# --- cena / zapisy ---------------------------------------------------------------
PRICE_SENTENCE = re.compile(r"bezpłatn|nieodpłatn|odpłatn|\bwstęp\b|\bbilety?:|\bcen[ay] bilet|\d\s*zł\b|\bcena\b|\bkoszt\b|\bkoszt\w* udziału|free of charge|💰", re.I)
PRICE_EXCLUDE = re.compile(r"wygra|nagrod|konkurs|kaucj|wypożycz|fotografowan|filmowan|regulamin", re.I)
# „Wstęp: Wolny!”, „wstęp jest wolny” → forma rozpoznawana przez core.pl („wstęp wolny”)
FREE_ENTRY = re.compile(r"wstęp\s*(?::|jest)?\s*(wolny|bezpłatny)", re.I)
REG_YES = re.compile(r"\bzapis(?:y|ów|ach|ami|u)?\b|\bzapisz\w*|obowiązuj\w* zapisy|\brejestracj|\bzgłoszeni\w*"
                     r"|deklaracj\w* udziału|\bsign up\b|liczba miejsc ograniczona|decyduje kolejność", re.I)
REG_NO = re.compile(r"\bbez zapisów\b|\bnie obowiązują zapisy\b|\bnie trzeba się zapisywać\b|\bbez wcześniejszych zapisów", re.I)

# --- wiek --------------------------------------------------------------------------
AGE_PATTERNS = [
    re.compile(r"\bw wieku\s+(\d{1,2})\s*(?:[-–]\s*\d{1,2}\s*)?(?:lat|lata)\b", re.I),
    re.compile(r"\b(?:od|powyżej)\s+(\d{1,2})\s*(?:\.\s*)?(?:roku życia|lat|lata|r\.\s*ż\.)", re.I),
    re.compile(r"\bod lat\s+(\d{1,2})\b", re.I),
    re.compile(r"\bdla dzieci\s+(\d{1,2})\s*[-–]\s*\d{1,2}\s*(?:lat|lata)\b", re.I),
    re.compile(r"\b(\d{1,2})\s*\+", re.I),
]


class NoVenue(ValueError):
    """Nie da się ustalić miejsca – wydarzenie pomijamy (trwale, nie blokuje --push)."""


def clean_time_text(text: str | None) -> str | None:
    """'12;00' / '18: 00' → '12:00' / '18:00' – tylko gdy całe pole to jedna godzina."""
    m = re.fullmatch(r"\s*(\d{1,2})\s*[;:]\s*(\d{2})\s*", text or "")
    return f"{m.group(1)}:{m.group(2)}" if m else text


def _branch_pattern(name: str) -> re.Pattern[str]:
    """'Biblioteka Babie Lato' → dopasuje też „Biblioteki Babie Lato”, „w Bibliotece Babie Lato”."""
    parts = []
    for w in name.split():
        w = re.escape(w)
        parts.append(w[:-1] + r"\w*" if len(w) > 4 else w)
    return re.compile(r"\b" + r"\s+".join(parts) + r"(?!\w)", re.I)


def find_branch(title: str, text: str, branches: dict[str, str | None]) -> dict[str, Any] | None:
    """Filia wymieniona z nazwy w tytule (pierwszeństwo) albo w opisie – tylko gdy dokładnie jedna."""
    pats = {name: _branch_pattern(name) for name in branches}
    for haystack in (title, text):
        hits = [n for n, p in pats.items() if p.search(haystack or "")]
        if len(hits) == 1:
            return {"name": hits[0], "url": branches[hits[0]]}
        if len(hits) > 1:
            return None
    return None


def parse_dmy(text: str | None) -> date | None:
    """'03.12.2026' / '03/12/2026' -> date; inny format -> None."""
    m = re.fullmatch(r"\s*(\d{1,2})[./](\d{1,2})[./](\d{4})\s*", text or "")
    if not m:
        return None
    try:
        return date(int(m.group(3)), int(m.group(2)), int(m.group(1)))
    except ValueError:
        return None


def map_category(title: str, labels: list[str]) -> str:
    for label in labels:
        if label.lower() in TAXONOMY_CATEGORY:
            return TAXONOMY_CATEGORY[label.lower()]
    for pattern, cat in TITLE_CATEGORY:
        if pattern.search(title):
            return cat
    return "inne"


def parse_audience(labels: list[str], warn: Warn) -> list[str]:
    groups: list[str] = []
    for label in labels:
        key = label.lower()
        if key in TAXONOMY_CATEGORY:
            continue
        g = AUDIENCE_MAP.get(key)
        if g is None:
            warn("audience-unknown", f"nieznana grupa odbiorców {label!r}")
        elif g not in groups:
            groups.append(g)
    return groups


def detect_languages(title: str, text: str) -> list[str]:
    """Języki wydarzenia – tylko gdy źródło mówi to wprost (nigdy domyślne 'pl')."""
    # Tytuł mówi o samym wydarzeniu; w opisie język musi dotyczyć zajęć („konwersacje w języku angielskim”),
    # a nie np. księgozbioru („książki po angielsku”).
    langs = [code for code, pattern in LANG_PATTERNS.items()
             if pattern.search(title) or LANG_ACTIVITY[code].search(text)]
    # opis (także) po ukraińsku: ≥ 40 znaków cyrylicy, w tym litery typowe tylko dla ukraińskiego
    if "uk" not in langs and len(_CYRILLIC.findall(text)) >= 40 and _UK_LETTERS.search(text):
        langs.append("uk")
    return langs


def extract_price_text(text: str) -> str | None:
    """Zdania opisu o cenie/wstępie (bez konkursów i nagród) → surowy tekst ceny."""
    found: list[str] = []
    for line in text.split("\n"):
        if line.lstrip().startswith("#"):
            continue  # linia hashtagów (#WstępWolny) – nie jest zdaniem o cenie
        for sent in re.split(r"(?<=[.!?])\s+", line):
            sent = normalize_space(sent)
            if sent and PRICE_SENTENCE.search(sent) and not PRICE_EXCLUDE.search(sent) and sent not in found:
                found.append(sent)
    raw = " | ".join(found)
    return raw[:300] if raw else None


def detect_registration(title: str, text: str) -> bool | None:
    if REG_NO.search(text):
        return False
    if re.search(r"\bkoniec zapisów\b|\bzapisy\b", title, re.I) or REG_YES.search(text):
        return True
    return None


def detect_age_min(texts: list[str]) -> int | None:
    ages: set[int] = set()
    for t in texts:
        for p in AGE_PATTERNS:
            for m in p.finditer(t or ""):
                ages.add(int(m.group(1)))
    return ages.pop() if len(ages) == 1 else None  # kilka różnych → niejednoznaczne


def split_address(address: str | None) -> tuple[str | None, str | None]:
    """'ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa' -> ('ul. Opata J. Rybińskiego 9', 'Oliwa')."""
    a = normalize_space(address)
    if not a:
        return None, None
    m = re.match(r"^(.*?)[,\s]+\d{2}-\d{3}\s+(.*)$", a)
    if not m:
        return a, None
    street, rest = m.group(1).strip(" ,"), m.group(2)
    rest = re.sub(r"^gdańsk\s*[-–]?\s*", "", rest, flags=re.I).strip()
    return street or None, match_district(rest) if rest else None


def booking_links(links: list[dict[str, str]]) -> list[dict[str, str]]:
    """Z chmury WBP (nc.wbpg.org.pl) bierzemy tylko formularze (`/apps/forms/`), nie udostępnione pliki."""
    return [lk for lk in links
            if "nc.wbpg.org.pl" not in lk.get("href", "") or "/apps/forms/" in lk.get("href", "")]


def decide_indoor(venue_is_library: bool, title: str, text: str, filia: dict[str, Any] | None,
                  street: str | None, warn: Warn) -> bool | None:
    if not venue_is_library:
        return None
    if OUTDOOR.search(title) or OUTDOOR.search(text):
        return None
    place_lines = [ln for ln in text.split("\n") if PLACE_LINE.search(ln)]
    if place_lines:
        filia_name = ((filia or {}).get("name") or "").lower()
        street_word = re.sub(r"^(ul|al|pl)\.\s*", "", (street or "").lower()).split(" ")[0] if street else ""
        ok = any("bibliotek" in ln.lower() or (filia_name and filia_name in ln.lower())
                 or (street_word and street_word in ln.lower()) for ln in place_lines)
        if not ok:
            warn("venue-other", f"opis podaje inne miejsce niż filia: {place_lines[0][:120]!r} → indoor=null")
            return None
    return True


def normalize(
    detail: dict[str, Any],
    entry: dict[str, Any] | None,
    filia_info: dict[str, Any] | None,
    fetched_at: datetime,
    warn: Warn,
    window: tuple[date, date] | None = None,
    page_url: str | None = None,
) -> tuple[list[Event], str | None]:
    """Zwraca (wystąpienia w oknie, zapytanie geokodera).

    entry – pozycja kalendarza z listy (`{date, title, url}`) albo None (tryb --url / --html).
    filia_info – `{name, address}` ze strony filii albo None.
    """
    url = detail.get("url") or (entry or {}).get("url") or page_url
    if not url:
        raise ValueError("brak URL wydarzenia")
    if not detail.get("postId"):
        raise ValueError("brak id wpisu (body.postid-N)")
    base_id = f"{ID_PREFIX}-{detail['postId']}"
    title = detail.get("title") or (entry or {}).get("title")
    if not title:
        raise ValueError("brak tytułu")

    # --- daty ---
    start_day = parse_dmy(detail.get("dateText"))
    if start_day is None:
        raise ValueError(f"nie da się odczytać „Data wydarzenia”: {detail.get('dateText')!r}")
    if entry and entry.get("date") and entry["date"] != start_day.isoformat():
        warn("date-mismatch", f"kalendarz listy: {entry['date']}, strona wydarzenia: {start_day.isoformat()} – używam strony")
    end_day = parse_dmy(detail.get("endDateText"))
    if detail.get("endDateText") and end_day is None:
        warn("date-unparsed", f"nierozpoznana data zakończenia {detail.get('endDateText')!r} – pomijam")
    if end_day is not None and end_day < start_day:
        warn("date-unparsed", f"data zakończenia {end_day} przed datą rozpoczęcia {start_day} – pomijam")
        end_day = None
    if end_day is None or end_day == start_day:
        shape, dates = "single", [start_day]
    else:
        shape, dates = "range", [start_day, end_day]

    tinfo = parse_time_text(clean_time_text(detail.get("timeText")))
    tinfo.raw = detail.get("timeText") or None
    if tinfo.kind == "unknown" and tinfo.raw:
        warn("time-unparsed", f"nierozpoznana godzina {tinfo.raw!r} → timeKnown=false")
    category = map_category(title, detail.get("audienceLabels") or [])
    occs = build_occurrences(shape, dates, tinfo, warn)
    occs = apply_description_schedule(occs, shape, dates, tinfo, detail.get("description"), category, warn)
    occs = apply_description_rules(occs, shape, dates, tinfo, detail.get("description"), category, warn)
    if shape == "range" and tinfo.kind == "slots" and len(occs) == 1 and not occs[0].time_known:
        warn("time-range-ambiguous",
             f"zakres {dates[0]}–{dates[1]} z godziną {tinfo.raw!r} bez dni tygodnia → jedno wydarzenie, timeKnown=false")
    occs = apply_end_inference(occs, detail.get("description"), warn)
    opening = None
    if category == "wystawa" and any(not o.time_known and o.id_suffix is None for o in occs):
        opening = extract_opening_hours(tinfo.slots if tinfo.kind == "slots" else None, tinfo.raw,
                                        detail.get("description"))
    series_id = base_id if len(occs) > 1 else None
    if window is not None:
        occs = [o for o in occs if o.start.date() <= window[1] and (o.end or o.start).date() >= window[0]]
    if not occs:
        return [], None  # nic w oknie – reszta pól (i brak miejsca) nie ma znaczenia

    # --- pozostałe pola ---
    text = detail.get("description") or ""
    full_text = "\n".join(t for t in (detail.get("shortDescription"), text) if t)
    labels = detail.get("audienceLabels") or []
    groups = parse_audience(labels, warn)
    if re.search(r"\brodzin|\bfamilij", title, re.I) and "rodziny" not in groups:
        groups.append("rodziny")
    age_min = detect_age_min([title, detail.get("shortDescription") or "", text])
    aud = merge_audience(groups, age_min, True if "rodziny" in groups else None, True if "seniorzy" in groups else None,
                         None, detect_audience(title, full_text))
    groups = aud.groups

    filia = detail.get("filia")
    address = (filia_info or {}).get("address")
    street, district = split_address(address)
    if filia and filia.get("name"):
        venue = Venue(name=filia["name"], address=address, district=district)
    else:
        raise NoVenue("brak filii (pole „Filia”) i jednoznacznej nazwy filii w tytule/opisie")
    coords = (filia_info or {}).get("coords")
    if coords and GDANSK_BBOX[0] <= coords[0] <= GDANSK_BBOX[1] and GDANSK_BBOX[2] <= coords[1] <= GDANSK_BBOX[3]:
        # współrzędne podane przez bibliotekę na stronie filii – nie geokodujemy
        venue.lat, venue.lng = round(coords[0], 6), round(coords[1], 6)
        geo_query = None
    else:
        geo_query = geocode_query(street, district)
    if address is None:
        warn("venue-address", f"brak adresu filii {filia.get('name')!r} ({filia.get('url')}) → bez współrzędnych")

    price_raw = extract_price_text(full_text)
    # core rozpoznaje „wstęp wolny”; WBP pisze też „wstęp jest wolny” – sprowadzamy do tej formy, raw bez zmian
    p = parse_price_text(FREE_ENTRY.sub(r"wstęp \1", price_raw) if price_raw else None)
    p.raw = price_raw
    if price_raw and p.min is None and p.isFree is None:
        warn("price-unparsed", f"nierozpoznana cena {price_raw!r} → null")
    is_online = True if ONLINE.search(title) else None
    indoor = None if is_online else decide_indoor(True, title, full_text, filia, street, warn)

    events: list[Event] = []
    for occ in occs:
        events.append(Event(
            id=f"{base_id}-{occ.id_suffix}" if occ.id_suffix else base_id,
            title=f"{title}{occ.title_suffix}",
            description=truncate(detail.get("shortDescription") or text or None),
            category=category,
            tags=list(dict.fromkeys(labels + (detail.get("tags") or []) + aud.tags)),
            start=iso(occ.start),
            end=iso(occ.end) if occ.end else None,
            venue=Venue(**vars(venue)),
            price=Price(min=p.min, max=p.max, isFree=p.isFree, raw=p.raw),
            indoor=indoor,
            audience=Audience(
                ageMin=aud.ageMin,
                familyFriendly=aud.familyFriendly,
                seniorFriendly=aud.seniorFriendly,
                groups=list(groups),
            ),
            languages=detect_languages(title, full_text),
            accessibility=Accessibility(signLanguage=aud.signLanguage),
            registrationRequired=detect_registration(title, full_text),
            source=Source(SOURCE_NAME, SOURCE_URL),
            url=url,
            fetchedAt=iso(fetched_at),
            timeKnown=occ.time_known,
            seriesId=series_id,
            raw=Raw(
                dateText=" – ".join(x for x in (detail.get("dateText"), detail.get("endDateText")) if x) or None,
                timeText=detail.get("timeText") or None,
            ),
            sourceCategory=", ".join(labels) or None,
            organizer=filia.get("name"),
            imageUrl=detail.get("imageUrl"),
            isOnline=is_online,
            bookingUrl=booking_url(booking_links(detail.get("links") or []), extra_hosts=BOOKING_EXTRA_HOSTS),
            openingHours=dict(opening) if opening and not occ.time_known and occ.id_suffix is None else None,
        ))
    return events, geo_query
