"""Regresje dla uwag z code review."""
import copy
import json
from datetime import date, datetime, time

import pytest
import responses

from scrapers.core import cli
from scrapers.core.event import TZ
from scrapers.core.geocode import Geocoder
from scrapers.core.http import CachedHttp
from scrapers.core.pl import parse_time_text
from scrapers.gak.adapter import GakAdapter
from scrapers.gak.normalize import booking_url, build_occurrences, normalize
from scrapers.gak.parse import parse_event_page, parse_list_page

from .conftest import FIXTURES, FakeHttp, read_fixture
from .test_push import ARGS, ENDPOINT, backend_ok, complete_adapter_factory, env  # noqa: F401


# 1. „godzina 18:00” – prefiks „godzina” nie może zostać ucięty do „ina”
@pytest.mark.parametrize("text", ["godzina 18:00", "Godzina: 18:00", "godz. 18:00", "g. 18:00"])
def test_time_prefixes(text):
    ti = parse_time_text(text)
    assert ti.kind == "slots" and ti.slots[0].start == time(18)


# 2. --push-file z eventem niepoprawnym = niekompletna paczka → odmowa (backend by go skasował)
@responses.activate
def test_push_file_with_invalid_event_is_refused(env, capsys):  # noqa: F811
    cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json")])
    payload = json.loads((env / "o.json").read_text())
    assert payload["meta"]["complete"] is True
    payload["events"][0]["venue"]["lat"], payload["events"][0]["venue"]["lng"] = 52.2, 21.0  # Warszawa
    (env / "o.json").write_text(json.dumps(payload))
    assert cli.main(complete_adapter_factory, ["--push-file", str(env / "o.json")]) == 3
    assert len(responses.calls) == 0
    err = capsys.readouterr().err
    assert "nie przeszło walidacji" in err
    backend_ok()
    assert cli.main(complete_adapter_factory, ["--push-file", str(env / "o.json"), "--force-push"]) == 0
    assert len(json.loads(responses.calls[0].request.body)["events"]) == len(payload["events"]) - 1


# 3. reguła tygodniowa bez pasującego dnia w zakresie → nie gubimy wydarzenia
def test_weekly_rule_without_matching_day_keeps_event():
    issues = []
    occ = build_occurrences("range", [date(2026, 12, 2), date(2026, 12, 3)],  # śr–czw
                            parse_time_text("soboty 11:00"), lambda k, m: issues.append(k))
    assert len(occ) == 1 and not occ[0].time_known
    assert occ[0].start.date() == date(2026, 12, 2) and occ[0].end.date() == date(2026, 12, 3)
    assert issues == ["time-unparsed"]


# 4. strona bez canonical/og:url → URL, pod którym ją pobrano
def test_normalize_falls_back_to_page_url():
    d = parse_event_page(read_fixture("event_bursztyn.html"))
    d["url"] = None
    events, _ = normalize(d, None, datetime(2026, 12, 1, tzinfo=TZ), lambda *a: None,
                          page_url="https://gak.gda.pl/zapisana-strona/")
    assert events and events[0].url == "https://gak.gda.pl/zapisana-strona/"


# 6. --push --dry-run przy zawężonym wyniku: podgląd + ostrzeżenie, kod 3, nic nie wysłane
@responses.activate
def test_dry_run_previews_incomplete_result(env, capsys):  # noqa: F811
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push", "--dry-run", "--limit", "1"])
    err = capsys.readouterr().err
    assert code == 3 and len(responses.calls) == 0
    assert "UWAGA (dry-run)" in err and "paczka: source=gak" in err and "Pierwsze eventy" in err


# 7. walidacja argumentów zakresu
@pytest.mark.parametrize("args", [["--days", "0"], ["--days", "-2"], ["--month", "2026-12"],
                                  ["--month", "13-2026"], ["--month", "12/2026"]])
def test_bad_range_arguments_give_usage_error(args, capsys):
    with pytest.raises(SystemExit) as exc:
        cli.parse_args(args, "test")
    assert exc.value.code == 2
    assert "Traceback" not in capsys.readouterr().err


def test_days_one_is_today_only():
    a = cli.parse_args(["--days", "1"], "test")
    assert cli.resolve_range(a, date(2026, 12, 1)) == (date(2026, 12, 1), date(2026, 12, 1))
    a = cli.parse_args(["--month", "2-2027"], "test")
    assert cli.resolve_range(a, date(2026, 12, 1)) == (date(2027, 2, 1), date(2027, 2, 28))


# 8. bookingUrl tylko po domenie
def test_booking_url_matches_host_not_path():
    links = [{"href": "https://gak.gda.pl/regulamin/?ref=docs.google.com"},
             {"href": "https://docs.google.com/document/d/abc/regulamin"},      # dokument, nie formularz
             {"href": "https://notbilety24.pl.evil.example/x"},
             {"href": "https://www.bilety24.pl/teatr/123"}]
    assert booking_url(links) == "https://www.bilety24.pl/teatr/123"
    assert booking_url([{"href": "https://docs.google.com/forms/d/e/xyz/viewform"}]) == \
        "https://docs.google.com/forms/d/e/xyz/viewform"


# 9. karta z pustym href nie wywraca przebiegu, ale oznacza wynik jako niekompletny
def test_card_with_empty_href():
    html = read_fixture("list_2026-12.html").replace(
        'href="https://gak.gda.pl/dolacz-do-zdolnej-oruni/"', 'href=" "', 1)
    page = parse_list_page(html)
    assert page["invalidCards"] == 1 and all(c["url"] for c in page["cards"])

    http = FakeHttp()
    real_get = http.get

    def get(url, params=None):
        r = real_get(url, params)
        if "msc=12-2026" in r.url:
            r.text = html
        return r

    http.get = get
    result = GakAdapter(http).fetch(date(2026, 12, 1), date(2026, 12, 7))
    assert any(i.kind == "list-parse" and i.drops_event for i in result.issues)
    assert not result.complete and result.events


# 10. uszkodzony cache nie blokuje uruchomień
def test_corrupted_geocode_cache(tmp_path):
    f = tmp_path / "geo.json"
    f.write_text('{"Pilotów 11, Gdańsk": [54.39')  # ucięty zapis
    g = Geocoder(http=FakeHttp(pages={}), cache_file=f)
    assert g.cache == {}
    g.cache["x"] = None
    g.save()
    assert json.loads(f.read_text()) == {"x": None}


def test_corrupted_http_cache_is_a_miss(tmp_path):
    http = CachedHttp(cache_dir=tmp_path, max_age=None)
    http._write_cache("https://gak.gda.pl/a/", "<html>ok</html>", 200)
    assert http._read_cache("https://gak.gda.pl/a/") == "<html>ok</html>"
    _, meta = http._paths("https://gak.gda.pl/a/")
    meta.write_text('{"url": "https://gak')  # ucięty
    assert http._read_cache("https://gak.gda.pl/a/") is None


# 5. .env.example jest w repo (nie w .gitignore)
def test_env_example_not_ignored():
    gitignore = (FIXTURES.parents[2] / ".gitignore").read_text().splitlines()
    assert ".env.example" not in [line.strip() for line in gitignore]
    example = (FIXTURES.parents[2] / ".env.example").read_text()
    assert "BACKEND_URL=" in example and "IMPORT_TOKEN=" in example
