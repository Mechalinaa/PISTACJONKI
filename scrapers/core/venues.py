"""Słownik miejsc z OpenStreetMap: `indoor` i dostępność tam, gdzie źródło wydarzenia milczy.

Dwie części:
- **reguły** (`derive`): stała tabela tag OSM → `indoor` / `wheelchair` / `accessibleToilet`,
  deterministyczna, bez zgadywania z nazwy ani kategorii wydarzenia;
- **wzbogacanie** (`enrich`): krok po geokodowaniu w `cli.py` (`--no-venues` wyłącza).
  Uzupełnia **wyłącznie pola `null`**, wartość ze źródła wydarzenia ma zawsze pierwszeństwo.
  Każde uzupełnione pole zostawia ślad pochodzenia w `tags`:
      `venue:<pole>:osm`   – to pole pochodzi z OSM, nie ze źródła wydarzenia,
      `osm:<typ>/<id>`     – obiekt OSM (https://www.openstreetmap.org/<typ>/<id>).
  `tags` backend zapisuje bez zmian (`EventDto.tags`), więc ślad przeżywa import.

Słownik (`data/venues.json`) buduje `python -m scrapers.venues build` (Nominatim).
"""
from __future__ import annotations

import json
import logging
import math
import re
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Iterable

from .event import Event
from .http import REPO_ROOT
from .pl import normalize_space, strip_accents

log = logging.getLogger("scrapers.venues")

DEFAULT_VENUES_FILE = REPO_ROOT / "data" / "venues.json"
MAX_DISTANCE_M = 80.0
OSM_URL = "https://www.openstreetmap.org/{type}/{id}"

# --- reguły (tabela opisana w scrapers/README.md, sekcja „Słownik miejsc”) -------------------
INDOOR_TRUE: dict[str, frozenset[str]] = {
    "amenity": frozenset({
        "cinema", "theatre", "arts_centre", "library", "community_centre", "concert_hall", "nightclub",
        "events_venue", "exhibition_centre", "social_centre", "restaurant", "cafe", "pub", "bar",
    }),
    "tourism": frozenset({"museum", "gallery"}),
    "shop": frozenset({"mall"}),
    "building": frozenset({"church", "cathedral", "school", "university", "civic", "sports_hall"}),
    "leisure": frozenset({"sports_hall", "fitness_centre"}),
}
INDOOR_FALSE: dict[str, frozenset[str] | None] = {
    "leisure": frozenset({"park", "garden", "playground", "pitch"}),
    "natural": frozenset({"beach"}),
    "highway": None,  # dowolna wartość
    "place": frozenset({"square"}),
}
#: tagi zapisywane w słowniku (do ręcznej weryfikacji reguł)
USED_TAGS = ("amenity", "building", "leisure", "tourism", "shop", "natural", "highway", "place",
             "wheelchair", "toilets:wheelchair", "indoor")
#: pola wzbogacane; stepFree / elevator / inductionLoop świadomie NIE (OSM nie mówi tego wprost)
FIELDS = ("indoor", "wheelchair", "accessibleToilet")


def _rule_hits(tags: dict[str, str], table: dict[str, Any]) -> list[str]:
    hits = []
    for key, values in table.items():
        v = tags.get(key)
        if v is not None and (values is None or v in values):
            hits.append(f"{key}={v}")
    return hits


def _yes_no(value: str | None) -> bool | None:
    """`yes` → true, `no` → false; `limited`, `designated`, brak taga itd. → null."""
    return {"yes": True, "no": False}.get((value or "").strip().lower())


def derive(tags: dict[str, str]) -> dict[str, Any]:
    """Tagi obiektu OSM → {indoor, wheelchair, accessibleToilet, rules}.

    Sprzeczne reguły indoor (np. `amenity=cafe` + `leisure=park`) albo brak reguły → `null`.
    `rules` = tagi, które zadecydowały (ślad do raportu).
    """
    yes, no = _rule_hits(tags, INDOOR_TRUE), _rule_hits(tags, INDOOR_FALSE)
    indoor = True if yes and not no else False if no and not yes else None
    return {
        "indoor": indoor,
        "wheelchair": _yes_no(tags.get("wheelchair")),
        "accessibleToilet": _yes_no(tags.get("toilets:wheelchair")),
        "rules": yes + no,
    }


