"""--push z fałszywym backendem (biblioteka `responses`) + zachowanie CLI."""
import json

import pytest
import responses

from scrapers.core import cli
from scrapers.core.push import PushConfig, PushError, prepare_payload, push
from scrapers.gak.adapter import GakAdapter

from .conftest import PAGES, FakeHttp

BACKEND = "http://backend.test"
ENDPOINT = f"{BACKEND}/api/admin/events/import"


@pytest.fixture
def env(monkeypatch, tmp_path):
    monkeypatch.setenv("BACKEND_URL", BACKEND)
    monkeypatch.setenv("IMPORT_TOKEN", "sekret")
    # nie czytaj prawdziwego .env z repo
    monkeypatch.setattr("scrapers.core.push.REPO_ROOT", tmp_path)
    return tmp_path


def complete_adapter_factory(http=None, **kw):
    """Adapter z listą obciętą do kart, dla których mamy fixtures → wynik kompletny."""
    pages = {u: f for u, f in PAGES.items() if "msc=12-2026" in u or f.startswith("event_")}
    adapter = GakAdapter(FakeHttp(pages), **kw)
    original = adapter.fetch_list

    def filtered(y, m, result):
        page = original(y, m, result)
        if page:
            page["cards"] = [c for c in page["cards"] if c["url"] in pages]
        return page

    adapter.fetch_list = filtered
    return adapter


def incomplete_adapter_factory(http=None, **kw):
    return GakAdapter(FakeHttp(), **kw)


ARGS = ["--from", "2026-12-01", "--to", "2026-12-31", "--no-geocode"]


def backend_ok(rejected=None):
    responses.add(responses.POST, ENDPOINT, status=200, json={
        "inserted": 3, "updated": 1, "removed": 0, "rejected": rejected or []})


# --- push() ----------------------------------------------------------------
@responses.activate
def test_push_sends_header_and_body():
    backend_ok()
    body = {"source": "gak", "fetchedAt": "2026-12-01T12:00:00+01:00",
            "range": {"from": "2026-12-01", "to": "2026-12-07"}, "events": []}
    resp = push(body, PushConfig(BACKEND, "sekret"))
    assert resp["inserted"] == 3
    call = responses.calls[0]
    assert call.request.headers["X-Import-Token"] == "sekret"
    assert json.loads(call.request.body) == body


@responses.activate
@pytest.mark.parametrize("status,msg", [(401, "401"), (500, "500"), (503, "503")])
def test_push_errors(status, msg):
    responses.add(responses.POST, ENDPOINT, status=status, body="nope")
    with pytest.raises(PushError, match=msg):
        push({"source": "gak"}, PushConfig(BACKEND, "x"))


@responses.activate
def test_push_network_error():
    import requests
    responses.add(responses.POST, ENDPOINT, body=requests.ConnectionError("connection refused"))
    with pytest.raises(PushError, match="sieci"):
        push({"source": "gak"}, PushConfig(BACKEND, "x"))


def test_prepare_payload_requires_range_and_drops_invalid():
    with pytest.raises(PushError, match="range"):
        prepare_payload({"source": "gak", "fetchedAt": "x", "events": []})
    prepared = prepare_payload({"source": "gak", "fetchedAt": "x", "range": {"from": "a", "to": "b"},
                                "events": [{"id": "bad"}], "meta": {"complete": True}})
    assert prepared.body["events"] == [] and prepared.invalid[0][0] == "bad"
    assert "meta" not in prepared.body


# --- CLI ---------------------------------------------------------------------
@responses.activate
def test_cli_push_happy_path_writes_file_first(env, capsys):
    backend_ok(rejected=[{"id": "gak-1", "reason": "start: required"}])
    out = env / "events_gak.json"
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(out), "--push"])
    err = capsys.readouterr().err
    assert code == 0, err
    assert out.exists()
    saved = json.loads(out.read_text())
    assert saved["meta"]["complete"] is True
    body = json.loads(responses.calls[0].request.body)
    assert body["source"] == "gak"
    assert body["range"] == {"from": "2026-12-01", "to": "2026-12-31"}  # dokładnie przebyty zakres
    assert "meta" not in body
    assert len(body["events"]) == len(saved["events"]) > 0
    assert "inserted=3 updated=1 removed=0" in err
    assert "gak-1: start: required" in err


