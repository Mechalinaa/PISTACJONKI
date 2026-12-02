"""Model `Event` zgodny z `data/EVENT_SCHEMA.md` + walidacja.

Dataclassy zamiast pydantic: zero dodatkowych zależności, a walidacja jest
jawna i zwraca listę czytelnych błędów (nie wyjątek), żeby CLI mogło pokazać
wszystkie problemy naraz.
"""
from __future__ import annotations

import re
from dataclasses import asdict, dataclass, field
from datetime import datetime
from typing import Any
from zoneinfo import ZoneInfo

TZ = ZoneInfo("Europe/Warsaw")

CATEGORIES = (
    "muzyka", "teatr", "film", "wystawa", "warsztaty", "sport", "spacer",
    "spotkanie", "nauka", "taniec", "literatura", "inne",
)
AUDIENCE_GROUPS = ("dzieci", "mlodziez", "dorosli", "seniorzy", "rodziny", "gluchi")
# Bbox z BACKEND_EVENTS_SPEC.md – współrzędne spoza niego backend i tak odrzuci.
GDANSK_BBOX = (54.2, 54.5, 18.4, 18.8)

_ISO_OFFSET = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?([+-]\d{2}:\d{2})$")
_URL = re.compile(r"^https?://[^\s/]+\.[^\s]+$")
_LANG = re.compile(r"^[a-z]{2}$")
_HHMM = re.compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")
WEEKDAY_CODES = ("mon", "tue", "wed", "thu", "fri", "sat", "sun")


@dataclass
class Venue:
    name: str
    address: str | None = None
    district: str | None = None
    lat: float | None = None
    lng: float | None = None


@dataclass
class Price:
    min: float | None = None
    max: float | None = None
    currency: str = "PLN"
    isFree: bool | None = None
    raw: str | None = None


@dataclass
class Audience:
    ageMin: int | None = None
    familyFriendly: bool | None = None
    seniorFriendly: bool | None = None
    groups: list[str] = field(default_factory=list)


@dataclass
class Accessibility:
    wheelchair: bool | None = None
    elevator: bool | None = None
    accessibleToilet: bool | None = None
    inductionLoop: bool | None = None
    stepFree: bool | None = None
    signLanguage: bool | None = None
    raw: str | None = None


@dataclass
class Source:
    name: str
    url: str


@dataclass
class Raw:
    dateText: str | None = None
    timeText: str | None = None


@dataclass
class Event:
    id: str
    title: str
    category: str
    start: str
    venue: Venue
    source: Source
    url: str
    fetchedAt: str
    timeKnown: bool
    description: str | None = None
    tags: list[str] = field(default_factory=list)
    end: str | None = None
    price: Price = field(default_factory=Price)
    indoor: bool | None = None
    audience: Audience = field(default_factory=Audience)
    languages: list[str] = field(default_factory=list)
    accessibility: Accessibility = field(default_factory=Accessibility)
    registrationRequired: bool | None = None
    seriesId: str | None = None
    raw: Raw = field(default_factory=Raw)
    sourceCategory: str | None = None
    organizer: str | None = None
    imageUrl: str | None = None
    isOnline: bool | None = None
    # v3 (opcjonalne, patrz „Zmiany v3” w EVENT_SCHEMA.md)
    bookingUrl: str | None = None
    # v4 (opcjonalne, patrz „Zmiany v4” w EVENT_SCHEMA.md): godziny otwarcia wystawy
    # {"from": "HH:MM", "to": "HH:MM", "days": ["mon", …] | None, "text": "<oryginał>"}
    openingHours: dict[str, Any] | None = None

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

    def validate(self) -> list[str]:
        return validate_event_dict(self.to_dict())


def iso(dt: datetime) -> str:
    """datetime -> ISO 8601 z offsetem Europe/Warsaw, bez mikrosekund."""
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=TZ)
    return dt.astimezone(TZ).replace(microsecond=0).isoformat()


def _parse_iso(value: Any, name: str, errors: list[str]) -> datetime | None:
    if not isinstance(value, str) or not _ISO_OFFSET.match(value):
        errors.append(f"{name}: wymagany ISO 8601 z offsetem, jest {value!r}")
        return None
    try:
        return datetime.fromisoformat(value)
    except ValueError:
        errors.append(f"{name}: niepoprawna data {value!r}")
        return None


def _opt_bool(d: dict, key: str, prefix: str, errors: list[str]) -> None:
    if d.get(key) is not None and not isinstance(d.get(key), bool):
        errors.append(f"{prefix}{key}: bool|null, jest {d.get(key)!r}")


