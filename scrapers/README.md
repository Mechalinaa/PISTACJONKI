# Scrapery wydarzeń – „Gdańsk na dziś”

Adaptery źródeł → JSON zgodny z [`data/EVENT_SCHEMA.md`](../data/EVENT_SCHEMA.md) → (opcjonalnie) import do backendu
([`docs/BACKEND_EVENTS_SPEC.md`](../docs/BACKEND_EVENTS_SPEC.md) §2). Pierwszy adapter: **Gdański Archipelag Kultury**
(`scrapers/gak`), który jest jednocześnie wzorem dla kolejnych.

```bash
python3.11 -m venv .venv && source .venv/bin/activate      # Python 3.11+
pip install -r scrapers/requirements.txt
pytest scrapers                                              # bez sieci
python -m scrapers.gak --today --debug                       # co jest dziś w GAK
```

---

## Wymagania

Spisane przed implementacją; `[T]` = pokryte testem.

### A. Adapter danych (dla backendu, agenta i planera)
1. **Tylko prawdziwe dane.** Każde pole pochodzi ze strony źródła; czego strona nie podaje → `null` (dla list: `[]`). Bez LLM, bez „rozsądnych domyślnych” (np. nie wpisujemy `languages: ["pl"]`, `indoor: true`). `[T]`
2. **Każde wydarzenie ma link** do swojej strony (`url`, absolutny, percent-encoded). `[T]`
3. **Zgodność ze schematem**: wszystkie pola `EVENT_SCHEMA.md`, ISO 8601 z offsetem `Europe/Warsaw` (z poprawnym czasem letnim/zimowym), enum kategorii, walidacja lokalna = walidacja backendu, żeby nic nie trafiło do `rejected`. `[T]`
4. **Godzina nigdy zgadywana**: jeśli tekstu godziny nie da się jednoznacznie odczytać → `timeKnown: false`, `start` o `00:00`, oryginał w `raw.timeText`. `[T]`
5. **Cykle rozwijane tylko przy jednoznacznej regule** („środy 15:30” + zakres dat, jawna lista dat z karty); wystąpienia mają wspólne `seriesId`. `[T]`
6. **Stabilne `id`** między uruchomieniami (`gak-{wp_post_id}[-RRRR-MM-DD[-HHMM]]`), bez duplikatów w paczce. `[T]`
7. **Pełność zakresu**: adapter zwraca *wszystkie* wydarzenia trwające w `[from, to]` (także wielodniowe, które zaczęły się wcześniej), bo backend usuwa z tego zakresu to, czego nie ma w paczce. Wynik wie, czy jest kompletny (`meta.complete`). `[T]`
8. **Odporność**: błąd pobrania/parsowania jednego wydarzenia → ostrzeżenie z URL-em, przebieg idzie dalej; ale taki wynik jest oznaczany jako niekompletny. `[T]`
9. **Zachowanie oryginałów**: `price.raw`, `venue.address`, `raw.dateText`, `raw.timeText`, `sourceCategory`, `accessibility.raw` – żeby UI/agent mogły pokazać „źródło mówi: …”.
10. **Grzeczność wobec serwera**: ≤ 1 zapytanie/s, cache HTTP na dysku, retry z backoffem, ogólny User-Agent (bez danych zespołu), respektowanie `robots.txt`. Pobieramy tylko strony wydarzeń, których karty z listy wpadają w zakres. `[T]`
11. **Geokodowanie osobnym, wyłączalnym krokiem** (Nominatim, 1 req/s, trwały cache, tylko wyniki w bbox Gdańska). `[T]`
12. **Scraper nie pisze do bazy**; `--push` wysyła paczkę do backendu i **odmawia**, gdy wynik jest zawężony/niekompletny. Plik JSON jest zapisany przed próbą wysyłki. `[T]`

### B. Narzędzie dla programisty
13. **Jedno CLI dla wszystkich adapterów** (`scrapers/core/cli.py`), te same flagi dla każdego źródła.
14. **Szybka diagnoza**: tabela w terminalu, raport jakości (`null` per pole, `timeKnown=false`, ostrzeżenia wg typu z przykładami i URL-ami), logi URL/HIT/MISS/czas. `[T]`
15. **Debug pojedynczej strony** online (`--url`) i offline (`--html`), z surowymi polami obok znormalizowanego `Event`. `[T]`
16. **Testy offline** na zapisanych stronach; łatwe dopisywanie fixtures (`--save-fixtures`). `[T]`
17. **Porównanie przebiegów** (`--diff`) – co doszło / zniknęło / zmieniło się w źródle. `[T]`
18. **Przewidywalne kody wyjścia** (do skryptów/cron): 0 OK, 1 błąd, 2 brak konfiguracji, 3 odmowa push, 4 błąd wysyłki. `[T]`

