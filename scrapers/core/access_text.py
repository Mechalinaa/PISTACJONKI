"""Pola `accessibility.*` z JAWNYCH zdań źródła o dostępności (np. sekcja „Dostępność” na stronach GAK).

Tylko zdania, które mówią o całym miejscu wprost; zdanie o jednej sali („Sala na piętrze jest niedostępna
dla osób na wózkach”) nie rozstrzyga o wydarzeniu, więc go nie używamy. Sprzeczne zdania → null.
„Możliwość podłączenia mobilnej pętli” to usługa na życzenie, nie stałe wyposażenie → null.
Pochodzenie: tag `accessibility:<pole>:text`.
"""
from __future__ import annotations

import re

_WHO = r"(?:osób\s+(?:z\s+alternatywną\s+motoryką|poruszających\s+się\s+na\s+wózkach|na\s+wózkach|z\s+niepełnosprawnością\s+ruchową)|wózków)"
RULES: dict[str, list[tuple[re.Pattern[str], bool]]] = {
    "wheelchair": [
        (re.compile(rf"\b(?:miejsce|budynek|lokal|wejście)\s+nie\s+jest\s+dostępn\w*\s+dla\s+{_WHO}", re.I), False),
        (re.compile(rf"\b(?:miejsce|budynek|lokal)\s+(?:jest\s+)?(?:w\s+pełni\s+)?dostępn\w*\s+dla\s+{_WHO}", re.I), True),
        (re.compile(r"\bpodjazd\w*\s+(?:dla\s+(?:osób\s+poruszających\s+się\s+na\s+)?wózk\w*|umożliwiając\w*\s+wejście)", re.I), True),
    ],
    "stepFree": [
        (re.compile(r"\b(?:nie\s+posiada|bez)\s+barier\s+architektonicznych", re.I), True),
    ],
    "accessibleToilet": [
        (re.compile(r"\btoalet\w*\s+(?:jest\s+)?(?:dla\s+(?:OzN|osób\s+z\s+niepełnosprawnoś\w*|osób\s+ze\s+szczególnymi\s+potrzebami)"
                    r"|dostosowan\w*|przystosowan\w*|dostępn\w*\s+dla\s+osób\s+z\s+niepełnosprawnoś\w*)", re.I), True),
        (re.compile(r"\b(?:brak|nie\s+ma)\s+(?:\w+\s+)?toalet\w*\s+(?:dla|dostosowan|przystosowan)", re.I), False),
    ],
    "inductionLoop": [
        (re.compile(r"\b(?:jest|znajduje\s+się|dostępna\s+jest|posiada\w*)\s+(?:\w+\s+){0,2}pętl\w*\s+indukcyjn", re.I), True),
    ],
}
NEGATED_BEFORE = re.compile(r"\b(?:nie|brak)\b[^.]{0,15}$", re.I)


def detect_accessibility(text: str | None) -> dict[str, bool]:
    """Tekst o dostępności → {pole: bool} tylko dla pól rozstrzygniętych jednoznacznie."""
    out: dict[str, bool] = {}
    if not text:
        return out
    for field_name, rules in RULES.items():
        values = set()
        for pattern, value in rules:
            for m in pattern.finditer(text):
                if value and NEGATED_BEFORE.search(text[max(0, m.start() - 20):m.start()]):
                    continue
                values.add(value)
        if len(values) == 1:
            out[field_name] = values.pop()
    return out