# --- normalizacja i dopasowanie nazw -------------------------------------------------------
# Słowa, które same nie identyfikują miejsca: dopasowanie musi mieć co najmniej jedno inne słowo.
GENERIC = frozenset({
    "gdansk", "gdansku", "w", "we", "i", "na", "im", "imienia", "ul", "al", "pl", "the", "of",
    "gak", "kino", "teatr", "teatru", "scena", "sala", "klub", "dom", "kultury", "centrum", "muzeum",
    "galeria", "park", "biblioteka", "filia", "kosciol", "parafia", "hala", "plac", "ogrod",
    "restauracja", "kawiarnia", "pub", "bar", "cafe", "studio", "stacja", "miejska", "miejski",
    "narodowe", "narodowy", "gdanskie", "gdanski", "gdanska", "oddzial", "budynek", "szkola", "nr",
})
_PAREN = re.compile(r"\(.*?\)|\[.*?\]")
_NON_WORD = re.compile(r"[^0-9a-z]+")


def norm(text: str | None) -> str:
    """„GAK. Winda (wejście od ul. Klonowicza)” → „gak winda”: bez wielkości liter,
    polskich znaków, dopisków w nawiasach i interpunkcji."""
    if not text:
        return ""
    s = _PAREN.sub(" ", text)
    s = strip_accents(s.lower()).replace("ł", "l")
    return normalize_space(_NON_WORD.sub(" ", s))


def norm_address(text: str | None) -> str:
    """Adres do klucza: jak `norm`, bez „Gdańsk”, „ul.” i dopisków („(piętro 2)”)."""
    words = [w for w in norm(text).split() if w not in {"gdansk", "ul", "ulica", "al", "aleja", "pl", "plac"}]
    return " ".join(words)


def name_score(a: str, b: str) -> int:
    """Siła dopasowania dwóch nazw (już po `norm`): 0 – brak.

    Dopasowanie, gdy zbiory słów są równe albo jeden zawiera drugi, a wspólne słowa
    zawierają co najmniej jedno nieogólne (np. „helios”, „winda”, a nie „kino”, „gdansk”).
    Wynik = liczba wspólnych nieogólnych słów (+100 przy równości całych nazw).
    """
    ta, tb = set(a.split()), set(b.split())
    if not ta or not tb:
        return 0
    shared = ta & tb
    specific = {w for w in shared if w not in GENERIC and len(w) >= 3}
    if not specific or not (ta <= tb or tb <= ta):
        return 0
    return len(specific) + (100 if ta == tb else 0)


def distance_m(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lng2 - lng1)
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


def osm_names(tags: dict[str, str]) -> list[str]:
    keys = ("name", "name:pl", "alt_name", "short_name", "official_name")
    out: list[str] = []
    for k in keys:
        for v in (tags.get(k) or "").split(";"):
            n = norm(v)
            if n and n not in out:
                out.append(n)
    return out


# --- słownik i wzbogacanie ---------------------------------------------------------------
@dataclass
class VenueIndex:
    entries: list[dict[str, Any]] = field(default_factory=list)

    @classmethod
    def load(cls, path: Path | str = DEFAULT_VENUES_FILE) -> "VenueIndex":
        p = Path(path)
        if not p.exists():
            log.warning("brak słownika miejsc %s – pomijam wzbogacanie", p)
            return cls()
        data = json.loads(p.read_text("utf-8"))
        return cls(list(data.get("venues", [])))

    def find(self, name: str | None, address: str | None, lat: float | None, lng: float | None
             ) -> dict[str, Any] | None:
        """1) ta sama znormalizowana nazwa i adres; 2) zgodna nazwa i ≤ 80 m od miejsca ze słownika."""
        n, a = norm(name), norm_address(address)
        if not n:
            return None
        for e in self.entries:
            if e["key"]["name"] == n and e["key"]["address"] == a:
                return e
        if lat is None or lng is None:
            return None
        best: tuple[int, float, dict[str, Any]] | None = None
        for e in self.entries:
            el, eg = e["key"].get("lat"), e["key"].get("lng")
            if el is None or eg is None:
                continue
            d = distance_m(lat, lng, el, eg)
            if d > MAX_DISTANCE_M:
                continue
            s = max([name_score(n, e["key"]["name"])] + [name_score(n, x) for x in e["osm"].get("names", [])])
            if s and (best is None or (s, -d) > (best[0], -best[1])):
                best = (s, d, e)
        return best[2] if best else None

    def find_by_name(self, name: str | None) -> dict[str, Any] | None:
        """Miejsce bez adresu (np. strona spektaklu podaje tylko „Opera Bałtycka”): wpis słownika o DOKŁADNIE tej
        znormalizowanej nazwie (nazwa ze źródła albo nazwa obiektu OSM), z co najmniej jednym nieogólnym słowem.
        Kilka wpisów wskazujących różne obiekty OSM → None (niejednoznaczne)."""
        n = norm(name)
        if not n or not any(w not in GENERIC and len(w) >= 3 for w in n.split()):
            return None
        hits = [e for e in self.entries if e["key"]["name"] == n or n in e["osm"].get("names", [])]
        if not hits or len({(e["osm"]["type"], e["osm"]["id"]) for e in hits}) != 1:
            return None
        return hits[0]