---

## Użycie (`python -m scrapers.gak …`)

Wszystkie komunikaty dla człowieka (tabela, raport, logi) idą na **stderr**; JSON na **stdout** tylko gdy nie podano
`--out` (albo z `--stdout`) – można go bezpiecznie przekierować do `jq`.

### Zakres dat (domyślnie: dziś + 7 dni)
| Opcja | Przykład | Znaczenie |
|---|---|---|
| `--from` / `--to` | `--from 2026-12-01 --to 2026-12-07` | zakres włącznie |
| `--today`, `--tomorrow` | `--today` | jeden dzień |
| `--days N` | `--days 3` | dziś + 2 kolejne dni |
| `--month MM-RRRR` | `--month 12-2026` | cały miesiąc |

### Wyjście i debug
| Opcja | Przykład |
|---|---|
| `--out PLIK` | `--out data/events_gak.json` – zapis paczki `{source, fetchedAt, range, events, meta}` |
| `--stdout` | wypisz JSON także na stdout |
| `--table` | tabela: data, godzina, `tK` (timeKnown ✓/✗), tytuł, cena, miejsce, kategoria, id |
| `--report` | raport jakości danych + statystyki HTTP |
| `--debug` | `--table --report` + logi DEBUG (URL-e, cache HIT/MISS, czasy, geokodowanie) |
| `-v` | logi INFO |
| `--diff STARY.json` | `--diff data/events_gak.json` – porównanie z poprzednim przebiegiem |
| `--url URL` | `--url https://gak.gda.pl/dolacz-do-zdolnej-oruni/` – jedna strona: karta z listy + surowe pola + znormalizowane eventy (bez filtra dat) |
| `--html PLIK…` | `--html lista.html wydarzenie.html` – offline; podaj też stronę listy, żeby znać zakres/listę dat |
| `--save-fixtures KATALOG` | zapisuje surowy HTML każdej pobranej strony (do `scrapers/tests/fixtures/`) |

### Filtry (zawężają wynik → blokują `--push`)
`--limit N` (maks. N stron wydarzeń), `--category muzyka` (enum lub kategoria GAK, np. `kino`; można powtarzać),
`--free`, `--audience seniorzy`, `--time-known`.

### Sieć
`--no-cache` (nie czytaj i nie zapisuj cache), `--refresh` (pobierz świeże, zapisz do cache),
`--cache-max-age H` (ważność cache, domyślnie 6 h), `--no-geocode`.
Cache: `.cache/http/` (strony) i `.cache/geocode.json` (współrzędne) – w `.gitignore`.

### Backend
| Opcja | Znaczenie |
|---|---|
| `--push` | po zapisie pliku (domyślnie `data/events_gak.json`) wysyła `POST {BACKEND_URL}/api/admin/events/import` z `X-Import-Token` |
| `--push-file PLIK` | wysyła wcześniej zapisany plik, bez scrapowania |
| `--dry-run` | z `--push`/`--push-file`: pokazuje endpoint, zakres, liczbę eventów i pierwsze id – nic nie wysyła. Przy niekompletnym wyniku też pokazuje podgląd, wypisuje powody odmowy i kończy się kodem 3 |
| `--force-push` | wysyła mimo niekompletnego/zawężonego wyniku (**backend usunie brakujące wydarzenia z zakresu!**) |

`BACKEND_URL` i `IMPORT_TOKEN` – ze zmiennych środowiskowych albo z `.env` w katalogu repo (wzór: `.env.example`).
Odpowiedź backendu jest wypisywana: `inserted / updated / removed` i każdy `rejected` (id + powód).

**Kiedy `--push` odmawia (kod 3):** `--limit` / `--category` / `--free` / `--audience` / `--time-known`,
nieudane pobranie listy miesiąca, nieudane pobranie/parsowanie strony wydarzenia, event odrzucony przez lokalną
walidację. Każdy z tych przypadków oznacza, że w paczce brakuje prawdziwych wydarzeń, a backend usunąłby je z bazy.
`--push-file` odmawia, gdy plik ma `meta.complete: false` albo gdy któryś event w pliku nie przechodzi walidacji (nie zostałby wysłany, więc backend by go usunął).

