"""Słownik miejsc z OSM: reguły tagów, dopasowanie nazw i miejsc, wzbogacanie, budowa offline."""
from __future__ import annotations

import json
import shutil
from pathlib import Path

import pytest

from scrapers.core import cli
from scrapers.core.event import Accessibility, Event, Source, Venue
from scrapers.core.venues import VenueIndex, derive, enrich, name_score, norm, norm_address
from scrapers.venues.build import (
    Nominatim, build, distance_to_element, match, search_terms, to_element,
)

FIX = Path(__file__).parent / "fixtures" / "venues"


# --- reguły -------------------------------------------------------------------------------
@pytest.mark.parametrize("tags", [
    *({"amenity": v} for v in ("cinema", "theatre", "arts_centre", "library", "community_centre", "concert_hall",
                                "nightclub", "events_venue", "exhibition_centre", "social_centre", "restaurant",
                                "cafe", "pub", "bar")),
    {"tourism": "museum"}, {"tourism": "gallery"}, {"shop": "mall"},
    *({"building": v} for v in ("church", "cathedral", "school", "university", "civic", "sports_hall")),
    {"leisure": "sports_hall"}, {"leisure": "fitness_centre"},
])
def test_indoor_true_rules(tags):
    assert derive(tags)["indoor"] is True


@pytest.mark.parametrize("tags", [
    {"leisure": "park"}, {"leisure": "garden"}, {"leisure": "playground"}, {"leisure": "pitch"},
    {"natural": "beach"}, {"highway": "pedestrian"}, {"highway": "residential"}, {"place": "square"},
])
def test_indoor_false_rules(tags):
    assert derive(tags)["indoor"] is False


@pytest.mark.parametrize("tags", [
    {},                                            # brak reguły
    {"amenity": "parking"}, {"building": "yes"},   # tagi spoza tabeli
    {"tourism": "attraction"}, {"amenity": "place_of_worship"},
    {"amenity": "cafe", "leisure": "park"},        # sprzeczne
    {"shop": "mall", "highway": "pedestrian"},     # sprzeczne
    {"indoor": "room"},                            # tag `indoor` nie jest regułą
])
def test_indoor_null_when_no_rule_or_conflict(tags):
    assert derive(tags)["indoor"] is None


def test_conflict_keeps_both_rules_in_trace():
    assert set(derive({"amenity": "cafe", "leisure": "park"})["rules"]) == {"amenity=cafe", "leisure=park"}


@pytest.mark.parametrize("value, expected", [
    ("yes", True), ("no", False), ("limited", None), ("designated", None), (None, None), ("YES ", True),
])
def test_wheelchair_and_toilets(value, expected):
    tags = {} if value is None else {"wheelchair": value, "toilets:wheelchair": value}
    r = derive(tags)
    assert r["wheelchair"] is expected
    assert r["accessibleToilet"] is expected


def test_no_derivation_of_step_free_elevator_induction_loop():
    r = derive({"amenity": "theatre", "wheelchair": "yes", "elevator": "yes", "hearing_loop": "yes", "step_count": "0"})
    assert set(r) == {"indoor", "wheelchair", "accessibleToilet", "rules"}


# --- normalizacja i nazwy -------------------------------------------------------------------
def test_norm_polish_chars_and_annotations():
    assert norm("Klub ŻAK") == "klub zak"
    assert norm("GAK. Winda (wejście od ul. Klonowicza)") == "gak winda"
    assert norm("Łaźnia [CSW]") == "laznia"
    assert norm_address("Gdańsk, Targ Sienny 7 (piętro 2)") == norm_address("Targ Sienny 7")
    assert norm_address("Gdańsk, ul. Długa 35") == "dluga 35"


