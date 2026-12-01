-- Konta, profile osób, słownik etykiet i grupy.
--
-- Zasady:
--  * Kaskady usuwania są w bazie (ON DELETE CASCADE): usunięcie konta usuwa profil własny,
--    podopiecznych, ich etykiety i członkostwa w grupach. Przeniesienie własności grupy robi serwis.
--  * Nazwa wyświetlana jest tylko w person_profile (jedno źródło prawdy), a nie także w app_user.
--  * "user_group", a nie "group" - GROUP to słowo zarezerwowane w SQL.

CREATE TABLE app_user (
    id                      uuid          PRIMARY KEY,
    email                   varchar(320)  NOT NULL UNIQUE,      -- znormalizowany: trim + lower-case
    -- true tylko wtedy, gdy własność adresu potwierdził Google (nie wysyłamy maili weryfikacyjnych)
    email_verified          boolean       NOT NULL,
    password_hash           varchar(255),                        -- NULL = konto tylko przez Google
    google_sub              varchar(255)  UNIQUE,                -- NULL = konto bez Google
    health_data_consent_at  timestamptz,                         -- NULL = brak zgody (RODO art. 9)
    created_at              timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT app_user_login_method_check CHECK (password_hash IS NOT NULL OR google_sub IS NOT NULL)
);

CREATE TABLE person_profile (
    id                       uuid          PRIMARY KEY,
    kind                     varchar(16)   NOT NULL
        CONSTRAINT person_profile_kind_check CHECK (kind IN ('SELF', 'DEPENDENT')),
    user_id                  uuid          UNIQUE REFERENCES app_user (id) ON DELETE CASCADE,
    guardian_user_id         uuid          REFERENCES app_user (id) ON DELETE CASCADE,
    display_name             varchar(100)  NOT NULL,
    relation                 varchar(16)
        CONSTRAINT person_profile_relation_check CHECK (relation IN ('CHILD', 'SENIOR', 'PARTNER', 'OTHER')),
    birth_year               integer
        CONSTRAINT person_profile_birth_year_check CHECK (birth_year BETWEEN 1900 AND 2100),
    max_budget               numeric(10, 2)
        CONSTRAINT person_profile_max_budget_check CHECK (max_budget >= 0),
    languages                varchar[]     NOT NULL,             -- ISO 639-1; [] = nie podano
    note                     varchar(500),                         -- wolny tekst, NIE bierze udziału w dopasowaniu
    needs_visible_to_groups  boolean       NOT NULL,
    created_at               timestamptz   NOT NULL DEFAULT now(),
    updated_at               timestamptz   NOT NULL DEFAULT now(),
    -- SELF należy do konta, DEPENDENT do opiekuna; relacja ma sens tylko u podopiecznego.
    CONSTRAINT person_profile_owner_check CHECK (
        (kind = 'SELF' AND user_id IS NOT NULL AND guardian_user_id IS NULL AND relation IS NULL)
        OR (kind = 'DEPENDENT' AND user_id IS NULL AND guardian_user_id IS NOT NULL AND relation IS NOT NULL))
);

CREATE INDEX idx_person_profile_guardian ON person_profile (guardian_user_id);

-- Zamknięty słownik etykiet. Wypełniany migracją V3, zmieniany tylko kolejnymi migracjami.
CREATE TABLE label (
    code           varchar(64)   PRIMARY KEY
        CONSTRAINT label_code_check CHECK (code ~ '^[a-z][a-z0-9_]*\.[a-z0-9_]+$'),
    type           varchar(16)   NOT NULL
        CONSTRAINT label_type_check CHECK (type IN ('INTEREST', 'NEED', 'PREFERENCE')),
    name_pl        varchar(100)  NOT NULL,
    name_en        varchar(100)  NOT NULL,
    name_uk        varchar(100)  NOT NULL,
    -- Maszynowy opis, jak etykieta przekłada się na pola wydarzenia z data/EVENT_SCHEMA.md.
    -- Format opisany w docs/PROFILES_API.md (sekcja "event_mapping").
    event_mapping  jsonb         NOT NULL,
    -- false = wydarzenia nie mają pola, które pozwala to sprawdzić -> "sprawdź u organizatora".
    matchable      boolean       NOT NULL,
    mapping_note   text,                                           -- wyjaśnienie dla silnika rekomendacji
    sort_order     integer       NOT NULL
);

CREATE TABLE profile_label (
    profile_id  uuid         NOT NULL REFERENCES person_profile (id) ON DELETE CASCADE,
    label_code  varchar(64)  NOT NULL REFERENCES label (code),
    PRIMARY KEY (profile_id, label_code)
);

CREATE TABLE user_group (
    id                      uuid          PRIMARY KEY,
    name                    varchar(100)  NOT NULL,
    invite_code             varchar(8)    UNIQUE,                -- NULL = brak aktywnego kodu
    invite_code_expires_at  timestamptz,
    created_at              timestamptz   NOT NULL DEFAULT now()
);

-- Członkami grup są profile osób (własne i podopieczni), a nie konta.
CREATE TABLE group_member (
    group_id    uuid         NOT NULL REFERENCES user_group (id) ON DELETE CASCADE,
    profile_id  uuid         NOT NULL REFERENCES person_profile (id) ON DELETE CASCADE,
    role        varchar(16)  NOT NULL
        CONSTRAINT group_member_role_check CHECK (role IN ('OWNER', 'MEMBER')),
    joined_at   timestamptz  NOT NULL,
    PRIMARY KEY (group_id, profile_id)
);

CREATE INDEX idx_group_member_profile ON group_member (profile_id);
-- Dokładnie jeden właściciel na grupę (baza pilnuje "najwyżej jednego", serwis - "co najmniej jednego").
CREATE UNIQUE INDEX uq_group_member_one_owner ON group_member (group_id) WHERE role = 'OWNER';
