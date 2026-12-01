"""Budowa `data/venues.json` z OpenStreetMap (Nominatim: `/search` + `/reverse`, `extratags=1`, `namedetails=1`).

Wybór źródła: Overpass (`nwr(around:80)[name]`) dawałby pełne tagi wszystkich obiektów w promieniu, ale jego
serwery nie były osiągalne z naszego środowiska; Nominatim (używany już przez `core/geocode.py`) jest.
Dla każdego miejsca (z współrzędnymi z geokodowania wydarzeń):
- `/search` po nazwie miejsca (bez dopisków) i po każdym jej nieogólnym słowie, ograniczone do okna
  ±300 m wokół punktu (`viewbox` + `bounded=1`), limit 10 – lista kandydatów z tagami,
- `/reverse` w punkcie (`zoom=18`) – obiekt, w którym leży adres.
Kandydat musi mieć zgodną nazwę (`name`, `alt_name`, `short_name`, `official_name`) i leżeć ≤ 100 m od punktu
(odległość do obrysu/bboxa obiektu – adres geokodowany bywa przy innym wejściu dużego budynku).
Tagi = klasa główna Nominatim (`category=type`, np. `amenity=theatre`) + `extratags`.
Remis kilku obiektów → wynik tylko z pól, w których wszystkie się zgadzają (reszta `null`).

Grzeczność: ≤ 1 zapytanie/s, trwały cache odpowiedzi (`.cache/osm_venues.json`, z datą pobrania), ogólny User-Agent.
"""
from __future__ import annotations

import collections
import glob
import json
import logging
import math
from datetime import datetime
from pathlib import Path
from typing import Any

from ..core.event import TZ
from ..core.http import REPO_ROOT, CachedHttp, FetchError
from ..core.venues import (
    DEFAULT_VENUES_FILE, FIELDS, GENERIC, OSM_URL, USED_TAGS, derive, distance_m, name_score, norm,
    norm_address, osm_names,
)

log = logging.getLogger("scrapers.venues")

NOMINATIM = "https://nominatim.openstreetmap.org"
DEFAULT_CACHE = REPO_ROOT / ".cache" / "osm_venues.json"
#: maks. odległość punktu (adres wydarzenia) od obrysu obiektu OSM
MATCH_DISTANCE_M = 100.0
SEARCH_WINDOW_M = 300.0


def viewbox(lat: float, lng: float, half_m: float = SEARCH_WINDOW_M) -> str:
    dlat = half_m / 111320.0
    dlng = half_m / (111320.0 * math.cos(math.radians(lat)))
    return f"{lng - dlng:.6f},{lat + dlat:.6f},{lng + dlng:.6f},{lat - dlat:.6f}"


def search_terms(name: str) -> list[str]:
    """Nazwa bez dopisków + każde jej nieogólne słowo (≥ 4 znaki), gdy nazwa ma kilka słów."""
    full = norm(name)
    terms = [full] if full else []
    words = full.split()
    if len(words) > 1:
        terms += [w for w in words if w not in GENERIC and len(w) >= 4 and w not in terms]
    return terms


