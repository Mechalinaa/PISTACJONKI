# API planu dnia – kontrakt dla frontendu i agenta

Dla: Ania (frontend: plan, mapa, przyciski zmian), Neon (agent głosowy – narzędzie `make_plan`, [ELEVENLABS_AGENT.md §2.4](ELEVENLABS_AGENT.md#24-make_plan)).
Kod: `backend/.../planner/` (logika w czystej Javie), `backend/.../weather/` (prognoza), `backend/.../agent/AgentPlan*` (narzędzie agenta).

Planer odpowiada na pytanie „mam trochę czasu – co mogę dziś zrobić w Gdańsku?” i układa **harmonogram dnia** z prawdziwych wydarzeń z bazy: godziny, dojazd, przerwy i plan B na deszcz.

## Spis treści
1. [Najważniejsze zasady](#1-najważniejsze-zasady)
2. [`POST /api/plans` – żądanie](#2-post-apiplans--żądanie)
3. [Odpowiedź](#3-odpowiedź)
4. [Jak układamy plan](#4-jak-układamy-plan)
5. [Pogoda i plan B](#5-pogoda-i-plan-b)
6. [`POST /api/plans/adjust` – zmiana planu poleceniem](#6-post-apiplansadjust--zmiana-planu-poleceniem)
7. [Statystyki i pusty plan](#7-statystyki-i-pusty-plan)
8. [Błędy](#8-błędy)
9. [Wskazówki dla frontendu](#9-wskazówki-dla-frontendu)
10. [Plan dla profilu lub grupy](#10-plan-dla-profilu-lub-grupy)
11. [`POST /api/plans/text` – plan jako zwykły tekst](#11-post-apiplanstext--plan-jako-zwykły-tekst)

---

## 1. Najważniejsze zasady

- **Tylko prawdziwe dane.** Każde wydarzenie w planie pochodzi z bazy i ma `url` (link do źródła). Planer nie wymyśla wydarzeń, cen, godzin, udogodnień ani lokali (przerwa na posiłek to tylko czas, bez wskazania miejsca).
- **`null` = źródło nie podaje.** Pokazujemy „brak danych”, nigdy „nie” ani „0 zł”. Braki danych **obniżają ocenę i dodają ostrzeżenie** (`warnings`); wydarzenie odpada tylko wtedy, gdy dane **wprost** kłócą się z wymaganiem (np. `accessibility.wheelchair: false` przy `needs: ["wheelchair"]`).
- **Szacunki są oznaczone.** Dojazd (`travel`, zawsze `estimated: true`), koniec wydarzenia, którego źródło nie podaje (`endEstimated: true`), i czas wizyty na wystawie trwającej cały dzień albo w godzinach otwarcia (`flexible: true`, w `warnings` „czas wizyty przyjęto ok. 75 min (szacunek)”) to szacunki. Pole `note` w odpowiedzi o tym przypomina.
- **Bezstanowo.** Nic nie zapisujemy. Odpowiedź zawiera znormalizowane żądanie (`request`); zmiana planu = wysłanie go ponownie ze zmianą (albo `POST /api/plans/adjust` z poleceniem).
- **Bez logowania.** Oba endpointy są publiczne. Daty w strefie `Europe/Warsaw` z offsetem (`2026-12-01T14:00:00+01:00`).

---

## 2. `POST /api/plans` – żądanie

Body JSON; **każde pole jest opcjonalne** (puste body `{}` albo brak body = plan od teraz do 22:00, bez punktu startu).

| Pole | Typ | Domyślnie | Znaczenie |
|---|---|---|---|
| `start` | `{district}` albo `{lat, lng}` | brak | Skąd rusza. `district` jak w `GET /api/districts` (np. `Orunia`, `Wrzeszcz`, `Morena`, `dworzec`); nieznana nazwa = `400` z `didYouMean`. `lat`+`lng` mają pierwszeństwo. Bez startu: bez dojazdu do 1. punktu i bez limitu odległości. |
| `from` | ISO 8601 | teraz, zaokrąglone w górę do 15 min; gdy podano tylko `to` na inny dzień – 10:00 tego dnia | Początek okna. |
| `to` | ISO 8601 | 22:00 dnia `from` (gdy `from` ≥ 22:00 – północ) | Koniec okna. Okno najwyżej 24 h. |
| `budget` | liczba (zł) | bez limitu | **Suma** `price.min` wydarzeń ≤ budżet. `0` = tylko potwierdzone darmowe (`price.isFree: true`). Przy budżecie wydarzenia z nieznaną ceną odpadają (`unknownPrice`). |
| `interests` | string[] | `[]` | Słowa po polsku: kategorie i synonimy jak w `search_events` (`muzyka`, `koncert`, `kino`, `joga`, `spektakl`…) albo dowolne słowa porównywane z tytułem i tagami (`ceramika`, `jazz`). Nieznane słowo nie jest błędem. |
| `needs` | string[] | `[]` | `wheelchair`, `stepFree`, `inductionLoop`, `family`, `stroller`, `slowWalk`, `toilet`, `signLanguage` (polski język migowy). Rozumie też proste aliasy: `laska` → `slowWalk`, `wózek dziecięcy` → `stroller`, `dzieci` → `family`, `toaleta` → `toilet`, `pjm` / `język migowy` → `signLanguage`. |
| `maxDistanceKm` | liczba | 10 (gdy jest `start`) | Maks. odległość w linii prostej od startu. |
| `excludeEventIds` | string[] | `[]` | Wydarzenia, których nie chcemy („bez tego”). |
| `lang` | string[] | `[]` | Preferowane języki (`uk`, `en`, `pl`) – **podnoszą ocenę, nie wykluczają**. Źródła rzadko podają język (`languages: []`) – wtedy ostrzeżenie „język wydarzenia: brak danych”. |
| `audience` | string | brak | `dzieci` (łapie też rodzinne), `rodziny`, `mlodziez`, `dorosli`, `seniorzy`, `gluchi` – podnosi ocenę pasujących wydarzeń. |
| `indoorOnly` | bool | `false` | Tylko pod dachem (polecenie „pod dachem”), patrz [§5](#5-pogoda-i-plan-b). |
| `maxEvents` | 1–5 | 4 | Maks. liczba wydarzeń (polecenie „krócej” zmniejsza). |
| `profileIds` | UUID[] (≤ 50) | brak | Plan dla wybranych profili – **wymaga logowania**, patrz [§10](#10-plan-dla-profilu-lub-grupy). |
| `groupId` | UUID | brak | Plan dla grupy (wszyscy członkowie albo podzbiór z `profileIds`) – **wymaga logowania**, patrz [§10](#10-plan-dla-profilu-lub-grupy). |

Przykład (pani Krystyna, Orunia, chodzi o lasce, do 20 zł):
```json
{
  "start": { "district": "Orunia" },
  "from": "2026-12-01T13:00:00+01:00",
  "to": "2026-12-01T19:00:00+01:00",
  "budget": 20,
  "interests": ["spacer"],
  "needs": ["slowWalk"],
  "audience": "seniorzy"
}
```

---

## 3. Odpowiedź

| Pole | Znaczenie |
|---|---|
| `message` | Jedno zdanie: „Plan: 2 wydarzenia od 14:00 do 18:00.” albo – przy pustym planie – co poluzować ([§7](#7-statystyki-i-pusty-plan)). |
| `items[]` | Harmonogram w kolejności czasu. Każdy element ma `type` (`event` / `travel` / `break`), `start`, `end`. Elementy się nie nakładają. |
| `planB` | `replacements[]` (zamienniki per wydarzenie) i `rainVariant` (pełny plan pod dachem przy ryzyku deszczu albo `null`). |
| `weather` | `{summary, rainRisk, source}` albo `null` (prognoza wyłączona, awaria, dzień poza zakresem prognozy). |
| `stats` | Ilu kandydatów było i dlaczego odpadli ([§7](#7-statystyki-i-pusty-plan)). |
| `request` | Znormalizowane żądanie – wszystkie wartości domyślne wpisane, dzielnica rozwiązana na nazwę i punkt. **To wysyłasz przy zmianie planu.** |
| `adjustments[]` | Gotowe przyciski: `{label, command, eventId}` – `command` do `POST /api/plans/adjust`. Tylko warianty, które coś zmienią. |
| `note` | Przypomnienie, co jest szacunkiem. |
| `personalizedFor` | Imiona osób, dla których dopasowano plan (`["Ania", "Zosia"]`) – do „Plan dla: …”. `null` = plan anonimowy. |

### `type: "event"`
| Pole | Znaczenie |
|---|---|
| `start`, `end` | Czas pobytu w planie. Dla zwykłego wydarzenia = godziny ze źródła (z szacowanym końcem, gdy `endEstimated`). |
| `eventId`, `title`, `category` | Z bazy. Szczegóły: `GET /api/events/{eventId}`. |
| `eventStart`, `eventEnd` | Godziny wydarzenia **ze źródła**; `eventEnd: null` = źródło nie podaje końca. Przy `openingHours` – godziny otwarcia w dniu planu. |
| `endEstimated` | `true` = koniec przyjęty z tabeli długości ([§4](#4-jak-układamy-plan)) – pokaż „ok.”. |
| `flexible` | `true` = wydarzenie trwa dłużej (np. wystawa 10–18) albo to wystawa z godzinami otwarcia; `start`/`end` to proponowana wizyta 60–75 min (szacunek). |
| `openingHours` | **Pole addytywne.** Godziny otwarcia wystawy ze źródła `{from, to, days, text}` ([EVENTS_API.md](EVENTS_API.md#1-najważniejsze-zasady)), gdy wizyta jest w nich ułożona; wtedy `eventStart`/`eventEnd` = godziny otwarcia **tego dnia**. `null` = zwykłe wydarzenie. |
| `venue` | `{name, address, district, lat, lng}` jak w źródle. |
| `price` | `{text, min, max, isFree, raw}`; `text`: `bezpłatne` / `30 zł` / `20–30 zł` / `do 45 zł` / `płatne, brak danych o cenie` / `brak danych o cenie`. |
| `indoor`, `registrationRequired` | Jak w źródle (`null` = brak danych). |
| `url` | **Link do źródła – zawsze.** |
| `bookingUrl` | Link do zapisów/biletów ze źródła albo `null`. |
| `why` | Jedno zdanie: dlaczego to, np. `pasuje do: spacer; bezpłatne; 2,1 km od startu (w linii prostej); dla: seniorzy`. Tylko fakty z danych. |
| `warnings[]` | Braki i rzeczy do sprawdzenia, np. `dostęp dla wózków: brak danych w źródle, warto zadzwonić do organizatora`, `wymagane zapisy – link w bookingUrl`, `źródło nie podaje godziny zakończenia – przyjęto ok. 120 min (szacunek)`. |

### `type: "travel"`
`fromEventId` (`null` = z punktu startu), `toEventId`, `mode` (`walk` / `transit`), `distanceKm` (szacowana droga), `minutes`, `estimated: true`, `mapsUrl` (Google Maps z trasą i `travelmode`). Dojazd z punktu startu jest ustawiony tuż przed pierwszym wydarzeniem (z buforem), dojazd między wydarzeniami – zaraz po poprzednim.

### `type: "break"`
`minutes`, `reason`. Pojawia się przy luce ≥ 45 min (po dojeździe). W porze obiadu: „Przerwa na posiłek – czas wolny w okolicy następnego punktu (lokalu nie wskazujemy).”

### Przykład odpowiedzi
Dane testowe (`mock_events.json`), prognoza ze stuba: 60% szans na opad. Skrócone (`…`).
```json
{
  "message": "Plan: 2 wydarzenia od 14:00 do 18:00.",
  "items": [
    { "type": "travel", "start": "2026-12-01T13:27:00+01:00", "end": "2026-12-01T13:45:00+01:00",
      "fromEventId": null, "toEventId": "mock-004", "mode": "transit", "distanceKm": 2.8, "minutes": 18,
      "estimated": true, "mapsUrl": "https://www.google.com/maps/dir/?api=1&origin=54.31011,18.62925&destination=54.32850,18.62000&travelmode=transit" },
    { "type": "event", "start": "2026-12-01T14:00:00+01:00", "end": "2026-12-01T15:30:00+01:00",
      "eventId": "mock-004", "title": "Spacer z przewodnikiem po Oruni", "category": "spacer",
      "endEstimated": false, "flexible": false,
      "eventStart": "2026-12-01T14:00:00+01:00", "eventEnd": "2026-12-01T15:30:00+01:00",
      "venue": { "name": "Park Oruński – wejście główne", "address": "Orunia, Gdańsk", "district": "Orunia", "lat": 54.3285, "lng": 18.62 },
      "price": { "text": "bezpłatne", "min": 0, "max": 0, "isFree": true, "raw": "bezpłatnie" },
      "indoor": false, "registrationRequired": false,
      "url": "https://example.com/mock/event/004", "bookingUrl": null,
      "why": "pasuje do: spacer; bezpłatne; 2,1 km od startu (w linii prostej); dla: seniorzy",
      "warnings": ["na zewnątrz (wg źródła), a prognoza zapowiada opady"] },
    { "type": "travel", "start": "2026-12-01T15:30:00+01:00", "end": "2026-12-01T15:43:00+01:00",
      "fromEventId": "mock-004", "toEventId": "mock-005", "mode": "walk", "distanceKm": 0.6, "minutes": 13,
      "estimated": true, "mapsUrl": "…&travelmode=walking" },
    { "type": "event", "start": "2026-12-01T16:00:00+01:00", "end": "2026-12-01T18:00:00+01:00",
      "eventId": "mock-005", "title": "Popołudnie przy kawie i grach planszowych", "…": "…",
      "indoor": true, "why": "bezpłatne; 2,3 km od startu (w linii prostej); dla: seniorzy; pod dachem (wg źródła)", "warnings": [] }
  ],
  "planB": {
    "replacements": [
      { "forEventId": "mock-004", "alternatives": [
        { "eventId": "mock-010", "title": "Wystawa interaktywna – nauka dla każdego",
          "start": "2026-12-01T14:00:00+01:00", "end": "2026-12-01T15:15:00+01:00", "endEstimated": false,
          "venueName": "Hevelianum", "price": "20–30 zł", "indoor": true,
          "url": "https://example.com/mock/event/010", "why": "20–30 zł; 5,1 km od startu (w linii prostej); dla: seniorzy; pod dachem (wg źródła)" } ] }
    ],
    "rainVariant": {
      "reason": "Prognoza: średnie ryzyko deszczu – wariant tylko z wydarzeniami pod dachem (wg źródła).",
      "indoorConfirmed": true,
      "items": [ "… travel, event mock-010 (flexible: true, 14:00–15:15), travel, event mock-005 …" ]
    }
  },
  "weather": {
    "summary": "Prognoza Open-Meteo na 13:00–19:00: szansa opadów do 60%, opad do 0,4 mm/h, temperatura 3–5°C.",
    "rainRisk": "medium",
    "source": "https://api.open-meteo.com/v1/forecast?latitude=54.35&longitude=18.65&hourly=precipitation_probability,precipitation,temperature_2m&timezone=Europe%2FWarsaw&forecast_days=7"
  },
  "stats": { "candidates": 9, "eligible": 3, "scheduled": 2,
             "rejected": { "outsideWindow": 3, "tooFar": 2, "overBudget": 1 }, "truncated": false },
  "request": {
    "start": { "district": "Orunia-Św. Wojciech-Lipce", "lat": 54.310105, "lng": 18.629249 },
    "from": "2026-12-01T13:00:00+01:00", "to": "2026-12-01T19:00:00+01:00",
    "budget": 20, "interests": ["spacer"], "needs": ["slowWalk"], "maxDistanceKm": 10.0,
    "excludeEventIds": [], "lang": [], "audience": "seniorzy", "indoorOnly": false, "maxEvents": 4
  },
  "adjustments": [
    { "label": "Coś bliżej", "command": "bliżej", "eventId": null },
    { "label": "Krócej", "command": "krócej", "eventId": null },
    { "label": "Pod dachem", "command": "pod dachem", "eventId": null },
    { "label": "Później (+1 h)", "command": "później", "eventId": null },
    { "label": "Zamień: Spacer z przewodnikiem po Oruni", "command": "zamień mock-004", "eventId": "mock-004" },
    { "label": "Zamień: Popołudnie przy kawie i grach…", "command": "zamień mock-005", "eventId": "mock-005" }
  ],
  "note": "Czasy dojazdu (travel), długości wydarzeń z endEstimated=true i wizyty z flexible=true to szacunki. Godziny, ceny i udogodnienia pochodzą wyłącznie ze źródeł (url); null = źródło nie podaje."
}
```

---

## 4. Jak układamy plan

**Kandydaci:** wszystkie wydarzenia z bazy, które trwają w oknie `[from, to)` (do 500). Odrzucenia liczymy w `stats.rejected`:

| Powód | Kiedy |
|---|---|
| `excluded` | id jest w `excludeEventIds` |
| `unknownTime` | `timeKnown: false` bez `openingHours` – źródło podaje tylko datę; takie wydarzenie **nigdy** nie trafia do harmonogramu |
| `online` | `isOnline: true` |
| `noCoordinates` | brak `venue.lat/lng` – nie da się policzyć dojazdu |
| `outsideWindow` | zaczyna się przed `from` albo kończy (także szacunkowo) po `to`; nie dotyczy elastycznych. Wystawa z `openingHours`: nieczynna w dniu planu (poza okresem wystawy albo dzień tygodnia spoza `days`) albo w oknie zostaje < 30 min jej godzin otwarcia |
| `tooFar` | dalej niż `maxDistanceKm` od startu (linia prosta) |
| `overBudget` | cena ponad budżet (przy `budget: 0` – wszystko, co nie jest potwierdzone jako darmowe, a jest płatne) |
| `unknownPrice` | podano budżet, a źródło nie podaje ceny |
| `needsNotMet` | potwierdzone `false` dla potrzeby (np. `wheelchair: false`, `stepFree: false` przy wózku dziecięcym, `signLanguage: false` przy `signLanguage`, `familyFriendly: false` lub wiek min. ≥ 13 przy `family`) |
| `notIndoor` | przy „pod dachem”: patrz [§5](#5-pogoda-i-plan-b) |

**Długość wydarzenia bez `end`** (zawsze `endEstimated: true`): film, muzyka, teatr, taniec – 120 min; spotkanie, warsztaty, nauka, literatura, spacer, inne – 90 min; sport, wystawa – 60 min.

**Elastyczne sloty:** wydarzenie ze znanym końcem, które trwa ≥ 4 h albo obejmuje całe okno (wystawa 10–18), to wizyta 75 min (wystawa) lub 60 min, wstawiana w dowolną lukę (`flexible: true`).

**Wystawy z godzinami otwarcia (`openingHours`, EVENT_SCHEMA v4):** wystawa ma `timeKnown: false` (start/end = cały okres), ale gdy źródło podaje godziny otwarcia, planner układa **wizytę o elastycznej porze** w oknie `from`–`to` tego dnia (część wspólna z oknem planu). Warunki: dzień planu mieści się w okresie wystawy i – gdy źródło podaje `days` – jest na tej liście (`mon`…`sun`). Wizyta trwa 75 min (wystawa) albo 60 min – **szacunek**, w `warnings`: „godziny otwarcia wg źródła: 10:00–17:00; czas wizyty przyjęto ok. 75 min (szacunek)”. Przy `days: null` dodatkowo „godziny wg źródła – sprawdź, czy tego dnia otwarte”. Element ma `flexible: true`, `openingHours` ze źródła, a `eventStart`/`eventEnd` = godziny otwarcia tego dnia. Ocena jak dla slotu elastycznego (−1).

**Harmonogram:**
- bez nakładania się: koniec poprzedniego + dojazd + **bufor 10 min** (15 min przy `wheelchair`, `stroller`, `slowWalk`) ≤ start następnego; ten sam bufor przed pierwszym wydarzeniem, gdy jest start;
- najwyżej `maxEvents` (domyślnie 4, max 5) wydarzeń, **jedno wystąpienie serii** (`seriesId`) i jedno wydarzenie o tym samym tytule (np. ten sam film w dwóch kinach, ta sama wystawa z dwóch ogłoszeń);
- suma `price.min` ≤ `budget`;
- **przerwy:** luka ≥ 45 min to element `break`. Gdy plan przechodzi przez porę obiadu (wydarzenie kończy się przed 14:30, a następne zaczyna po 13:00), między nimi musi być przerwa ≥ 45 min. Blok bez przerwy ≥ 45 min trwa najwyżej ok. 3–4 h (od początku pierwszego wydarzenia bloku, limit 240 min);
- wybór: maksymalna suma punktów wydarzeń minus koszt dojazdu (przeszukiwanie wiązkowe po slotach czasu). **Deterministycznie** – remisy rozstrzyga wcześniejszy start, potem mniejsze id;
- **wyraźna preferencja wygrywa:** gdy podano `lang` albo `audience` i choć jedno pasujące wydarzenie (w języku z `lang` / z grupą z `audience`) mieści się w oknie, wybieramy najlepszy plan, który je zawiera – jedno trafione wydarzenie nie przegrywa już z dwoma przeciętnymi;
- **wydarzenia dla innej grupy** (kary −6 z tabeli niżej) trafiają do planu i zamienników tylko wtedy, gdy bez nich plan byłby pusty.

**Dojazd (szacunek, `TravelEstimator`):** droga = odległość w linii prostej × 1,3. Do 1,2 km drogi – pieszo 4,5 km/h (3 km/h przy `slowWalk`, `wheelchair`, `stroller`, `family`). Dalej – komunikacją: 18 km/h + 8 min na dojście i czekanie. Ten sam punkt (< 50 m) – bez odcinka.

**Ocena (punkty)** – im więcej, tym chętniej planujemy: dopasowanie do `interests` (kategoria +6, słowo w tytule/tagach +3, a przy trafionej kategorii słowo już tylko +1; brak dopasowania przy podanych zainteresowaniach −2, chyba że pasuje język), darmowe +3, tanie względem budżetu do +2, nieznana cena −1, odległość −0,5/km (−0,8/km przy wolnym tempie), potrzeba potwierdzona +2 / brak danych −1, `audience` +5, język z `lang` +6 / brak danych −1 / inny −3, przy deszczu: pod dachem +3 / brak danych −1 / plener −5, szacowany koniec −0,5, slot elastyczny −1. Każde wydarzenie w planie dostaje +5 (dalekie wydarzenie jest lepsze niż pusty plan), a gdy osoba o coś prosiła (`interests`, `audience`, `lang`, `family`), wydarzenie, które nie pasuje do niczego z tego, tylko +2, każda minuta dojazdu −0,08 (przy `slowWalk`, `wheelchair`, `stroller`, `family`: −0,15 i dodatkowo −1,5 za każdy odcinek komunikacją – mniej przesiadek).

**Kary za niedopasowanie do osoby** (zawsze z ostrzeżeniem w `warnings`, nigdy wykluczenie – gdy nie ma nic innego, wydarzenie zostaje):

| Kara | Kiedy | Nie dotyczy |
|---|---|---|
| −6 „dla dzieci/młodzieży” | wydarzenie **skierowane** do młodych: `audience.groups` tylko z `dzieci`/`mlodziez`/`rodziny` **i** jeden ze śladów: grupa `mlodziez` lub `rodziny`, tag `audience:<grupa>:text` (fraza w opisie), tag `wiek:X-Y` z Y < 18, `audience.ageMin` podany przez źródło, `sourceCategory` „dla dzieci/młodzieży”. Samo `dzieci` bez śladów (np. ikona Trojmiasto.pl przy wystawie muzealnej) = „można z dziećmi” – bez kary | plan z `family`/`stroller` albo `audience` dzieci/rodziny/mlodziez (tam takie wydarzenia mają premię) |
| −6 „dla osób g/Głuchych” | `audience.groups` = `[gluchi]` (np. oprowadzanie w PJM). Wydarzenie z tłumaczeniem PJM, ale z innymi grupami odbiorców, nie jest karane | `needs` z `signLanguage` lub `inductionLoop`, `audience: gluchi` |
| −6 „dla dorosłych” | plan z dziećmi (`family`/`stroller`, `audience` dzieci/rodziny/mlodziez), a `audience.groups` bez `dzieci`/`mlodziez`/`rodziny` (np. `[dorosli]`) | `familyFriendly: true` |
| −6 „mniej pasuje do planu dla seniorów” | tylko przy `audience: seniorzy`: `ageMin` 16–49 („18+”), start od 21:00 lub koniec po 23:00 (także szacowany), impreza taneczna (`taniec`) od 19:00. Jedna kara niezależnie od liczby powodów | wydarzenia z grupą `seniorzy` / `seniorFriendly: true` |

---

## 5. Pogoda i plan B

**Prognoza:** Open-Meteo (bez klucza), punkt 54.35 / 18.65, godzinowo `precipitation_probability`, `precipitation`, `temperature_2m`, strefa `Europe/Warsaw`, najbliższe 7 dni. Timeout 2 s, wynik w pamięci 30 min (porażka – 2 min). Awaria, wyłączona pogoda (`app.weather.enabled=false`) albo dzień poza zakresem → `weather: null` i plan bez pogody.

**`rainRisk`** dla najgorszej godziny okna: `high` – szansa ≥ 70% albo opad ≥ 1 mm/h; `medium` – ≥ 50% albo ≥ 0,5 mm/h; `low` – poniżej; `null` – źródło nie podaje opadów.

**Przy `medium`/`high`:**
- główny plan woli wydarzenia pod dachem (punkty wyżej), a plenerowe mają ostrzeżenie „na zewnątrz (wg źródła), a prognoza zapowiada opady”;
- `planB.rainVariant` = pełny plan tylko z `indoor: true` (`indoorConfirmed: true`). Gdy takich nie ma – plan z wydarzeń **niepotwierdzonych jako plenerowe** (`indoor: null`), `indoorConfirmed: false` i ostrzeżenie „brak danych, czy pod dachem” przy każdym;
- `rainVariant: null`, gdy plan już jest w całości pod dachem;
- zamienniki pomijają wydarzenia potwierdzone jako plenerowe;
- wystawy z `openingHours` i `indoor: true` są dobrymi zamiennikami i składnikami wariantu na deszcz: wizytę da się przesunąć w dowolne miejsce ich godzin otwarcia.

**`indoorOnly: true`** (polecenie „pod dachem”) działa tak samo: najpierw tylko `indoor: true`; gdy nic się nie mieści – wydarzenia nie oznaczone jako plenerowe, a `message` mówi to wprost.

**`planB.replacements`:** dla każdego wydarzenia 1–2 zamienniki, które zaczynają się najwyżej 2 h przed/po nim i mieszczą się w tym samym miejscu planu (z dojazdami, buforem i budżetem); najpierw `indoor: true`, potem wyższa ocena. **Nie jest zamiennikiem:** wydarzenie już obecne w planie, inne wystąpienie tej samej serii (`seriesId`) ani to samo wydarzenie z innego źródła lub w innym miejscu (podobny tytuł: ≥ 80% słów krótszego tytułu w dłuższym, jednowyrazowy – identyczny). Dwa zamienniki jednego wydarzenia to zawsze dwa różne wydarzenia. Ta sama reguła obowiązuje w samym planie: jedno wydarzenie (np. ten sam film w dwóch kinach) najwyżej raz.

---

## 6. `POST /api/plans/adjust` – zmiana planu poleceniem

Body: `{ "request": <pole request z poprzedniej odpowiedzi>, "command": "<polecenie>" }`. Odpowiedź – nowy plan w tym samym formacie (z nowym `request`). Polecenia rozpoznaje deterministyczny parser (bez modelu językowego), wielkość liter i polskie znaki nie mają znaczenia.

| Polecenie | Co zmienia |
|---|---|
| `bliżej`, `coś bliżej` | `maxDistanceKm` = połowa mniejszej z wartości: obecny limit, odległość najdalszego wydarzenia w planie (min. 1 km). Wymaga `start`. |
| `bez wieczoru` | `to` = 18:00 (błąd, gdy plan zaczyna się po 17:30). |
| `krócej`, `mniej` | `maxEvents` = liczba wydarzeń w planie − 1; przy jednym wydarzeniu `to` − 2 h. |
| `taniej` | `budget` = połowa obecnego budżetu, a bez budżetu – połowa kosztu planu (w dół do pełnych zł). |
| `za darmo`, `darmowe`, `bez pieniędzy` | `budget` = 0. |
| `pod dachem`, `pada`, `deszcz` | `indoorOnly` = true. |
| `później` | `from` + 1 h. |
| `od 17`, `od 17:30`, `od godziny 15` | `from` = ta godzina dnia planu. |
| `bez <fragment tytułu>` | wydarzenia **z planu**, których tytuł pasuje (z polską odmianą: „bez koncertu jazzowego” → „Koncert jazzowy”), trafiają do `excludeEventIds`. Brak dopasowania = `400` z `planEventIds`. |
| `zamień <id>` | id trafia do `excludeEventIds` (planer wybierze coś innego). |

Nieznane polecenie → `400`, `code: "UNKNOWN_COMMAND"`, lista w `supportedCommands`.

```http
POST /api/plans/adjust
{ "request": { "start": { "district": "Orunia-Św. Wojciech-Lipce", "lat": 54.310105, "lng": 18.629249 },
               "from": "2026-12-01T13:00:00+01:00", "to": "2026-12-01T19:00:00+01:00", "budget": 20,
               "interests": ["spacer"], "needs": ["slowWalk"], "maxDistanceKm": 10.0, "excludeEventIds": [],
               "lang": [], "audience": "seniorzy", "indoorOnly": false, "maxEvents": 4 },
  "command": "bez spaceru" }
```
→ `request.excludeEventIds: ["mock-004"]`, w planie zamiast spaceru wystawa w Hevelianum (14:00–15:15) i kawa na Oruni (16:00).

Ten sam efekt da zwykłe `POST /api/plans` ze zmienionym `request` – `/adjust` tylko tłumaczy polecenie na zmianę pól.

---

## 7. Statystyki i pusty plan

`stats`: `candidates` (wydarzenia w oknie), `eligible` (po odrzuceniach), `scheduled` (w planie), `rejected` (powód → liczba, tylko niezerowe, powody z [§4](#4-jak-układamy-plan)), `truncated` (`true` = w oknie było > 500 wydarzeń).

Pusty plan to poprawna odpowiedź (`200`, `items: []`). `message` wymienia najczęstsze powody i co poluzować, np.:
> Nie udało się ułożyć planu. 102 wydarzenia ma w źródle tylko datę, bez godziny. 60 wydarzeń nie ma w źródle lokalizacji, więc nie da się policzyć dojazdu. 1 wydarzenie zaczyna się przed oknem albo kończy po nim – wydłuż okno (from/to).

Gdy w oknie nie ma żadnych wydarzeń, a później w bazie są – `message` podaje najbliższy dzień z wydarzeniami. `adjustments` przy pustym planie jest puste.

---

## 8. Błędy

`400` w formacie ProblemDetail z polem `code` (i ewentualnie dodatkowymi polami):

| `code` | Przyczyna | Dodatkowe pola |
|---|---|---|
| `INVALID_START` | sam `lat` bez `lng` (lub odwrotnie) | |
| `UNKNOWN_DISTRICT` | nieznana dzielnica | `didYouMean: ["Zaspa", …]` |
| `INVALID_TIME_WINDOW` | `from` ≥ `to` albo okno > 24 h | |
| `INVALID_PARAMETER` | nieznane `needs` / `audience`, zły kod `lang` | `supportedNeeds` (przy needs) |
| `UNKNOWN_COMMAND` | nieznane polecenie `/adjust` | `supportedCommands` |
| `INVALID_COMMAND` | polecenie nie ma sensu dla planu („bez wieczoru” wieczorem, „bez opery”, gdy jej nie ma) | `supportedCommands`, `planEventIds` |
| (bez `code`) | walidacja pól: `maxEvents` poza 1–5, `lat` poza zakresem, `budget` < 0, `/adjust` bez `request` | `errors: ["maxEvents: …"]` |

```json
{ "status": 400, "detail": "from musi być wcześniej niż to (…). Bez from/to plan liczymy od teraz do 22:00.", "code": "INVALID_TIME_WINDOW" }
```

---

## 9. Wskazówki dla frontendu

- **Oś czasu:** `items` w kolejności. `event` – karta z `title`, godziną (`endEstimated` → „ok. 17:30”), `venue.name`, `price.text`, `why`, `warnings` (jako uwagi), linkiem `url` („Źródło”) i `bookingUrl` („Zapisy”). `travel` – „🚶 13 min pieszo (szacunek)” / „🚌 18 min komunikacją (szacunek)” + link `mapsUrl`. `break` – `reason`.
- **Mapa:** punkt startu z `request.start`, przystanki z `items[type=event].venue.lat/lng` w kolejności, odcinki z `travel`. Ten sam kształt dla agenta: `mapPayload` z `make_plan` ([ELEVENLABS_AGENT.md §6](ELEVENLABS_AGENT.md#client-tool-showplanonmap--kontrakt-dla-ani)).
- **Przyciski zmian:** `adjustments[]` → `POST /api/plans/adjust` z `{ request: <ostatnie request>, command }`. Zawsze wysyłaj `request` z **ostatniej** odpowiedzi – zmiany się kumulują (np. „za darmo”, potem „bliżej”).
- **Plan B:** przy `planB.rainVariant` pokaż przełącznik „Wariant na deszcz”; przy `indoorConfirmed: false` – wyraźnie „brak danych, czy pod dachem”. Zamienniki (`replacements`) – „Zamiast tego…” przy wydarzeniu.
- **Pogoda:** `weather.summary` + link `weather.source`; `weather: null` → nic nie pokazuj (nie „brak deszczu”).
- **Pusty plan:** pokaż `message`; nie ma przycisków `adjustments`.
- **Wersja tekstowa (SMS / wydruk):** ten sam plan jako `text/plain` – `POST /api/plans/text?format=sms|print`, patrz [§11](#11-post-apiplanstext--plan-jako-zwykły-tekst).

---

## 10. Plan dla profilu lub grupy

Opcjonalne pola `profileIds` / `groupId` mają **to samo znaczenie co w `POST /api/profiles/combined`** ([PROFILES_API.md](PROFILES_API.md)): same `profileIds` – wybrane widoczne profile; sam `groupId` – cała grupa; oba – podzbiór członków grupy. Bez tych pól plan działa jak dotąd – anonimowo, bez tokenu.

**Logowanie.** Z `profileIds`/`groupId` potrzebny jest ważny `Authorization: Bearer <JWT>`. Brak, zły albo wygasły token → `401` z `code: "LOGIN_REQUIRED"` (endpoint jest publiczny, więc zły token sam w sobie nie daje 401 – dopiero prośba o profil). Cudzy profil lub grupa → `404`, jak w combined.

**Jak scalamy profil z żądaniem** – żądanie wygrywa tam, gdzie coś podano:

| Pole | Reguła |
|---|---|
| `needs` | **Suma**: potrzeby z żądania ∪ potrzeby z profilu. Mapowanie etykiet: `need.wheelchair` → `wheelchair`, `need.step_free` → `stepFree`, `need.induction_loop` → `inductionLoop`, `need.accessible_toilet` → `toilet`, `need.stroller` → `stroller`, `need.sign_language` → `signLanguage`. Pozostałe (winda, dieta, cisza, prosty język) nie mają odpowiednika w planerze – pomijamy. Potrzeby są w profilu tylko po zgodzie na dane o zdrowiu. |
| `interests` | Tylko gdy żądanie ich nie ma: słowa z `eventMapping` etykiet (`category`, `tags`, także w `anyOf`) – najpierw zainteresowania wspólne, potem pozostałe. |
| `lang` | Tylko gdy pusty: wspólne języki osób (gdy są). |
| `audience` | Tylko gdy pusty i w składzie jest dziecko (podopieczny z `relation: CHILD` albo znany wiek < 13) → `dzieci` (planner łapie też rodzinne). `family` w `needs` **nie** jest dodawane – żadna etykieta profilu tego nie mówi. |
| `budget` | Tylko gdy pusty: najniższy `maxBudget` wśród osób; nikt nie podał → bez limitu (`null`, nie `0`). |

W odpowiedzi `request` zawiera już scalone wartości oraz `profileIds`/`groupId` – przy zmianach (`/adjust`) wysyłaj go z tym samym tokenem. `personalizedFor` to tylko imiona; potrzeby nie są przypisane do osób (ukryte ograniczenia działają, ale nie zdradzamy, czyje są).

**Przykład – Nowakowie (grupa z 4-letnią Zosią, Ania ma wózek dziecięcy):**

```bash
curl -X POST "$API/api/plans" -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"groupId":"<id grupy>","start":{"district":"Morena"},"from":"2026-12-05T10:00:00+01:00","to":"2026-12-05T19:00:00+01:00"}'
```

```json
{
  "message": "Plan: …",
  "items": [ … ],
  "request": {
    "start": { "district": "Piecki-Migowo", "lat": …, "lng": … },
    "interests": ["muzyka"],
    "needs": ["stroller"],
    "audience": "dzieci",
    "groupId": "<id grupy>",
    "profileIds": null,
    …
  },
  "personalizedFor": ["Ania", "Zosia"]
}
```

**Frontend:** przy zalogowanym użytkowniku dodaj przełącznik „Dla kogo?” (ja / grupa / wybrane osoby) → `groupId`/`profileIds` w żądaniu + nagłówek `Authorization`. Nad planem: „Plan dla: Ania, Zosia” z `personalizedFor`. Przy `401 LOGIN_REQUIRED` – pokaż logowanie albo wyślij plan bez profilu.


---

## 11. `POST /api/plans/text` – plan jako zwykły tekst

Dla osób bez smartfona (pani Krystyna – zwykły telefon), do SMS-a, czytnika ekranu i wydruku. Publiczny, bezstanowy.
Kod: `PlanTextController` + `PlanTextFormatter` (czysta logika).

- **Body:** dokładnie to samo co `POST /api/plans` ([§2](#2-post-apiplans--żądanie)); puste body = plan od teraz do 22:00.
- **Query:** `format=sms` (domyślnie) albo `format=print`. Inna wartość → `400`, `code: "INVALID_PARAMETER"`.
- **Odpowiedź:** `200`, `Content-Type: text/plain;charset=UTF-8`. Polskie znaki zostają, godziny w `Europe/Warsaw`, bez emoji i markdownu.
- **Błędy** (zła dzielnica, okno itd.) – jak w [§8](#8-błędy): JSON ProblemDetail, nie tekst. Żeby odczytać treść błędu, nie ograniczaj `Accept` do `text/plain` – zostaw domyślne `*/*`.

**`sms`** – do ok. 600 znaków (przykład: dane testowe `mock_events.json`, pani Krystyna jak w [§2](#2-post-apiplans--żądanie)): nagłówek z dniem, punkty `14:00–15:30 Tytuł – Miejsce, adres (cena)` (`ok.` przy szacowanym końcu, `cena: brak danych` przy braku ceny), między nimi `→ dojazd ok. 15 min komunikacją (szacunek)` / `→ dojście ok. 13 min pieszo (szacunek)`, plan B (wariant na deszcz albo pierwszy zamiennik), na końcu **jeden** link – źródło pierwszego wydarzenia. Za długi plan: najpierw odpada plan B, potem ostatnie punkty z dopiskiem `+ N punktów, pełny plan w aplikacji`. Tytuły powyżej 60 znaków skracane `…`. Pusty plan = nagłówek + `message`.

```
Gdańsk na dziś, wt 1.12:
→ dojazd ok. 18 min komunikacją (szacunek)
14:00–15:30 Spacer z przewodnikiem po Oruni – Park Oruński – wejście główne, Orunia, Gdańsk (bezpłatne)
→ dojście ok. 13 min pieszo (szacunek)
16:00–18:00 Popołudnie przy kawie i grach planszowych – Dom Sąsiedzki Orunia, Orunia, Gdańsk (bezpłatne)
Plan B (zamiast 14:00): 14:00 Wystawa interaktywna – nauka dla każdego – Hevelianum
Szczegóły: https://example.com/mock/event/004
```

**`print`** – pełna wersja do wydruku dużą czcionką (frontend: `<pre>` albo `window.print()`): dzień i okno, start, `message`, pogoda (`brak prognozy` przy `weather: null`), każdy punkt z adresem, ceną, **dostępnością wg źródła** (tylko pola podane w danych: `dostęp dla wózków: tak/nie`, `winda`, `bez schodów`, `toaleta dostępna`, `pętla indukcyjna`, `tłumaczenie na PJM`, opis `accessibility.raw`; nic z tego → `brak danych o dostępności`), zapisami, `why`, `warnings`, linkiem do źródła; dojazdy z dystansem i linkiem do trasy (`mapsUrl`), przerwy, PLAN B (wariant na deszcz i zamienniki z linkami) i `note`. Zamiennik, który jest tym samym wydarzeniem z innego źródła (ten sam tytuł i godzina), jest w tekście pomijany.

```http
POST /api/plans/text?format=print
{ "start": { "district": "Orunia" }, "from": "2026-12-05T13:00:00+01:00", "to": "2026-12-05T19:00:00+01:00",
  "needs": ["slowWalk"], "audience": "seniorzy" }
```
```
GDAŃSK NA DZIŚ – PLAN DNIA
Sobota, 5 grudnia 2026, 13:00–19:00
Start: Orunia-Św. Wojciech-Lipce

Plan: 2 wydarzenia od 15:00 do 18:30.

Pogoda: brak prognozy

   Dojazd: ok. 26 min komunikacją, ok. 5,3 km (szacunek)
   Trasa: https://www.google.com/maps/dir/?api=1&origin=…&travelmode=transit

1. 15:00–ok. 16:00  Neter i Stryowski: prezentacja nowych obrazów w zbiorach Oddziału Sztuki Dawnej
   (źródło nie podaje godziny zakończenia – koniec to szacunek)
   Miejsce: Muzeum Narodowe, Gdańsk, Toruńska 1
   Cena: bezpłatne
   Dostępność (wg źródła): brak danych o dostępności
   …
   Źródło: https://www.trojmiasto.pl/imprezy/…-imp606628.html
…
PLAN B
Zamiast: 15:00 Neter i Stryowski: …
 - 14:00–15:00  Planszówki w Bibliotece Ratuszowej – Biblioteka Ratuszowa (cena: brak danych)
   Źródło: https://wbpg.org.pl/wydarzenia/planszowki-w-bibliotece-ratuszowej-4/
…
Uwaga: Czasy dojazdu (travel), … null = źródło nie podaje.
```
