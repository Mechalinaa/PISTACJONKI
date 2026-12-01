# Backend – moduł wydarzeń (spec dla Michaliny)

Źródło prawdy o formacie: [`data/EVENT_SCHEMA.md`](../data/EVENT_SCHEMA.md). Przykładowe dane: [`data/mock_events.json`](../data/mock_events.json).

## Podział odpowiedzialności
```
scrapery (Python, Wiktor) ──> data/events_<źródło>.json ──(--push)──> POST /api/admin/events/import ──> Postgres
                                                                                                     │
                                   frontend (Ania) / agent (Neon) / planner (Wiktor) <── GET /api/events
```
- **Scrapery** pobierają, parsują, normalizują do `Event` i wysyłają paczkę. **Nie dotykają bazy.**
- **Backend** jest jedynym właścicielem bazy: walidacja, zapis (upsert), usuwanie nieaktualnych, udostępnianie przez API.
- **Format JSON `Event` jest ten sam na wejściu (import) i na wyjściu (GET).** Frontend i agent dostają dokładnie to, co opisuje `EVENT_SCHEMA.md` – nikt nie musi znać struktury tabel.

## 1. Baza danych

Jedna tabela `events`. Pola, po których filtrujemy → zwykłe kolumny. Zagnieżdżone obiekty, po których nie filtrujemy w SQL → `JSONB` (oszczędza kilka tabel i encji).

```sql
-- V1__create_events.sql
CREATE TABLE events (
    id                     VARCHAR(200) PRIMARY KEY,      -- np. gak-29563-2026-12-03
    source_key             VARCHAR(50)  NOT NULL,         -- 'gak', 'trojmiasto', ... (z paczki importu)
    title                  TEXT         NOT NULL,
    description            TEXT,
    category               VARCHAR(30)  NOT NULL,
    source_category        VARCHAR(100),
    tags                   TEXT[]       NOT NULL DEFAULT '{}',
    start_at               TIMESTAMPTZ  NOT NULL,
    end_at                 TIMESTAMPTZ,
    time_known             BOOLEAN      NOT NULL DEFAULT TRUE,
    series_id              VARCHAR(200),
    -- venue
    venue_name             TEXT         NOT NULL,
    venue_address          TEXT,
    venue_district         VARCHAR(100),
    lat                    DOUBLE PRECISION,
    lng                    DOUBLE PRECISION,
    -- price
    price_min              NUMERIC(8,2),
    price_max              NUMERIC(8,2),
    price_currency         VARCHAR(3)   NOT NULL DEFAULT 'PLN',
    is_free                BOOLEAN,
    price_raw              TEXT,
    -- reszta
    indoor                 BOOLEAN,
    is_online              BOOLEAN,
    languages              TEXT[]       NOT NULL DEFAULT '{}',
    registration_required  BOOLEAN,
    organizer              TEXT,
    image_url              TEXT,
    audience               JSONB        NOT NULL DEFAULT '{}'::jsonb,  -- {ageMin, familyFriendly, seniorFriendly, groups[]}
    accessibility          JSONB        NOT NULL DEFAULT '{}'::jsonb,  -- {wheelchair, elevator, ..., raw}
    raw                    JSONB        NOT NULL DEFAULT '{}'::jsonb,  -- {dateText, timeText}
    source_name            TEXT         NOT NULL,
    source_url             TEXT         NOT NULL,
    url                    TEXT         NOT NULL,
    fetched_at             TIMESTAMPTZ  NOT NULL,
    imported_at            TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_events_start    ON events (start_at);
CREATE INDEX idx_events_source   ON events (source_key, start_at);
CREATE INDEX idx_events_category ON events (category);
```

Encja JPA – JSONB w Hibernate 6 (Spring Boot 3) bez dodatkowych bibliotek:
```java
@JdbcTypeCode(SqlTypes.JSON)
@Column(columnDefinition = "jsonb")
private AccessibilityDto accessibility;

@JdbcTypeCode(SqlTypes.ARRAY)
@Column(columnDefinition = "text[]")
private List<String> tags;
```

