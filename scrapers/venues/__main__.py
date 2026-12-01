"""python -m scrapers.venues build [--out data/venues.json] [--offline] [--limit N] [-v]
python -m scrapers.venues report      # raport z istniejącego data/venues.json
"""
from __future__ import annotations

import argparse
import json
import logging
import sys
from pathlib import Path

from ..core.venues import DEFAULT_VENUES_FILE
from .build import Nominatim, build, default_inputs, report, write


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(prog="python -m scrapers.venues", description="Słownik miejsc z OpenStreetMap")
    sub = p.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build", help="zbuduj data/venues.json z data/events_*.json (Nominatim)")
    b.add_argument("--events", nargs="+", type=Path, help="pliki wydarzeń (domyślnie data/events_*.json)")
    b.add_argument("--out", type=Path, default=DEFAULT_VENUES_FILE)
    b.add_argument("--offline", action="store_true", help="tylko cache odpowiedzi OSM, bez sieci")
    b.add_argument("--limit", type=int, help="tylko N miejsc z największą liczbą wydarzeń")
    b.add_argument("-v", "--verbose", action="store_true")
    r = sub.add_parser("report", help="raport z istniejącego słownika")
    r.add_argument("--file", type=Path, default=DEFAULT_VENUES_FILE)
    a = p.parse_args(argv)
    logging.basicConfig(level=logging.INFO if getattr(a, "verbose", False) else logging.WARNING, stream=sys.stderr,
                        format="%(asctime)s %(levelname)-7s %(name)s: %(message)s", datefmt="%H:%M:%S")
    if a.cmd == "report":
        print(report(json.loads(a.file.read_text("utf-8"))), file=sys.stderr)
        return 0
    inputs = a.events or default_inputs()
    if not inputs:
        print("brak plików data/events_*.json", file=sys.stderr)
        return 1
    ov = Nominatim(offline=a.offline)
    data = build(inputs, ov, limit=a.limit)
    write(data, a.out)
    print(report(data), file=sys.stderr)
    print(f"\nzapisano {len(data['venues'])} miejsc → {a.out} (Nominatim: {ov.requests} zapytań, {ov.errors} błędów)",
          file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
