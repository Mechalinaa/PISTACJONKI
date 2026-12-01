-- Dostosowanie tabeli events do data/EVENT_SCHEMA.md v2/v3 (zmiany addytywne).
--
-- Nowa migracja zamiast edycji V1: Flyway pamięta sumę kontrolną każdej wykonanej migracji,
-- więc zmiana V1 zablokowałaby start aplikacji na każdej bazie, na której V1 już się wykonała.
--
-- Zasady jak w V1:
--  * kolumny danych bez DEFAULT - wartość zawsze ustawia aplikacja, baza niczego nie zgaduje;
--  * NULL = "źródło nie podaje informacji".
--  * accessibility.signLanguage / accessibility.raw nie wymagają zmian - są w istniejącym JSONB.

-- Nowe kategorie z v2: taniec, literatura.
ALTER TABLE events DROP CONSTRAINT events_category_check;
ALTER TABLE events ADD CONSTRAINT events_category_check CHECK (category IN (
    'muzyka', 'teatr', 'film', 'wystawa', 'warsztaty', 'sport', 'spacer',
    'spotkanie', 'nauka', 'taniec', 'literatura', 'inne'));

ALTER TABLE events
    ADD COLUMN time_known       boolean,           -- false = źródło podaje tylko datę, start ma 00:00
    ADD COLUMN series_id        varchar(200),      -- wspólne id wystąpień cyklicznego wydarzenia
    ADD COLUMN source_category  text,              -- oryginalna kategoria ze źródła
    ADD COLUMN organizer        text,
    ADD COLUMN image_url        text,
    ADD COLUMN is_online        boolean,           -- NULL = źródło nie podaje
    ADD COLUMN booking_url      text,
    ADD COLUMN audience_groups  varchar[];         -- [] = źródło nie podaje grup

-- Istniejące wiersze pochodzą z danych v1 (mock), w których godziny są znane, a grup nie było.
UPDATE events SET time_known = true, audience_groups = '{}';

ALTER TABLE events
    ALTER COLUMN time_known SET NOT NULL,
    ALTER COLUMN audience_groups SET NOT NULL;

-- Pod filtr ?audience=seniorzy (operator && na tablicach) - etap E2.
CREATE INDEX idx_events_audience_groups ON events USING gin (audience_groups);