**Ważne – `null` ma znaczenie.** `null` = „źródło nie podaje” (UI pokazuje „brak danych”). Nie zamieniaj `null` na `false` / `0` / `""` ani przy zapisie, ani przy odczycie. Dotyczy to szczególnie `is_free`, `price_min`, `indoor`, wszystkich pól w `accessibility`. Dla `Boolean` w Javie używaj typu obiektowego, nie `boolean`.

## 2. Import – `POST /api/admin/events/import`

> Stan: **zrobione** (`events/admin/EventImportController`, `events/EventImportService`, łańcuch bezpieczeństwa `common/config/AdminSecurityConfig`). Testy: `EventImportApiIntegrationTest`.

**Nagłówek:** `X-Import-Token: <IMPORT_TOKEN z backend/.env>` – ten sam sekret co `IMPORT_TOKEN` scraperów. Porównanie w czasie stałym (`MessageDigest.isEqual` na skrótach SHA-256), token nigdy nie trafia do logów. `/api/admin/**` obsługuje osobny `SecurityFilterChain` (`@Order` przed głównym), JWT użytkowników nic tu nie otwiera.

**Body** (dokładnie kształt pliku `data/events_<źródło>.json`; nieznane pola, np. `meta`, są ignorowane):
```json
{
  "source": "gak",
  "fetchedAt": "2026-12-01T12:00:00+01:00",
  "range": { "from": "2026-12-01", "to": "2026-12-31" },
  "events": [ { ...Event wg EVENT_SCHEMA.md... } ]
}
```
- `source` – małe litery i cyfry (`[a-z0-9]{1,50}`), to prefiks id wydarzeń,
- `fetchedAt` – ISO 8601 z offsetem, wymagane,
- `range.from` / `range.to` – daty lokalne `Europe/Warsaw` (`RRRR-MM-DD`), `to` **włącznie**, `from <= to`,
- `events` – tablica (może być pusta, patrz 409).

**Query:** `?allowEmpty=true` – zgoda na to, żeby paczka bez poprawnych wydarzeń wyczyściła zakres (domyślnie `false`).

**Odpowiedź `200`:**
```json
{
  "source": "gak", "inserted": 30, "updated": 12, "removed": 3,
  "rejected": [ { "index": 7, "id": "gak-123", "errors": ["start: must not be null"], "reason": "start: must not be null" } ]
}
```
`index` = pozycja w `events`, `errors` = lista błędów, `reason` = te same błędy złączone `"; "` (czyta je CLI scrapera: `odrzucony: <id>: <reason>`).

**Kody błędów** (zawsze `application/problem+json` z polem `code`):
| Status | `code` | Kiedy |
|---|---|---|
| `503` | `IMPORT_DISABLED` | `IMPORT_TOKEN` w backendzie pusty – import wyłączony (stan domyślny) |
| `401` | `INVALID_IMPORT_TOKEN` | brak / zły `X-Import-Token` |
| `403` | `FORBIDDEN` | dobry token, ale inna ścieżka/metoda pod `/api/admin/**` |
| `413` | `IMPORT_TOO_LARGE` | body > `app.import.max-body-size` (domyślnie 5 MB; tydzień GAK ≈ 80 KB). Sprawdzane po `Content-Length` i przy czytaniu strumienia (chunked) |
| `400` | `INVALID_IMPORT_BODY` | body nie jest JSON-em albo brak/zły `source`, `fetchedAt`, `range`, `events` – pole `errors` z listą |
| `409` | `EMPTY_IMPORT` | 0 poprawnych wydarzeń, a import usunąłby coś z bazy (pole `wouldRemove`, `rejected`); ponów z `?allowEmpty=true`, jeśli to zamierzone |

Kolejność sprawdzeń: 503 → 401 → 413 → 400 → walidacja wydarzeń → 409. Bez dobrego tokenu nic więcej nie zdradzamy.

