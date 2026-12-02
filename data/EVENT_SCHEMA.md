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
| `category` | enum | tak | `muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura, inne` |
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
| `timeKnown` | bool | tak | `false` = źródło podaje tylko datę; `start` ma wtedy godzinę `00:00`, a planner/UI **nie może** traktować jej jako godziny rozpoczęcia |
| `seriesId` | string \| null | nie | Wspólne id dla wystąpień cyklicznego wydarzenia (np. „środy 15:30”) – każde wystąpienie to osobny `Event` |
| `raw.dateText` / `raw.timeText` | string \| null | nie | Oryginalny tekst daty i godziny ze źródła (do debugowania i pokazania „źródło mówi: …”) |
| `sourceCategory` | string \| null | nie | Oryginalna kategoria ze źródła (przed mapowaniem na `category`) |
| `organizer` | string \| null | nie | Placówka/oddział, np. „Stacja Orunia” |
| `imageUrl` | string \| null | nie | Obrazek ze źródła (UI) |
| `isOnline` | bool \| null | nie | Wydarzenie online – planner pomija dojazd |
| `audience.groups` | string[] | tak (może być `[]`) | Znormalizowane grupy: `dzieci, mlodziez, dorosli, seniorzy, rodziny, gluchi` |
| `accessibility.signLanguage` | bool \| null | nie | Tłumaczenie na PJM / wydarzenie dla osób g/Głuchych |
| `accessibility.raw` | string \| null | nie | Oryginalny tekst o dostępności ze źródła |
| `bookingUrl` | string \| null | nie | Link do zapisów / biletów podany przez źródło (formularz, bilety24). `null`, gdy brak albo gdy strona podaje kilka różnych linków |
| `openingHours` | object \| null | nie | **v4.** Godziny otwarcia wystawy podane przez źródło: `{"from": "10:00", "to": "17:00", "days": ["tue", …] \| null, "text": "<oryginał>"}`. Tylko przy `timeKnown: false` (wystawa trwająca wiele dni). `days: null` = strona nie mówi, w które dni. `null` = źródło nie podaje godzin otwarcia |

## Zmiany v2 (po analizie GAK)
Wszystkie nowe pola są **opcjonalne i addytywne** – istniejący mock dalej jest poprawny.
- Wydarzenia cykliczne / wielomiesięczne (GAK: „28 styczeń – 31 grudzień”, „środy 15:30”) → rozwijamy w osobne wystąpienia z tym samym `seriesId`, tylko gdy reguła jest jednoznaczna. Gdy nie jest – jedno `Event` z `timeKnown: false` i oryginalnym tekstem w `raw`.
- Dodane `category` w enumie: `taniec`, `literatura`, `kino` mapujemy na `film`, `online` to flaga `isOnline`, nie kategoria.

## Zmiany v3 (scraper GAK)
Addytywne, opcjonalne – backend ignoruje nieznane pola, mock dalej poprawny.
- **Nowe pole `bookingUrl`** – GAK przy większości wydarzeń „bezpłatny, zapisy” / „bilety” podaje w opisie link do formularza lub bilety24. Bez niego agent może tylko powiedzieć „trzeba się zapisać”, a nie „zapisz się tutaj”. Wypełniane tylko, gdy strona podaje dokładnie jeden taki link.
- **Wydarzenia wielodniowe bez jednoznacznej godziny** (wystawy, cykle „04 marzec – 16 grudzień” z samą godziną bez dni tygodnia): jedno `Event` z `timeKnown: false`, `start` = pierwszy dzień `00:00`, `end` = ostatni dzień `23:59`. Dzięki temu `GET /api/events?from&to` (filtr „trwa w oknie”) pokazuje wystawę każdego dnia. `id` takiego wydarzenia nie ma sufiksu daty (`gak-33421`), pojedyncze wystąpienia mają (`gak-29563-2026-12-02`, przy kilku godzinach jednego dnia także `-1730`).
- **Godziny z harmonogramu w opisie**: gdy pola strony nie dają godziny, a opis podaje konkretne terminy („Kiedy: 1 grudnia 2026, godz. 12:00–14:00”), wystąpienia mają `timeKnown: true` i godziny z opisu; `raw.timeText` dalej zawiera oryginalne pole „godzina” ze strony (może się różnić – źródło bywa niespójne).
- **Wernisaż** (`godzina: „wernisaż 18:00”` przy zakresie dat) → dodatkowe `Event` w dniu otwarcia z tytułem „… – wernisaż”, wspólne `seriesId` z wystawą.
- `languages: []` = źródło nie podaje języka (GAK nigdzie go nie podaje). Nie wpisujemy domyślnie `pl`.

## Zmiany v4 (godziny – scrapery GAK, Trojmiasto.pl, WBP)
Addytywne, opcjonalne – backend ignoruje nieznane pola, mock dalej poprawny. Szczegóły i audyt: `docs/DATA_QUALITY.md`
(„Godziny”).
- **Nowe pole `openingHours`** (`{from, to, days, text}`) – godziny otwarcia wystawy ze strony („godz. 10:00 - 17:00”
  przy wystawie „9 stycznia 2025 - 31 grudnia 2026”, „Wystawa czynna: …, od poniedziałku do piątku, godz. 12:00–20:00”).
  To **nie** jest godzina startu: wydarzenie zostaje z `timeKnown: false`, `start`/`end` = cały okres wystawy.
  `days` – kody `mon, tue, wed, thu, fri, sat, sun` tylko z jawnej frazy („od poniedziałku do piątku”, „z wyłączeniem
  poniedziałków”, „codziennie”); inaczej `null`. `text` – oryginalny fragment strony (nagłówek albo zdanie z opisu).
  Różne godziny w różne dni → `null` (jeden przedział nie oddałby źródła).
- **Zakres dat → wystąpienia** także wtedy, gdy regułę podaje opis („codziennie o 19:00”, „W każdą środę i piątek
  o godzinie 12:00”, „wtorek-piątek, godz. 17.30; sobota-niedziela, godz. 14.30”), jawna lista terminów („07.12 20:00”,
  „5 i 6 grudnia w godzinach 12:00-20:00”), program dzień po dniu („4 grudnia (piątek) 16:15 – …”) albo termin
  z repertuaru teatru (Trojmiasto.pl, strona spektaklu, seria ≤ 14 dni). Id i `seriesId` jak w v3.
- **`end` z treści strony**: przedział „17:00-19:00” w opisie zaczynający się o godzinie wydarzenia albo jedyny dokładny
  „Czas trwania: 90 min” / „2 godziny”. Impreza przez północ („19:00 - 02:00”) → `end` następnego dnia.

## Scenariusze pokryte przez mock (dzień: wt 2026-12-01, sobota: 2026-12-05)
- **Zaspa, 12–20, 50 zł, muzyka + ruch** → mock-001, 002/010, 003
- **Pani Krystyna (Orunia, popołudnie)** → mock-004 (plener), 005 (pod dachem – Plan B)
- **Kuba (Wrzeszcz, od 18, 0 zł)** → mock-006, 007
- **Rodzina Nowaków (Morena, sobota, deszcz)** → mock-014, 015 (pod dachem), 016 (plener)
- **Olena (Przymorze, ten tydzień, PL/EN/UK)** → mock-011, 012, 013
- **Brak danych** → mock-008 (cena, dostępność = `null`)