class Nominatim:
    def __init__(self, http: Any = None, cache_file: Path | None = DEFAULT_CACHE, offline: bool = False):
        self.http = http or CachedHttp(use_cache=False, min_interval=1.1, timeout=60)
        self.cache_file = cache_file
        self.offline = offline
        self.cache: dict[str, dict[str, Any]] = {}
        if cache_file and cache_file.exists():
            try:
                self.cache = json.loads(cache_file.read_text("utf-8"))
            except (ValueError, OSError) as e:
                log.warning("uszkodzony cache %s (%s) – zaczynam od pustego", cache_file, e)
        self.requests = 0
        self.errors = 0

    def save(self) -> None:
        if self.cache_file:
            self.cache_file.parent.mkdir(parents=True, exist_ok=True)
            tmp = self.cache_file.with_suffix(".tmp")
            tmp.write_text(json.dumps(self.cache, ensure_ascii=False), "utf-8")
            tmp.replace(self.cache_file)

    def _get(self, path: str, params: dict[str, Any]) -> dict[str, Any] | None:
        """{fetched, data} albo None (błąd / offline bez cache). Błędów nie cache'ujemy."""
        params = {**params, "format": "jsonv2", "extratags": 1, "namedetails": 1}
        key = path + "?" + "&".join(f"{k}={params[k]}" for k in sorted(params))
        if key in self.cache:
            return self.cache[key]
        if self.offline:
            return None
        self.requests += 1
        try:
            r = self.http.get(f"{NOMINATIM}/{path}", params)
            data = json.loads(r.text)
        except (FetchError, ValueError) as e:
            self.errors += 1
            log.warning("Nominatim błąd %s: %s", key, e)
            return None
        hit = {"fetched": datetime.now(TZ).replace(microsecond=0).isoformat(), "data": data}
        self.cache[key] = hit
        if self.requests % 10 == 0:
            self.save()
        return hit

    def candidates(self, name: str, lat: float, lng: float) -> tuple[list[dict[str, Any]], str | None] | None:
        """Kandydaci (ujednolicone obiekty OSM) + najwcześniejsza data pobrania; None = błąd zapytania."""
        found: dict[tuple[str, int], dict[str, Any]] = {}
        fetched: list[str] = []
        calls = [("search", {"q": t, "viewbox": viewbox(lat, lng), "bounded": 1, "limit": 10}) for t in search_terms(name)]
        calls.append(("reverse", {"lat": f"{lat:.6f}", "lon": f"{lng:.6f}", "zoom": 18}))
        for path, params in calls:
            hit = self._get(path, params)
            if hit is None:
                return None
            fetched.append(hit["fetched"])
            data = hit["data"]
            items = data if isinstance(data, list) else ([data] if isinstance(data, dict) and data.get("osm_id") else [])
            for x in items:
                el = to_element(x)
                found.setdefault((el["type"], el["id"]), el)
        return list(found.values()), min(fetched) if fetched else None


def to_element(x: dict[str, Any]) -> dict[str, Any]:
    """Wynik Nominatim → {type, id, lat, lon, bbox, tags}; tagi = klasa główna + extratags + namedetails."""
    tags: dict[str, str] = {}
    tags.update(x.get("extratags") or {})
    tags.update(x.get("namedetails") or {})
    if x.get("category") and x.get("type"):
        tags[x["category"]] = x["type"]
    if x.get("name") and "name" not in tags:
        tags["name"] = x["name"]
    bb = x.get("boundingbox")
    return {
        "type": x["osm_type"], "id": int(x["osm_id"]),
        "lat": float(x["lat"]), "lon": float(x["lon"]),
        "bbox": [float(v) for v in bb] if bb else None,  # [south, north, west, east]
        "tags": tags,
    }


def distance_to_element(lat: float, lng: float, el: dict[str, Any]) -> float:
    """Odległość punktu od bboxa obiektu (0, gdy w środku); bez bboxa – od punktu obiektu."""
    if el.get("bbox"):
        s, n, w, e = el["bbox"]
        return distance_m(lat, lng, min(max(lat, s), n), min(max(lng, w), e))
    return distance_m(lat, lng, el["lat"], el["lon"])


def collect_venues(paths: list[Path]) -> list[dict[str, Any]]:
    """Unikalne miejsca z plików wydarzeń: klucz (znormalizowana nazwa, adres), liczba wydarzeń, współrzędne."""
    groups: dict[tuple[str, str], dict[str, Any]] = {}
    for p in paths:
        data = json.loads(Path(p).read_text("utf-8"))
        for e in data.get("events", []):
            if e.get("isOnline"):
                continue
            v = e.get("venue") or {}
            key = (norm(v.get("name")), norm_address(v.get("address")))
            if not key[0]:
                continue
            g = groups.setdefault(key, {"name": v.get("name"), "address": v.get("address"), "lat": None,
                                        "lng": None, "events": 0, "sources": collections.Counter()})
            g["events"] += 1
            g["sources"][e["id"].split("-", 1)[0]] += 1
            if g["lat"] is None and v.get("lat") is not None:
                g["lat"], g["lng"] = v["lat"], v["lng"]
    out = [{"key": {"name": k[0], "address": k[1]}, **g, "sources": dict(g["sources"])} for k, g in groups.items()]
    out.sort(key=lambda g: (-g["events"], g["key"]["name"], g["key"]["address"]))
    return out