### Przykłady
```bash
# Definition of Done: tydzień, plik + tabela + raport
python -m scrapers.gak --from 2026-12-01 --to 2026-12-08 --out data/events_gak.json --debug

# co dziś za darmo dla seniorów (tylko podgląd)
python -m scrapers.gak --today --free --audience seniorzy --table

# dlaczego to wydarzenie ma timeKnown=false?
python -m scrapers.gak --url https://gak.gda.pl/otwarte-spotkania-cyrkowe-2026/

# offline, na zapisanych plikach
python -m scrapers.gak --html scrapers/tests/fixtures/list_2026-12.html scrapers/tests/fixtures/event_pierniki-w-plamie.html

# import do backendu: najpierw podgląd, potem wysyłka
python -m scrapers.gak --month 12-2026 --push --dry-run
python -m scrapers.gak --month 12-2026 --push
python -m scrapers.gak --push-file data/events_gak.json

# co się zmieniło od ostatniego przebiegu
python -m scrapers.gak --from 2026-12-01 --to 2026-12-08 --out /tmp/new.json --diff data/events_gak.json
```

### Przykładowe wyjście (prawdziwy przebieg z 2026-12-01)

**`--table`** – `python -m scrapers.gak --from 2026-12-01 --to 2026-12-03 --table` (fragment).
Kolumna `tK` = `timeKnown`; przy ✗ w kolumnie „godz.” jest oryginalny tekst ze źródła, a nie godzina startu.
Wiersze `03-04→12-…` to wydarzenia wielodniowe, które trwają w zakresie, choć zaczęły się wcześniej:
```
data        godz.        tK  tytuł                                       cena       miejsce / adres                     kat.        id
----------  -----------  --  ------------------------------------------  ---------  ----------------------------------  ----------  ----------------------
03-04→12-…  18:00-20:00  ✗   Otwarte Spotkania Cyrkowe 2026              0 zł       GAK Projektornia (ul. Dworska 29a…  warsztaty   gak-30067
10-03→12-…  różne godz…  ✗   Kultura Łączy | warsztaty i spotkania dla…  0 zł       GAK Plama, GAK Gama, GAK Winda      spotkanie   gak-33209
11-05→01-…  wernisaż 1…  ✗   Zgiełk | wystawa obrazów Filipa Rzodkiewi…  0 zł       GAK Dom Sztuki (Stryjewskiego 25,…  wystawa     gak-33421
2026-12-01  17:00–19:00  ✓   Otwarta pracownia szycia                    0 zł       GAK Stacja Orunia (GAK Stacja Oru…  warsztaty   gak-33241-2026-12-01
2026-12-01  18:00        ✓   „Bursztyn przynosi szczęście, ale…” – spe…  10 zł      GAK Stacja Orunia (Orunia, Dworco…  teatr       gak-32693-2026-12-01
2026-12-02  15:30        ✓   Dołącz do ZDolnej Oruni                     0 zł       GAK Stacja Orunia (Orunia, Dworco…  spotkanie   gak-29563-2026-12-02
2026-12-03  18:00        ✓   Spotkania komiksowe w Gamie                 0 zł       GAK Gama (Gama GAK, ul. Starowiej…  spotkanie   gak-32406-2026-12-03
15 wydarzeń, 5 ostrzeżeń, kompletny: tak (0.2s)
```

**`--report`** (fragment z `--from 2026-12-01 --to 2026-12-08`):
```
=== Raport jakości: gak 2026-12-01..2026-12-08 ===
wydarzenia: 27   stron źródłowych: 26   timeKnown=false: 10   z seriesId: 10   ostrzeżenia: 5   kompletny: tak

pole                         null/pusty   %
  venue.lat                         2     7.4%
  end                              16    59.3%
  registrationRequired             12    44.4%
  bookingUrl                       13    48.1%
  ...
ostrzeżenia wg typu: time-range-ambiguous=4, time-unparsed=1
  [time-unparsed]
    - nierozpoznana godzina 'różne godziny' → timeKnown=false  https://gak.gda.pl/kultura-laczy-warsztaty-i-spotkania-dla-osob-z-doswiadczeniem-migracji/
  [time-range-ambiguous]
    - zakres 2026-03-04–2026-12-16 z godziną '18:00-20:00' bez dni tygodnia → jedno wydarzenie, timeKnown=false  https://gak.gda.pl/otwarte-spotkania-cyrkowe-2026/

HTTP: 27 zapytań, 0 z cache, 0 błędów, 1925 KiB; czas całkowity 26.3s
```

