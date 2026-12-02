-- Cache tłumaczeń treści dynamicznych (opisy wydarzeń, teksty planu dnia) na język interfejsu.
--
-- Zasady:
--  * Dane źródłowe (events, day_plans) NIE są zmieniane – tłumaczenie dzieje się tylko przy prezentacji.
--  * Klucz = skrót SHA-256 tekstu źródłowego + język docelowy: ten sam opis w kilku wydarzeniach tłumaczymy raz,
--    a zmieniony opis (nowy import) ma inny skrót, więc nigdy nie pokażemy nieaktualnego tłumaczenia.
--  * Brak powiązań z innymi tabelami – wpisy można bezpiecznie usuwać (cache odbuduje się sam).

CREATE TABLE content_translations (
    source_hash  char(64)     NOT NULL,
    target_lang  varchar(5)   NOT NULL,
    translated   text         NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT content_translations_pk PRIMARY KEY (source_hash, target_lang)
);
