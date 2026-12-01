"""Wspólne fixtures testów – zero sieci: FakeHttp serwuje zapisane strony z `fixtures/`."""
from __future__ import annotations

from pathlib import Path

import pytest
import requests

from scrapers.core.http import FetchError, HttpStats, Response

FIXTURES = Path(__file__).parent / "fixtures"
LIST = "https://gak.gda.pl/kalendarz-wydarzen/"

# URL -> plik fixture. Listy z parametrem msc identyfikujemy jako "LIST?msc=MM-RRRR".
PAGES = {
    f"{LIST}?msc=10-2026": "list_2026-10.html",
    f"{LIST}?msc=12-2026": "list_2026-12.html",
    f"{LIST}?msc=01-2027": "list_2027-01.html",
    "https://gak.gda.pl/dolacz-do-zdolnej-oruni/": "event_dolacz-do-zdolnej-oruni_saved.html",
    "https://gak.gda.pl/piatki-z-klasyka-cykl-koncertow/": "event_piatki-z-klasyka.html",
    "https://gak.gda.pl/zgielk-wystawa-obrazow-filipa-rzodkiewicza/": "event_zgielk.html",
    "https://gak.gda.pl/pierniki-w-plamie/": "event_pierniki-w-plamie.html",
    "https://gak.gda.pl/otwarte-spotkania-cyrkowe-2026/": "event_cyrk.html",
    "https://gak.gda.pl/weekend-mikolajkowy-w-windzie/": "event_weekend-mikolajkowy.html",
    "https://gak.gda.pl/kultura-laczy-warsztaty-i-spotkania-dla-osob-z-doswiadczeniem-migracji/": "event_kultura-laczy.html",
    "https://gak.gda.pl/seniorki-seniory-do-dziela/": "event_seniorki.html",
    "https://gak.gda.pl/laka-siedmiu-kolorow-50-lat-haftem-malowane/": "event_laka-siedmiu-kolorow.html",
    "https://gak.gda.pl/tuwim-zrobmy-razem-bajke-warsztaty-familijne/": "event_tuwim.html",
    "https://gak.gda.pl/spotkania-wilenskie-rozmowa-z-akvilina-cicenaite/": "event_spotkania-wilenskie.html",
    "https://gak.gda.pl/grupa-tworzymy-grudniowe-spotkania/": "event_grupa-tworzymy.html",
}


def read_fixture(name: str) -> str:
    return (FIXTURES / name).read_text("utf-8")


class FakeHttp:
    """Udaje CachedHttp. Nieznany URL → FetchError (jak 404) – tak testujemy odporność."""

    def __init__(self, pages: dict[str, str] | None = None, fail: set[str] | None = None):
        self.pages = dict(PAGES if pages is None else pages)
        self.fail = fail or set()
        self.requested: list[str] = []
        self.stats = HttpStats()

    def get(self, url: str, params: dict | None = None) -> Response:
        if params:
            url = requests.Request("GET", url, params=params).prepare().url
        self.requested.append(url)
        if url in self.fail or url not in self.pages:
            raise FetchError(f"{url}: HTTP 404 (fake)")
        return Response(url, 200, read_fixture(self.pages[url]), True, 0.0)


@pytest.fixture
def fake_http() -> FakeHttp:
    return FakeHttp()


@pytest.fixture(autouse=True)
def _no_real_network(monkeypatch):
    """Twarda gwarancja: żaden test nie wyjdzie do sieci (biblioteka `responses` nadpisuje to lokalnie)."""
    def blocked(*a, **k):
        raise RuntimeError("test próbował użyć sieci")
    monkeypatch.setattr(requests.adapters.HTTPAdapter, "send", blocked)