**`--push --dry-run`** (z `BACKEND_URL=http://localhost:8080` w `.env`):
```
zapisano 15 wydarzeń → data/events_gak.json
paczka: source=gak range=2026-12-01..2026-12-03 events=15 (pominięte: 0) → POST http://localhost:8080/api/admin/events/import
(dry-run) nic nie wysłano. Pierwsze eventy:
  gak-30067  2026-03-04T00:00:00+01:00  Otwarte Spotkania Cyrkowe 2026
  gak-30551  2026-03-24T00:00:00+01:00  Seniorki, seniorzy do dzieła!
  ...
```

**`--push`** – format odpowiedzi backendu (liczby przykładowe, backend jeszcze nie istnieje; kod 0), a poniżej prawdziwa odmowa przy zawężonym wyniku (kod 3):
```
backend: inserted=12 updated=3 removed=1 rejected=1
  odrzucony: gak-33209: venue.lat: out of range
```
```
ODMOWA --push: wynik nie zawiera wszystkich wydarzeń z zakresu, a backend usuwa z tego zakresu
wydarzenia, których nie ma w paczce. Powody:
  - zawężenie wyniku: --limit 3
Użyj --force-push, jeśli na pewno chcesz wysłać.
```

**Jedno `Event`** – wystąpienie cyklu z jawną listą dat (`piatki-z-klasyka`, opis skrócony).
Pola, których GAK nie podaje, zostają `null` / `[]`:
```json
{
  "id": "gak-32529-2026-12-04",
  "title": "Piątki z Klasyką | cykl koncertów",
  "category": "muzyka",
  "start": "2026-12-04T18:00:00+01:00",
  "end": null,
  "timeKnown": true,
  "seriesId": "gak-32529",
  "venue": {
    "name": "GAK Scena Muzyczna",
    "address": "Scena Muzyczna, ul. Nowiny 2b, Gdańsk Orunia",
    "district": "Orunia",
    "lat": 54.321792,
    "lng": 18.627667
  },
  "price": { "min": 0, "max": 0, "currency": "PLN", "isFree": true, "raw": "bezpłatny, zapisy" },
  "registrationRequired": true,
  "bookingUrl": "https://forms.gle/EEFSFA1oczSGhafq6",
  "audience": { "ageMin": null, "familyFriendly": null, "seniorFriendly": true, "groups": ["dorosli", "seniorzy"] },
  "accessibility": {
    "wheelchair": null, "elevator": null, "accessibleToilet": null, "inductionLoop": null,
    "stepFree": null, "signLanguage": null,
    "raw": "W budynku znajduje się toaleta dla OzN, a przed budynkiem miejsce parkingowe dla OzN. Sala na piętrze jest niedostępna dla osób poruszających się na wózkach. W budynku jest pętla indukcyjna."
  },
  "indoor": null,
  "languages": [],
  "tags": ["muzyka", "dorosli", "seniorzy"],
  "description": "Kiedy: od 4 września do 4 grudnia 2026, wybrane piątki, godz. 18:00 Gdzie: Scena Muzyczna GAK …",
  "raw": {
    "dateText": "04 wrzesień , 02 październik , 09 październik , 23 październik , 27 listopad , 04 grudzień",
    "timeText": "18:00"
  },
  "sourceCategory": "muzyka",
  "organizer": "GAK Scena Muzyczna",
  "isOnline": null,
  "imageUrl": "https://gak.gda.pl/wp-content/uploads/2026/04/Muzyka-Niejedno-ma-imie-2026_www-scaled.png",
  "url": "https://gak.gda.pl/piatki-z-klasyka-cykl-koncertow/",
  "source": { "name": "Gdański Archipelag Kultury", "url": "https://gak.gda.pl/kalendarz-wydarzen/" },
  "fetchedAt": "2026-12-01T12:48:06+01:00"
}
```

