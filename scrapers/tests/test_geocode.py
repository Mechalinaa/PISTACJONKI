"""Geokodowanie: bbox Gdańska, cache, brak wyniku → null. Bez sieci (fałszywy Nominatim)."""
import json

import pytest
from urllib.parse import parse_qs, urlsplit

from scrapers.core.geocode import Geocoder
from scrapers.core.http import Response


class FakeNominatim:
    def __init__(self, answers):
        self.answers = answers
        self.calls = []

    def get(self, url, params=None):
        q = params["q"] if params else parse_qs(urlsplit(url).query)["q"][0]
        self.calls.append(q)
        return Response(url, 200, json.dumps(self.answers.get(q, [])), False, 0.0)


def test_geocoder_bbox_cache_and_misses(tmp_path):
    fake = FakeNominatim({
        "Pilotów 11, Zaspa, Gdańsk": [{"lat": "54.3923306", "lon": "18.5915717", "category": "building",
                                       "address": {"house_number": "11"},
                                       "display_name": "11, Pilotów, Zaspa, Gdańsk, województwo pomorskie, Polska"}],
        "Długa 35, Warszawa": [{"lat": "52.25", "lon": "21.0"}],  # poza Gdańskiem
    })
    cache = tmp_path / "geo.json"
    g = Geocoder(http=fake, cache_file=cache)
    assert g.lookup("Pilotów 11, Zaspa, Gdańsk") == (54.392331, 18.591572)
    assert g.lookup("Długa 35, Warszawa") is None
    assert g.lookup("Nieistniejąca 1, Gdańsk") is None
    g.save()
    # drugi geokoder: wszystko z cache, zero zapytań
    fake2 = FakeNominatim({})
    g2 = Geocoder(http=fake2, cache_file=cache)
    assert g2.lookup("Pilotów 11, Zaspa, Gdańsk") == (54.392331, 18.591572)
    assert g2.lookup("Nieistniejąca 1, Gdańsk") is None
    assert fake2.calls == []


def test_geocoder_apply_sets_both_or_none(tmp_path):
    from datetime import date

    from scrapers.gak.adapter import GakAdapter

    from .conftest import FakeHttp
    result = GakAdapter(FakeHttp()).fetch(date(2026, 12, 1), date(2026, 12, 7))
    fake = FakeNominatim({"Dworcowa 9, Orunia, Gdańsk": [{"lat": "54.325447", "lon": "18.633948", "category": "amenity",
                                                           "display_name": "Stacja Orunia, 9, Dworcowa, Orunia, Gdańsk"}]})
    n = Geocoder(http=fake, cache_file=tmp_path / "g.json").apply(result.events, result.geo_queries)
    assert n > 0
    for e in result.events:
        assert (e.venue.lat is None) == (e.venue.lng is None)
        if e.venue.lat is not None:
            assert e.venue.address and "Dworcowa 9" in e.venue.address
    # adresy wielu miejsc nie idą do geokodera
    assert not any("GAK Gama" in q for q in fake.calls)


# --- weryfikacja wyniku i normalizacja adresu (audyt docs/DATA_QUALITY.md) ---------------------------
from scrapers.core.geocode import accept, geocode_query  # noqa: E402


def _ans(lat, lon, category, display, house=None):
    return [{"lat": str(lat), "lon": str(lon), "category": category, "display_name": display,
             "address": {"house_number": house} if house else {}}]


def test_street_level_result_is_rejected_then_building_number_retried(tmp_path):
    fake = FakeNominatim({
        # „9/4” Nominatim zna tylko jako ulicę → środek 2-km ulicy, odrzucamy
        "Jaśkowa Dolina 9/4, Gdańsk": _ans(54.362626, 18.589481, "highway", "Jaśkowa Dolina, Piecki-Migowo, Gdańsk, Polska"),
        "Jaśkowa Dolina 9, Gdańsk": _ans(54.375902, 18.606475, "building", "9, Jaśkowa Dolina, Wrzeszcz Górny, Gdańsk, Polska", "9"),
        "Elektryków 1, Gdańsk": _ans(54.3644, 18.6483, "highway", "Elektryków, Młyniska, Gdańsk, Polska"),
    })
    g = Geocoder(http=fake, cache_file=tmp_path / "g.json")
    assert g.lookup("Jaśkowa Dolina 9/4, Gdańsk") == (54.375902, 18.606475)
    assert fake.calls == ["Jaśkowa Dolina 9/4, Gdańsk", "Jaśkowa Dolina 9, Gdańsk"]
    assert g.lookup("Elektryków 1, Gdańsk") is None   # tylko ulica, bez „/” → null zamiast złego punktu


def test_accept_rules():
    gd = "1, Ulica, Gdańsk, województwo pomorskie, Polska"
    assert accept({"lat": 54.35, "lng": 18.65, "category": "building", "houseNumber": "1", "displayName": gd})
    assert accept({"lat": 54.35, "lng": 18.65, "category": "amenity", "displayName": "Klub Żak, Gdańsk, Polska"})
    assert accept({"lat": 54.35, "lng": 18.65, "category": "highway", "displayName": "Długa, Gdańsk"}) is None
    assert accept({"lat": 54.35, "lng": 18.65, "category": "place", "displayName": "Gdańsk, Polska"}) is None
    assert accept({"lat": 54.35, "lng": 18.65, "category": "boundary", "displayName": "Oliwa, Gdańsk"}) is None
    # w bbox, ale poza miastem (gmina Pruszcz Gdański)
    assert accept({"lat": 54.32, "lng": 18.62, "category": "building", "houseNumber": "39",
                   "displayName": "39, Aleja Ofiar 10 Kwietnia, Borkowo, gmina Pruszcz Gdański, Polska"}) is None
    assert accept(None) is None


def test_legacy_cache_entry_is_requeried(tmp_path):
    cache = tmp_path / "g.json"
    cache.write_text(json.dumps({"Pilotów 11, Gdańsk": [54.39, 18.59]}), "utf-8")
    fake = FakeNominatim({"Pilotów 11, Gdańsk": _ans(54.392331, 18.591572, "building", "11, Pilotów, Gdańsk", "11")})
    assert Geocoder(http=fake, cache_file=cache).lookup("Pilotów 11, Gdańsk") == (54.392331, 18.591572)
    assert fake.calls == ["Pilotów 11, Gdańsk"]


@pytest.mark.parametrize("street, query", [
    ("Centrum Dolna Brama, ul. Dolna Brama 8 sala nr 32", "Dolna Brama 8, Gdańsk"),
    ("Budynek nr 13, parter ul. Dębinki 7", "Dębinki 7, Gdańsk"),
    ("Sala konferencyjna Biblioteki Głownej ul. Targ Rakowy 7", "Targ Rakowy 7, Gdańsk"),
    ("Gabriela Narutowicza 11/12 | na holu Nowego ETI", "Gabriela Narutowicza 11/12, Gdańsk"),
    ("Viva Kolor, ul. Partyzantów 8/112, 80-254 Gdańsk", "Partyzantów 8/112, Gdańsk"),
    ("Garncarska 7/8/9", "Garncarska 7/8/9, Gdańsk"),
    ("al. Grunwaldzka 197", "aleja Grunwaldzka 197, Gdańsk"),
    ("ul. Pilotów 11", "Pilotów 11, Gdańsk"),
    ("Odlewników (dawna hala 40A)", None),     # numer tylko w dopisku → sama ulica → nie geokodujemy
    ("Targ Węglowy", None),
    ("różne lokalizacje", None),
])
def test_geocode_query_normalization(street, query):
    assert geocode_query(street, None) == query