@pytest.mark.parametrize("a, b, ok", [
    ("Filharmonia Bałtycka", "Polska Filharmonia Bałtycka im. Fryderyka Chopina", True),
    ("Klub ŻAK", "Klub Żak", True),
    ("GAK. Winda", "Winda", True),
    ("Dom Literatury w Gdańsku", "Dom Literatury", True),
    ("Helios Forum Gdańsk (piętro 2)", "Helios", True),
    ("Kino Kameralne Cafe", "Kino Helios", False),     # wspólne tylko ogólne „kino”
    ("Gdańsk", "Gdańsk", False),                      # samo miasto nie identyfikuje miejsca
    ("Teatr Wybrzeże", "Teatr Miniatura", False),     # żaden zbiór nie zawiera drugiego
    ("Hala Targowa", "Hala Olivia", False),
])
def test_name_score(a, b, ok):
    assert (name_score(norm(a), norm(b)) > 0) is ok


def test_search_terms_skip_generic_words():
    assert search_terms("Helios Forum Gdańsk") == ["helios forum gdansk", "helios", "forum"]
    assert search_terms("GAK. Winda") == ["gak winda", "winda"]
    assert search_terms("Hevelianum") == ["hevelianum"]


def test_distance_to_bbox_is_zero_inside():
    el = {"lat": 54.0, "lon": 18.0, "bbox": [54.0, 54.01, 18.0, 18.01]}
    assert distance_to_element(54.005, 18.005, el) == 0
    assert 100 < distance_to_element(54.0, 18.0117, el) < 120


# --- dopasowanie obiektu OSM (fixtures Nominatim) -------------------------------------------
def _venue(name, lat, lng, address=None):
    return {"key": {"name": norm(name), "address": norm_address(address)}, "name": name, "address": address,
            "lat": lat, "lng": lng}


def _el(osm_id, name, lat, lng, **tags):
    return {"type": "node", "id": osm_id, "lat": lat, "lon": lng, "bbox": None, "tags": {"name": name, **tags}}


def test_match_too_far_gives_no_entry():
    v = _venue("Hevelianum", 54.357128, 18.640775)
    m, reason = match(v, [_el(1, "Hevelianum", 54.3584, 18.6411, tourism="museum")])  # ~140 m
    assert m is None and "za daleko" in reason


def test_match_ignores_other_names():
    v = _venue("Natura Sztuki", 54.4, 18.6)
    m, reason = match(v, [_el(1, "Sztuka Natury", 54.4, 18.6, amenity="arts_centre"),
                          _el(2, "Biedronka", 54.4, 18.6, shop="supermarket")])
    assert m is None and "brak obiektu" in reason


def test_tie_keeps_only_agreeing_fields():
    v = _venue("Helios Forum Gdańsk", 54.35, 18.64)
    m, _ = match(v, [_el(1, "Helios", 54.35, 18.64, amenity="cinema"),
                     _el(2, "Forum", 54.3501, 18.64, shop="mall", wheelchair="yes")])
    assert m["result"]["indoor"] is True
    assert m["result"]["wheelchair"] is None   # tylko jeden z remisujących obiektów to podaje
    assert [c["el"]["id"] for c in m["best"]] == [1, 2]


def test_tie_with_contradicting_tags_gives_no_entry():
    v = _venue("Plaża Park", 54.35, 18.64)
    m, reason = match(v, [_el(1, "Plaża", 54.35, 18.64, natural="beach"),
                          _el(2, "Park", 54.35, 18.64, amenity="bar")])
    # „park” jest ogólne → tylko „plaża” pasuje; jeden kandydat, bez remisu
    assert m["result"]["indoor"] is False
    m, reason = match(_venue("Zatoka Sztuki", 54.35, 18.64),
                      [_el(1, "Zatoka Sztuki", 54.35, 18.64, amenity="nightclub", wheelchair="no"),
                       _el(2, "Zatoka Sztuki", 54.35, 18.64, natural="beach", wheelchair="yes")])
    assert m is None and "niejednoznaczne" in reason