def validate_event_dict(e: dict[str, Any]) -> list[str]:
    """Waliduje słownik w formacie JSON `Event`. Zwraca listę błędów (pusta = OK).

    Reguły = tabela z EVENT_SCHEMA.md + walidacja backendu (BACKEND_EVENTS_SPEC.md §2),
    żeby to, co przejdzie lokalnie, nie trafiło do `rejected`.
    """
    errors: list[str] = []
    for key in ("id", "title", "category", "start", "url", "fetchedAt"):
        if not isinstance(e.get(key), str) or not e.get(key, "").strip():
            errors.append(f"{key}: wymagane (niepusty string)")
    if e.get("category") not in CATEGORIES:
        errors.append(f"category: {e.get('category')!r} spoza enumu")

    start = _parse_iso(e.get("start"), "start", errors)
    _parse_iso(e.get("fetchedAt"), "fetchedAt", errors)
    if e.get("end") is not None:
        end = _parse_iso(e.get("end"), "end", errors)
        if start and end and end < start:
            errors.append("end: wcześniej niż start")

    for key in ("url",):
        if isinstance(e.get(key), str) and not _URL.match(e[key]):
            errors.append(f"{key}: wymagany absolutny URL http(s), jest {e[key]!r}")
    if e.get("imageUrl") is not None and not _URL.match(str(e["imageUrl"])):
        errors.append(f"imageUrl: niepoprawny URL {e['imageUrl']!r}")
    if e.get("bookingUrl") is not None and not _URL.match(str(e["bookingUrl"])):
        errors.append(f"bookingUrl: niepoprawny URL {e['bookingUrl']!r}")

    if not isinstance(e.get("timeKnown"), bool):
        errors.append("timeKnown: wymagane (bool)")
    elif e["timeKnown"] is False and start and (start.hour, start.minute) != (0, 0):
        errors.append("timeKnown=false wymaga godziny 00:00 w start")

    oh = e.get("openingHours")
    if oh is not None:
        if not isinstance(oh, dict) or not all(isinstance(oh.get(k), str) and _HHMM.match(oh[k]) for k in ("from", "to")):
            errors.append(f"openingHours: wymagane from/to HH:MM, jest {oh!r}")
        elif oh["from"] >= oh["to"]:
            errors.append("openingHours: from >= to")
        if isinstance(oh, dict):
            days = oh.get("days")
            if days is not None and (not isinstance(days, list) or any(d not in WEEKDAY_CODES for d in days)):
                errors.append(f"openingHours.days: lista z {WEEKDAY_CODES} albo null, jest {days!r}")
            if not isinstance(oh.get("text"), str) or not oh["text"].strip():
                errors.append("openingHours.text: wymagany oryginalny tekst ze źródła")
        if e.get("timeKnown") is not False:
            errors.append("openingHours: tylko przy timeKnown=false (godziny otwarcia to nie godzina startu)")

    if not isinstance(e.get("tags"), list) or not all(isinstance(t, str) for t in e.get("tags", [])):
        errors.append("tags: wymagana lista stringów")
    langs = e.get("languages")
    if not isinstance(langs, list) or not all(isinstance(x, str) and _LANG.match(x) for x in langs):
        errors.append(f"languages: lista kodów ISO 639-1, jest {langs!r}")

    venue = e.get("venue") or {}
    if not isinstance(venue.get("name"), str) or not venue.get("name", "").strip():
        errors.append("venue.name: wymagane")
    lat, lng = venue.get("lat"), venue.get("lng")
    if (lat is None) != (lng is None):
        errors.append("venue.lat/lng: oba albo żaden")
    elif lat is not None:
        if not (GDANSK_BBOX[0] <= lat <= GDANSK_BBOX[1] and GDANSK_BBOX[2] <= lng <= GDANSK_BBOX[3]):
            errors.append(f"venue.lat/lng: poza Gdańskiem ({lat}, {lng})")

    price = e.get("price") or {}
    if price.get("currency") != "PLN":
        errors.append("price.currency: wymagane 'PLN'")
    pmin, pmax = price.get("min"), price.get("max")
    for k, v in (("min", pmin), ("max", pmax)):
        if v is not None and (not isinstance(v, (int, float)) or v < 0):
            errors.append(f"price.{k}: liczba >= 0 albo null")
    if isinstance(pmin, (int, float)) and isinstance(pmax, (int, float)) and pmin > pmax:
        errors.append("price.min > price.max")
    _opt_bool(price, "isFree", "price.", errors)

    src = e.get("source") or {}
    if not src.get("name"):
        errors.append("source.name: wymagane")
    if not isinstance(src.get("url"), str) or not _URL.match(src.get("url", "")):
        errors.append("source.url: wymagany absolutny URL")

    aud = e.get("audience") or {}
    groups = aud.get("groups")
    if not isinstance(groups, list) or any(g not in AUDIENCE_GROUPS for g in groups):
        errors.append(f"audience.groups: lista z {AUDIENCE_GROUPS}, jest {groups!r}")
    for k in ("familyFriendly", "seniorFriendly"):
        _opt_bool(aud, k, "audience.", errors)
    acc = e.get("accessibility") or {}
    for k in ("wheelchair", "elevator", "accessibleToilet", "inductionLoop", "stepFree", "signLanguage"):
        _opt_bool(acc, k, "accessibility.", errors)
    for k in ("indoor", "registrationRequired", "isOnline"):
        _opt_bool(e, k, "", errors)
    return errors