#: obiekty, które nie są „miejscem wydarzenia”, choć mogą nosić tę samą nazwę (przystanek „Zakład Utylizacyjny”)
TRANSPORT_STOPS = {("highway", "bus_stop"), ("highway", "platform"), ("railway", "station"), ("railway", "halt"),
                   ("railway", "tram_stop"), ("railway", "platform"), ("amenity", "bus_station")}
#: ulice, place, dzielnice: pasują tylko przy identycznej nazwie bez numeru domu („Długi Targ” tak,
#: „Wajdeloty 12A” albo „GCSW Piwna” nie – to budynek przy ulicy, nie ulica)
AREA_KEYS = ("highway", "place", "boundary", "landuse")


def eligible(venue_name: str, tags: dict[str, str], score: int) -> bool:
    if "public_transport" in tags or any(tags.get(k) == v for k, v in TRANSPORT_STOPS):
        return False
    if any(k in tags for k in AREA_KEYS):
        return score >= 100 and not any(ch.isdigit() for ch in venue_name)
    return True


def match(venue: dict[str, Any], elements: list[dict[str, Any]]) -> tuple[dict[str, Any] | None, str]:
    """Wybór obiektu OSM dla miejsca. Zwraca (dopasowanie, powód); None = brak pewnego dopasowania.

    Kandydat: zgodna nazwa (`name_score` > 0) i ≤ MATCH_DISTANCE_M od punktu. Wygrywa najwyższy wynik nazwy;
    przy remisie wynik zawiera tylko pola, w których wszystkie zremisowane obiekty dają tę samą wartość.
    """
    name = venue["key"]["name"]
    scored, far = [], []
    for el in elements:
        s = max((name_score(name, n) for n in osm_names(el["tags"])), default=0)
        if not s or not eligible(name, el["tags"], s):
            continue
        d = distance_to_element(venue["lat"], venue["lng"], el)
        (scored if d <= MATCH_DISTANCE_M else far).append(
            {"el": el, "score": s, "distance": d, "result": derive(el["tags"]), "names": osm_names(el["tags"])})
    if not scored:
        if far:
            f = min(far, key=lambda c: c["distance"])
            return None, (f"obiekt o zgodnej nazwie za daleko: {f['el']['type']}/{f['el']['id']} "
                          f"„{f['el']['tags'].get('name')}” {f['distance']:.0f} m")
        return None, f"brak obiektu OSM o zgodnej nazwie ≤ {MATCH_DISTANCE_M:g} m ({len(elements)} kandydatów)"
    top = max(c["score"] for c in scored)
    best = sorted((c for c in scored if c["score"] == top),
                  key=lambda c: (c["distance"], c["el"]["type"], c["el"]["id"]))
    result = dict(best[0]["result"])
    if len(best) > 1:
        for f in FIELDS:
            if len({c["result"][f] for c in best}) > 1:
                result[f] = None
        result["rules"] = sorted({r for c in best for r in c["result"]["rules"]})
        if all(result[f] is None for f in FIELDS):
            names = "; ".join(f"{c['el']['type']}/{c['el']['id']} „{c['el']['tags'].get('name')}”" for c in best)
            return None, f"niejednoznaczne: {len(best)} obiekty o równie dobrej nazwie, sprzeczne tagi ({names})"
    return {"best": best, "result": result, "candidates": len(scored)}, "ok"


def _osm_ref(c: dict[str, Any]) -> dict[str, Any]:
    el = c["el"]
    return {
        "type": el["type"], "id": el["id"], "url": OSM_URL.format(type=el["type"], id=el["id"]),
        "name": el["tags"].get("name"), "names": c["names"], "lat": el["lat"], "lng": el["lon"],
        "distanceM": round(c["distance"]),
        "tags": {k: el["tags"][k] for k in USED_TAGS if k in el["tags"]},
    }


def _rel(p: Path) -> str:
    p = Path(p).resolve()
    return str(p.relative_to(REPO_ROOT)) if p.is_relative_to(REPO_ROOT) else p.name