### Format pliku wyjściowego
Plik ma **ten sam kształt co body importu** (backend ładuje `data/events_*.json` przy starcie tym samym DTO),
plus informacyjne `meta` (backend ignoruje nieznane pola; `--push` go nie wysyła):
```json
{
  "source": "gak",
  "fetchedAt": "2026-12-01T12:38:03+01:00",
  "range": { "from": "2026-12-01", "to": "2026-12-08" },
  "events": [ { "id": "gak-29563-2026-12-02", "...": "Event wg EVENT_SCHEMA.md" } ],
  "meta": { "complete": true, "incompleteReasons": [], "warnings": 5 }
}
```
`range` to **dokładnie** zakres, który przeszedł scraper. Wydarzenia wielodniowe, które zaczęły się przed `from`,
też są w paczce (trwają w zakresie).

---

## Architektura
```
scrapers/
  core/                 wspólne dla wszystkich źródeł
    event.py            dataclassy Event (= EVENT_SCHEMA.md) + validate_event_dict()
    http.py             CachedHttp: cache na dysku, 1 req/s, retry, --save-fixtures
    base.py             BaseAdapter.fetch(from, to) -> FetchResult (events, issues, complete)
    pl.py               parsery PL: miesiące, dni tygodnia, godziny, ceny, dzielnice (czyste funkcje)
    geocode.py          Nominatim (opcjonalny krok)
    push.py             import do backendu
    report.py           tabela, raport jakości, diff
    cli.py              wspólne CLI
  gak/
    parse.py            HTML -> dict (czyste funkcje, bez sieci)
    normalize.py        dict -> list[Event] (lata dat, wystąpienia, venue, cena, grupy)
    adapter.py          GakAdapter: lista miesięcy -> strony wydarzeń -> Event
    __main__.py         python -m scrapers.gak
  tests/                pytest, fixtures/ = zapisane strony GAK
```
Przepływ: **pobieranie** (`CachedHttp`) → **parsowanie** (`parse.py`, HTML → dict z tekstami 1:1) →
**normalizacja** (`normalize.py`) → walidacja → (geokodowanie) → JSON / `--push`.

### Nowy adapter (np. `scrapers/trojmiasto`)
1. `parse.py` – czyste funkcje HTML/JSON → dict, testy na zapisanych stronach (`--save-fixtures`).
2. `normalize.py` – dict → `Event`; używaj `core.pl` (godziny, ceny, dzielnice) i `core.event.iso()`.
3. `adapter.py` – klasa dziedzicząca po `BaseAdapter` z `key`, `fetch()`; błędy przez `result.warn(..., drops_event=True)`,
   gdy przez nie wydarzenie wypada z wyniku (to blokuje `--push`).
4. `__main__.py` – `sys.exit(main(MojAdapter, prog="python -m scrapers.trojmiasto"))`.

---

## Jak działa adapter GAK

### Źródło: HTML, nie REST API
`/wp-json/wp/v2/posts/{id}` działa, ale zwraca `acf: []` – **nie ma w nim daty, godziny, adresu, ceny ani „dla kogo”**
(tylko tytuł, treść, kategorie WordPressa i `class_list` z `dla_kogo-*`). Te pola są wyłącznie w HTML motywu
(`.gak-event-details`), więc REST nic nie daje poza dodatkowymi zapytaniami. Nie ma też JSON-LD `Event`.

### Przebieg
1. Dla każdego miesiąca zakresu: `GET /kalendarz-wydarzen/?msc=MM-RRRR` (cały miesiąc na jednej stronie –
   sprawdzone: brak paginacji i doładowywania AJAX-em; karty z filtra dziennego `?data=DD/MM/RRRR` dla 1–7.12.2026
   to dokładnie te same karty, które nasz filtr wybiera z listy miesiąca).
2. Karta daje **kształt dat bez roku**: pojedyncza data, **lista dat** („07 grudzień , 12 grudzień”) albo **zakres**
   („05 listopad – 03 styczeń”). Kartom spoza zakresu nie pobieramy stron.
3. Strona wydarzenia daje: datę **pierwszego** wystąpienia z rokiem (`28.01.26 środa` – kotwica roku), `godzina`,
   `wstęp`, `adres`, `dla kogo?`, logo placówki, opis, sekcję „Dostępność”, linki do zapisów/biletów.
4. Lata: od kotwicy ze strony; rok rośnie, gdy kolejna data „cofa się” w kalendarzu (zakresy przez Nowy Rok).
   Gdy kotwica nie pasuje – rok z miesiąca listy + ostrzeżenie `date-mismatch`.