**Logika (w jednej transakcji):**
1. Każdy event waliduj osobno (`EventIngestService` – ta sama walidacja co seed). Błędny → do `rejected`, **reszta importu idzie dalej**. Dodatkowo `id` musi zaczynać się od `"{source}-"` – paczka GAK nie zapisze ani nie nadpisze wydarzeń innego źródła. Duplikat `id` w paczce → `rejected`.
2. Poprawne → **upsert po `id`** (`saveAll`; przed zapisem liczymy, które id już były → `inserted` / `updated`). Ponowny import tej samej paczki daje `inserted: 0, updated: n`.
3. **Usuń nieaktualne:** wydarzenia z tym samym `source_key`, które **zaczynają się** w zakresie (`start_at >= from 00:00` i `< (to + 1 dzień) 00:00` czasu `Europe/Warsaw`), a nie ma ich w paczce. Wydarzenie odrzucone przez walidację też „jest w paczce” – jego poprzedniej wersji nie kasujemy (źródło nadal je ma, tylko tym razem coś się nie sparsowało). Usuwamy tylko w obrębie źródła i zakresu.
4. **Zabezpieczenie:** 0 poprawnych wydarzeń, a krok 3 usunąłby ≥ 1 wydarzenie → `409 EMPTY_IMPORT`, nic nie jest zmieniane. Chroni przed wyczyszczeniem bazy przez zepsuty scraper. `?allowEmpty=true` wyłącza ochronę.
5. Wpis do dziennika `event_imports` (migracja V5: źródło, `API`/`SEED`, zakres, liczby, czas) i podsumowanie w logu – bez treści wydarzeń i bez tokenu.
6. Na profilu `demo` wydarzenia `mock-*` są zawsze odrzucane (patrz §5).

Uwaga o wydarzeniach wielodniowych: scraper wysyła też wydarzenia, które zaczęły się **przed** `from`, ale trwają w zakresie. Są zapisywane (upsert), ale usuwanie ich nie obejmuje (warunek „zaczyna się w zakresie”). Jeśli takie wydarzenie zniknie ze źródła, zostanie w bazie do końca. Scraper (`scrapers/README.md`) proponuje warunek „trwa w zakresie” – do decyzji.

**Walidacja (Bean Validation na DTO):**
| Pole | Reguła |
|---|---|
| `id`, `title`, `category`, `start`, `venue.name`, `source.name`, `source.url`, `url`, `fetchedAt` | wymagane |
| `category` | jedna z: `muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura, inne` |
| `start`, `end`, `fetchedAt` | ISO 8601 **z offsetem** (`OffsetDateTime`) |
| `end` | jeśli jest – `>= start` |
| `url`, `source.url` | absolutny `http(s)://` |
| `lat` / `lng` | oba albo żaden; zakres sensowny dla Gdańska (ok. 54.2–54.5 / 18.4–18.8) – inaczej odrzuć współrzędne (ustaw `null`), nie cały event |
| `price.min` / `price.max` | `>= 0`, `min <= max` |
| `languages` | kody ISO 639-1 |
| pola nieznane w JSON | ignoruj (`spring.jackson.deserialization.fail-on-unknown-properties=false`) – scraper może dodać pole opcjonalne wcześniej niż backend |

## 3. Odczyt – `GET /api/events`

Zwraca listę `Event` **w formacie identycznym jak `EVENT_SCHEMA.md`** (te same nazwy pól, zagnieżdżenia, `null`-e). Używają go frontend, agent ElevenLabs (jako narzędzie) i planner.