@pytest.mark.parametrize("venue, el_name, tags, ok", [
    ("Wajdeloty 12A", "Wajdeloty", {"highway": "residential"}, False),     # adres, nie ulica
    ("GCSW Piwna", "Piwna", {"highway": "living_street"}, False),          # budynek przy ulicy
    ("GAK Stacja Orunia", "Orunia", {"place": "suburb"}, False),           # dzielnica
    ("Zakład Utylizacyjny", "Zakład Utylizacyjny", {"highway": "bus_stop"}, False),  # przystanek
    ("Długi Targ", "Długi Targ", {"highway": "pedestrian"}, True),          # wydarzenie na ulicy
    ("Plaża Stogi", "Plaża Stogi", {"natural": "beach"}, True),
])
def test_streets_districts_and_stops_need_exact_name(venue, el_name, tags, ok):
    m, _ = match(_venue(venue, 54.35, 18.64), [_el(1, el_name, 54.35, 18.64, **tags)])
    assert (m is not None) is ok


def test_to_element_merges_class_extratags_namedetails():
    raw = json.loads((FIX / "nominatim_cache.json").read_text("utf-8"))
    item = next(v["data"][0] for k, v in raw.items() if "q=filharmonia baltycka" in k)
    el = to_element(item)
    assert (el["type"], el["id"]) == ("way", 67810598)
    assert el["tags"]["amenity"] == "theatre" and el["tags"]["wheelchair"] == "yes"


def _offline_client(tmp_path):
    cache = tmp_path / "cache.json"
    shutil.copy(FIX / "nominatim_cache.json", cache)
    return Nominatim(cache_file=cache, offline=True)


def _events_file(tmp_path, venues):
    events = [{"id": f"x-{i}", "venue": v, "isOnline": False} for i, v in enumerate(venues)]
    p = tmp_path / "events_x.json"
    p.write_text(json.dumps({"events": events}, ensure_ascii=False), "utf-8")
    return p


def test_build_offline_from_fixtures(tmp_path):
    f = _events_file(tmp_path, [
        {"name": "Filharmonia Bałtycka", "address": "Gdańsk, Ołowianka 1", "lat": 54.352724, "lng": 18.66161},
        {"name": "Filharmonia Bałtycka", "address": "Gdańsk, Ołowianka 1", "lat": 54.352724, "lng": 18.66161},
        {"name": "Hevelianum", "address": "Gdańsk, Gradowa 6", "lat": 54.357128, "lng": 18.640775},
        {"name": "Helios Forum Gdańsk", "address": "Gdańsk, Targ Sienny 7 (piętro 2)", "lat": 54.350588, "lng": 18.644067},
        {"name": "Opera Bałtycka", "address": None, "lat": None, "lng": None},
        {"name": "Wajdeloty 12A", "address": "Gdańsk, Wajdeloty 12A", "lat": 54.382096, "lng": 18.608065},
    ])
    data = build([f], _offline_client(tmp_path))
    by = {v["venue"]["name"]: v for v in data["venues"]}
    fil = by["Filharmonia Bałtycka"]
    assert fil["events"] == 2
    assert fil["osm"]["url"] == "https://www.openstreetmap.org/way/67810598"
    assert fil["result"]["indoor"] is True and fil["result"]["wheelchair"] is True
    assert fil["result"]["accessibleToilet"] is None
    assert fil["osm"]["tags"]["amenity"] == "theatre"
    assert fil["fetchedAt"]
    assert by["Helios Forum Gdańsk"]["result"]["indoor"] is True
    unmatched = {u["name"]: u["reason"] for u in data["unmatched"]}
    assert "Hevelianum" in unmatched and "za daleko" in unmatched["Hevelianum"]
    assert unmatched["Opera Bałtycka"] == "brak współrzędnych"
    assert "Wajdeloty 12A" in unmatched      # ulica Wajdeloty ≠ budynek pod nr 12A


def test_offline_without_cache_is_not_an_entry(tmp_path):
    f = _events_file(tmp_path, [{"name": "Nowe Miejsce", "address": "X 1", "lat": 54.36, "lng": 18.6}])
    data = build([f], _offline_client(tmp_path))
    assert data["venues"] == [] and data["unmatched"][0]["reason"].startswith("błąd zapytania")


