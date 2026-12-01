-- Oznaczanie duplikatów: to samo wydarzenie opublikowane kilka razy (np. GAK na swojej stronie
-- i trojmiasto.pl, albo trojmiasto pod dwoma numerami impNNN).
--
-- Dlaczego oznaczamy, a nie usuwamy:
--  * import usuwa wydarzenia źródła, których nie ma w paczce - skasowany duplikat wróciłby
--    przy następnym imporcie tego źródła;
--  * gdy wydarzenie główne zniknie (np. GAK je usunie), duplikat z innego źródła ma się znów pokazać.
-- Dlatego po każdym imporcie przeliczamy oznaczenia od nowa (EventDeduplicator), a wyszukiwanie
-- pomija wiersze z duplicate_of IS NOT NULL. GET /api/events/{id} dalej zwraca też duplikaty.
--
-- Bez klucza obcego: wydarzenie główne może zostać usunięte w tej samej transakcji importu,
-- zanim oznaczenia zostaną przeliczone.

ALTER TABLE events
    ADD COLUMN duplicate_of varchar(200);  -- id wydarzenia głównego; NULL = wydarzenie główne / unikalne

-- Wyszukiwanie filtruje po "duplicate_of IS NULL", a prawie wszystkie wiersze ją spełniają -
-- zwykły indeks nic by nie dał. Indeks częściowy przyda się do pytania "co jest duplikatem czego".
CREATE INDEX idx_events_duplicate_of ON events (duplicate_of) WHERE duplicate_of IS NOT NULL;