| Parametr | Przykład | Znaczenie |
|---|---|---|
| `from`, `to` | `2026-12-01T12:00:00+01:00` | wydarzenia, które **trwają** w tym oknie (`start < to AND coalesce(end, start) > from`). Domyślnie: dziś |
| `category` | `muzyka,sport` | lista po przecinku |
| `maxPrice` | `50` | `price_min <= maxPrice` lub `is_free = true` |
| `free` | `true` | tylko `is_free = true` |
| `includeUnknownPrice` | `true` (domyślnie) | czy pokazywać eventy z `price_min IS NULL` |
| `lat`, `lng`, `radiusKm` | `54.396,18.607,5` | odległość w linii prostej (haversine); eventy bez współrzędnych pomijane, gdy podano promień. Dodaj do odpowiedzi pole `distanceKm` |
| `indoor` | `true` | plan B na deszcz |
| `audience` | `seniorzy` | wartość z `audience.groups` (zapytanie po JSONB: `audience->'groups' ? 'seniorzy'`) |
| `lang` | `uk` | `languages @> ARRAY['uk']` |
| `timeKnown` | `true` | tylko eventy ze znaną godziną (planner tego potrzebuje) |
| `limit` | `50` | domyślnie 100 |

Sortowanie: `start_at ASC`, a przy podanym `lat/lng` opcjonalnie `sort=distance`.

Przy kilkuset rekordach filtr odległości możesz spokojnie liczyć w Javie po pobraniu z SQL – nie potrzeba PostGIS.

Dodatkowo:
- `GET /api/events/{id}` – jeden event, `404` gdy brak.
- `GET /api/events/sources` (publiczny, **zrobione**) – do debugowania i do slajdu „skąd mamy dane”:
  ```json
  [{ "source": "gak", "name": "Gdański Archipelag Kultury", "count": 28, "upcomingCount": 25,
     "lastFetchedAt": "2026-12-01T13:38:57+01:00", "lastImportedAt": "2026-12-01T17:36:43.301821+01:00" }]
  ```
  - `name` – `source.name` wydarzeń (`null`, gdy źródło nie ma już wydarzeń, ale był z niego import),
  - `count` – wszystkie wydarzenia źródła; `upcomingCount` – te, które jeszcze się nie skończyły (`coalesce(end, start) >= teraz`, więc trwająca wystawa się liczy),
  - `lastFetchedAt` – najpóźniejsze `fetchedAt` wydarzeń (kiedy scraper pobrał dane),
  - `lastImportedAt` – ostatni import/seed z dziennika `event_imports`; dla danych bez dziennika (goła tablica, mock na dev) – ostatnia zmiana wydarzenia w bazie,
  - daty w `Europe/Warsaw` z offsetem, lista posortowana po `source`.

## 4. Czas i strefa
- W bazie `TIMESTAMPTZ`, w Javie `OffsetDateTime`.
- Na wyjściu zawsze strefa `Europe/Warsaw` z offsetem (`2026-12-01T19:00:00+01:00`), nie UTC z `Z` – frontend i agent wyświetlają to ludziom.
- Dla `timeKnown: false` zwracaj `start` bez zmian (godzina `00:00`) – to frontend/planner decyduje, żeby jej nie pokazywać jako godziny.

## 5. Dane na demo (zabezpieczenie)

> Stan: **zrobione** (`EventSeeder`, `application-demo.properties`). Testy: `EventSeederDemoProfileTest`.

- Przy starcie aplikacji, **jeśli tabela `events` jest pusta**, wczytujemy pliki z `app.seed.locations` = `${SEED_LOCATIONS:<domyślne dla profilu>}`:
  | Profil | Domyślnie | Uwagi |
  |---|---|---|
  | `dev` (domyślny) | `file:../data/mock_events.json` | dane testowe `mock-*` |
  | `demo` | `file:../data/events_*.json` | pliki scraperów; w kontenerze `SEED_LOCATIONS=file:/data/events_*.json` |
  Ścieżki względne liczone od katalogu roboczego = `backend/`. `SEED_LOCATIONS` to lista po przecinku (wzorce `*` dozwolone).