# --- wzbogacanie --------------------------------------------------------------------------
ENTRY = {
    "key": {"name": "filharmonia baltycka", "address": "olowianka 1", "lat": 54.352724, "lng": 18.66161},
    "venue": {"name": "Filharmonia Bałtycka", "address": "Gdańsk, Ołowianka 1"},
    "osm": {"type": "way", "id": 67810598, "names": ["polska filharmonia baltycka im fryderyka chopina"]},
    "result": {"indoor": True, "wheelchair": True, "accessibleToilet": None, "rules": ["amenity=theatre"]},
}
PARK = {
    "key": {"name": "park orunski", "address": "", "lat": 54.33, "lng": 18.62},
    "venue": {"name": "Park Oruński", "address": None},
    "osm": {"type": "way", "id": 1, "names": ["park orunski"]},
    "result": {"indoor": False, "wheelchair": None, "accessibleToilet": False, "rules": ["leisure=park"]},
}


def _event(name="Filharmonia Bałtycka", address="Gdańsk, Ołowianka 1", lat=54.352724, lng=18.66161, **kw):
    return Event(id="t-1", title="Koncert", category="muzyka", start="2026-12-01T19:00:00+01:00",
                 venue=Venue(name=name, address=address, lat=lat, lng=lng), source=Source("T", "https://t.pl"),
                 url="https://t.pl/1", fetchedAt="2026-12-01T10:00:00+01:00", timeKnown=True, **kw)


def test_enrich_fills_null_and_leaves_trace():
    e = _event(tags=["muzyka"])
    stats = enrich([e], VenueIndex([ENTRY]))
    assert e.indoor is True and e.accessibility.wheelchair is True
    assert e.accessibility.accessibleToilet is None
    assert e.accessibility.stepFree is None and e.accessibility.elevator is None
    assert e.tags == ["muzyka", "venue:indoor:osm", "venue:wheelchair:osm", "osm:way/67810598"]
    assert stats.filled["indoor"]["true"] == 1 and stats.matched == 1
    assert e.validate() == []


def test_enrich_never_overwrites_source_values():
    e = _event(indoor=False, accessibility=Accessibility(wheelchair=False))
    stats = enrich([e], VenueIndex([ENTRY]))
    assert e.indoor is False and e.accessibility.wheelchair is False
    assert e.tags == []          # nic nie uzupełniono → brak śladu
    assert stats.kept_source == {"indoor": 1, "wheelchair": 1, "accessibleToilet": 0}


def test_enrich_false_values():
    e = _event(name="Park Oruński", address=None, lat=54.33, lng=18.62)
    enrich([e], VenueIndex([PARK]))
    assert e.indoor is False and e.accessibility.accessibleToilet is False
    assert "venue:indoor:osm" in e.tags and "venue:accessibleToilet:osm" in e.tags


def test_enrich_match_by_coords_and_name_variant():
    e = _event(name="Polska Filharmonia Bałtycka (sala główna)", address="Ołowianka 1, Gdańsk", lat=54.3529, lng=18.6614)
    enrich([e], VenueIndex([ENTRY]))
    assert e.indoor is True


def test_enrich_no_match_beyond_80m():
    e = _event(name="Filharmonia Bałtycka", address="inny adres", lat=54.3535, lng=18.6616)  # ~86 m
    enrich([e], VenueIndex([ENTRY]))
    assert e.indoor is None and e.tags == []


def test_enrich_no_coords_needs_exact_key():
    e = _event(address="Gdańsk, Ołowianka 1", lat=None, lng=None)
    enrich([e], VenueIndex([ENTRY]))
    assert e.indoor is True
    e2 = _event(address=None, lat=None, lng=None)
    enrich([e2], VenueIndex([ENTRY]))
    assert e2.indoor is None


def test_enrich_skips_online_and_other_names():
    e = _event(isOnline=True)
    o = _event(name="Klub Żak")
    enrich([e, o], VenueIndex([ENTRY]))
    assert e.indoor is None and o.indoor is None


