# Model `Event`

Wspólny format wydarzenia dla adapterów źródeł, backendu, frontendu i agenta.
`mock_events.json` to **dane testowe** (id `mock-*`, linki `example.com`) – nie mogą trafić do demo.

## Zasada nadrzędna
Jeśli źródło czegoś nie podaje → `null`. Nigdy nie zgadujemy ani nie uzupełniamy (regulamin: 0 pkt za zmyślone dane).
Frontend dla `null` pokazuje „brak danych”.

| Pole | Typ | Wymagane | Opis |
|---|---|---|---|
| `id` | string | tak | `<źródło>-<id w źródle>`, np. `gak-1234` |
| `title` | string | tak | Nazwa wydarzenia |
| `description` | string \| null | nie | Krótki opis ze źródła |
| `category` | enum | tak | `muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, inne` |
| `tags` | string[] | tak (może być `[]`) | Wolne tagi, np. `dzieci`, `senior`, `obcokrajowcy`, `plener` |
| `start` | ISO 8601 z offsetem | tak | `2026-12-01T19:00:00+01:00` |
| `end` | ISO 8601 \| null | nie | `null` = nieznany koniec (planner przyjmuje domyślny czas trwania) |
| `venue.name` | string | tak | Nazwa miejsca |
| `venue.address` | string \| null | nie | Adres ze źródła |
| `venue.district` | string \| null | nie | Dzielnica Gdańska |
| `venue.lat` / `venue.lng` | number \| null | nie | Z geokodowania (Nominatim); `null` = nie pokazujemy na mapie |
| `price.min` / `price.max` | number \| null | nie | W PLN |
| `price.currency` | string | tak | `PLN` |
| `price.isFree` | bool \| null | nie | `null` = źródło nie podaje |
| `price.raw` | string \| null | nie | Oryginalny tekst ceny ze źródła |
| `indoor` | bool \| null | nie | Pod dachem – do Planu B (deszcz) |
| `audience.ageMin` | int \| null | nie | Minimalny wiek |
| `audience.familyFriendly` | bool \| null | nie | |
| `audience.seniorFriendly` | bool \| null | nie | |
| `languages` | string[] | tak | Kody ISO 639-1: `pl`, `en`, `uk` |
| `accessibility.*` | bool \| null | nie | `wheelchair, elevator, accessibleToilet, inductionLoop, stepFree` |
| `registrationRequired` | bool \| null | nie | Czy trzeba się zapisać |
| `source.name` / `source.url` | string | tak | Instytucja i strona źródła |
| `url` | string | tak | **Link do konkretnego wydarzenia** (jury to sprawdza) |
| `fetchedAt` | ISO 8601 | tak | Kiedy pobraliśmy dane |

## Scenariusze pokryte przez mock (dzień: wt 2026-12-01, sobota: 2026-12-05)
- **Zaspa, 12–20, 50 zł, muzyka + ruch** → mock-001, 002/010, 003
- **Pani Krystyna (Orunia, popołudnie)** → mock-004 (plener), 005 (pod dachem – Plan B)
- **Kuba (Wrzeszcz, od 18, 0 zł)** → mock-006, 007
- **Rodzina Nowaków (Morena, sobota, deszcz)** → mock-014, 015 (pod dachem), 016 (plener)
- **Olena (Przymorze, ten tydzień, PL/EN/UK)** → mock-011, 012, 013
- **Brak danych** → mock-008 (cena, dostępność = `null`)
