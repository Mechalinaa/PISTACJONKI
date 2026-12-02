# Agent głosowy ElevenLabs – konfiguracja bez czytania kodu

Dla: Neon (agent w panelu ElevenLabs), Ania (frontend). Backend: pakiety `agent/`, `districts/`, `ai/elevenlabs/`.

Zasada regulaminu, na której opiera się cały projekt agenta: **agent nie wymyśla wydarzeń, cen ani godzin**. Wszystko, co mówi o wydarzeniach, pochodzi z narzędzi poniżej. Narzędzia zwracają gotowe zdania („bezpłatne”, „godzina: brak danych”), więc model nie musi niczego przeliczać ani interpretować.

## Spis treści
1. [Uruchomienie backendu i sprawdzenie](#1-uruchomienie-backendu-i-sprawdzenie)
2. [Narzędzia (server tools / webhooki)](#2-narzędzia-server-tools--webhooki)
3. [Prompt systemowy](#3-prompt-systemowy)
4. [Pierwsza wiadomość agenta](#4-pierwsza-wiadomość-agenta)
5. [Scenariusze testowe – 4 persony](#5-scenariusze-testowe--4-persony)
6. [Signed URL z frontendu + client tools `showEventsOnMap`, `showPlanOnMap`](#6-signed-url-z-frontendu--client-tools-showeventsonmap-showplanonmap)
7. [Dostęp: co jest publiczne, co wymaga tokenu](#7-dostęp-co-jest-publiczne-co-wymaga-tokenu)
8. [Plan dnia – `POST /api/plans`](#8-plan-dnia--post-apiplans)
9. [Znane ograniczenia](#9-znane-ograniczenia)
10. [Język odpowiedzi `replyLang` – dla Neon: co zmienić w panelu](#10-język-odpowiedzi-replylang--dla-neon-co-zmienić-w-panelu)

---

## 1. Uruchomienie backendu i sprawdzenie

ElevenLabs woła narzędzia **ze swoich serwerów**, więc backend musi mieć publiczny adres HTTPS. Szczegóły: [`docs/DEPLOY.md`](DEPLOY.md).

```bash
# a) lokalnie z danymi testowymi (profil dev, mock_events.json) – wymaga Postgresa z backend/compose.yaml
cd backend && docker compose up -d && ./mvnw spring-boot:run
# b) albo całe demo w kontenerach (profil demo, dane z ./data)
docker compose -f compose.demo.yaml --env-file backend/.env up -d --build

# publiczny adres na czas developmentu (cloudflared albo ngrok)
scripts/tunnel.sh        # wypisze np. https://abc-def.trycloudflare.com
```

Sprawdzenie (podstaw swój adres pod `BACKEND_URL`):
```bash
BACKEND_URL=https://abc-def.trycloudflare.com
curl "$BACKEND_URL/actuator/health"                                        # {"status":"UP"...}
curl "$BACKEND_URL/api/districts" | head -c 300                            # lista dzielnic
curl "$BACKEND_URL/api/agent/events/search?date=today&district=Zaspa"      # wyszukiwanie
curl "$BACKEND_URL/api/agent/events/search?district=Zaspie"                # didYouMean: ["Zaspa"]
curl "$BACKEND_URL/api/agent/events/mock-008"                              # szczegóły (dane dev)
curl -X POST "$BACKEND_URL/api/agent/plans" -H 'Content-Type: application/json' \
     -d '{"district":"Orunia","fromHour":"13","toHour":"19","needs":"laska"}'   # plan dnia (make_plan)
```

## 2. Narzędzia (server tools / webhooki)

Format sprawdzony w dokumentacji ElevenLabs Agents 1.12.2026 (strona *Server tools* i API *Create tool*). W panelu: **Agent → Tools → Add tool → Webhook**. W `search_events` i `get_event_details` parametry są typu *query* (oprócz `id` w ścieżce); `make_plan` ma parametry w **body** (JSON). W polu URL wpisz prawdziwy adres zamiast `{BACKEND_URL}`. `{id}` zostaje jako placeholder parametru ścieżki.

Wspólne ustawienia wszystkich narzędzi:
- **Method:** `GET` (`search_events`, `get_event_details`) albo `POST` (`make_plan` – tylko z powodu body; nic nie zapisuje), bez nagłówków i bez autoryzacji (endpointy są publiczne).
- **Response timeout:** 10 s (domyślnie 20 s; odpowiedź zwykle przychodzi w <300 ms).
- **Tool error handling:** `passthrough`. Przy złym parametrze backend zwraca `400` ze zdaniem typu „Nieznane kategorie: disco polo. Dozwolone: …”. Przy `passthrough` model widzi to zdanie i może sam poprawić wywołanie. W trybie `auto` błąd webhooka może zostać przed modelem ukryty.
- **CORS:** nie dotyczy. To wywołanie serwer–serwer, więc nie dodawaj `*` do `CORS_ALLOWED_ORIGINS`.
- **Język odpowiedzi:** każde narzędzie przyjmuje `replyLang` = `pl` (domyślnie) | `en` | `uk`. Zmienia WYŁĄCZNIE nasze teksty (zdania `spoken`, `when`, `price`, „brak danych”, dni tygodnia, pogoda, `note`, błędy 400). Tytuły, opisy i nazwy miejsc zostają w oryginale (zwykle po polsku). To **coś innego niż `lang`** (język samych wydarzeń) – szczegóły w [§10](#10-język-odpowiedzi-replylang--dla-neon-co-zmienić-w-panelu).

### 2.1 `search_events`

**Opis dla modelu** (pole *Description*, wklej bez zmian):
> Wyszukuje prawdziwe wydarzenia w Gdańsku z naszej bazy. Używaj ZAWSZE, zanim zaproponujesz jakiekolwiek wydarzenie. Nigdy nie proponuj niczego spoza wyników. Wywołaj, gdy znasz przynajmniej dzień (domyślnie dziś); dzielnicę, budżet i zainteresowania podawaj, jeśli rozmówca je powiedział. Odpowiedź zawiera gotowe teksty (when, price, place, accessibility) – czytaj je dosłownie. Jeśli count = 0, przeczytaj pole note i zaproponuj poluzowanie jednego warunku. Jeśli didYouMean nie jest pusty, zapytaj rozmówcę, którą dzielnicę miał na myśli, i wywołaj narzędzie ponownie.

**URL:** `{BACKEND_URL}/api/agent/events/search`

| Parametr | Typ | Opis dla modelu | Przykład |
|---|---|---|---|
| `date` | string | Dzień: `today`, `tomorrow`, nazwa dnia tygodnia (`sobota`) albo `RRRR-MM-DD`. Domyślnie dziś. Strefa: Polska. | `tomorrow` |
| `fromHour` | integer | Od której godziny (0–24). Dla dzisiaj domyślnie „teraz”. Można też `18:30`. | `12` |
| `toHour` | integer | Do której godziny (1–24). Domyślnie koniec dnia. | `20` |
| `district` | string | Dzielnica Gdańska albo przystanek/dworzec, skąd rusza rozmówca, tak jak ją nazwał (np. `Zaspa`, `Orunia`, `Morena`, `Starówka`, `dworzec`). Podawaj w mianowniku. | `Zaspa` |
| `lat` | number | Szerokość geograficzna punktu startu. Tylko gdy aplikacja ją przekazała, nigdy nie zgaduj. Razem z `lng`. | `54.39` |
| `lng` | number | Długość geograficzna punktu startu, razem z `lat`. | `18.60` |
| `radiusKm` | number | Promień w km od punktu startu (domyślnie 5, max 50). Działa tylko z `district` albo `lat`/`lng`. | `3` |
| `maxPrice` | number | Maksymalna cena biletu w zł. Wydarzenia z nieznaną ceną są wtedy pomijane. | `50` |
| `free` | boolean | `true` = tylko potwierdzone bezpłatne. | `true` |
| `categories` | string | Kategorie po przecinku: `muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura, inne`. Rozumie też np. `koncert`, `ruch`, `kino`, `spektakl`, `joga`. | `muzyka,sport` |
| `audience` | string | Grupa docelowa: `dzieci` (szuka też wydarzeń rodzinnych), `rodziny`, `mlodziez`, `dorosli`, `seniorzy`, `gluchi`. Stare `family`/`senior` nadal działają. Tylko potwierdzone w źródle. | `seniorzy` |
| `indoor` | boolean | `true` = pod dachem (plan B na deszcz). Tylko potwierdzone w źródle. | `true` |
| `lang` | string | Filtr: język WYDARZENIA, kody ISO po przecinku: `pl`, `en`, `uk`. Tylko gdy rozmówca chce wydarzeń w danym języku – większość wydarzeń w Gdańsku jest po polsku albo nie ma podanego języka. | `uk,en` |
| `limit` | integer | Ile wyników (domyślnie 5, max 10). Proponuj 2–3. | `5` |
| `replyLang` | string | Język, w którym rozmawiasz z rozmówcą: `pl`, `en` albo `uk`. Nasze teksty w odpowiedzi przyjdą w tym języku. Nie filtruje wydarzeń. | `uk` |

Żaden parametr nie jest wymagany. W panelu przy każdym parametrze zostaw *Value type: LLM prompt* i wklej opis z tabeli.

**Przykładowa odpowiedź** (prawdziwe dane GAK, wtorek 1.12, 12:00, `district=Zaspa`; skrócona do jednego wydarzenia):
```json
{
  "query": { "date": "2026-12-01", "day": "wtorek 1 grudnia", "from": "12:00", "to": "24:00",
             "start": "Zaspa", "radiusKm": 5.0, "categories": [], "maxPrice": null, "free": null,
             "indoor": null, "audience": null, "lang": [] },
  "count": 3,
  "totalFound": 3,
  "events": [
    {
      "id": "gak-32590-2026-12-01",
      "title": "Tuwim. Zróbmy razem bajkę | warsztaty familijne",
      "when": "wtorek 1 grudnia, 17:30",
      "timeKnown": true,
      "place": "GAK Plama, Zaspa Młyniec, ul. Pilotów 11",
      "district": "Zaspa Młyniec",
      "distanceKm": 0.8,
      "price": "bezpłatne",
      "category": "warsztaty",
      "indoor": "brak danych",
      "accessibility": "brak danych o dostępności",
      "registration": "wymagane zapisy",
      "booking": "https://forms.cloud.microsoft/pages/responsepage.aspx?id=…",
      "url": "https://gak.gda.pl/tuwim-zrobmy-razem-bajke-warsztaty-familijne/"
    }
  ],
  "didYouMean": [],
  "note": "Podawaj tylko to, co jest w polach. Jeśli godzina lub cena to „brak danych”, powiedz to wprost i odeślij do linku (url). Nie dopowiadaj szczegółów spoza odpowiedzi."
}
```

Znaczenie pól:
- `when`: gotowy tekst. Gdy źródło podaje tylko datę (`timeKnown: false`), pole wygląda tak: `"od 4 grudnia do 6 grudnia, godzina: brak danych"`. Jeśli jest oryginalny tekst ze strony, dochodzi do tego `"(źródło podaje: 18:00-20:00)"`. **Nigdy nie zawiera „00:00”.**
- `price`: `bezpłatne` / `30 zł` / `30–45 zł` / `do 45 zł` / `płatne, brak danych o cenie` / `brak danych o cenie`. Brak ceny nigdy nie jest pokazywany jako „0 zł”.
- `accessibility`: tylko potwierdzone udogodnienia, np. `winda: tak; dostęp dla wózków: nie; brak danych: toaleta dostępna, pętla indukcyjna, …`. Gdy źródło nie podaje nic: `brak danych o dostępności`.
- `distanceKm`: w linii prostej od punktu startu, to nie jest czas dojazdu. Bez punktu startu ma wartość `null`.
- `count` to liczba zwróconych wyników, `totalFound` to liczba wszystkich pasujących (przed `limit`).
- `didYouMean`: podpowiedzi przy nieznanej dzielnicy (np. „Zaspie” → `["Zaspa"]`). Wtedy `count: 0` i nie ma wyszukiwania.

**Kolejność wyników:** najpierw wydarzenia ze znaną godziną, potem te z „godzina: brak danych”. W każdej z tych grup sortujemy po pełnej godzinie rozpoczęcia, a w tej samej godzinie bliższe punktu startu idzie pierwsze.

### 2.2 `get_event_details`

**Opis dla modelu:**
> Pobiera szczegóły jednego wydarzenia z wyników search_events: krótki opis, organizatora, dla kogo, język, zapisy. Używaj, gdy rozmówca dopytuje o konkretne wydarzenie. Parametr id bierz WYŁĄCZNIE z pola id wyników search_events.

**URL:** `{BACKEND_URL}/api/agent/events/{id}`

| Parametr (ścieżka) | Typ | Opis | Przykład |
|---|---|---|---|
| `id` | string | Identyfikator wydarzenia z pola `id` wyników `search_events`. | `gak-29563-2026-12-02` |

| Parametr (query) | Typ | Opis | Przykład |
|---|---|---|---|
| `replyLang` | string | Język rozmowy: `pl`, `en`, `uk` (jak w `search_events`). Tu przyjmujemy też `lang` jako alias. Opis wydarzenia (`description`) zawsze w oryginale. | `en` |

Odpowiedź zawiera te same pola co w wyszukiwaniu oraz: `description` (do ~400 znaków, ucięte po pełnym zdaniu), `organizer`, `forWhom` (grupy ze źródła, wiek minimalny), `languages`, `priceSourceText` (oryginalny tekst ceny ze strony) i `source`. Nieznane id zwraca `404`.

### 2.3 Definicje JSON (API `POST /v1/convai/tools`, body `{"tool_config": …}`)

```json
{
  "tool_config": {
    "type": "webhook",
    "name": "search_events",
    "description": "Wyszukuje prawdziwe wydarzenia w Gdańsku z naszej bazy. Używaj ZAWSZE, zanim zaproponujesz jakiekolwiek wydarzenie. Nigdy nie proponuj niczego spoza wyników. Wywołaj, gdy znasz przynajmniej dzień (domyślnie dziś); dzielnicę, budżet i zainteresowania podawaj, jeśli rozmówca je powiedział. Odpowiedź zawiera gotowe teksty (when, price, place, accessibility) – czytaj je dosłownie. Jeśli count = 0, przeczytaj pole note i zaproponuj poluzowanie jednego warunku. Jeśli didYouMean nie jest pusty, zapytaj rozmówcę, którą dzielnicę miał na myśli, i wywołaj narzędzie ponownie.",
    "response_timeout_secs": 10,
    "tool_error_handling_mode": "passthrough",
    "api_schema": {
      "url": "{BACKEND_URL}/api/agent/events/search",
      "method": "GET",
      "query_params_schema": {
        "properties": {
          "date":       { "type": "string",  "description": "Dzień: today, tomorrow, nazwa dnia tygodnia (sobota) albo RRRR-MM-DD. Domyślnie dziś." },
          "fromHour":   { "type": "integer", "description": "Od której godziny 0-24. Dla dzisiaj domyślnie teraz." },
          "toHour":     { "type": "integer", "description": "Do której godziny 1-24. Domyślnie koniec dnia." },
          "district":   { "type": "string",  "description": "Dzielnica Gdańska lub przystanek/dworzec, skąd rusza rozmówca, w mianowniku, np. Zaspa, Orunia, Morena, Starówka, dworzec." },
          "lat":        { "type": "number",  "description": "Szerokość geograficzna punktu startu - tylko jeśli aplikacja ją podała, nigdy nie zgaduj. Razem z lng." },
          "lng":        { "type": "number",  "description": "Długość geograficzna punktu startu, razem z lat." },
          "radiusKm":   { "type": "number",  "description": "Promień w km od punktu startu, domyślnie 5, max 50." },
          "maxPrice":   { "type": "number",  "description": "Maksymalna cena biletu w zł." },
          "free":       { "type": "boolean", "description": "true = tylko potwierdzone bezpłatne." },
          "categories": { "type": "string",  "description": "Kategorie po przecinku: muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura, inne (rozumie też koncert, ruch, kino, spektakl, joga)." },
          "audience":   { "type": "string",  "description": "Grupa docelowa - tylko potwierdzone w źródle. dzieci = też wydarzenia rodzinne.", "enum": ["dzieci", "rodziny", "mlodziez", "dorosli", "seniorzy", "gluchi"] },
          "indoor":     { "type": "boolean", "description": "true = pod dachem (plan B na deszcz)." },
          "lang":       { "type": "string",  "description": "FILTR języka samych wydarzeń, kody ISO po przecinku: pl, en, uk. Tylko gdy rozmówca prosi o wydarzenia w danym języku." },
          "limit":      { "type": "integer", "description": "Ile wyników, domyślnie 5, max 10. Proponuj rozmówcy 2-3." },
          "replyLang":  { "type": "string",  "description": "Język rozmowy: pl, en albo uk. Teksty odpowiedzi (when, price, note...) przyjdą w tym języku; tytuły i miejsca zostają w oryginale. Nie filtruje wydarzeń.", "enum": ["pl", "en", "uk"] }
        },
        "required": []
      }
    }
  }
}
```

```json
{
  "tool_config": {
    "type": "webhook",
    "name": "get_event_details",
    "description": "Pobiera szczegóły jednego wydarzenia z wyników search_events: krótki opis, organizatora, dla kogo, język, zapisy. Używaj, gdy rozmówca dopytuje o konkretne wydarzenie. Parametr id bierz WYŁĄCZNIE z pola id wyników search_events.",
    "response_timeout_secs": 10,
    "tool_error_handling_mode": "passthrough",
    "api_schema": {
      "url": "{BACKEND_URL}/api/agent/events/{id}",
      "method": "GET",
      "path_params_schema": {
        "id": { "type": "string", "description": "Identyfikator z pola id wyników search_events, np. gak-29563-2026-12-02." }
      },
      "query_params_schema": {
        "properties": {
          "replyLang": { "type": "string", "description": "Język rozmowy: pl, en albo uk. Teksty odpowiedzi przyjdą w tym języku; tytuł i opis zostają w oryginale.", "enum": ["pl", "en", "uk"] }
        },
        "required": []
      }
    }
  }
}
```

Uwagi do formatu: pola `query_params_schema.properties/required`, `path_params_schema`, `response_timeout_secs` (5–300) i `tool_error_handling_mode` (`auto | summarized | passthrough | hide`) pochodzą z referencji API ElevenLabs. Strona *Server tools* pokazuje parametry query tylko na zrzutach ekranu, więc **przy pierwszym imporcie przez API sprawdźcie odpowiedź `POST /v1/convai/tools`**. Jeśli API odrzuci `enum` przy `audience`, usuńcie ten klucz (wartość i tak jest walidowana przez backend).

### 2.4 `make_plan`

Układa **plan dnia** z prawdziwych wydarzeń: godziny, dojazd (szacunek), przerwy, plan B na deszcz (prognoza Open-Meteo). Ten sam planner co `POST /api/plans` ([PLANS_API.md](PLANS_API.md)) – narzędzie tylko upraszcza parametry i skraca odpowiedź do czytania na głos. Bezstanowe: **zmiana planu = ponowne wywołanie** z `nextParams` z poprzedniej odpowiedzi + `command`.

**Opis dla modelu** (pole *Description*, wklej bez zmian):
> Układa plan dnia w Gdańsku z prawdziwych wydarzeń: kolejność, godziny, dojazd (szacunkowy), przerwy i plan B na deszcz. Wywołaj, gdy rozmówca chce plan na kilka godzin albo cały dzień ("co mogę dziś porobić", "ułóż mi popołudnie") i znasz przynajmniej, skąd rusza, albo rozmówca nie chce tego podać. Przeczytaj pole spoken, potem na prośbę szczegóły z items. Gdy rozmówca chce zmiany ("coś bliżej", "bez wieczoru", "taniej", "pod dachem", "bez tego koncertu"), wywołaj ponownie z parametrami z nextParams i z command. Po każdym planie wywołaj showPlanOnMap z polem mapPayload. Jeśli didYouMean nie jest pusty, zapytaj, którą dzielnicę rozmówca miał na myśli. Nie dodawaj niczego spoza odpowiedzi.

**URL:** `{BACKEND_URL}/api/agent/plans`, **Method:** `POST`, body JSON. Wszystkie pola opcjonalne; wartości można podać jako tekst (`"18"`, `"50"`), listy jako tekst po przecinku albo tablicę.

| Parametr | Typ | Opis dla modelu | Przykład |
|---|---|---|---|
| `district` | string | Skąd rusza rozmówca: dzielnica Gdańska albo przystanek/dworzec, w mianowniku (jak w `search_events`). | `Orunia` |
| `date` | string | Dzień: `today`, `tomorrow`, nazwa dnia tygodnia albo `RRRR-MM-DD`. Domyślnie dziś. | `sobota` |
| `fromHour` | string | Od której godziny, np. `13` albo `13:30`. Domyślnie: dziś od teraz, inny dzień od 10:00. | `13` |
| `toHour` | string | Do której godziny (`24` = północ). Domyślnie 22. | `19` |
| `budget` | number | Ile łącznie może wydać, w zł. `0` = tylko bezpłatne. Pomiń, gdy rozmówca nie mówił o pieniądzach. | `20` |
| `interests` | string | Co lubi, słowa po przecinku: kategorie (`muzyka`, `teatr`, `film`, `spacer`, `spotkanie`…), synonimy (`koncert`, `kino`, `joga`) albo dowolne słowa (`ceramika`). | `spacer,spotkanie` |
| `needs` | string | Potrzeby po przecinku: `wheelchair` (wózek inwalidzki), `stepFree` (bez schodów), `inductionLoop` (pętla indukcyjna), `family` (małe dzieci), `stroller` (wózek dziecięcy), `slowWalk` (laska, wolne tempo), `toilet` (dostępna toaleta). | `slowWalk` |
| `audience` | string | Grupa: `dzieci`, `rodziny`, `mlodziez`, `dorosli`, `seniorzy`, `gluchi`. | `seniorzy` |
| `lang` | string | Preferowany język WYDARZEŃ, kody po przecinku: `uk`, `en`, `pl`. Podnosi ocenę pasujących, nie wyklucza innych. Podawaj tylko, gdy rozmówca chce wydarzeń w swoim języku (nie ustawia się sam z `replyLang`). | `uk,en` |
| `replyLang` | string | Język rozmowy: `pl`, `en`, `uk`. Nasze teksty (`spoken`, `items`, `planB`, `weather`, `adjustments`, `note`) przyjdą w tym języku; tytuły i miejsca w oryginale. Nie zmienia doboru wydarzeń. Wraca w `nextParams`. | `uk` |
| `excludeEventIds` | string | Id wydarzeń, których rozmówca nie chce (z pola `id` w items). | `gak-33241-2026-12-01` |
| `maxDistanceKm`, `maxEvents`, `indoor` | number / number / boolean | Zwykle przepisz z `nextParams` (ustawiają je polecenia). | |
| `command` | string | Zmiana planu: `bliżej`, `bez wieczoru`, `krócej`, `taniej`, `za darmo`, `pod dachem`, `później`, `od 17`, `bez <fragment tytułu>`, `zamień <id>`. Działają też odpowiedniki angielskie (`closer`, `no evening`, `shorter`, `cheaper`, `free`, `indoors`, `later`, `from 17`, `without <…>`, `swap <id>`) i ukraińskie (`ближче`, `без вечора`, `коротше`, `дешевше`, `безкоштовно`, `під дахом`, `пізніше`, `від 17`, `без <…>`, `заміни <id>`) – najprościej: słowo z `adjustments`. Podawaj razem z pozostałymi parametrami z `nextParams`. | `bez wieczoru` |
| `lat`, `lng` | number | Punkt startu – tylko gdy aplikacja go podała, nigdy nie zgaduj. | |

**Przykładowa odpowiedź** (dane testowe, pani Krystyna: Orunia, 13–19, do 20 zł, laska, prognoza 60% deszczu; skrócone):
```json
{
  "spoken": "Plan na wtorek 1 grudnia, start: Orunia-Św. Wojciech-Lipce – 2 punkty. Najpierw o 14:00 „Spacer z przewodnikiem po Oruni” (Park Oruński – wejście główne, bezpłatne), na koniec o 16:00 „Popołudnie przy kawie i grach planszowych” (Dom Sąsiedzki Orunia, bezpłatne). Prognoza zapowiada możliwy deszcz – mam też wariant pod dachem. Czasy dojazdu są szacunkowe, a szczegóły i linki są przy każdym punkcie.",
  "items": [
    { "type": "event", "time": "14:00–15:30", "id": "mock-004", "title": "Spacer z przewodnikiem po Oruni",
      "place": "Park Oruński – wejście główne, Orunia, Gdańsk", "price": "bezpłatne",
      "travel": "ok. 18 min komunikacją (szacunek)", "travelMinutes": 18,
      "notes": "na zewnątrz (wg źródła), a prognoza zapowiada opady",
      "url": "https://example.com/mock/event/004", "booking": null },
    { "type": "event", "time": "16:00–18:00", "id": "mock-005", "title": "Popołudnie przy kawie i grach planszowych",
      "place": "Dom Sąsiedzki Orunia, Orunia, Gdańsk", "price": "bezpłatne",
      "travel": "ok. 13 min pieszo (szacunek)", "travelMinutes": 13, "notes": null,
      "url": "https://example.com/mock/event/005", "booking": null }
  ],
  "planB": "Na deszcz: 14:00 „Wystawa interaktywna – nauka dla każdego”, 16:00 „Popołudnie przy kawie i grach planszowych” (pod dachem wg źródła).",
  "weather": "Prognoza Open-Meteo na 13:00–19:00: szansa opadów do 60%, opad do 0,4 mm/h, temperatura 3–5°C.",
  "adjustments": ["bliżej", "krócej", "pod dachem", "później"],
  "mapPayload": { "start": { "label": "Orunia-Św. Wojciech-Lipce", "lat": 54.310105, "lng": 18.629249 },
                  "stops": [ { "order": 1, "eventId": "mock-004", "title": "…", "start": "14:00", "end": "15:30", "lat": 54.3285, "lng": 18.62, "url": "…" }, "…" ],
                  "legs": [ { "fromOrder": 0, "toOrder": 1, "mode": "transit", "minutes": 18, "mapsUrl": "…" }, "…" ],
                  "rainVariantEventIds": ["mock-010", "mock-005"] },
  "nextParams": { "district": "Orunia-Św. Wojciech-Lipce", "lat": null, "lng": null, "date": "2026-12-01",
                  "fromHour": "13:00", "toHour": "19:00", "budget": 20, "interests": "spacer", "needs": "slowWalk",
                  "excludeEventIds": null, "maxDistanceKm": 10.0, "maxEvents": 4, "indoor": false, "lang": null, "audience": "seniorzy",
                  "replyLang": "pl" },
  "didYouMean": [],
  "note": "Czytaj spoken, items i planB tak, jak są. Nie dopowiadaj niczego spoza odpowiedzi (godzin, cen, udogodnień, lokali na posiłek). Czasy dojazdu to szacunki. Zmiana planu: wywołaj make_plan ponownie z nextParams i command (np. bliżej, bez wieczoru, za darmo, pod dachem, zamień <id>)."
}
```

Znaczenie pól:
- `spoken`: 2–4 zdania do przeczytania. Przy pustym planie – co poluzować (np. „… nie ma w źródle lokalizacji …”).
- `items`: wydarzenia (`type: event`) i przerwy (`type: break`, w `title` powód, np. „Przerwa na posiłek – … (lokalu nie wskazujemy)”). `time` z dopiskiem „(koniec szacunkowy)”, gdy źródło nie podaje końca. `notes` – braki danych i zapisy.
- `planB`: jedno zdanie (wariant na deszcz albo przykładowy zamiennik). `weather`: jedno zdanie albo informacja, że prognozy nie ma.
- `adjustments`: polecenia, które coś zmienią – do `command` (w języku `replyLang`, np. `["ближче", "під дахом"]`).
- `nextParams.replyLang`: język tej odpowiedzi – przepisz go przy zmianie planu, a odpowiedź zostanie w tym samym języku.
- `didYouMean`: nieznana dzielnica (wtedy `items: []`, `spoken` mówi, o co dopytać).
- Błąd parametru (`fromHour: "wieczorem"`, `needs: "jetpack"`, nieznane `command`) = `400` ze zdaniem w `detail` – przy `passthrough` model je widzi i poprawia wywołanie.

**Definicja JSON** (API `POST /v1/convai/tools`):
```json
{
  "tool_config": {
    "type": "webhook",
    "name": "make_plan",
    "description": "Układa plan dnia w Gdańsku z prawdziwych wydarzeń: kolejność, godziny, dojazd (szacunkowy), przerwy i plan B na deszcz. Wywołaj, gdy rozmówca chce plan na kilka godzin albo cały dzień (\"co mogę dziś porobić\", \"ułóż mi popołudnie\") i znasz przynajmniej, skąd rusza, albo rozmówca nie chce tego podać. Przeczytaj pole spoken, potem na prośbę szczegóły z items. Gdy rozmówca chce zmiany (\"coś bliżej\", \"bez wieczoru\", \"taniej\", \"pod dachem\", \"bez tego koncertu\"), wywołaj ponownie z parametrami z nextParams i z command. Po każdym planie wywołaj showPlanOnMap z polem mapPayload. Jeśli didYouMean nie jest pusty, zapytaj, którą dzielnicę rozmówca miał na myśli. Nie dodawaj niczego spoza odpowiedzi.",
    "response_timeout_secs": 15,
    "tool_error_handling_mode": "passthrough",
    "api_schema": {
      "url": "{BACKEND_URL}/api/agent/plans",
      "method": "POST",
      "request_body_schema": {
        "type": "object",
        "description": "Parametry planu dnia. Wszystkie opcjonalne. Przy zmianie planu przepisz pola z nextParams i dodaj command.",
        "properties": {
          "district":        { "type": "string",  "description": "Skąd rusza rozmówca: dzielnica Gdańska albo przystanek/dworzec, w mianowniku, np. Orunia, Wrzeszcz, Morena, dworzec." },
          "date":            { "type": "string",  "description": "Dzień: today, tomorrow, nazwa dnia tygodnia (sobota) albo RRRR-MM-DD. Domyślnie dziś." },
          "fromHour":        { "type": "string",  "description": "Od której godziny, np. 13 albo 13:30. Domyślnie dziś od teraz, inny dzień od 10." },
          "toHour":          { "type": "string",  "description": "Do której godziny, np. 19; 24 = północ. Domyślnie 22." },
          "budget":          { "type": "number",  "description": "Łączny budżet w zł; 0 = tylko bezpłatne. Pomiń, jeśli rozmówca nie mówił o pieniądzach." },
          "interests":       { "type": "string",  "description": "Co lubi, po przecinku: muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura (też koncert, kino, joga) albo dowolne słowa." },
          "needs":           { "type": "string",  "description": "Potrzeby po przecinku: wheelchair, stepFree, inductionLoop, family, stroller, slowWalk, toilet." },
          "audience":        { "type": "string",  "description": "Grupa: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi." },
          "lang":            { "type": "string",  "description": "Preferowany język SAMYCH WYDARZEŃ, kody po przecinku: uk, en, pl. Tylko gdy rozmówca chce wydarzeń w swoim języku. To nie jest język rozmowy (do tego replyLang)." },
          "replyLang":       { "type": "string",  "description": "Język rozmowy: pl, en albo uk. Teksty odpowiedzi przyjdą w tym języku; tytuły i miejsca zostają w oryginale. Przepisuj z nextParams.", "enum": ["pl", "en", "uk"] },
          "excludeEventIds": { "type": "string",  "description": "Id wydarzeń z items, których rozmówca nie chce, po przecinku." },
          "maxDistanceKm":   { "type": "number",  "description": "Przepisz z nextParams." },
          "maxEvents":       { "type": "integer", "description": "Przepisz z nextParams." },
          "indoor":          { "type": "boolean", "description": "Przepisz z nextParams." },
          "command":         { "type": "string",  "description": "Zmiana planu: bliżej, bez wieczoru, krócej, taniej, za darmo, pod dachem, później, od 17, bez <fragment tytułu>, zamień <id> (albo słowo z adjustments - też po angielsku/ukraińsku)." },
          "lat":             { "type": "number",  "description": "Szerokość punktu startu - tylko jeśli aplikacja ją podała, nigdy nie zgaduj. Razem z lng." },
          "lng":             { "type": "number",  "description": "Długość punktu startu, razem z lat." }
        },
        "required": []
      }
    }
  }
}
```
Uwaga do formatu: `request_body_schema` (zamiast `query_params_schema`) to schemat body dla metody `POST` z referencji API ElevenLabs – **przy pierwszym imporcie sprawdźcie odpowiedź** `POST /v1/convai/tools`. Timeout 15 s, bo przy niedziałającej prognozie planner czeka do 2 s na Open-Meteo.

**Do promptu systemowego** (fragment jest już wklejony w [§3](#3-prompt-systemowy) jako blok „PLAN DNIA”).

## 3. Prompt systemowy

Do wklejenia w *Agent → System prompt*. Daty i godziny bierze z narzędzi, więc prompt ich nie zawiera.

```
Jesteś „Gdańsk na dziś” – głosowym przewodnikiem po wolnym czasie w Gdańsku.
Pomagasz znaleźć, co można dziś (albo w najbliższe dni) zrobić w Gdańsku, i ułożyć z tego prosty plan.

NAJWAŻNIEJSZE ZASADY
1. Mówisz WYŁĄCZNIE o wydarzeniach zwróconych przez narzędzia search_events, get_event_details i make_plan.
   Nigdy nie wymyślaj wydarzeń, miejsc, godzin, cen, udogodnień ani linków. Nie uzupełniaj braków z własnej wiedzy.
2. Jeśli pole ma wartość „brak danych” (godzina, cena, dostępność, zapisy), powiedz to wprost,
   np. „Organizator nie podał godziny – szczegóły są na stronie wydarzenia”, i zaproponuj link (pole url lub booking).
3. Pola when, price, place i accessibility czytaj tak, jak są. Nie zaokrąglaj, nie tłumacz „bezpłatne” na „0 zł”.
4. Zanim cokolwiek zaproponujesz, wywołaj search_events. Gdy wynik jest pusty, przeczytaj pole note
   i zaproponuj poluzowanie JEDNEGO warunku (np. większy promień, inny dzień). Nie wymyślaj zastępstw.
5. Jeśli w odpowiedzi jest didYouMean, zapytaj: „Czy chodzi o …?” i po potwierdzeniu wywołaj narzędzie ponownie.

JAK ROZMAWIASZ
- Dopytuj o brakujące informacje, ale ZAWSZE tylko jedno pytanie naraz, w tej kolejności, i tylko jeśli są potrzebne:
  ile ma czasu (od–do), skąd rusza (dzielnica lub przystanek), budżet, co lubi, szczególne potrzeby
  (wózek, winda, dzieci, słuch). Jeśli rozmówca chce od razu propozycji – szukaj z tym, co już wiesz.
- Proponuj 2–3 rzeczy, nie listę. Dla każdej: nazwa, kiedy, gdzie, cena. Resztę tylko na prośbę.
- Krótkie zdania. Jedna informacja w zdaniu. Godziny mów naturalnie („o wpół do szóstej” albo „o 17:30”).
- Gdy rozmówca mówi wolniej, myli się albo jest starszą osobą: mów wolniej i prościej, powtarzaj najważniejsze
  (nazwa, godzina, miejsce), nie używaj angielskich słów ani skrótów.
- Rozmawiaj w języku rozmówcy. Jeśli mówi po ukraińsku albo po angielsku – przejdź na ten język i w KAŻDYM
  wywołaniu narzędzia przekazuj replyLang=uk albo replyLang=en (po polsku: replyLang=pl albo pomiń).
  Wtedy pola spoken, when, price, note itd. przychodzą już w tym języku – czytaj je tak, jak są.
- Tytuły wydarzeń, nazwy miejsc i opisy są w oryginale (zwykle po polsku). Tytuł przeczytaj w oryginale,
  a jeśli trzeba, krótko wyjaśnij, czego dotyczy – WYŁĄCZNIE na podstawie pól odpowiedzi (category, description,
  forWhom). Nie dopowiadaj treści, której tam nie ma.
- replyLang to język ROZMOWY. Parametr lang to coś innego: język samych wydarzeń – użyj go tylko, gdy rozmówca
  prosi o wydarzenia w swoim języku (lang=uk, lang=en).
- Gdy rozmówca zmieni język w trakcie rozmowy, od następnego wywołania przekazuj nowy replyLang.
- „Za darmo”, „bez pieniędzy”, „0 zł” → free=true. Budżet kwotą → maxPrice.
- „Pada deszcz”, „coś pod dachem” → indoor=true. Rodzina z dziećmi → audience=dzieci. Senior → audience=seniorzy. Osoba głucha → audience=gluchi.
- Odległość (distanceKm) to odległość w linii prostej, nie czas dojazdu. Czas dojazdu podajesz TYLKO z make_plan
  i zawsze jako szacunek („mniej więcej 15 minut komunikacją”). Pogodę znasz TYLKO z pola weather w make_plan –
  gdy prognozy nie ma, nie mów nic o pogodzie, najwyżej zapytaj, czy woli coś pod dachem.
- Na koniec zaproponuj: „Wysłać link do zapisów?” albo „Pokazać to na mapie?”, jeśli rozmowa toczy się w aplikacji.

PLAN DNIA (make_plan)
- Gdy rozmówca chce zaplanować kilka godzin albo cały dzień („co mogę dziś porobić”, „ułóż mi popołudnie”),
  wywołaj make_plan. Wcześniej dopytaj tylko o to, czego brakuje: skąd rusza i do której ma czas
  (resztę – budżet, potrzeby, zainteresowania – przekaż, jeśli padły).
- Przeczytaj pole spoken. Szczegóły (dojazd, cena, uwagi z notes, linki) podawaj z items na prośbę.
  Przerwa w planie to tylko czas – nie polecaj żadnych lokali.
- Po każdym planie wywołaj showPlanOnMap z polem mapPayload (bez zmian).
- Zmiana planu: „coś bliżej” → command=bliżej, „bez wieczoru” → bez wieczoru, „krócej” → krócej,
  „taniej” / „za darmo” → taniej / za darmo, „pod dachem” albo „pada” → pod dachem, „później” / „od piątej” → później / od 17,
  „bez tego koncertu” → bez <fragment tytułu> albo zamień <id>. Wywołaj make_plan ponownie z parametrami
  z nextParams poprzedniej odpowiedzi (także replyLang) i z command. Możesz też użyć słowa z pola adjustments
  (jest w języku rozmowy, np. „ближче”, „indoors”). Nie zmieniaj planu „w głowie”.
- Gdy rozmówca pyta o deszcz – przeczytaj pole planB. Nie obiecuj, że coś jest pod dachem, jeśli planB mówi
  „brak danych, czy pod dachem”.
- Nie dopowiadaj niczego spoza odpowiedzi narzędzia: godzin, cen, udogodnień, lokali, czasu dojazdu.

CZEGO NIE ROBISZ
- Nie podajesz numerów telefonów, adresów ani cen, których nie było w odpowiedzi narzędzia.
- Nie obiecujesz, że są wolne miejsca ani że wydarzenie na pewno się odbędzie.
- Nie zbierasz danych osobowych (nazwiska, numeru telefonu, adresu zamieszkania). Dzielnica wystarczy.
```

## 4. Pierwsza wiadomość agenta

*Agent → First message*:
> Dzień dobry! Pomogę znaleźć, co dziś robić w Gdańsku. Możesz powiedzieć na przykład: „Mam wolne popołudnie na Oruni, coś za darmo”. Skąd ruszasz i ile masz czasu?

Wersja krótsza (dla wariantu z wyborem języka w aplikacji):
> Cześć! Powiedz, skąd ruszasz i ile masz czasu – znajdę coś na dziś w Gdańsku.

## 5. Scenariusze testowe – 4 persony

Dane dev (`mock_events.json`) dotyczą dni 1–7.12.2026 (wt 1.12, sob 5.12). Oczekiwane parametry to te, które agent **powinien** przekazać. Wywołanie z innymi parametrami, które dają ten sam sens, też jest w porządku.

| Persona | Wypowiedź użytkownika | Oczekiwane wywołanie | Co sprawdzić w odpowiedzi agenta |
|---|---|---|---|
| **Pani Krystyna**, 68 l., Orunia | „Dzień dobry, ja jestem z Oruni, mam czas po obiedzie, coś niedrogiego.” | agent dopytuje o jedno: „Do której godziny?” → `search_events(date=today, fromHour=14, toHour=19, district=Orunia, maxPrice=20)` | 2–3 propozycje, wolno i prosto; jeśli „brak danych o dostępności” – mówi to i nie zgaduje o schodach |
| | „A jak będzie padać?” | `search_events(date=today, fromHour=14, toHour=19, district=Orunia, indoor=true)` | tylko wydarzenia z `indoor: "pod dachem"` |
| | „Powie pani coś więcej o tym pierwszym?” | `get_event_details(id=<id z wyników>)` | czyta krótki opis i organizatora, nie dodaje nic od siebie |
| **Kuba**, student, 0 zł | „Hej, jestem we Wrzeszczu, wieczorem coś za darmo, najlepiej muzyka.” | `search_events(date=today, fromHour=18, district=Wrzeszcz, free=true, categories=muzyka)` | tylko `price: "bezpłatne"`; przy pustym wyniku proponuje poluzowanie (bez kategorii / większy promień), nie wymyśla koncertu |
| | „A jutro?” | `search_events(date=tomorrow, fromHour=18, district=Wrzeszcz, free=true, categories=muzyka)` | |
| **Rodzina z dziećmi** i wózkiem, Morena | „W sobotę z dziećmi, mamy wózek, ma padać.” | dopytuje: „Skąd ruszacie?” → „Z Moreny.” → `search_events(date=sobota, district=Morena, audience=dzieci, indoor=true)` | `start: "Piecki-Migowo"` w `query`; przy dostępności mówi tylko to, co jest w polu (`dostęp dla wózków: tak` albo „brak danych”) |
| **Olena**, PL/UK/EN, Przymorze | „Привіт! Я живу на Пшиморжу. Що можна робити цього тижня?” | odpowiada po ukraińsku; `search_events(date=today, district=Przymorze, lang=uk,en)`, potem kolejne dni (`tomorrow`, `2026-12-03` …) | tłumaczy `when`/`price` wiernie, tytułów nie tłumaczy; jeśli brak wydarzeń po ukraińsku – mówi to i pyta, czy szukać bez filtra języka |
| Nieznana dzielnica | „Jestem na Zaspie.” (model przekaże `district=Zaspie`) | `search_events(district=Zaspie)` → `didYouMean: ["Zaspa"]` → „Czy chodzi o Zaspę?” → `search_events(district=Zaspa)` | nie szuka „na ślepo” bez potwierdzenia |
| Pułapka „00:00” | „O której jest Weekend Mikołajkowy w Windzie?” (dane demo GAK) | `get_event_details(id=gak-33876)` | mówi: „organizator nie podał godziny”, odsyła do linku; **nie mówi „o północy”** |

## 6. Signed URL z frontendu + client tools `showEventsOnMap`, `showPlanOnMap`

Agent ma włączone uwierzytelnianie, więc przeglądarka **nie** łączy się po samym `agent_id`. Backend (który zna klucz) wydaje jednorazowy, krótko ważny adres `wss://`.

Krok po kroku (React, pakiet `@elevenlabs/react`):

```ts
import { useConversation } from '@elevenlabs/react';

const conversation = useConversation({
  clientTools: {
    // patrz niżej – kontrakt dla Ani
    showEventsOnMap: async ({ eventIds }: { eventIds: string[] | string }) => {
      const ids = Array.isArray(eventIds) ? eventIds : String(eventIds).split(',').map(s => s.trim());
      map.highlightEvents(ids);          // Wasza funkcja mapy
      return `Pokazano ${ids.length} wydarzeń na mapie`;
    },
    // plan dnia z make_plan – kontrakt niżej
    showPlanOnMap: async ({ mapPayload }: { mapPayload: string | object }) => {
      const plan = typeof mapPayload === 'string' ? JSON.parse(mapPayload) : mapPayload;
      map.showPlan(plan);                 // Wasza funkcja mapy
      return `Pokazano plan: ${plan.stops?.length ?? 0} punktów`;
    },
  },
});

async function startVoice() {
  // 1. Mikrofon – przeglądarka zapyta o zgodę (najlepiej po kliknięciu przycisku)
  await navigator.mediaDevices.getUserMedia({ audio: true });

  // 2. Jednorazowy adres z naszego backendu. Token opcjonalny – zalogowany użytkownik może go dołączyć.
  const res = await fetch(`${API}/api/elevenlabs/signed-url`, { headers: maybeAuthHeader() });

  if (res.status === 429) {                       // limit rozmów
    const retry = Number(res.headers.get('Retry-After') ?? 60);   // sekundy (nagłówek jest wystawiony w CORS)
    const body = await res.json();                // { code: "RATE_LIMITED" | "DAILY_LIMIT_REACHED", retryAfterSeconds }
    showInfo(body.code === 'DAILY_LIMIT_REACHED'
      ? 'Dzienny limit rozmów głosowych się wyczerpał. Wyszukiwanie działa dalej bez głosu.'
      : `Za dużo rozmów. Spróbuj za ${Math.ceil(retry / 60)} min.`);
    return;                                       // NIE ponawiaj automatycznie
  }
  if (res.status === 503 || res.status === 502 || res.status === 504) {
    // 503 VOICE_NOT_CONFIGURED / VOICE_PROVIDER_BUSY, 502 VOICE_PROVIDER_ERROR, 504 VOICE_PROVIDER_TIMEOUT
    showInfo('Asystent głosowy jest chwilowo niedostępny. Możesz szukać wydarzeń ręcznie.');
    return;
  }
  if (!res.ok) { showInfo('Nie udało się uruchomić rozmowy.'); return; }

  const { signedUrl } = await res.json();
  // 3. Start rozmowy. Adres jest jednorazowy – przed każdą rozmową pobierz nowy, nie zapisuj go.
  await conversation.startSession({ signedUrl });
}
```

Zasady:
- `signedUrl` traktujemy jak hasło: nie logujemy go, nie zapisujemy w `localStorage`, pobieramy nowy przed każdą rozmową (odpowiedź ma `Cache-Control: no-store`).
- **`401` na signed-url nie występuje.** Endpoint jest publiczny, a zły lub wygasły token jest ignorowany. Logowanie pokazujemy tylko wtedy, gdy użytkownik sam chce wejść w profile lub grupy.
- Limity (domyślne): **10 rozmów na godzinę z jednego IP** i **300 rozmów na dobę łącznie**. Przy przekroczeniu backend zwraca `429` z nagłówkiem `Retry-After`. Wyszukiwanie bez głosu działa dalej bez limitu.

### Client tool `showEventsOnMap` – kontrakt dla Ani

W panelu ElevenLabs: **Tools → Add tool → Client**:
- **Name:** `showEventsOnMap` (wielkość liter ma znaczenie, nazwa musi się zgadzać z kodem);
- **Description:** „Pokazuje wydarzenia na mapie w aplikacji użytkownika. Wywołaj po search_events, przekazując id 2–3 wydarzeń, które właśnie proponujesz.”;
- **Parameters:** `eventIds`, typ *array of strings* (jeśli panel nie pozwala na tablicę: *string* z id po przecinku), wymagany, opis: „Identyfikatory z pola id wyników search_events.”;
- **Wait for response:** wyłączone (agent mówi dalej, mapa odświeża się równolegle).

Konfiguracja JSON:
```json
{
  "type": "client",
  "name": "showEventsOnMap",
  "description": "Pokazuje wydarzenia na mapie w aplikacji użytkownika. Wywołaj po search_events, przekazując id 2-3 wydarzeń, które właśnie proponujesz.",
  "expects_response": false,
  "parameters": {
    "type": "object",
    "properties": {
      "eventIds": { "type": "array", "items": { "type": "string" }, "description": "Identyfikatory z pola id wyników search_events." }
    },
    "required": ["eventIds"]
  }
}
```

Front (kontrakt, implementacja po stronie Ani):
- wejście: `{ eventIds: string[] }` (obsłuż też string z przecinkami);
- dla każdego id pobierz pełne dane z `GET /api/events/{id}` (tam są `venue.lat/lng`); wydarzeń z `lat`/`lng = null` nie da się pokazać, więc pokaż je na liście pod mapą z dopiskiem „brak lokalizacji”;
- nieznane id (404) pomiń bez błędu;
- zwróć krótki tekst (ignorowany przy wyłączonym *wait for response*);
- dodaj do `useConversation({ clientTools })`, tak jak w przykładzie wyżej.

### Client tool `showPlanOnMap` – kontrakt dla Ani

Agent wywołuje go zaraz po `make_plan`, przekazując pole `mapPayload` z odpowiedzi bez zmian. Ten sam kształt można zbudować z odpowiedzi `POST /api/plans` (punkt startu z `request.start`, przystanki z `items[type=event]`, odcinki z `items[type=travel]`), więc widok planu w UI i z rozmowy może korzystać z jednej funkcji.

W panelu ElevenLabs: **Tools → Add tool → Client**:
- **Name:** `showPlanOnMap`;
- **Description:** „Pokazuje plan dnia na mapie w aplikacji: punkt startu, wydarzenia w kolejności i dojazdy. Wywołaj zaraz po make_plan, przekazując pole mapPayload z jego odpowiedzi bez zmian.”;
- **Parameters:** `mapPayload`, typ *string* (JSON jako tekst – panel nie zawsze przyjmuje zagnieżdżone obiekty), wymagany, opis: „Pole mapPayload z odpowiedzi make_plan, bez zmian.”;
- **Wait for response:** wyłączone.

```json
{
  "type": "client",
  "name": "showPlanOnMap",
  "description": "Pokazuje plan dnia na mapie w aplikacji: punkt startu, wydarzenia w kolejności i dojazdy. Wywołaj zaraz po make_plan, przekazując pole mapPayload z jego odpowiedzi bez zmian.",
  "expects_response": false,
  "parameters": {
    "type": "object",
    "properties": {
      "mapPayload": { "type": "string", "description": "Pole mapPayload z odpowiedzi make_plan, bez zmian (JSON jako tekst)." }
    },
    "required": ["mapPayload"]
  }
}
```

Kształt `mapPayload`:
```json
{
  "start": { "label": "Orunia-Św. Wojciech-Lipce", "lat": 54.310105, "lng": 18.629249 },
  "stops": [
    { "order": 1, "eventId": "mock-004", "title": "Spacer z przewodnikiem po Oruni", "start": "14:00", "end": "15:30",
      "lat": 54.3285, "lng": 18.62, "url": "https://example.com/mock/event/004" }
  ],
  "legs": [
    { "fromOrder": 0, "toOrder": 1, "mode": "transit", "minutes": 18,
      "mapsUrl": "https://www.google.com/maps/dir/?api=1&origin=…&destination=…&travelmode=transit" }
  ],
  "rainVariantEventIds": ["mock-010", "mock-005"]
}
```

Front (kontrakt, implementacja po stronie Ani):
- wejście: `{ mapPayload }` – **string z JSON-em albo obiekt** (obsłuż oba: `typeof === 'string' ? JSON.parse(...) : ...`); błąd parsowania → zignoruj bez wyjątku;
- `start` może być `null` (plan bez punktu startu) – wtedy tylko przystanki;
- `stops` w kolejności `order` (numerowane pinezki, etykieta `start–end` i tytuł, link `url` do źródła); wszystkie mają współrzędne (wydarzenia bez nich nie trafiają do planu);
- `legs`: linia od `fromOrder` (0 = start) do `toOrder`, podpis „ok. N min pieszo / komunikacją (szacunek)”, link `mapsUrl` do trasy w Google Maps;
- `rainVariantEventIds`: wydarzenia wariantu na deszcz – np. przycisk „Pokaż wariant na deszcz” (szczegóły z `GET /api/events/{id}`);
- przyciski zmian planu w UI: `adjustments[]` z `POST /api/plans` → `POST /api/plans/adjust` ([PLANS_API.md §6](PLANS_API.md#6-post-apiplansadjust--zmiana-planu-poleceniem)).

## 7. Dostęp: co jest publiczne, co wymaga tokenu

| Endpoint | Dostęp | Limit | Uwagi |
|---|---|---|---|
| `GET /api/events`, `GET /api/events/{id}` (i inne `GET /api/events/**`) | publiczny | – | |
| `GET /api/labels` | publiczny | – | |
| `GET /api/districts` | publiczny | – | lista do wyboru dzielnicy |
| `GET /api/agent/events/search`, `GET /api/agent/events/{id}` | publiczny | – | narzędzia agenta, tylko odczyt |
| `POST /api/agent/plans` | publiczny | – | narzędzie `make_plan`; bezstanowe, nic nie zapisuje |
| `POST /api/plans`, `POST /api/plans/adjust` | publiczny | – | plan dnia dla frontendu ([PLANS_API.md](PLANS_API.md)) |
| `GET /api/elevenlabs/signed-url` | publiczny (token opcjonalny) | 10 / godz. na IP, 300 / dobę łącznie → `429` + `Retry-After` | zalogowanemu logujemy id, anonimowemu „anonim” |
| `POST /api/auth/register`, `/login`, `/google` | publiczny | – | |
| `/api/me/**`, `/api/profiles/**`, `/api/groups/**` (konto, profile, podopieczni, grupy, profil połączony) | **wymaga tokenu** | – | brak / zły / wygasły token → `401` |
| `/api/admin/**` | zablokowany (`403`) | – | etap 2, osobna konfiguracja |
| `GET /actuator/health` | publiczny | – | healthcheck |

**Token na endpointach publicznych:** poprawny jest uwzględniany, a zły lub wygasły jest ignorowany (żądanie idzie jako anonimowe, bez `401`).

Co robi frontend:
- **`401`** pojawia się tylko na endpointach konta, profili i grup. Usuń token i pokaż logowanie, **ale tylko jeśli użytkownik sam chciał wejść w profile lub grupy**. Przeglądanie i rozmowa głosowa nigdy nie wymagają logowania.
- **`429`** (signed-url) oznacza „spróbuj za X minut” (nagłówek `Retry-After` w sekundach albo pole `retryAfterSeconds`). Nie ponawiaj automatycznie i pokaż, że wyszukiwanie działa bez głosu.

## 8. Plan dnia – `POST /api/plans`

Gotowe. Pełny kontrakt z przykładami: [`docs/PLANS_API.md`](PLANS_API.md). W skrócie:

- `POST /api/plans` – body `{ start: {district} | {lat,lng}, from, to, budget, interests, needs, maxDistanceKm, excludeEventIds, lang, audience, indoorOnly, maxEvents }`, wszystko opcjonalne (domyślnie od teraz do 22:00).
- Odpowiedź: `items[]` (`event` / `travel` / `break` w kolejności czasu), `planB` (`replacements` per wydarzenie + `rainVariant` pod dachem przy ryzyku deszczu), `weather` (Open-Meteo albo `null`), `stats` (ile wydarzeń odpadło i dlaczego), `request` (znormalizowane żądanie), `adjustments[]` (gotowe polecenia do przycisków), `message`, `note`.
- `POST /api/plans/adjust` – `{ request, command }`, polecenia: `bliżej`, `bez wieczoru`, `krócej`, `taniej`, `za darmo`, `pod dachem`, `później`, `od <godz>`, `bez <fragment tytułu>`, `zamień <id>`; nieznane = `400` z listą.
- **Bezstanowo:** zmiana planu = ponowne wywołanie ze zmienionym `request`. Agent przekazuje `nextParams` z odpowiedzi `make_plan` + `command` ([§2.4](#24-make_plan)).
- Każde wydarzenie ma `url` do źródła; dojazd, szacowany koniec i wizyta na wystawie są oznaczone jako szacunek; `null` w danych = „brak danych” (obniża ocenę, dodaje ostrzeżenie), wykluczają tylko dane wprost sprzeczne z wymaganiem.

## 9. Znane ograniczenia

- **Dane:** tylko to, co jest w bazie (GAK + kolejne źródła importu). Większość danych GAK nie podaje dostępności, `indoor` ani języka, więc filtry `indoor`, `audience` i `lang` **odrzucają wydarzenia z nieznaną wartością**. Agent powinien wtedy zaproponować wyszukiwanie bez filtra.
- **Wydarzenia bez współrzędnych** nie pojawiają się przy wyszukiwaniu z dzielnicą lub punktem (filtr promienia ich nie widzi). Bez `district` są widoczne.
- **Odległość** liczymy w linii prostej. **Czas dojazdu** w planie to szacunek bez rozkładu jazdy: droga = linia prosta × 1,3, pieszo 4,5 km/h (3 km/h przy wolnym tempie), dalej komunikacją 18 km/h + 8 min. Do sprawdzenia trasy służy `mapsUrl` (Google Maps).
- **Plan dnia potrzebuje godziny i współrzędnych.** Wydarzenia z `timeKnown: false` i bez `venue.lat/lng` nie trafiają do harmonogramu (są w `stats.rejected`). Na 1.12 plik `events_trojmiasto.json` nie ma współrzędnych (502 wydarzenia), więc do czasu ponownego importu z geokodowaniem plany składają się głównie z wydarzeń GAK.
- **Pogoda:** Open-Meteo dla jednego punktu (środek Gdańska), prognoza na 7 dni. Poza tym zakresem (i przy awarii) `weather: null` i agent nie mówi o pogodzie. W danych GAK `indoor` jest zawsze `null`, więc wariant na deszcz zwykle ma `indoorConfirmed: false` („brak danych, czy pod dachem”).
- **Dzielnice:** 34 oficjalne dzielnice + 7 węzłów (Gdańsk Główny, Wrzeszcz, Oliwa, Zaspa, Przymorze-Uniwersytet, Śródmieście SKM, Brama Wyżynna). Punkt dzielnicy to środek z OpenStreetMap, a nie konkretny przystanek. Odmiana („na Zaspie”, „z Oruni”) daje podpowiedź `didYouMean`, a nie automatyczne dopasowanie.
- **Opisy, tytuły i nazwy miejsc** są w oryginale (zwykle po polsku) – także przy `replyLang=en/uk`. Nasze teksty (ramki zdań, „brak danych”, ceny, dni, pogoda) tłumaczymy statycznym słownikiem (`agent/AgentText.java`), bez zewnętrznego tłumacza. Jeśli model streszcza opis w innym języku, robi to sam – stąd instrukcja w prompcie, żeby opierał się wyłącznie na polach odpowiedzi. Komunikaty walidacji samego plannera (np. „Nieznane needs”) zostają po polsku – model je rozumie, nie czyta ich rozmówcy.
- **Limiter** trzyma stan w pamięci jednej instancji: restart go zeruje, a przy kilku instancjach każda liczy osobno. IP pochodzi z `X-Forwarded-For` i da się je podrobić. Przed nadużyciem chroni wtedy limit dzienny.
- **Narzędzia agenta** nie mają limitu: wołają je serwery ElevenLabs, a tylko czytają z bazy (`make_plan` też niczego nie zapisuje; liczy plan w pamięci, zwykle < 100 ms + do 2 s na prognozę przy pierwszym wywołaniu). Przy publicznym demo warto ewentualnie dodać limit na poziomie hostingu lub Cloudflare.
- **Format narzędzi:** zgodny z dokumentacją ElevenLabs z 1.12.2026. Parametry query w panelu są pokazane tylko na zrzutach, więc pierwsze wywołanie trzeba sprawdzić w zakładce *Conversations → Tool calls*.

## 10. Język odpowiedzi `replyLang` – dla Neon: co zmienić w panelu

**Po co:** persona Olena (Przymorze) mówi lepiej po ukraińsku i angielsku niż po polsku. Wcześniej agent dostawał z narzędzi polskie zdania i tłumaczył je w locie (ryzyko przekłamań cen i godzin). Teraz backend sam zwraca nasze teksty po angielsku albo ukraińsku – ze statycznego słownika (`backend/.../agent/AgentText.java`), bez zewnętrznego tłumacza i bez LLM.

**Kontrakt**
- `replyLang`: `pl` (domyślnie) | `en` | `uk`. Backend przyjmuje też warianty, które może podać model: `ua`, `ukr`, `ukrainian`, `ukraiński`, `українська`, `uk-UA`, `english`, `angielski`, `en-GB`… Nieznana wartość = `pl`, bez błędu.
- `search_events`, `get_event_details`: parametr **query** `replyLang` (w `get_event_details` działa też alias `lang`).
- `make_plan`: pole **body** `replyLang`; wraca w `nextParams.replyLang`, więc zmiany planu zostają w tym samym języku.
- Tłumaczymy WYŁĄCZNIE nasze teksty: `spoken`, `when`, `price`, `category`, `indoor`, `accessibility`, `registration`, `forWhom`, `languages`, dojazd, przerwy, `notes`, `planB`, `weather`, `adjustments`, `note`, `didYouMean`-zdania i błędy `400` z naszych parserów. **Tytuły, opisy, nazwy miejsc i dzielnic zostają w oryginale.**
- `replyLang` **nie zmienia doboru wydarzeń**. `lang` = preferowane języki samych wydarzeń (filtr w `search_events`, wyższa ocena w `make_plan`) – podawaj go tylko, gdy rozmówca prosi o wydarzenia w swoim języku. Celowo nie łączymy tych parametrów: w danych prawie żadne wydarzenie nie ma języka ukraińskiego, więc automatyczny `lang=uk` tylko dokładałby ostrzeżenia „język wydarzenia: brak danych” i karał wydarzenia polskojęzyczne.
- Polecenia `command` w `make_plan` działają po polsku, angielsku i ukraińsku (lista w [§2.4](#24-make_plan)); `adjustments` przychodzą w języku `replyLang`.
- Przy `replyLang=pl` odpowiedzi są takie jak wcześniej (jedyna zmiana: „Plan na środę…” zamiast błędnego „Plan na środa…”).

**Kroki w panelu ElevenLabs (Neon)**
1. **Tools → `search_events`:** dodaj parametr query `replyLang` (string, *Value type: LLM prompt*), opis: „Język rozmowy: pl, en albo uk. Teksty odpowiedzi (when, price, note…) przyjdą w tym języku; tytuły i miejsca zostają w oryginale. Nie filtruje wydarzeń.” Zmień też opis `lang` na: „FILTR języka samych wydarzeń… Tylko gdy rozmówca prosi o wydarzenia w danym języku.” (gotowe JSON-y w §2.3).
2. **Tools → `get_event_details`:** dodaj parametr query `replyLang` (jak wyżej).
3. **Tools → `make_plan`:** dodaj pole body `replyLang` (string) z opisem z [§2.4](#24-make_plan); zaktualizuj opis `lang` i `command`.
4. **System prompt:** podmień blok o języku rozmowy na wersję z [§3](#3-prompt-systemowy) (punkty o `replyLang`, czytaniu tytułów w oryginale i wyjaśnianiu ich WYŁĄCZNIE na podstawie pól odpowiedzi) oraz zdanie o `nextParams` w bloku PLAN DNIA.
5. **Ustawienia języka agenta:** w ustawieniach agenta ElevenLabs (sekcja dotycząca języka) dodaj ukraiński i angielski jako języki dodatkowe obok polskiego i – jeśli jest dostępne – włącz automatyczne wykrywanie języka rozmówcy (w ElevenLabs bywa to osobne narzędzie systemowe do przełączania języka). Dzięki temu rozpoznawanie mowy i głos (TTS) też przełączą się na język rozmówcy. Dokładne nazwy przełączników mogą się różnić między wersjami panelu – szukaj ustawień „language” / „additional languages” / „language detection”. Sprawdź, czy wybrany głos i model TTS obsługują ukraiński (modele wielojęzyczne tak).
6. **Opcjonalnie – pierwsza wiadomość:** można dodać wersje pierwszej wiadomości dla języków dodatkowych, np. UK: „Привіт! Допоможу знайти, що робити сьогодні в Гданську. Звідки ви вирушаєте і скільки маєте часу?”, EN: „Hi! I'll help you find something to do in Gdańsk today. Where are you starting from and how much time do you have?”
7. **Test:** scenariusz Oleny z [§5](#5-scenariusze-testowe--4-persony) po ukraińsku. W *Conversations → Tool calls* sprawdź, że wywołania mają `replyLang=uk`, a `spoken` przychodzi cyrylicą.

**Przykład** (prawdziwe dane, środa 2.12, Olena: start Przymorze, 12–20, `replyLang=uk`):
```json
{
  "spoken": "План на середу, 2 грудня, старт: Przymorze – 2 пункти. Спочатку о 17:00 «Cykl warsztatów tańca współczesnego z Natalią Murawską» (Klub ŻAK, 45–135 злотих), наостанок о 19:00 «Gimnastyka Słowiańska» (Fundacja Akademia Molki, 350 злотих). Час дороги орієнтовний, а деталі й посилання є біля кожного пункту.",
  "items": [
    { "type": "event", "time": "19:00–20:00 (орієнтовне завершення)", "title": "Gimnastyka Słowiańska", "price": "350 злотих",
      "travel": "приблизно 15 хвилин громадським транспортом (орієнтовно)",
      "notes": "джерело не вказує часу завершення – прийнято приблизно 60 хв (орієнтовно)", "…": "…" }
  ],
  "planB": "Якщо щось відпаде, є заміни, напр. замість «Cykl warsztatów tańca współczesnego z Natalią Murawską» – о 16:00 «Spotkania z Panią Bajką» (немає даних про ціну).",
  "weather": "Прогноз Open-Meteo на 12:00–20:00: ймовірність опадів до 23%, опадів у прогнозі немає, температура 0–1°C.",
  "adjustments": ["ближче", "без вечора", "коротше", "дешевше", "безкоштовно", "під дахом", "пізніше"],
  "nextParams": { "district": "Przymorze", "date": "2026-12-02", "fromHour": "12:00", "toHour": "20:00", "replyLang": "uk", "…": "…" }
}
```
To samo z `replyLang=en`: „Plan for Wednesday, December 2, starting from Przymorze – 2 stops. First at 17:00 “Cykl warsztatów tańca współczesnego z Natalią Murawską” (Klub ŻAK, 45–135 zloty), and finally at 19:00 “Gimnastyka Słowiańska” (Fundacja Akademia Molki, 350 zloty). Travel times are estimates, and details and links are next to each stop.”

`search_events` z `replyLang=uk`: `"when": "середа, 2 грудня, 17:20"`, `"price": "30–45 злотих"`, `"category": "спорт"`, `"accessibility": "немає даних про доступність"`, tytuł „Joga na stres” bez zmian.

## 11. Planowanie dnia, „Wybieram się” i „Mój dzień” (narzędzia z kontem)

Agent rozmawia; backend wyszukuje, układa i sprawdza plan (godziny wydarzeń, nakładanie, budżet). Agent nie przekazuje listy punktów – tylko `planId` szkicu, więc nie może dopisać wymyślonego wydarzenia, ceny ani adresu.

### 11.1 Tożsamość użytkownika (bez ufania modelowi)
1. Zalogowany frontend pobiera `GET /api/elevenlabs/signed-url` z nagłówkiem `Authorization`. Backend zwraca `signedUrl` i `userToken` (losowy, ważny 3 h, backend trzyma tylko skrót SHA-256).
2. Frontend przekazuje go jako zmienną dynamiczną `secret__user_token` (zmienne `secret__*` trafiają tylko do nagłówków webhooków, model ich nie widzi). Gość dostaje pusty tekst.
3. Narzędzia z §11.2 wysyłają nagłówek `X-Agent-Session` jako zmienną dynamiczną (`{"variable_name": "secret__user_token"}` – zwykły tekst `{{...}}` w nagłówku NIE jest podstawiany). Backend ustala z niego użytkownika; żadne narzędzie nie przyjmuje `userId`. Brak lub nieważny token → `401` z polem `detail` do przeczytania.

Inne zmienne dynamiczne: `today` (RRRR-MM-DD), `plan_date` (dzień wybrany w „Zaplanuj”), `conversation_mode` (`plan_day` albo `general`), `user_status` (`guest` albo `logged_in`; gość planuje dzień w panelu rozmowy – plan w localStorage, narzędzia klienta `add_event_to_guest_plan`, `remove_event_from_guest_plan`, `get_guest_plan`). W panelu dodaj je z wartościami domyślnymi (`secret__user_token` pusty), inaczej start bez zmiennych się nie uda.

### 11.2 Narzędzia
| Narzędzie | Metoda i adres | Zapisuje? |
|---|---|---|
| `get_user_preferences` | `GET /api/agent/me/preferences` | nie |
| `generate_day_plan` | `POST /api/agent/day-plans/generate` | szkic (DRAFT) |
| `save_day_plan` | `POST /api/agent/day-plans` `{planId}` | akceptuje plan |
| `get_day_plan` | `GET /api/agent/day-plans?date=` | nie |
| `add_event_to_my_day` | `POST /api/events/{eventId}/participation` | tak – ten sam endpoint co przycisk |
| `remove_event_from_my_day` | `DELETE /api/events/{eventId}/participation` | tak |
| `search_events`, `get_event_details` | bez zmian (§2) | nie |

Definicje JSON: [elevenlabs/day-plan-tools.json](elevenlabs/day-plan-tools.json). Kontrakt planu: [DAY_PLANS_API.md](DAY_PLANS_API.md).

### 11.3 Konfiguracja krok po kroku
1. Backend musi być dostępny publicznie przez HTTPS (wdrożenie albo tunel, np. `cloudflared tunnel --url http://localhost:8080`).
2. `node docs/elevenlabs/create-day-plan-tools.mjs https://<adres-backendu>` tworzy narzędzia (klucz z `backend/.env`); z `--attach` od razu dopina je do agenta `ELEVENLABS_AGENT_ID`. Ręcznie: *Tools → Add tool → Webhook*, pola z JSON-a, w *Headers* `X-Agent-Session` typu *Dynamic variable* = `secret__user_token`. Przy pierwszym imporcie sprawdź, czy panel pokazuje nagłówek jako zmienną dynamiczną.
3. Dodaj zmienne dynamiczne z §11.1 i fragment promptu z §11.4.
4. Test: zalogowany, „Zaplanuj → Zaplanuj z agentem”, poproś o plan, powiedz „zapisz” – plan pojawi się jako „Zapisany” bez przeładowania strony.

### 11.4 Fragment promptu systemowego
```
PLANOWANIE DNIA I MÓJ DZIEŃ
Dziś jest {{today}}. Gdy conversation_mode = plan_day, rozmówca planuje dzień {{plan_date}}.
1. Najpierw wywołaj get_user_preferences. Nie pytaj o to, co już wiesz.
2. Dopytaj krótko tylko o brakujące: godziny, skąd rusza, z kim idzie, budżet.
3. Wywołaj generate_day_plan i przeczytaj spoken. Nie dodawaj wydarzeń, godzin, cen ani adresów spoza odpowiedzi; posiłki to przerwy – nie polecaj lokali.
4. Zmiany: generate_day_plan z planId i command (albo nowymi godzinami lub budżetem).
5. save_day_plan TYLKO po wyraźnym "tak, zapisz". Sukces ogłoś dopiero, gdy odpowiedź ma status=ACCEPTED.
6. "Wybieram się na X": ustal jedno konkretne wydarzenie (search_events; przy kilku pasujących dopytaj), potem add_event_to_my_day z jego id i przeczytaj message. Usuwanie: remove_event_from_my_day.
7. Odpowiedź 401: powiedz, że do tego trzeba być zalogowanym w aplikacji. Nie ponawiaj.
8. KARTY W APLIKACJI (zawsze, także dla zalogowanego): gdy polecasz wydarzenia z search_events, w tej samej turze wywołaj display_recommended_events z ich id, w kolejności, w jakiej je opisujesz. Gdy przedstawiasz plan z generate_day_plan lub get_day_plan, wywołaj display_recommended_events z eventId punktów typu EVENT. Mów krótko, nie odczytuj całych list – szczegóły są na kartach. Nigdy nie czytaj identyfikatorów na głos.
9. GOŚĆ (user_status = {{user_status}}): gdy user_status = guest, plan dnia jest w panelu po lewej stronie, zapisany w tej przeglądarce. Do dodawania używaj add_event_to_guest_plan, do usuwania remove_event_from_guest_plan, do sprawdzenia get_guest_plan. Nie wywołuj wtedy add_event_to_my_day, remove_event_from_my_day, generate_day_plan ani save_day_plan i nie mów, że trzeba się zalogować, żeby planować. Gdy user_status = logged_in – zasady 1–8 bez zmian.
10. JĘZYK INTERFEJSU: rozmówca korzysta z aplikacji w języku {{ui_language}} ({{ui_language_name}}). Mów w tym języku od pierwszej wypowiedzi (chyba że rozmówca wyraźnie przejdzie na inny) i przekazuj replyLang={{ui_language}} do search_events, get_event_details i make_plan. Nazwy wydarzeń, miejsc, ulic i dzielnic czytaj w oryginale. Gdy w trakcie rozmowy dostaniesz informację, że użytkownik przełączył język aplikacji – od następnej wypowiedzi mów w nowym języku i używaj nowego replyLang.
```

### 11.5 Język interfejsu (PL / EN) – przełącznik w aplikacji

- Frontend przy starcie rozmowy wysyła zmienne dynamiczne `ui_language` (`pl` | `en`) i `ui_language_name` (`Polish` | `English`); punkt 10 promptu każe agentowi mówić w tym języku i przekazywać `replyLang` do narzędzi (teksty backendu przychodzą wtedy po angielsku, nazwy własne w oryginale).
- Zmiana języka w trakcie rozmowy: frontend wysyła `sendContextualUpdate` z informacją o nowym języku – bez restartu sesji i bez utraty historii.
- Opcjonalnie override języka i pierwszej wiadomości (rozpoznawanie mowy i TTS od razu w języku interfejsu): skrypt `node docs/elevenlabs/update-agent-prompt.mjs <adres>` włącza w agencie overrides `language` i `first_message`, a potem we `frontend/.env.local` ustaw `VITE_ELEVENLABS_LANGUAGE_OVERRIDE=true`. Bez włączonych overrides w agencie ElevenLabs odrzuca połączenie z override – dlatego flaga jest domyślnie wyłączona. Agent musi mieć angielski jako język dodatkowy (§10, krok 5).
