"""Opcjonalne geokodowanie adresów przez Nominatim (OpenStreetMap).

- osobny krok po normalizacji (`--no-geocode` wyłącza),
- trwały cache na dysku (`.cache/geocode.json`) – także wyników pustych,
- max 1 zapytanie / s (polityka Nominatim), ogólny User-Agent,
- wynik spoza Gdańska lub brak wyniku → lat/lng = null,
- wynik tylko na poziomie ULICY / dzielnicy / miasta (Nominatim nie znalazł budynku i oddał środek ulicy,
  np. „Jaśkowa Dolina 9/4” → środek 2-kilometrowej ulicy) → null. Lepiej brak punktu niż zły punkt.
  Dla adresu „9/4” (budynek/lokal) przed odrzuceniem pytamy jeszcze o sam numer budynku („9”).

Cache: `.cache/geocode.json`, zapytanie → `{lat, lng, category, type, addresstype, houseNumber, displayName}`
albo `null` (brak wyniku). Decyzja „przyjąć / odrzucić” jest liczona przy odczycie (`accept`), więc zmiana
reguł nie wymaga ponownego pytania Nominatim. Stare wpisy (`[lat, lng]` bez typu) nie są weryfikowalne –
przy dostępie do sieci są pobierane ponownie.
"""
from __future__ import annotations

import json
import logging
import re
from pathlib import Path

from .event import GDANSK_BBOX, Event
from .http import REPO_ROOT, CachedHttp, FetchError
from .pl import normalize_space

log = logging.getLogger("scrapers.geocode")
NOMINATIM_URL = "https://nominatim.openstreetmap.org/search"
DEFAULT_GEOCACHE = REPO_ROOT / ".cache" / "geocode.json"


# obiekty, które same w sobie są miejscem (budynek, instytucja), nawet gdy Nominatim nie zwraca numeru domu
POI_CATEGORIES = frozenset({"amenity", "building", "tourism", "shop", "leisure", "historic", "office", "club", "craft",
                            "man_made", "healthcare", "education"})
_FLAT = re.compile(r"\b(\d+[a-zA-Z]?)\s*/\s*[\w]+")


def accept(entry: dict | None) -> tuple[float, float] | None:
    """Wpis cache (wynik Nominatim) → współrzędne albo None, gdy wynik nie wskazuje konkretnego miejsca.

    Wymagane: w Gdańsku (bbox i „Gdańsk” w adresie wyniku) oraz numer domu albo obiekt-miejsce (POI_CATEGORIES).
    Ulica, dzielnica, miasto (`highway`, `place`, `boundary`, `landuse`) → None.
    """
    if not entry or not isinstance(entry, dict):
        return None
    lat, lng = entry.get("lat"), entry.get("lng")
    if lat is None or lng is None:
        return None
    if not (GDANSK_BBOX[0] <= lat <= GDANSK_BBOX[1] and GDANSK_BBOX[2] <= lng <= GDANSK_BBOX[3]):
        return None
    parts = [x.strip() for x in (entry.get("displayName") or "").split(",")]
    if "Gdańsk" not in parts:
        return None  # np. „Aleja Ofiar 10 Kwietnia, Głębokie, gmina Pruszcz Gdański” – w bbox, ale nie w Gdańsku
    if entry.get("houseNumber") or entry.get("category") in POI_CATEGORIES:
        return round(lat, 6), round(lng, 6)
    return None


