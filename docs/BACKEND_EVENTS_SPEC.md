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

**Nagłówek:** `X-Import-Token: <IMPORT_TOKEN z .env>` – brak/zły → `401`.

**Body:**
```json
{
  "source": "gak",
  "fetchedAt": "2026-12-01T12:00:00+01:00",
  "range": { "from": "2026-12-01", "to": "2026-12-31" },
  "events": [ { ...Event wg EVENT_SCHEMA.md... } ]
}
```

**Odpowiedź `200`:**
```json
{ "inserted": 30, "updated": 12, "removed": 3, "rejected": [ { "id": "gak-123", "reason": "start: required" } ] }
```

**Logika (w jednej transakcji):**
1. Każdy event waliduj osobno. Błędny → do `rejected`, **reszta importu idzie dalej** (nie zwracaj 400 za jeden zły rekord). `400` tylko gdy samo body jest niepoprawne (brak `source`/`range`/`events`).
2. Poprawne → **upsert po `id`** (`INSERT ... ON CONFLICT (id) DO UPDATE` albo `saveAll` po `findAllById`). Ponowny import tej samej paczki nie może tworzyć duplikatów.
3. **Usuń nieaktualne:** `DELETE FROM events WHERE source_key = :source AND start_at::date BETWEEN :from AND :to AND id NOT IN (:idsZPaczki)`. Wydarzenie, które zniknęło ze strony źródła, znika z naszej bazy. Usuwamy tylko w obrębie źródła i zakresu z paczki – import GAK nie może skasować wydarzeń z Trójmiasto.pl.
4. Zwróć liczniki.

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
- `GET /api/events/sources` – `[{ "source": "gak", "count": 42, "lastFetchedAt": "...", "lastImportedAt": "..." }]` – do debugowania i do slajdu „skąd mamy dane”.

## 4. Czas i strefa
- W bazie `TIMESTAMPTZ`, w Javie `OffsetDateTime`.
- Na wyjściu zawsze strefa `Europe/Warsaw` z offsetem (`2026-12-01T19:00:00+01:00`), nie UTC z `Z` – frontend i agent wyświetlają to ludziom.
- Dla `timeKnown: false` zwracaj `start` bez zmian (godzina `00:00`) – to frontend/planner decyduje, żeby jej nie pokazywać jako godziny.

## 5. Dane na demo (zabezpieczenie)
- Przy starcie aplikacji, **jeśli tabela `events` jest pusta**, zaimportuj wszystkie pliki `data/events_*.json` tą samą logiką co endpoint importu (wspólny serwis). Każdy taki plik ma **ten sam kształt co body importu** (`{ source, fetchedAt, range, events }`), więc wystarczy go zdeserializować do tego samego DTO. (Wyjątek: `mock_events.json` to goła lista eventów – na profilu `dev` opakuj ją jako `source: "mock"`.) Dzięki temu demo działa bez internetu i bez uruchamiania scraperów.
- Na profilu `dev` można zamiast tego załadować `data/mock_events.json` (id `mock-*`). **Mock nigdy na demo** – jury sprawdza linki.

## 6. Konfiguracja (`.env` / `.env.example`)
```
DB_URL=jdbc:postgresql://localhost:5432/smartapp
DB_USER=
DB_PASSWORD=
IMPORT_TOKEN=
```

## 7. Kolejność pracy (co najpierw)
1. Tabela + encja + `GET /api/events` z filtrami `from/to` – **na danych z `mock_events.json` ładowanych przy starcie**. To od razu odblokowuje Anię i Neona.
2. `POST /api/admin/events/import` z upsertem i usuwaniem nieaktualnych – odblokowuje scrapery.
3. Reszta filtrów (`maxPrice`, `lat/lng/radiusKm`, `indoor`, `audience`, `lang`).
4. `GET /api/events/sources`, testy importu (upsert, usuwanie, `rejected`, zachowanie `null`).

## 8. Testy, które naprawdę warto mieć
- import tej samej paczki 2× → `inserted` = 0 za drugim razem, brak duplikatów;
- event zniknął z paczki → `removed` = 1; event z innego źródła nietknięty;
- jeden błędny event → trafia do `rejected`, reszta zapisana;
- event z `price: { isFree: null, min: null }` po zapisie i odczycie dalej ma `null` (nie `false`/`0`);
- `GET /api/events` zwraca JSON, który przechodzi porównanie z `mock_events.json` (round-trip).
