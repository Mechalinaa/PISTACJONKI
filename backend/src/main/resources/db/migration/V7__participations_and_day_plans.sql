-- „Wybieram się” (lista Mój dzień) i zapisane plany dnia (zakładka Zaplanuj).
--
-- Zasady:
--  * Istniejących tabel nie zmieniamy. Usunięcie konta usuwa jego uczestnictwa i plany (ON DELETE CASCADE).
--  * Wydarzenie usunięte przez import (nieaktualne w źródle) znika z listy „Wybieram się” (CASCADE),
--    a w zapisanym planie zostaje jako zwykły punkt bez powiązania (SET NULL) – tytuł i godziny są w elemencie planu.
--  * Godziny planu to czas lokalny w strefie aplikacji (Europe/Warsaw) dla plan_date.

CREATE TABLE user_event_participations (
    id          uuid          PRIMARY KEY,
    user_id     uuid          NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    event_id    varchar(200)  NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT user_event_participations_user_event_unique UNIQUE (user_id, event_id)
);

-- (user_id, event_id) ma indeks z UNIQUE; osobny indeks na event_id przyspiesza kaskadę przy imporcie.
CREATE INDEX idx_user_event_participations_event ON user_event_participations (event_id);

CREATE TABLE day_plans (
    id                    uuid           PRIMARY KEY,
    user_id               uuid           NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    plan_date             date           NOT NULL,
    status                varchar(16)    NOT NULL
        CONSTRAINT day_plans_status_check CHECK (status IN ('DRAFT', 'ACCEPTED')),
    start_time            time           NOT NULL,
    end_time              time           NOT NULL,
    -- suma znanych kosztów; NULL = żaden koszt nie jest znany
    total_estimated_cost  numeric(10, 2)
        CONSTRAINT day_plans_cost_check CHECK (total_estimated_cost >= 0),
    -- true = co najmniej jeden płatny punkt ma nieznaną cenę (suma jest wtedy dolnym oszacowaniem)
    cost_incomplete       boolean        NOT NULL,
    summary               text,
    -- parametry plannera (format nextParams narzędzia make_plan) – do zmian planu poleceniem
    request_params        jsonb,
    created_at            timestamptz    NOT NULL DEFAULT now(),
    updated_at            timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT day_plans_window_check CHECK (start_time < end_time)
);

CREATE INDEX idx_day_plans_user_date ON day_plans (user_id, plan_date);
-- Najwyżej jeden zaakceptowany plan na dzień; szkiców może być kilka (każda zmiana to nowa propozycja).
CREATE UNIQUE INDEX uq_day_plans_accepted_per_day ON day_plans (user_id, plan_date) WHERE status = 'ACCEPTED';

CREATE TABLE day_plan_items (
    id                   uuid           PRIMARY KEY,
    day_plan_id          uuid           NOT NULL REFERENCES day_plans (id) ON DELETE CASCADE,
    event_id             varchar(200)   REFERENCES events (id) ON DELETE SET NULL,
    title                text           NOT NULL,
    description          text,
    type                 varchar(16)    NOT NULL
        CONSTRAINT day_plan_items_type_check CHECK (type IN ('EVENT', 'MEAL', 'BREAK', 'FREE_TIME', 'OTHER')),
    start_time           time           NOT NULL,
    end_time             time           NOT NULL,
    location             text,
    address              text,
    -- NULL = koszt nieznany (nie zgadujemy); 0 = potwierdzone bezpłatne
    estimated_cost       numeric(10, 2)
        CONSTRAINT day_plan_items_cost_check CHECK (estimated_cost >= 0),
    -- dojazd do tego punktu (szacunek plannera); NULL = nieznany albo nie dotyczy
    travel_time_minutes  integer
        CONSTRAINT day_plan_items_travel_check CHECK (travel_time_minutes >= 0),
    url                  text,
    order_index          integer        NOT NULL,
    CONSTRAINT day_plan_items_time_check CHECK (start_time < end_time)
);

CREATE INDEX idx_day_plan_items_plan ON day_plan_items (day_plan_id, order_index);
CREATE INDEX idx_day_plan_items_event ON day_plan_items (event_id);