### Wystąpienia
| Daty (karta) | Godzina (strona) | Wynik |
|---|---|---|
| pojedyncza / lista | `18:00`, `18:00-20:00`, `od 10:00`, `start o 19:00` | event na każdą datę, `timeKnown: true` |
| pojedyncza / lista | `12:00, 13:00 i 17:30`, `17:30–18:30 oraz 19:00–20:00` | event na każdą godzinę (id z `-HHMM`) |
| lista N dat | `14:45 \| 18:00` (N części) | godzina *k* ↔ data *k* (tak GAK zapisuje różne godziny seansów; potwierdzone w opisach) |
| zakres | `środy 15:30`, `wtorki i czwartki 17:00` | event na każdy pasujący dzień tygodnia w zakresie, wspólne `seriesId` |
| zakres | `wernisaż 18:00` | wernisaż (dzień otwarcia, `timeKnown: true`) + wystawa od–do (`timeKnown: false`) |
| zakres | cokolwiek innego (`18:00-20:00`, `różne godziny`, puste) | **jedno** event od–do, `timeKnown: false`, `end` = ostatni dzień 23:59 |
| dowolne | nierozpoznane (`różne godziny`, `całą dobę`, `film: 18:00, spacery: 13:00 i 15:00`) | `timeKnown: false`, `start` 00:00, ostrzeżenie |

**Harmonogram z opisu.** Gdy z powyższych reguł wychodzi `timeKnown: false`, adapter szuka w opisie terminów
w postaci „<dzień> <miesiąc> [rok], godz. HH:MM[–HH:MM]” (np. „Kiedy: 17 i 24 listopada 2026, godz. 12:00–14:00”,
„„Rzepka” 28 października, godz. 17:30”) i robi z nich wystąpienia z `timeKnown: true`. To częsty przypadek w GAK:
pole „godzina” bywa wręcz mylące („od 10:00”, a w opisie wszystkie terminy 12:00–14:00). Zabezpieczenia:
- termin musi leżeć w zakresie dat z karty (rok uzupełniany z zakresu); terminy spoza → ostrzeżenie `schedule-out-of-range`,
- pomijamy daty przy słowach „zapisy / zgłoszenia / termin / rejestracja” (to terminy zapisów, nie wydarzenia),
- zakres: harmonogram musi zaczynać się w dniu startu karty i sięgać jej końca – inaczej to np. tylko „pierwsze
  spotkanie” i zamiana usunęłaby resztę cyklu (`schedule-partial`, zostaje `timeKnown: false`),
- pojedyncze daty: każda godzina z pola „godzina” musi być w harmonogramie (inaczej `schedule-partial`),
- nie dotyczy wystaw (godzina w opisie to wernisaż, a wystawa trwa cały okres) ani jednoznacznych reguł z pola „godzina”.
Każda zamiana jest w raporcie jako `time-from-description` z fragmentami tekstu, z których powstała – do szybkiej weryfikacji.

### Mapowania
- **Kategoria** (klasa `gak-event-category--X`): `kino→film`, `warsztat→warsztaty`, `online→inne` + `isOnline: true`,
  `konkurs→inne`, reszta 1:1; oryginał w `sourceCategory`; nieznana → `inne` + ostrzeżenie.
- **Cena** (`wstęp`): „bezpłatny” (także literówka „bezpłany”) → `isFree: true, min = max = 0`; kwoty tylko z tekstu
  („bilety 10 zł”, „0–15 zł” → min 0, max 15, `isFree: null` bo mieszane); „zapisy” → `registrationRequired: true`,
  „bez zapisów” → `false`, brak wzmianki → `null`.
- **Dla kogo**: `Dorośli→dorosli`, `Młodzież→mlodziez`, `Seniorzy→seniorzy`, `Dzieci→dzieci`,
  `Familijne/Famillijne/familijny→rodziny`, `osoby g/Głuche→gluchi` (+ `accessibility.signLanguage: true`);
  `familyFriendly`/`seniorFriendly` = `true` tylko gdy grupa jest wymieniona, inaczej `null`.
