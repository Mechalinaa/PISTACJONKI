-- Jedna główna tabela wydarzeń zgodna z data/EVENT_SCHEMA.md.
--
-- Zasady:
--  * Pola, po których filtrujemy, są zwykłymi kolumnami (data, kategoria, cena, współrzędne, indoor, języki, audience).
--  * Obiekty, po których nie filtrujemy (accessibility, raw), są w JSONB.
--  * NULL = "źródło nie podaje informacji". Kolumny danych NIE mają wartości DEFAULT,
--    żeby baza nigdy nie zamieniła "nie wiem" na false / 0.

CREATE TABLE events (
    id                        varchar(200)  PRIMARY KEY,          -- "<źródło>-<id w źródle>", np. gak-1234
    source_key                varchar(50)   NOT NULL,             -- prefiks id; zakres usuwania przy imporcie
    title                     text          NOT NULL,
    description               text,
    category                  varchar(20)   NOT NULL
        CONSTRAINT events_category_check CHECK (category IN (
            'muzyka', 'teatr', 'film', 'wystawa', 'warsztaty',
            'sport', 'spacer', 'spotkanie', 'nauka', 'inne')),
    -- varchar[] (a nie text[]), bo Hibernate wiąże String[] jako varchar[],
    -- a operator && (część wspólna tablic) wymaga identycznych typów po obu stronach.
    tags                      varchar[]     NOT NULL,
    start_at                  timestamptz   NOT NULL,
    end_at                    timestamptz,                         -- NULL = nieznany koniec

    venue_name                text          NOT NULL,
    venue_address             text,
    venue_district            text,
    venue_lat                 double precision
        CONSTRAINT events_venue_lat_check CHECK (venue_lat BETWEEN -90 AND 90),
    venue_lng                 double precision
        CONSTRAINT events_venue_lng_check CHECK (venue_lng BETWEEN -180 AND 180),

    price_min                 numeric(10, 2),                      -- NULL = cena nieznana (to NIE znaczy "za darmo")
    price_max                 numeric(10, 2),
    price_currency            varchar(3)    NOT NULL,
    price_is_free             boolean,
    price_raw                 text,

    indoor                    boolean,                             -- NULL = nie wiadomo, czy pod dachem

    audience_age_min          integer,
    audience_family_friendly  boolean,
    audience_senior_friendly  boolean,

    languages                 varchar[]     NOT NULL,
    accessibility             jsonb,
    registration_required     boolean,

    source_name               text          NOT NULL,
    source_url                text          NOT NULL,
    url                       text          NOT NULL,
    raw                       jsonb,                               -- surowy rekord źródłowy (opcjonalny, nie wraca w API)
    fetched_at                timestamptz   NOT NULL,

    created_at                timestamptz   NOT NULL DEFAULT now(),
    updated_at                timestamptz   NOT NULL DEFAULT now()
);

CREATE INDEX idx_events_start_at     ON events (start_at);
CREATE INDEX idx_events_source_start ON events (source_key, start_at);  -- import: usuwanie w zakresie źródła i dat
CREATE INDEX idx_events_category     ON events (category);
CREATE INDEX idx_events_languages    ON events USING gin (languages);
