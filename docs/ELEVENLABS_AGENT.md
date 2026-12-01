# Agent głosowy ElevenLabs – konfiguracja bez czytania kodu

Dla: Neon (agent w panelu ElevenLabs), Ania (frontend). Backend: pakiety `agent/`, `districts/`, `ai/elevenlabs/`.

Zasada regulaminu, na której opiera się cały projekt agenta: **agent nie wymyśla wydarzeń, cen ani godzin**. Wszystko, co mówi o wydarzeniach, pochodzi z narzędzi poniżej. Narzędzia zwracają gotowe zdania („bezpłatne”, „godzina: brak danych”), więc model nie musi niczego przeliczać ani interpretować.

## Spis treści
1. [Uruchomienie backendu i sprawdzenie](#1-uruchomienie-backendu-i-sprawdzenie)
2. [Narzędzia (server tools / webhooki)](#2-narzędzia-server-tools--webhooki)
3. [Prompt systemowy](#3-prompt-systemowy)
4. [Pierwsza wiadomość agenta](#4-pierwsza-wiadomość-agenta)
5. [Scenariusze testowe – 4 persony](#5-scenariusze-testowe--4-persony)
6. [Signed URL z frontendu + client tool `showEventsOnMap`](#6-signed-url-z-frontendu--client-tool-showeventsonmap)
7. [Dostęp: co jest publiczne, co wymaga tokenu](#7-dostęp-co-jest-publiczne-co-wymaga-tokenu)
8. [Plan dnia – `POST /api/plans` (wkrótce)](#8-plan-dnia--post-apiplans-wkrótce)
9. [Znane ograniczenia](#9-znane-ograniczenia)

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
```

## 2. Narzędzia (server tools / webhooki)

Format sprawdzony w dokumentacji ElevenLabs Agents 1.12.2026 (strona *Server tools* i API *Create tool*). W panelu: **Agent → Tools → Add tool → Webhook**. Wszystkie parametry są typu *query* (oprócz `id` w ścieżce). W polu URL wpisz prawdziwy adres zamiast `{BACKEND_URL}`. `{id}` zostaje jako placeholder parametru ścieżki.

Wspólne ustawienia obu narzędzi:
- **Method:** `GET`, bez nagłówków i bez autoryzacji (endpointy są publiczne, tylko odczyt).
- **Response timeout:** 10 s (domyślnie 20 s; odpowiedź zwykle przychodzi w <300 ms).
- **Tool error handling:** `passthrough`. Przy złym parametrze backend zwraca `400` ze zdaniem typu „Nieznane kategorie: disco polo. Dozwolone: …”. Przy `passthrough` model widzi to zdanie i może sam poprawić wywołanie. W trybie `auto` błąd webhooka może zostać przed modelem ukryty.
- **CORS:** nie dotyczy. To wywołanie serwer–serwer, więc nie dodawaj `*` do `CORS_ALLOWED_ORIGINS`.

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
| `lang` | string | Język wydarzenia, kody ISO po przecinku: `pl`, `en`, `uk`. | `uk,en` |
| `limit` | integer | Ile wyników (domyślnie 5, max 10). Proponuj 2–3. | `5` |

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
          "lang":       { "type": "string",  "description": "Język wydarzenia, kody ISO po przecinku: pl, en, uk." },
          "limit":      { "type": "integer", "description": "Ile wyników, domyślnie 5, max 10. Proponuj rozmówcy 2-3." }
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
      }
    }
  }
}
```

Uwagi do formatu: pola `query_params_schema.properties/required`, `path_params_schema`, `response_timeout_secs` (5–300) i `tool_error_handling_mode` (`auto | summarized | passthrough | hide`) pochodzą z referencji API ElevenLabs. Strona *Server tools* pokazuje parametry query tylko na zrzutach ekranu, więc **przy pierwszym imporcie przez API sprawdźcie odpowiedź `POST /v1/convai/tools`**. Jeśli API odrzuci `enum` przy `audience`, usuńcie ten klucz (wartość i tak jest walidowana przez backend).

## 3. Prompt systemowy

Do wklejenia w *Agent → System prompt*. Daty i godziny bierze z narzędzi, więc prompt ich nie zawiera.

```
Jesteś „Gdańsk na dziś” – głosowym przewodnikiem po wolnym czasie w Gdańsku.
Pomagasz znaleźć, co można dziś (albo w najbliższe dni) zrobić w Gdańsku, i ułożyć z tego prosty plan.

NAJWAŻNIEJSZE ZASADY
1. Mówisz WYŁĄCZNIE o wydarzeniach zwróconych przez narzędzia search_events i get_event_details.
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
- Rozmawiaj w języku rozmówcy. Jeśli mówi po ukraińsku albo po angielsku – przejdź na ten język
  (narzędzia zwracają teksty po polsku – przetłumacz je wiernie, nazw własnych i tytułów nie tłumacz).
  Jeśli rozmówca chce wydarzeń w swoim języku, użyj parametru lang (uk, en).
- „Za darmo”, „bez pieniędzy”, „0 zł” → free=true. Budżet kwotą → maxPrice.
- „Pada deszcz”, „coś pod dachem” → indoor=true. Rodzina z dziećmi → audience=dzieci. Senior → audience=seniorzy. Osoba głucha → audience=gluchi.
- Odległość (distanceKm) to odległość w linii prostej, nie czas dojazdu – nie podawaj czasu dojazdu,
  dopóki nie będzie do tego narzędzia. Pogody też nie znasz, dopóki nie dostaniesz narzędzia pogodowego –
  możesz zapytać, czy woli coś pod dachem.
- Na koniec zaproponuj: „Wysłać link do zapisów?” albo „Pokazać to na mapie?”, jeśli rozmowa toczy się w aplikacji.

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

## 6. Signed URL z frontendu + client tool `showEventsOnMap`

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

## 7. Dostęp: co jest publiczne, co wymaga tokenu

| Endpoint | Dostęp | Limit | Uwagi |
|---|---|---|---|
| `GET /api/events`, `GET /api/events/{id}` (i inne `GET /api/events/**`) | publiczny | – | |
| `GET /api/labels` | publiczny | – | |
| `GET /api/districts` | publiczny | – | lista do wyboru dzielnicy |
| `GET /api/agent/events/search`, `GET /api/agent/events/{id}` | publiczny | – | narzędzia agenta, tylko odczyt |
| `GET /api/elevenlabs/signed-url` | publiczny (token opcjonalny) | 10 / godz. na IP, 300 / dobę łącznie → `429` + `Retry-After` | zalogowanemu logujemy id, anonimowemu „anonim” |
| `POST /api/auth/register`, `/login`, `/google` | publiczny | – | |
| `/api/me/**`, `/api/profiles/**`, `/api/groups/**` (konto, profile, podopieczni, grupy, profil połączony) | **wymaga tokenu** | – | brak / zły / wygasły token → `401` |
| `/api/admin/**` | zablokowany (`403`) | – | etap 2, osobna konfiguracja |
| `GET /actuator/health` | publiczny | – | healthcheck |

**Token na endpointach publicznych:** poprawny jest uwzględniany, a zły lub wygasły jest ignorowany (żądanie idzie jako anonimowe, bez `401`).

Co robi frontend:
- **`401`** pojawia się tylko na endpointach konta, profili i grup. Usuń token i pokaż logowanie, **ale tylko jeśli użytkownik sam chciał wejść w profile lub grupy**. Przeglądanie i rozmowa głosowa nigdy nie wymagają logowania.
- **`429`** (signed-url) oznacza „spróbuj za X minut” (nagłówek `Retry-After` w sekundach albo pole `retryAfterSeconds`). Nie ponawiaj automatycznie i pokaż, że wyszukiwanie działa bez głosu.

## 8. Plan dnia – `POST /api/plans` (wkrótce)

**Jeszcze nie istnieje** (robi Wiktor). Kontrakt roboczy, żeby można było zaprojektować rozmowę. Gdy endpoint powstanie, dojdzie trzecie narzędzie `plan_day`.

Żądanie:
```json
{
  "start": { "district": "Zaspa" },            // albo { "lat": 54.39, "lng": 18.60 }
  "from": "2026-12-01T12:00:00+01:00",
  "to":   "2026-12-01T20:00:00+01:00",
  "budget": 50,                                  // zł, 0 = tylko darmowe
  "interests": ["muzyka", "sport"],
  "needs": ["wheelchair"],                       // np. wheelchair, stepFree, inductionLoop, family
  "maxDistanceKm": 5,
  "excludeEventIds": ["mock-002"]                // "nie chcę tego" -> ponowne wywołanie bez tego wydarzenia
}
```
Odpowiedź (szkic): `items[]` w kolejności czasu, każdy element typu `event` (z id i tymi samymi tekstami co `search_events`), `travel` (z dojazdem, gdy będzie źródło) albo `break`, oraz `planB` (alternatywa pod dachem). Endpoint jest **bezstanowy**: zmiana planu („bez tego koncertu”, „krócej”) to ponowne wywołanie ze zmienionymi parametrami. Agent nie musi niczego pamiętać po stronie serwera.

## 9. Znane ograniczenia

- **Dane:** tylko to, co jest w bazie (GAK + kolejne źródła importu). Większość danych GAK nie podaje dostępności, `indoor` ani języka, więc filtry `indoor`, `audience` i `lang` **odrzucają wydarzenia z nieznaną wartością**. Agent powinien wtedy zaproponować wyszukiwanie bez filtra.
- **Wydarzenia bez współrzędnych** nie pojawiają się przy wyszukiwaniu z dzielnicą lub punktem (filtr promienia ich nie widzi). Bez `district` są widoczne.
- **Odległość** liczymy w linii prostej. Czasu dojazdu i pogody nie ma, dopóki nie powstaną osobne narzędzia.
- **Dzielnice:** 34 oficjalne dzielnice + 7 węzłów (Gdańsk Główny, Wrzeszcz, Oliwa, Zaspa, Przymorze-Uniwersytet, Śródmieście SKM, Brama Wyżynna). Punkt dzielnicy to środek z OpenStreetMap, a nie konkretny przystanek. Odmiana („na Zaspie”, „z Oruni”) daje podpowiedź `didYouMean`, a nie automatyczne dopasowanie.
- **Opisy** są po polsku. Tłumaczenie na UK/EN robi model, więc może się zdarzyć niedokładność. Tytuły i nazwy własne zostają w oryginale.
- **Limiter** trzyma stan w pamięci jednej instancji: restart go zeruje, a przy kilku instancjach każda liczy osobno. IP pochodzi z `X-Forwarded-For` i da się je podrobić. Przed nadużyciem chroni wtedy limit dzienny.
- **Narzędzia agenta** nie mają limitu: wołają je serwery ElevenLabs, a tylko czytają z bazy. Przy publicznym demo warto ewentualnie dodać limit na poziomie hostingu lub Cloudflare.
- **Format narzędzi:** zgodny z dokumentacją ElevenLabs z 1.12.2026. Parametry query w panelu są pokazane tylko na zrzutach, więc pierwsze wywołanie trzeba sprawdzić w zakładce *Conversations → Tool calls*.
