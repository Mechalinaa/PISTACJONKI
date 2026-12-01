"""Opcjonalne geokodowanie adresów przez Nominatim (OpenStreetMap).

- osobny krok po normalizacji (`--no-geocode` wyłącza),
- trwały cache na dysku (`.cache/geocode.json`) – także wyników pustych,
- max 1 zapytanie / s (polityka Nominatim), ogólny User-Agent,
- wynik spoza Gdańska lub brak wyniku → lat/lng = null.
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

    def lookup(self, query: str) -> tuple[float, float] | None:
        if query in self.cache:
            hit = self.cache[query]
            log.debug("geocode HIT %r -> %s", query, hit)
            return tuple(hit) if hit else None  # type: ignore[return-value]
        self.misses += 1
        try:
            r = self.http.get(NOMINATIM_URL, {"q": query, "format": "jsonv2", "limit": 1, "countrycodes": "pl"})
            data = json.loads(r.text)
        except (FetchError, ValueError) as e:
            log.warning("geocode błąd %r: %s", query, e)
            return None  # nie cache'ujemy błędów sieci
        result = None
        if data:
            lat, lng = float(data[0]["lat"]), float(data[0]["lon"])
            if GDANSK_BBOX[0] <= lat <= GDANSK_BBOX[1] and GDANSK_BBOX[2] <= lng <= GDANSK_BBOX[3]:
                result = [round(lat, 6), round(lng, 6)]
            else:
                log.warning("geocode %r poza Gdańskiem (%s, %s) – pomijam", query, lat, lng)
        log.debug("geocode MISS %r -> %s", query, result)
        self.cache[query] = result
        return tuple(result) if result else None  # type: ignore[return-value]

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
