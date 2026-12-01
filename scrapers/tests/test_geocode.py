"""Geokodowanie: bbox Gdańska, cache, brak wyniku → null. Bez sieci (fałszywy Nominatim)."""
import json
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
        "Pilotów 11, Zaspa, Gdańsk": [{"lat": "54.3923306", "lon": "18.5915717"}],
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
    fake = FakeNominatim({"Dworcowa 9, Orunia, Gdańsk": [{"lat": "54.325447", "lon": "18.633948"}]})
    n = Geocoder(http=fake, cache_file=tmp_path / "g.json").apply(result.events, result.geo_queries)
    assert n > 0
    for e in result.events:
        assert (e.venue.lat is None) == (e.venue.lng is None)
        if e.venue.lat is not None:
            assert e.venue.address and "Dworcowa 9" in e.venue.address
    # adresy wielu miejsc nie idą do geokodera
    assert not any("GAK Gama" in q for q in fake.calls)