- Seeder przyjmuje dwa formaty:
  - **paczka** `{ source, fetchedAt, range, events }` (pliki scraperów) → ta sama ścieżka co import (`EventImportService`), łącznie ze sprawdzaniem prefiksu id; bez usuwania nieaktualnych (tabela jest pusta) i bez 409; wpis `SEED` w `event_imports`;
  - **goła tablica** (`mock_events.json`) → `EventIngestService.ingest`, bez sprawdzania prefiksu.
  Zepsuty plik (zły JSON, zły kształt) jest pomijany z błędem w logu – pozostałe pliki i tak się wczytają.
- **Mock nigdy na demo** – jury sprawdza linki. Zabezpieczenie jest w kodzie, nie tylko w konfiguracji: na profilu `demo` `EventIngestService` odrzuca każde wydarzenie z id `mock-*` (z ostrzeżeniem w logu) – w seedzie z dowolnego pliku i w imporcie przez API.
- Dzięki temu demo działa bez internetu i bez uruchamiania scraperów: wystarczą aktualne pliki `data/events_*.json` w repo.

### Uruchomienie na profilu demo i zasilenie ze scrapera
```bash
# 1. baza (z katalogu backend/)
docker compose up -d
# 2. backend/.env: IMPORT_TOKEN=<openssl rand -base64 32>; ten sam IMPORT_TOKEN i BACKEND_URL=http://localhost:8080 w .env w katalogu repo (scrapery)
# 3. backend na profilu demo (przy pustej tabeli wczyta ../data/events_*.json)
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
#    albo: SPRING_PROFILES_ACTIVE=demo java -jar target/backend-0.0.1-SNAPSHOT.jar   (z katalogu backend/)
# 4. świeże dane ze scrapera (z katalogu repo)
python -m scrapers.gak --from 2026-12-01 --to 2026-12-08 --push --dry-run   # podgląd
python -m scrapers.gak --from 2026-12-01 --to 2026-12-08 --push
python -m scrapers.gak --push-file data/events_gak.json                     # wysłanie zapisanego pliku
# 5. kontrola
curl -s localhost:8080/api/events/sources
```
Uwaga: seed działa tylko przy **pustej** tabeli. Baza, na której wcześniej działał profil `dev`, ma wydarzenia `mock-*` – na demo trzeba użyć czystej bazy (np. `docker compose down -v`, co kasuje wszystkie dane lokalnej bazy, albo osobnej bazy `POSTGRES_DB`).

## 6. Konfiguracja (`.env` / `.env.example`)
Pełna lista w `backend/.env.example`. Dla importu i seedu:
```
IMPORT_TOKEN=          # sekret X-Import-Token (ten sam co w .env scraperów); pusty = import wyłączony (503)
# SEED_LOCATIONS=      # nieustawione = domyślne pliki profilu (§5); pusta wartość = żadnych plików
```
W `application.properties`: `app.import.token=${IMPORT_TOKEN:}`, `app.import.max-body-size=5MB`.

## 7. Kolejność pracy (co najpierw)
1. Tabela + encja + `GET /api/events` z filtrami `from/to` – **na danych z `mock_events.json` ładowanych przy starcie**. To od razu odblokowuje Anię i Neona.
2. ✅ `POST /api/admin/events/import` z upsertem i usuwaniem nieaktualnych – odblokowuje scrapery.
3. Reszta filtrów (`maxPrice`, `lat/lng/radiusKm`, `indoor`, `audience`, `lang`).
4. ✅ `GET /api/events/sources`, testy importu (upsert, usuwanie, `rejected`, zachowanie `null`).

## 8. Testy, które naprawdę warto mieć
- import tej samej paczki 2× → `inserted` = 0 za drugim razem, brak duplikatów;
- event zniknął z paczki → `removed` = 1; event z innego źródła nietknięty;
- jeden błędny event → trafia do `rejected`, reszta zapisana;
- event z `price: { isFree: null, min: null }` po zapisie i odczycie dalej ma `null` (nie `false`/`0`);
- `GET /api/events` zwraca JSON, który przechodzi porównanie z `mock_events.json` (round-trip).