def test_index_load_missing_file(tmp_path):
    assert VenueIndex.load(tmp_path / "nope.json").entries == []


# --- CLI ----------------------------------------------------------------------------------
@pytest.mark.parametrize("extra, called", [([], True), (["--no-venues"], False)])
def test_cli_runs_enrichment_unless_disabled(monkeypatch, tmp_path, extra, called):
    from .test_push import ARGS, complete_adapter_factory
    calls = []

    def fake_enrich(events):
        calls.append(len(events))
        from scrapers.core.venues import EnrichStats
        return EnrichStats()

    monkeypatch.setattr(cli, "enrich_venues", fake_enrich)
    assert cli.main(complete_adapter_factory, ARGS + ["--out", str(tmp_path / "o.json")] + extra) == 0
    assert bool(calls) is called


# --- współrzędne ze słownika i dopasowanie do ulicy (audyt docs/DATA_QUALITY.md) ---------------------
OPERA = {
    "key": {"name": "opera baltycka", "address": "zwyciestwa 15", "lat": 54.372638, "lng": 18.625146},
    "venue": {"name": "Opera Bałtycka", "address": "Gdańsk, al. Zwycięstwa 15"},
    "osm": {"type": "relation", "id": 4602232, "names": ["opera baltycka"], "lat": 54.37264, "lng": 18.62515},
    "result": {"indoor": True, "wheelchair": None, "accessibleToilet": None, "rules": ["amenity=theatre"]},
}
TARG_RYBNY_STREET = {
    "key": {"name": "targ rybny", "address": "targ rybny 6c", "lat": 54.353261, "lng": 18.657313},
    "venue": {"name": "Targ Rybny", "address": "Gdańsk, Targ Rybny 6C"},
    "osm": {"type": "way", "id": 174189327, "names": ["targ rybny"], "tags": {"highway": "residential"}},
    "result": {"indoor": False, "wheelchair": None, "accessibleToilet": None, "rules": ["highway=residential"]},
}


def test_coords_by_name_when_source_gives_no_address():
    e = _event(name="Opera Bałtycka", address=None, lat=None, lng=None)   # strona spektaklu: sama nazwa sceny
    stats = enrich([e], VenueIndex([OPERA]))
    assert (e.venue.lat, e.venue.lng) == (54.37264, 18.62515)
    assert "venue:latlng:osm" in e.tags and "osm:relation/4602232" in e.tags
    assert stats.coords_by_name == 1 and e.indoor is True


def test_coords_by_same_name_and_address_when_geocoder_rejected_street_point():
    e = _event(name="Opera Bałtycka", address="Gdańsk, al. Zwycięstwa 15", lat=None, lng=None)
    enrich([e], VenueIndex([OPERA]))
    assert e.venue.lat == 54.37264


def test_no_coords_by_name_for_generic_or_ambiguous_names():
    other = json.loads(json.dumps(OPERA))
    other["osm"]["id"] = 1
    assert VenueIndex([OPERA, other]).find_by_name("Opera Bałtycka") is None   # dwa różne obiekty
    assert VenueIndex([OPERA]).find_by_name("Kino") is None                   # same słowa ogólne
    assert VenueIndex([OPERA]).find_by_name("Gdańsk") is None
    e = _event(name="Stara Apteka", address=None, lat=None, lng=None)
    enrich([e], VenueIndex([OPERA]))
    assert e.venue.lat is None and e.tags == []


def test_street_object_does_not_describe_numbered_venue():
    # restauracja „Targ Rybny” pod numerem 6C ≠ ulica Targ Rybny (highway) → indoor zostaje null
    e = _event(name="Targ Rybny", address="Gdańsk, Targ Rybny 6C", lat=54.353261, lng=18.657313)
    stats = enrich([e], VenueIndex([TARG_RYBNY_STREET]))
    assert e.indoor is None and stats.skipped_street == 1
