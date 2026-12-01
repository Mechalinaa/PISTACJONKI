-- Dziennik importów wydarzeń (POST /api/admin/events/import i seed z plików data/events_*.json).
--
-- Po co: GET /api/events/sources pokazuje, kiedy dane ze źródła ostatnio do nas dotarły (lastImportedAt),
-- także gdy import niczego nie zmienił albo tylko usunął wydarzenia. Przy okazji ślad do debugowania:
-- kto (api/seed), jaki zakres, ile zapisano/odrzucono. Treści wydarzeń tu nie trzymamy.

CREATE TABLE event_imports (
    id           bigint       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_key   varchar(50)  NOT NULL,                     -- "gak" - prefiks id wydarzeń z paczki
    origin       varchar(10)  NOT NULL
        CONSTRAINT event_imports_origin_check CHECK (origin IN ('API', 'SEED')),
    fetched_at   timestamptz  NOT NULL,                     -- kiedy scraper pobrał dane (z paczki)
    range_from   date         NOT NULL,                     -- zakres paczki, daty lokalne Europe/Warsaw
    range_to     date         NOT NULL,                     -- włącznie
    received     integer      NOT NULL,
    inserted     integer      NOT NULL,
    updated      integer      NOT NULL,
    removed      integer      NOT NULL,
    rejected     integer      NOT NULL,
    imported_at  timestamptz  NOT NULL
);

CREATE INDEX idx_event_imports_source ON event_imports (source_key, imported_at);