- **Miejsce**: `venue.address` = oryginał. `venue.name` = nazwa z adresu („Park Oruński, Nowiny 2B” → „Park Oruński”);
  gdy adres to sama ulica placówki GAK („Orunia, Dworcowa 9”) → nazwa placówki (adresy placówek wzięte z pól
  `adres` na stronach GAK, np. „GAK. Plama, ul. Pilotów 11”); w innym wypadku cały adres. Dzielnica – z adresu.
  Adresy wielu miejsc („GAK Plama, GAK Gama, GAK Winda”) nie są geokodowane.
- **Organizator**: placówka z pliku logo (`gamaplamawinda-full-logo.svg` → „GAK Gama, GAK Plama, GAK Winda”);
  logo projektu bez placówki → `null`.
- **bookingUrl**: jedyny link do formularza (`forms.office.com`, `forms.cloud.microsoft`, `forms.gle`) lub bilety24
  w opisie; kilka różnych → `null`.
- **description**: tekst opisu (bez stopki „extra info”), skrócony do ~700 znaków na granicy słowa.

### Znane ograniczenia źródła
- **Lista nie ma roku ani godziny**; rok zależy od kotwicy ze strony wydarzenia (obsłużone, patrz wyżej).
- **Cykle bez dni tygodnia** („04 marzec – 16 grudzień”, godzina „18:00-20:00”) – nie wiadomo, w które dni.
  Konkretne daty z opisu („Kiedy: 1 grudnia 2026, godz. 12:00–14:00”) wyciągamy (patrz „Harmonogram z opisu”),
  ale reguł opisowych („w każdy wtorek”, „drugi poniedziałek miesiąca”) już nie → `timeKnown: false`.
- **Pole „godzina” bywa sprzeczne z opisem** („od 10:00” vs „godz. 12:00–14:00”), a zakres karty z opisem
  (karta „do 06.12”, opis wymienia warsztat 8.12 i spektakl 13.12). Wygrywa harmonogram z opisu w obrębie zakresu karty.
- **Wystawy** mają godziny otwarcia co najwyżej opisowo („w dni powszednie do godz. 16:00”) → wystawa jako
  przedział `timeKnown: false`; godzinę ma tylko wernisaż.
- **Godzina wolnym tekstem**: „różne godziny”, „całą dobę”, „brak wyznaczonych godzin”, „film: 18:00, spacery: 13:00 i 15:00” → `timeKnown: false`.
- **Brak**: języka wydarzenia, „pod dachem/plener”, minimalnego wieku, ustrukturyzowanej dostępności
  (jest tylko tekst „Dostępność” → `accessibility.raw`; booleany zostają `null`, bo tekst zawiera zaprzeczenia
  typu „Sala na piętrze jest niedostępna dla osób na wózkach”).
- **Adres bez miasta** i w różnych formatach („Orunia, Dworcowa 9”, „GAK. Plama, ul. Pilotów 11, Gdańsk-Zaspa”).
- **Wydarzenia wielodniowe zaczynające się przed `from`** mają `start` spoza `range`; backend usuwa nieaktualne
  po `start_at::date BETWEEN from AND to`, więc takie wydarzenie zniknięte ze źródła nie zostanie usunięte –
  proponujemy backendowi warunek „trwa w zakresie” (`start_at::date <= to AND coalesce(end_at, start_at)::date >= from`).
- **Literówki** w źródle („Famillijne”, „bezpłany”, „niepełnośprawnością”) – znane obsłużone, nowe trafią do ostrzeżeń.

### robots.txt / regulamin (sprawdzone 2026-12-01)
`robots.txt`: `User-agent: * / Disallow:` (pusto) – wszystko dozwolone. `/regulaminy/` zawiera tylko „Regulamin
uczestnictwa w wydarzeniach” (PDF) – nic o treściach strony ani pobieraniu automatycznym.

---

## Testy
```bash
pytest scrapers -q
```
Bez sieci (autouse fixture blokuje `requests`, `responses` udaje backend). Fixtures: `scrapers/tests/fixtures/` –
strony z `zadanie/` (`*_saved.html`) + strony zapisane 2026-12-01 (listy 10-2026, 12-2026, 01-2027 i 14 stron wydarzeń:
cykl tygodniowy, lista dat, wystawa z wernisażem przez Nowy Rok, dwie sesje jednego dnia, godziny per data,
płatne, mieszana cena, online, „różne godziny”, adres wielu placówek).
Nową stronę do testów: `python -m scrapers.gak --url <URL> --save-fixtures scrapers/tests/fixtures/`.
