-- Godziny otwarcia wystaw (data/EVENT_SCHEMA.md, "Zmiany v4"): {"from": "10:00", "to": "17:00", "days": [...] | null, "text": "..."}.
--
-- To NIE jest godzina startu: wydarzenie zostaje z time_known = false, a start/end obejmują cały okres wystawy.
-- Planner używa ich do wizyty o elastycznej porze w oknie from-to danego dnia (docs/PLANS_API.md §4).
--
-- JSONB, a nie kilka kolumn: nie filtrujemy po tych polach w SQL, a obiekt przychodzi ze scrapera w całości
-- (jak accessibility i raw). Bez DEFAULT: NULL = źródło nie podaje godzin otwarcia; istniejące wiersze
-- dostaną wartość przy najbliższym imporcie.

ALTER TABLE events
    ADD COLUMN opening_hours jsonb;