@dataclass
class EnrichStats:
    events: int = 0
    matched: int = 0
    filled: dict[str, dict[str, int]] = field(default_factory=lambda: {f: {"true": 0, "false": 0} for f in FIELDS})
    kept_source: dict[str, int] = field(default_factory=lambda: {f: 0 for f in FIELDS})
    coords_by_name: int = 0
    skipped_street: int = 0

    def summary(self) -> str:
        parts = [f"{f}: +{c['true']} true, +{c['false']} false" for f, c in self.filled.items()]
        kept = ", ".join(f"{f} {n}" for f, n in self.kept_source.items() if n)
        return (f"słownik miejsc (OSM): {self.matched}/{self.events} wydarzeń dopasowanych; " + "; ".join(parts)
                + (f"; wartość ze źródła zachowana: {kept}" if kept else "")
                + f"; współrzędne po nazwie miejsca: {self.coords_by_name}; pominięte dopasowania do ulicy: {self.skipped_street}")


def _get(e: Event, f: str) -> bool | None:
    return e.indoor if f == "indoor" else getattr(e.accessibility, f)


def _set(e: Event, f: str, v: bool) -> None:
    if f == "indoor":
        e.indoor = v
    else:
        setattr(e.accessibility, f, v)


def enrich(events: Iterable[Event], index: VenueIndex | None = None) -> EnrichStats:
    """Uzupełnia `indoor`, `accessibility.wheelchair`, `accessibility.accessibleToilet` z OSM.

    Tylko pola `null`; wartości ze źródła nie są nadpisywane. Wydarzenia online pomijamy.
    """
    index = index if index is not None else VenueIndex.load()
    stats = EnrichStats()
    for e in events:
        stats.events += 1
        if e.isOnline:
            continue
        if e.venue.lat is None:
            # brak współrzędnych z geokodera: (a) ten sam wpis słownika (nazwa + adres), np. „Drizzly Grizzly,
            # Elektryków 1”, gdzie Nominatim zna tylko ulicę; (b) brak adresu z numerem (strona spektaklu:
            # samo „Opera Bałtycka”) → wpis o dokładnie tej nazwie. Punkt = obiekt OSM dopasowany przy budowie słownika.
            by_name = index.find(e.venue.name, e.venue.address, None, None)
            if by_name is None and not re.search(r"\d", e.venue.address or ""):
                by_name = index.find_by_name(e.venue.name)
            if by_name and by_name["osm"].get("lat") is not None:
                e.venue.lat, e.venue.lng = by_name["osm"]["lat"], by_name["osm"]["lng"]
                for tag in ("venue:latlng:osm", f"osm:{by_name['osm']['type']}/{by_name['osm']['id']}"):
                    if tag not in e.tags:
                        e.tags.append(tag)
                stats.coords_by_name += 1
        entry = index.find(e.venue.name, e.venue.address, e.venue.lat, e.venue.lng)
        if not entry:
            continue
        if entry["osm"].get("tags", {}).get("highway") and re.search(r"\d", e.venue.address or ""):
            # obiekt OSM to ULICA o tej samej nazwie („Targ Rybny” – restauracja przy ulicy Targ Rybny 6C),
            # a nie miejsce pod numerem – jego reguły (indoor=false) nie dotyczą wydarzenia
            stats.skipped_street += 1
            continue
        stats.matched += 1
        osm_ref = f"osm:{entry['osm']['type']}/{entry['osm']['id']}"
        added = False
        for f in FIELDS:
            v = entry["result"].get(f)
            if v is None:
                continue
            if _get(e, f) is not None:
                stats.kept_source[f] += 1
                continue
            _set(e, f, v)
            stats.filled[f]["true" if v else "false"] += 1
            tag = f"venue:{f}:osm"
            if tag not in e.tags:
                e.tags.append(tag)
            added = True
        if added and osm_ref not in e.tags:
            e.tags.append(osm_ref)
    return stats
