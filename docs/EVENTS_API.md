# API wydarzeń – kontrakt dla frontendu i agenta AI

Dla: Ania (frontend), Neon (agent AI / tool calling), Wiktor (planner).
Format pojedynczego wydarzenia: [`data/EVENT_SCHEMA.md`](../data/EVENT_SCHEMA.md). Ten plik opisuje, **jak o wydarzenia pytać i jak czytać odpowiedź**.

Wszystkie endpointy wydarzeń są publiczne (bez logowania).

## Spis treści
1. [Najważniejsze zasady](#1-najważniejsze-zasady)
2. [`GET /api/events` – wyszukiwanie](#2-get-apievents--wyszukiwanie)
3. [Zastępstwo (`fallback`) – gdy w podanych datach nic nie ma](#3-zastępstwo-fallback--gdy-w-podanych-datach-nic-nie-ma)
4. [Odległość (`distanceKm`)](#4-odległość-distancekm)
5. [`GET /api/events/{id}`](#5-get-apieventsid)
6. [Błędy](#6-błędy)
7. [Wskazówki dla agenta AI (opis narzędzia)](#7-wskazówki-dla-agenta-ai-opis-narzędzia)

---

## 1. Najważniejsze zasady

- **`null` = źródło nie podaje informacji.** Nigdy nie znaczy `false` ani `0`.
  `price.isFree: null` to „nie wiadomo, czy darmowe”, a nie „płatne”. `indoor: null` to „nie wiadomo”, a nie „na zewnątrz”.
  UI pokazuje „brak danych”, agent mówi „źródło tego nie podaje”.
- **`timeKnown: false`** = źródło podaje tylko datę. Godzina w `start` (00:00) **nie jest** godziną rozpoczęcia – nie pokazuj jej i nie planuj wg niej. Oryginalny tekst jest w `raw.dateText` / `raw.timeText`.
- **`openingHours`** (od EVENT_SCHEMA v4, pole addytywne) = godziny otwarcia wystawy ze źródła: `{"from": "10:00", "to": "17:00", "days": ["tue", …] | null, "text": "<oryginał>"}`. Występuje przy `timeKnown: false` (wystawa trwająca wiele dni) i **nie jest** godziną startu. `days: null` = źródło nie mówi, w które dni jest otwarte (nie „codziennie”) – pokaż „godziny wg źródła, sprawdź, czy tego dnia otwarte”. `openingHours: null` = źródło nie podaje godzin otwarcia. Planner używa go do wizyty o elastycznej porze ([PLANS_API.md §4](PLANS_API.md#4-jak-układamy-plan)).
- **`languages: []`** = źródło nie podaje języka (nie „bez języka”).
- **Każdy wynik ma pole `fallback`.** Jeśli `true`, to **nie** są wydarzenia z dat, o które pytano – patrz [§3](#3-zastępstwo-fallback--gdy-w-podanych-datach-nic-nie-ma).
- **Wyszukiwanie zwraca każde wydarzenie raz.** To samo wydarzenie bywa opublikowane kilka razy (GAK na swojej stronie i trojmiasto.pl, albo trojmiasto pod dwoma ogłoszeniami). Backend po każdym imporcie oznacza kopie i `GET /api/events` pokazuje tylko wydarzenie główne – ze źródła pierwotnego (GAK przed trojmiasto.pl), a przy remisie z pełniejszymi danymi. Kopie dalej działają pod `GET /api/events/{id}` (patrz [§5](#5-get-apieventsid)). Ten sam tytuł w innym miejscu albo o innej godzinie to **osobne** wydarzenie (np. ten sam film w dwóch kinach).
- Daty w odpowiedzi są w strefie `Europe/Warsaw` z offsetem, np. `2026-12-01T18:00:00+01:00`.

---

## 2. `GET /api/events` – wyszukiwanie

Wszystkie parametry są opcjonalne i łączą się warunkiem **AND**. Listy podajemy po przecinku i działają jak „dowolny z”.

| Parametr | Przykład | Znaczenie |
|---|---|---|
| `from`, `to` | `2026-12-01T00:00:00%2B01:00` | Wydarzenia, które **trwają** w oknie `[from, to)` (też te, które zaczęły się wcześniej i jeszcze trwają). **Brak obu = dziś** (00:00–24:00 czasu polskiego). Można podać tylko jeden. ⚠️ `+` w URL koduj jako `%2B`. |
| `category` | `muzyka,teatr` | `muzyka, teatr, film, wystawa, warsztaty, sport, spacer, spotkanie, nauka, taniec, literatura, inne` |
| `maxPrice` | `50` | W budżecie: najtańszy bilet `price.min <= 50` **albo** potwierdzone darmowe (`isFree: true`). |
| `includeUnknownPrice` | `false` | Tylko przy `maxPrice`. Domyślnie `true`: wydarzenia z nieznaną ceną też wracają (z `price.min: null` – pokaż „cena nieznana”). `false` = tylko z potwierdzoną ceną. |
| `free` | `true` | `true` = tylko potwierdzone darmowe, `false` = tylko potwierdzone płatne. `isFree: null` nie pasuje do żadnego. |
| `lat`, `lng` | `54.379`, `18.610` | Punkt startowy użytkownika (razem). Sam punkt **nie filtruje** – dodaje `distanceKm` do wyników. |
| `radiusKm` | `2` | Tylko z `lat`+`lng`: odległość w linii prostej ≤ promień. Wydarzenia bez współrzędnych odpadają. |
| `indoor` | `true` | `true` = potwierdzone pod dachem (Plan B na deszcz), `false` = potwierdzone na zewnątrz. `null` w danych nie pasuje do żadnego. |
| `audience` | `seniorzy,rodziny` | `dzieci, mlodziez, dorosli, seniorzy, rodziny, gluchi`. `rodziny` łapie też `familyFriendly: true`, `seniorzy` – `seniorFriendly: true`. Stare `family`/`senior` nadal działają. |
| `lang` | `uk,en` | Wydarzenie ma co najmniej jeden z języków (ISO 639-1). |
| `tags` | `plener,gry` | Ma co najmniej jeden z tagów (bez wielkości liter). Tagi to wolny tekst ze źródeł – brak tagu nie znaczy, że nie pasuje. |
| `timeKnown` | `true` | `true` = tylko ze znaną godziną (planner), `false` = tylko „sama data”. |
| `limit` | `20` | Maks. liczba wyników. Domyślnie **100**, najwyżej 500. |

Sortowanie: po `start` rosnąco.

### Odpowiedź `200`

Tablica. Każdy element to **wydarzenie dokładnie wg EVENT_SCHEMA.md** plus dwa pola zależne od zapytania:

| Pole | Typ | Znaczenie |
|---|---|---|
| `distanceKm` | number \| null | Odległość od `lat`/`lng` z zapytania, w km (2 miejsca po przecinku). `null` = nie podano punktu **albo** wydarzenie nie ma współrzędnych. |
| `fallback` | boolean | `false` = wynik z dat, o które pytano. `true` = zastępstwo, patrz §3. Zawsze jest, nigdy `null`. |

```json
[
  {
    "id": "mock-007",
    "title": "Jam session – otwarta scena",
    "category": "muzyka",
    "start": "2026-12-01T20:00:00+01:00",
    "end": "2026-12-01T23:00:00+01:00",
    "timeKnown": true,
    "openingHours": null,
    "venue": { "name": "Klub studencki we Wrzeszczu", "address": "Wrzeszcz, Gdańsk", "district": "Wrzeszcz", "lat": 54.38, "lng": 18.606 },
    "price": { "min": 0, "max": 0, "currency": "PLN", "isFree": true, "raw": "wejście bezpłatne" },
    "...": "pozostałe pola z EVENT_SCHEMA.md",
    "distanceKm": 0.28,
    "fallback": false
  }
]
```

### Przykłady

```
# Dziś, w promieniu 2 km od Wrzeszcza, za darmo
GET /api/events?lat=54.379&lng=18.610&radiusKm=2&free=true

# Sobota, pod dachem (Plan B), dla rodzin
GET /api/events?from=2026-12-05T00:00:00%2B01:00&to=2026-12-06T00:00:00%2B01:00&indoor=true&audience=rodziny

# Planner: tylko wydarzenia ze znaną godziną, do 30 zł, z liczeniem odległości
GET /api/events?from=...&to=...&timeKnown=true&maxPrice=30&lat=54.35&lng=18.65
```

---

## 3. Zastępstwo (`fallback`) – gdy w podanych datach nic nie ma

Żeby użytkownik nie zobaczył pustej strony, backend sam szuka **najbliższego dnia z pasującymi wydarzeniami**.

**Kiedy działa:** wynik dla podanego okna jest pusty **i** okno ma koniec (`to` podane albo domyślne „dziś”).

**Co zwraca:**
1. Zostawia **wszystkie pozostałe filtry** (kategoria, cena, promień, indoor, audience, język, tagi, timeKnown) – luzuje tylko daty.
2. Szuka pierwszego pasującego wydarzenia, które zaczyna się **po końcu okna** – ale **nigdy w przeszłości** (liczy od `max(to, teraz)`).
3. Zwraca wszystkie pasujące wydarzenia z **tego jednego dnia**, które jeszcze się nie skończyły (także wielodniowe, np. wystawy trwające tego dnia), do `limit`.
4. Każdy element ma `"fallback": true`.

**Kiedy dostaniesz pustą tablicę `[]`:** po oknie nie ma już żadnego pasującego wydarzenia albo podano samo `from` (okno bez końca – nie ma „dnia po oknie”).

W jednej odpowiedzi **wszystkie** elementy mają tę samą wartość `fallback`. Wystarczy sprawdzić pierwszy element.

### Jak to pokazać

| `fallback` | Frontend | Agent AI |
|---|---|---|
| `false` | zwykła lista | „Znalazłem N wydarzeń na [dzień]…” |
| `true` | baner: „W wybranym terminie nie ma wydarzeń. Najbliższe: [data z `start` pierwszego wyniku]” | **Najpierw** powiedz, że w pytanym terminie nic nie ma, potem zaproponuj: „W sobotę nic nie znalazłem, ale w niedzielę 6 grudnia jest…”. **Nigdy** nie przedstawiaj tych wydarzeń jako odbywających się w pytanym terminie. |
| `[]` | „Brak wydarzeń spełniających kryteria” + zachęta do poluzowania filtrów | „Nie znalazłem nic takiego – może bez ograniczenia ceny / w większym promieniu?” |

Datę dnia zastępczego bierz z pola `start` (dla `timeKnown: false` – tylko datę, bez godziny).

---

## 4. Odległość (`distanceKm`)

- Liczona, gdy podasz `lat` i `lng` (z `radiusKm` lub bez).
- W linii prostej (nie trasą) – do sortowania i „ok. 1,2 km od Ciebie”. Czas dojazdu liczy planner Wiktora.
- `null`, gdy wydarzenie nie ma współrzędnych – **nie** pokazuj „0 km”, tylko „odległość nieznana”.
- Ta sama formuła co filtr `radiusKm`, więc `distanceKm` każdego wyniku ≤ `radiusKm`.

---

## 5. `GET /api/events/{id}`

Jedno wydarzenie **dokładnie wg EVENT_SCHEMA.md** – **bez** `distanceKm` i `fallback` (te pola zależą od wyszukiwania). `404`, gdy nie ma takiego id.

Zwraca też wydarzenia ukryte w wyszukiwaniu jako kopie (§1) – zapamiętany wcześniej link czy id nie przestaje działać, gdy to samo wydarzenie pojawi się w innym źródle.

---

## 6. Błędy

`400` w formacie ProblemDetail, lista błędów w `errors`:

```json
{ "status": 400, "detail": "...", "errors": ["lat i lng trzeba podać razem"] }
```

Przykłady przyczyn: nieznana `category` lub `audience`, sam `lat` bez `lng`, `radiusKm` bez punktu, `from` ≥ `to`, `limit` poza 1–500, `maxPrice` < 0, `timeKnown=moze`.

---

## 7. Wskazówki dla agenta AI (opis narzędzia)

Propozycja opisu narzędzia `search_events` do wklejenia w definicję toola:

> Wyszukuje wydarzenia w Gdańsku. Bez `from`/`to` zwraca dzisiejsze. Daty ISO 8601 z offsetem (`+01:00`).
> Każdy wynik ma pole `fallback`. Jeśli `fallback` jest `true`, w pytanym terminie NIE MA pasujących wydarzeń, a wyniki pochodzą z najbliższego późniejszego dnia – powiedz to użytkownikowi wprost, zanim je zaproponujesz.
> `null` w danych oznacza, że źródło nie podaje informacji (np. `price.isFree: null` = nie wiadomo, czy darmowe) – nie zgaduj.
> `timeKnown: false` oznacza, że znana jest tylko data – nie podawaj godziny rozpoczęcia.
> `distanceKm` to odległość w linii prostej od podanego punktu; `null` = brak współrzędnych.

Przy pytaniach typu „co jest w weekend” agent powinien podawać jawne `from`/`to`, a nie polegać na domyślnym „dziś”.
