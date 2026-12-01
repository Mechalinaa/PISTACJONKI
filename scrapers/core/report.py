"""Wyjście dla człowieka: tabela, raport jakości danych, porównanie przebiegów."""
from __future__ import annotations

import collections
import json
import unicodedata
from typing import Any, Iterable

from .base import FetchResult
from .event import Event


def _width(s: str) -> int:
    return sum(2 if unicodedata.east_asian_width(c) in "WF" else 1 for c in s)


def _cut(s: str | None, n: int) -> str:
    s = (s or "—").replace("\n", " ")
    return s if len(s) <= n else s[: n - 1] + "…"


def _fmt_price(e: Event) -> str:
    p = e.price
    if p.isFree:
        return "0 zł"
    if p.min is None:
        return "?" if p.raw is None else f"?({_cut(p.raw, 10)})"
    return f"{p.min:g} zł" if p.min == p.max else f"{p.min:g}–{p.max:g} zł"


def events_table(events: Iterable[Event]) -> str:
    cols = [("data", 10), ("godz.", 11), ("tK", 2), ("tytuł", 42), ("cena", 9),
            ("miejsce / adres", 34), ("kat.", 10), ("id", 22)]
    lines = ["  ".join(name.ljust(w) for name, w in cols), "  ".join("-" * w for _, w in cols)]
    for e in events:
        day = e.start[:10]
        if e.end and e.end[:10] != day:
            day_txt = f"{day[5:]}→{e.end[5:10]}"
        else:
            day_txt = day
        if e.timeKnown:
            hours = e.start[11:16] + (f"–{e.end[11:16]}" if e.end and e.end[:10] == day else "")
        else:
            hours = _cut(e.raw.timeText, 11) if e.raw.timeText else "?"
        place = e.venue.name if e.venue.address in (None, e.venue.name) else f"{e.venue.name} ({e.venue.address})"
        row = [day_txt, hours, "✓" if e.timeKnown else "✗", e.title, _fmt_price(e), place, e.category, e.id]
        lines.append("  ".join(_cut(v, w).ljust(w) for v, (_, w) in zip(row, cols)))
    return "\n".join(lines)


def _leaves(d: Any, prefix: str = "") -> Iterable[tuple[str, Any]]:
    if isinstance(d, dict):
        for k, v in d.items():
            yield from _leaves(v, f"{prefix}{k}.")
    else:
        yield prefix.rstrip("."), d


def quality_report(result: FetchResult) -> str:
    events = [e.to_dict() for e in result.events]
    n = len(events)
    out = [f"=== Raport jakości: {result.source} {result.date_from}..{result.date_to} ==="]
    out.append(f"wydarzenia: {n}   stron źródłowych: {len({e['url'] for e in events})}   "
               f"timeKnown=false: {sum(1 for e in events if not e['timeKnown'])}   "
               f"z seriesId: {sum(1 for e in events if e['seriesId'])}   "
               f"ostrzeżenia: {len(result.issues)}   kompletny: {'tak' if result.complete else 'NIE'}")
    if not result.complete:
        for r in result.incomplete_reasons():
            out.append(f"  ! {r}")
    if n:
        nulls: collections.Counter[str] = collections.Counter()
        keys: list[str] = []
        for e in events:
            for k, v in _leaves(e):
                if k not in keys:
                    keys.append(k)
                if v is None or v == []:
                    nulls[k] += 1
        out.append("\npole                         null/pusty   %")
        for k in keys:
            if nulls[k]:
                out.append(f"  {k:<28} {nulls[k]:>6}   {100 * nulls[k] / n:5.1f}%")
        always = [k for k in keys if not nulls[k]]
        out.append(f"  (zawsze wypełnione: {', '.join(always)})")
    by_kind = collections.Counter(i.kind for i in result.issues)
    if by_kind:
        out.append("\nostrzeżenia wg typu: " + ", ".join(f"{k}={v}" for k, v in by_kind.most_common()))
        for kind in ("time-from-description", "schedule-partial", "schedule-out-of-range", "time-unparsed", "time-range-ambiguous", "price-unparsed", "date-unparsed",
                     "date-mismatch", "audience-unknown", "category-unknown", "parse", "validation",
                     "detail-fetch", "list-fetch"):
            examples = [i for i in result.issues if i.kind == kind]
            if examples:
                out.append(f"  [{kind}]")
                for i in examples[:8]:
                    out.append(f"    - {i.message}  {i.url or ''}")
                if len(examples) > 8:
                    out.append(f"    … i {len(examples) - 8} więcej")
    return "\n".join(out)


def diff_payloads(old: dict[str, Any], new: dict[str, Any]) -> str:
    """Porównanie dwóch przebiegów (plików JSON {source, range, events})."""
    o = {e["id"]: e for e in old.get("events", [])}
    nw = {e["id"]: e for e in new.get("events", [])}
    added, removed = sorted(nw.keys() - o.keys()), sorted(o.keys() - nw.keys())
    changed = []
    for i in sorted(o.keys() & nw.keys()):
        a = dict(_leaves({k: v for k, v in o[i].items() if k != "fetchedAt"}))
        b = dict(_leaves({k: v for k, v in nw[i].items() if k != "fetchedAt"}))
        fields = sorted(k for k in a.keys() | b.keys() if a.get(k) != b.get(k))
        if fields:
            changed.append((i, fields))
    out = [f"=== Diff: stary {old.get('range')} ({len(o)}) → nowy {new.get('range')} ({len(nw)}) ==="]
    out.append(f"dodane: {len(added)}  usunięte: {len(removed)}  zmienione: {len(changed)}  bez zmian: {len(o.keys() & nw.keys()) - len(changed)}")
    for i in added:
        out.append(f"  + {i}  {nw[i]['start']}  {nw[i]['title'][:60]}")
    for i in removed:
        out.append(f"  - {i}  {o[i]['start']}  {o[i]['title'][:60]}")
    for i, fields in changed:
        out.append(f"  ~ {i}: " + ", ".join(
            f"{f}: {json.dumps(dict(_leaves(o[i])).get(f), ensure_ascii=False)[:40]} → "
            f"{json.dumps(dict(_leaves(nw[i])).get(f), ensure_ascii=False)[:40]}" for f in fields[:5]))
    return "\n".join(out)