def build(paths: list[Path], client: Nominatim, limit: int | None = None) -> dict[str, Any]:
    venues = collect_venues(paths)
    entries, unmatched = [], []
    todo = [v for v in venues if v["lat"] is not None]
    no_coords = [{"name": v["name"], "address": v["address"], "events": v["events"],
                  "reason": "brak współrzędnych"} for v in venues if v["lat"] is None]
    if limit:
        todo = todo[:limit]
    try:
        for i, v in enumerate(todo, 1):
            log.info("[%d/%d] %s | %s (%d wyd.)", i, len(todo), v["name"], v["address"], v["events"])
            got = client.candidates(v["name"], v["lat"], v["lng"])
            if got is None:
                unmatched.append({"name": v["name"], "address": v["address"], "events": v["events"],
                                  "reason": "błąd zapytania Nominatim"})
                continue
            elements, fetched = got
            m, reason = match(v, elements)
            if not m:
                unmatched.append({"name": v["name"], "address": v["address"], "events": v["events"], "reason": reason})
                continue
            entries.append({
                "key": {"name": v["key"]["name"], "address": v["key"]["address"], "lat": v["lat"], "lng": v["lng"]},
                "venue": {"name": v["name"], "address": v["address"]},
                "events": v["events"],
                "sources": v["sources"],
                "osm": _osm_ref(m["best"][0]),
                "osmAlso": [_osm_ref(c) for c in m["best"][1:]],
                "match": {"method": f"nominatim search+reverse, nazwa + ≤{MATCH_DISTANCE_M:g} m",
                          "score": m["best"][0]["score"], "candidates": m["candidates"], "tied": len(m["best"])},
                "result": m["result"],
                "fetchedAt": fetched,
            })
    finally:
        client.save()
    return {
        "source": "OpenStreetMap (Nominatim)",
        "license": "ODbL – © OpenStreetMap contributors, https://www.openstreetmap.org/copyright",
        "generatedAt": datetime.now(TZ).replace(microsecond=0).isoformat(),
        "inputs": [_rel(p) for p in paths],
        "rules": "scrapers/core/venues.py (INDOOR_TRUE / INDOOR_FALSE, wheelchair, toilets:wheelchair); opis: scrapers/README.md",
        "venues": entries,
        "unmatched": sorted(unmatched + no_coords, key=lambda x: (-x["events"], x["name"] or "")),
    }


def report(data: dict[str, Any], samples: int = 10, top: int = 20) -> str:
    v, un = data["venues"], data["unmatched"]
    ev_with = sum(x["events"] for x in v)
    ev_without = sum(x["events"] for x in un)
    out = [f"=== Słownik miejsc: {len(v)} miejsc z wpisem ({ev_with} wydarzeń), "
           f"{len(un)} bez wpisu ({ev_without} wydarzeń) ==="]
    res = collections.Counter()
    for x in v:
        for f in ("indoor", "wheelchair", "accessibleToilet"):
            res[(f, x["result"][f])] += 1
    out.append("wyniki: " + ", ".join(f"{f}={val}: {res[(f, val)]}" for f in ("indoor", "wheelchair", "accessibleToilet")
                                      for val in (True, False, None)))
    out.append(f"\n--- {samples} przykładowych wpisów (do ręcznej weryfikacji):")
    for x in v[:samples]:
        r = x["result"]
        out.append(f"  {x['venue']['name'][:34]:34} → {x['osm']['url']} „{x['osm']['name']}” "
                   f"indoor={r['indoor']} wheelchair={r['wheelchair']} toilet={r['accessibleToilet']} [{', '.join(r['rules'])}]")
    out.append(f"\n--- bez wpisu (top {top} wg liczby wydarzeń):")
    for x in sorted(un, key=lambda x: -x["events"])[:top]:
        out.append(f"  {x['events']:3}  {(x['name'] or '')[:34]:34} | {(x['address'] or '—')[:40]:40} | {x['reason'][:110]}")
    return "\n".join(out)


def default_inputs() -> list[Path]:
    return sorted(Path(p) for p in glob.glob(str(REPO_ROOT / "data" / "events_*.json")))


def write(data: dict[str, Any], path: Path = DEFAULT_VENUES_FILE) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", "utf-8")