@responses.activate
@pytest.mark.parametrize("extra", [["--limit", "1"], ["--category", "muzyka"], ["--free"]])
def test_cli_refuses_push_when_narrowed(env, capsys, extra):
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push"] + extra)
    assert code == 3
    assert len(responses.calls) == 0
    assert "ODMOWA" in capsys.readouterr().err
    assert (env / "o.json").exists()  # plik i tak zapisany


@responses.activate
def test_cli_refuses_push_when_pages_failed_unless_forced(env, capsys):
    code = cli.main(incomplete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push"])
    assert code == 3 and len(responses.calls) == 0
    backend_ok()
    code = cli.main(incomplete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push", "--force-push"])
    assert code == 0 and len(responses.calls) == 1


@responses.activate
def test_cli_dry_run_sends_nothing(env, capsys):
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push", "--dry-run"])
    assert code == 0 and len(responses.calls) == 0
    err = capsys.readouterr().err
    assert "(dry-run)" in err and ENDPOINT in err and "range=2026-12-01..2026-12-31" in err


def test_cli_push_without_config_fails_cleanly(monkeypatch, tmp_path, capsys):
    monkeypatch.delenv("BACKEND_URL", raising=False)
    monkeypatch.delenv("IMPORT_TOKEN", raising=False)
    monkeypatch.setattr("scrapers.core.push.REPO_ROOT", tmp_path)
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(tmp_path / "o.json"), "--push"])
    assert code == 2
    assert "BACKEND_URL" in capsys.readouterr().err
    assert (tmp_path / "o.json").exists()


@responses.activate
def test_cli_push_backend_401_exit_code(env, capsys):
    responses.add(responses.POST, ENDPOINT, status=401)
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--push"])
    assert code == 4
    assert "IMPORT_TOKEN" in capsys.readouterr().err


@responses.activate
def test_cli_push_file(env, capsys):
    cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json")])
    backend_ok()
    code = cli.main(complete_adapter_factory, ["--push-file", str(env / "o.json")])
    assert code == 0 and len(responses.calls) == 1
    assert json.loads(responses.calls[0].request.body)["range"]["to"] == "2026-12-31"


@responses.activate
def test_cli_push_file_refuses_incomplete_and_bare_list(env, capsys):
    cli.main(incomplete_adapter_factory, ARGS + ["--out", str(env / "inc.json")])
    assert cli.main(incomplete_adapter_factory, ["--push-file", str(env / "inc.json")]) == 3
    (env / "list.json").write_text("[]")
    assert cli.main(incomplete_adapter_factory, ["--push-file", str(env / "list.json")]) == 1
    (env / "norange.json").write_text(json.dumps({"source": "gak", "fetchedAt": "x", "events": []}))
    assert cli.main(incomplete_adapter_factory, ["--push-file", str(env / "norange.json")]) == 1
    assert len(responses.calls) == 0


def test_cli_html_offline_mode(capsys):
    from .conftest import FIXTURES
    code = cli.main(incomplete_adapter_factory, ["--html", str(FIXTURES / "event_pierniki-w-plamie.html")])
    out = capsys.readouterr()
    assert code == 0
    events = json.loads(out.out)
    assert [e["id"] for e in events] == ["gak-33809-2026-12-14-1730", "gak-33809-2026-12-14-1900"]
    assert '"timeText": "17:30–18:30 oraz 19:00–20:00"' in out.err  # surowe pola obok


def test_cli_debug_table_and_report(env, capsys):
    code = cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "o.json"), "--debug"])
    err = capsys.readouterr().err
    assert code == 0
    assert "Raport jakości" in err and "timeKnown=false" in err and "tytuł" in err


def test_cli_diff(env, capsys):
    cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "a.json")])
    old = json.loads((env / "a.json").read_text())
    removed = old["events"].pop(0)
    old["events"][0]["title"] = "Stary tytuł"
    (env / "a.json").write_text(json.dumps(old))
    cli.main(complete_adapter_factory, ARGS + ["--out", str(env / "b.json"), "--diff", str(env / "a.json")])
    err = capsys.readouterr().err
    assert f"+ {removed['id']}" in err and "title" in err