class Geocoder:
    def __init__(self, http: CachedHttp | None = None, cache_file: Path | None = DEFAULT_GEOCACHE):
        # Nominatim: osobna instancja HTTP bez cache stron (mamy własny cache wyników)
        self.http = http or CachedHttp(use_cache=False, min_interval=1.1)
        self.cache_file = cache_file
        self.cache: dict[str, list[float] | None] = {}
        if cache_file and cache_file.exists():
            try:
                loaded = json.loads(cache_file.read_text("utf-8"))
                self.cache = loaded if isinstance(loaded, dict) else {}
            except (ValueError, OSError) as e:
                log.warning("uszkodzony cache geokodowania %s (%s) – zaczynam od pustego", cache_file, e)
        self.misses = 0

    def save(self) -> None:
        if self.cache_file:
            self.cache_file.parent.mkdir(parents=True, exist_ok=True)
            # zapis atomowy: przerwanie (Ctrl-C) nie zostawi uciętego pliku
            tmp = self.cache_file.with_suffix(".tmp")
            tmp.write_text(json.dumps(self.cache, ensure_ascii=False, indent=1), "utf-8")
            tmp.replace(self.cache_file)

    def _fetch(self, query: str) -> dict | None | bool:
        """Jedno zapytanie Nominatim → wpis cache (dict), None (brak wyniku) albo False (błąd sieci)."""
        self.misses += 1
        try:
            r = self.http.get(NOMINATIM_URL, {"q": query, "format": "jsonv2", "limit": 1, "countrycodes": "pl",
                                              "addressdetails": 1})
            data = json.loads(r.text)
        except (FetchError, ValueError) as e:
            log.warning("geocode błąd %r: %s", query, e)
            return False  # nie cache'ujemy błędów sieci
        if not data:
            return None
        x = data[0]
        return {"lat": round(float(x["lat"]), 6), "lng": round(float(x["lon"]), 6), "category": x.get("category"),
                "type": x.get("type"), "addresstype": x.get("addresstype"),
                "houseNumber": (x.get("address") or {}).get("house_number"), "displayName": x.get("display_name")}

    def _entry(self, query: str) -> dict | None:
        hit = self.cache.get(query, "MISS")
        if hit == "MISS" or isinstance(hit, list):  # brak albo stary format bez typu wyniku → pytamy
            fetched = self._fetch(query)
            if fetched is False:
                return None
            self.cache[query] = fetched
            log.debug("geocode MISS %r -> %s", query, fetched and (fetched["lat"], fetched["lng"]))
            return fetched
        log.debug("geocode HIT %r", query)
        return hit

    def lookup(self, query: str) -> tuple[float, float] | None:
        result = accept(self._entry(query))
        if result is None:
            # „Jaśkowa Dolina 9/4” (lokal 4 w budynku 9) bywa znajdowane tylko jako ulica – pytamy o sam budynek
            street = query.split(",")[0]
            m = _FLAT.search(street)
            if m:
                retry = query.replace(street, street[:m.start()] + m.group(1) + street[m.end():], 1)
                if retry != query:
                    result = accept(self._entry(retry))
        if result is None and query in self.cache and self.cache[query]:
            log.info("geocode %r: wynik nie wskazuje budynku w Gdańsku (%s) – lat/lng = null", query,
                     (self.cache[query] or {}).get("displayName"))
        return result

    def apply(self, events: list[Event], queries: dict[str, str | None]) -> int:
        """queries: event.id -> zapytanie (lub None). Zwraca liczbę eventów z współrzędnymi."""
        n = 0
        try:
            for e in events:
                q = queries.get(e.id)
                if not q:
                    continue
                hit = self.lookup(q)
                if hit:
                    e.venue.lat, e.venue.lng = hit
                    n += 1
        finally:
            self.save()
        return n


_STREET_IN_TEXT = re.compile(r"\b(?:ul\.?|ulica|al\.|aleja|pl\.|plac)\s+([^,;|]+?\d+[a-zA-Z]?(?:\s*[-/]\s*\d+[a-zA-Z]?)?)\b", re.I)
_HOUSE_NO = re.compile(r"\s\d+[a-zA-Z]?(?:\s*[-/]\s*\w+)*$")


def geocode_query(street: str | None, district: str | None) -> str | None:
    """Zapytanie do Nominatim: „Pilotów 11, Zaspa, Gdańsk”.

    Nominatim nie znajduje adresów z prefiksem „ul.”; dzielnica rozstrzyga ulice
    o tej samej nazwie (w Gdańsku są np. dwie Starowiejskie). Adres musi kończyć się numerem domu –
    sama ulica („Odlewników (dawna hala 40A)”, „Targ Węglowy”) dałaby środek ulicy, więc → None.
    Z dłuższego opisu miejsca wyciągamy samą ulicę z numerem: „Centrum Dolna Brama, ul. Dolna Brama 8 sala nr 32”
    → „Dolna Brama 8”; obcinamy dopiski po „|” i kod pocztowy.
    """
    if not street:
        return None
    s = re.sub(r"\[.*?\]|\(.*?\)", "", street)
    s = s.split("|")[0]
    s = re.sub(r"\b\d{2}-\d{3}\b.*$", "", s)  # kod pocztowy i wszystko po nim
    m = _STREET_IN_TEXT.search(s)
    if m and (m.start() > 0 or "," in s):
        prefix = m.group(0).split()[0].lower().rstrip(".")
        s = ("aleja " if prefix in ("al", "aleja") else "plac " if prefix in ("pl", "plac") else "") + m.group(1)
    s = re.sub(r"^(ul|ulica)\.?\s+", "", s.strip(), flags=re.I)
    s = re.sub(r"^al\.\s+", "aleja ", s, flags=re.I)
    s = re.sub(r"^pl\.\s+", "plac ", s, flags=re.I)
    s = normalize_space(s).strip(" ,")
    if not _HOUSE_NO.search(s):
        return None
    return ", ".join(x for x in (s, district, "Gdańsk") if x)
