# Scrapery wydarzeń – „Gdańsk na dziś”

Adaptery źródeł → JSON zgodny z [`data/EVENT_SCHEMA.md`](../data/EVENT_SCHEMA.md) → (opcjonalnie) import do backendu
([`docs/BACKEND_EVENTS_SPEC.md`](../docs/BACKEND_EVENTS_SPEC.md) §2). Adaptery:
- **Gdański Archipelag Kultury** (`scrapers/gak`) – pierwszy, wzór dla kolejnych,
- **Trojmiasto.pl** (`scrapers/trojmiasto`) – wszystkie imprezy w Gdańsku z kalendarza portalu ([opis niżej](#adapter-trojmiastopl)).

```bash
python3.11 -m venv .venv && source .venv/bin/activate      # Python 3.11+
pip install -r scrapers/requirements.txt
pytest scrapers                                              # bez sieci
python -m scrapers.gak --today --debug                       # co jest dziś w GAK
python -m scrapers.trojmiasto --today --debug                # co jest dziś w Gdańsku wg Trojmiasto.pl
```
Oba adaptery mają **to samo CLI** (`scrapers/core/cli.py`) – wszystkie opcje poniżej działają dla `scrapers.trojmiasto`.

---

## Odświeżanie danych (`scripts/refresh_data.sh`)

Jedno polecenie (z katalogu repo) odświeża `data/events_{gak,trojmiasto,wbp}.json`:
```bash
scripts/refresh_data.sh                                  # od dziś przez 8 dni, wszystkie 3 źródła
scripts/refresh_data.sh --days 14                        # albo --from 2026-12-10 --to 2026-12-17
scripts/refresh_data.sh --rebuild-venues                 # + przebuduj data/venues.json (Nominatim, kilka-kilkanaście min)
scripts/refresh_data.sh --push                           # + wyślij każdy plik do backendu (BACKEND_URL, IMPORT_TOKEN z .env)
scripts/refresh_data.sh --source wbp                     # tylko wybrane źródło (można powtarzać)
PYTHON=python3 scripts/refresh_data.sh                   # domyślnie .venv/bin/python
```
- **Źródła po kolei**, każde: `python -m scrapers.<źródło> --out <plik tymczasowy> --report --diff <stary plik>`.
  Plik w `data/` jest podmieniany **dopiero po sukcesie**: kod wyjścia 0, `meta.complete = true` i > 0 wydarzeń.
  Inaczej zostaje stary plik, a skrypt idzie do następnego źródła. Logi każdego kroku (z raportem jakości
  i diffem ze starym plikiem): `.cache/refresh/<data-godzina>/`.
- **Słownik miejsc** stosuje sam scraper (krok `enrich` po geokodowaniu w `cli.py`), więc domyślnie wszystkie
  źródła dostają uzupełnienia z istniejącego `data/venues.json`. `--rebuild-venues`: po scrapowaniu
  `python -m scrapers.venues build` ze **wszystkich** `data/events_*.json` (więc obejmuje miejsca wszystkich źródeł),
  a potem drugi przebieg scraperów **z cache HTTP** (`--cache-max-age 48`, strony nie są pobierane ponownie),
  żeby wydarzenia dostały uzupełnienia z nowego słownika. Gdy budowa słownika ma błędy zapytań Nominatim,
  stary `data/venues.json` zostaje (żeby nie zgubić wpisów).
- **`--push`** wysyła gotowe pliki przez `python -m scrapers.<źródło> --push-file …` (bez ponownego scrapowania;
  te same zabezpieczenia co przy `--push`). Konfiguracja jest sprawdzana przed scrapowaniem – brak `BACKEND_URL` /
  `IMPORT_TOKEN` kończy skrypt od razu czytelnym błędem. Wysyłane są tylko źródła odświeżone w tym przebiegu.
- Na końcu tabela: źródło → liczba wydarzeń, zakres, status. Kod wyjścia 1, gdy którykolwiek krok padł
  (2 – zły parametr / brak Pythona / brak konfiguracji `--push`).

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
    pl.py               parsery PL: miesiące, dni tygodnia, daty słownie, godziny, ceny, dzielnice (czyste funkcje)
    occurrences.py      (kształt dat + godzina) -> wystąpienia; harmonogram z opisu (przeniesione z gak/)
    text.py             skracanie opisu, wybór linku do zapisów/biletów (przeniesione z gak/)
    geocode.py          Nominatim (opcjonalny krok) + geocode_query() (przeniesione z gak/)
    push.py             import do backendu
    report.py           tabela, raport jakości, diff
    cli.py              wspólne CLI
  gak/
    parse.py            HTML -> dict (czyste funkcje, bez sieci)
    normalize.py        dict -> list[Event] (lata dat, wystąpienia, venue, cena, grupy)
    adapter.py          GakAdapter: lista miesięcy -> strony wydarzeń -> Event
    __main__.py         python -m scrapers.gak
  trojmiasto/           ten sam podział: parse.py / normalize.py / adapter.py / __main__.py
  tests/                pytest, fixtures/ = zapisane strony GAK, fixtures/trojmiasto/ = Trojmiasto.pl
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

## Adapter Trojmiasto.pl

```bash
python -m scrapers.trojmiasto --from 2026-12-01 --to 2026-12-08 --out data/events_trojmiasto.json --debug
python -m scrapers.trojmiasto --from 2026-12-01 --to 2026-12-08 --push --dry-run
python -m scrapers.trojmiasto --url https://www.trojmiasto.pl/imprezy/W-samo-poludnie-Juli-Deak-imp603144.html
python -m scrapers.trojmiasto --html scrapers/tests/fixtures/trojmiasto/list_2026-12-01_p0.html \
                                     scrapers/tests/fixtures/trojmiasto/event_juli-deak_saved.html
```
Zakres: **wszystkie kategorie** kalendarza `/imprezy/` z filtrem miasta **Gdańsk** (Gdynia i Sopot pomijamy –
aplikacja jest o Gdańsku). Klucz źródła / prefiks id: `trojmiasto` (`trojmiasto-603144-2026-12-06`).
Przebieg tygodnia (2026-12-01..08, zmierzony): 32 strony list + 473 strony wydarzeń + geokodowanie ≈ 14,5 min bez cache (1 req/s); powtórka w ciągu 6 h – z cache, ~18 s. Wynik: 502 wydarzenia, 107 z `timeKnown: false`, kompletny.

### Źródło: HTML z JSON-LD, ale daty z list dziennych
- **robots.txt** (sprawdzone 2026-12-01): `/imprezy/` dozwolone; zakazane m.in. `/_ajax/`, `/bilety_online/`, `*.ical`
  – nie pobieramy z nich nic (link do `/bilety_online/…` trafia co najwyżej do `bookingUrl`, nie jest odwiedzany).
  `Content-Signal: search=yes, ai-train=no, ai-input=yes`. **Regulamin Portalu** (`/regulaminy/…-reg8.html`) dotyczy
  treści dodawanych przez użytkowników; nie zakazuje pobierania automatycznego, zakazuje „destabilizowania serwisu”
  – stąd 1 req/s i cache. Strony wydarzeń mają dopisek „Treść tworzona na podstawie materiałów prasowych organizatora”.
- **Brak API / RSS / iCal** do użycia: lista dociąga karty z `/_ajax/imprezy__list_loader/` (zakazane w robots.txt),
  eksport `.ical` też jest zakazany.
- **JSON-LD `Event`** jest na liście i na stronie wydarzenia, ale: `startDate` ma **zawsze 00:00** (godzina jest tylko
  w HTML), a `offers.price` bywa niezgodna z ceną na stronie (np. 70 przy „76 zł”) – dlatego z JSON-LD bierzemy tylko
  daty od–do (kontrola zgodności), `eventStatus` (odwołane → pomijamy) i obrazek. Reszta – z HTML.
- **Pełne listy bez AJAX-a**: serwer renderuje 20 z 50 kart strony; parametr `offset` zwykłej strony HTML („wznów od N”)
  renderuje od razu całą stronę: `…dzien,RRRR-MM-DD.html?strona=K&offset=30` → 50 kart. Kompletność sprawdzamy:
  suma unikalnych kart = licznik „Znaleziono N imprez” i `data-event-count ≥ data-page-count` na każdej stronie
  – inaczej `list-incomplete` i `--push` odmawia.

### Przebieg
1. Dla każdego dnia zakresu lista `miasto,gdańsk,dzien,D` (wszystkie strony) → karty: id `impNNN`, link, tytuł,
   kategoria + podtypy, **dzień tygodnia / zakres / reguła cyklu + godzina dla tego dnia**, cena, miejsce, ikona „dla dzieci”.
2. Ten sam dzień z filtrem **„Plenerowe”** (`…,plenerowe,1`) → te wydarzenia mają `indoor: false` i tag `plener`.
   Błąd tej listy nie gubi wydarzeń (zostaje `indoor: null`), więc nie blokuje `--push`.
3. Dla każdego unikalnego id strona z linku karty:
   - `…-impNNN.html` (także pod `/sport/`, `/dziecko/`, `/kulinaria/`) – pełne szczegóły,
   - `/kultura/…-sNNN.html?imp=NNN` – strona spektaklu: blok „Najbliższe przedstawienie” z miejscem, adresem i ceną,
   - landing festiwalu bez szczegółów / przekierowanie na listę (np. `/odpalamy-swieta/`) – Event tylko z karty
     (ostrzeżenie `no-detail`), `url` = link z karty.

### Wystąpienia
Dzień wystąpienia wyznacza **lista dzienna** (karta na liście dnia D = „wydarzenie jest w dniu D”).

| Data (strona / karta) | Godzina | Wynik |
|---|---|---|
| `6 grudnia 2026` / karta `niedziela` | `godz. 12:00`, `09:00, 11:00, 17:00`, `20.00` | event na każdy dzień z listy (godzina z karty tego dnia), kilka godzin → id z `-HHMM` |
| `w każdy wtorek (do 15.12)`, `w każdą środę (od 02.12 do 09.12.2026)` | `godz. 19:00` | event na każdy pasujący dzień tygodnia w zakresie (od: z tekstu, inaczej `startDate` z JSON-LD), **który potwierdza też lista dzienna**; wspólne `seriesId`; rozbieżność → `list-mismatch` (bez list, w `--url` – sama reguła) |
| `28 listopada - 5 grudnia 2026`, `5 - 6 grudnia 2026`, karta `piątek - niedziela` | brak / `godz. 19:00` / `10:00, 15:00` | **jedno** event od–do, `timeKnown: false`, `end` = ostatni dzień 23:59 (godzina nie mówi, w które dni – np. „Nocowisko … piątek - sobota, 19:30”); harmonogram z opisu jak w GAK (`core.occurrences`) |
| strona spektaklu `Wtorek - Piątek, 1 grudnia - 4 grudnia` (≤ 14 dni) | `godz. 10:00` | event na **każdy dzień** terminu (repertuar: portal dzieli serię na osobne terminy tam, gdzie zmienia się godzina); `time-from-repertoire` |
| zakres + reguła w opisie (`codziennie o 19:00`, `W każdą środę i piątek o godzinie 12:00`, `wtorek-piątek, godz. 17.30; …`) | zgodna z regułą / brak | event w pasujące dni (`core.occurrences.apply_description_rules`): godzina reguły = godzina z nagłówka, a bez nagłówka reguła przy „Kiedy:”/„Termin:” albo nagłówek „sprawdź w opisie”; sprzeczność / „Harmonogram może ulegać zmianom” → bez zmian |
| dowolna | `Godz. różne - sprawdź w opisie` | `timeKnown: false` + `time-unparsed` |
| nierozpoznana | – | `timeKnown: false` w dniu z listy + `date-unparsed` |

Rok: ze strony wydarzenia (`5 grudnia 2026`, `26 maja - 31 grudnia 2026`); „do 15.12” bez roku – z JSON-LD `endDate`,
gdy dzień i miesiąc się zgadzają, inaczej najbliższy rok ≥ dnia listy. Karta „piątek - niedziela” bez strony szczegółów
→ zakres liczony od dnia listy wstecz/naprzód do podanych dni tygodnia (≤ 6 dni).

### Mapowania
- **Kategoria** (`sourceCategory` = kategoria główna karty): `koncerty → muzyka`, `film, kino → film` zawsze;
  dla pozostałych decyduje pierwszy pasujący podtyp: `wernisaż/wystawa → wystawa`, `balet/teatr tańca/kurs tańca/dancing/
  clubbing → taniec`, `warsztaty/warsztat kulinarny → warsztaty`, `wieczór literacki → literatura`,
  `wykład/konferencja/debata/forum → nauka`, `spacer/gra miejska/rajd → spacer`, `muzyka na żywo/recital/opera → muzyka`,
  `projekcje filmowe → film`, `mecz/turniej/bieg/trening/joga/zajęcia rekreacyjne → sport`; inaczej domyślna dla kategorii:
  `spektakle → teatr`, `sport, rekreacja → sport`, `wystawy, spotkania → spotkanie`, `targi, konferencje → spotkanie`,
  `imprezy rozrywkowe / okolicznościowe / kulinaria → inne`; nieznana kategoria → `inne` + `category-unknown`.
  Bez karty (`--url`) kategoria główna z linków podtypów (`/imprezy/koncerty/jazz/`). Podtypy i tagi portalu → `tags`.
- **Cena** = tekst z nagłówka strony (`60 zł, ulgowy 30 zł` → 30–60, `isFree: false`; `wstęp wolny` → 0/0, `true`),
  bez strony – z karty (`bilety 52,90 zł przedsprzedaż 41,90-49,90 zł`). `wymagana rezerwacja` → `registrationRequired: true`.
  `na zaproszenie`, `Szczegóły w opisie` → liczby `null`, tekst w `price.raw`.
- **Miejsce**: `venue.name` = nazwa miejsca (`Fundacja Palma`), inaczej z karty, inaczej ulica/opis (`Sopocka 14`,
  `Trójmiejski Park Krajobrazowy`), inaczej miasto (`Gdańsk` – np. festiwal w wielu miejscach). `venue.address` = tekst
  źródła (`Gdańsk, Rajska 6 (I piętro)`). `district` tylko z dopisku w nawiasie, gdy to dzielnica (`(Oliwa)`, `(Letnica)`).
  Geokodujemy tylko adresy z numerem.
- **Dla kogo**: ikona „dla dzieci” na karcie albo podtyp `teatr dla dzieci` → `audience.groups: ["dzieci"]`
  (`familyFriendly` zostaje `null` – źródło nie mówi „rodzinne”).
- **Organizator**: `Organizator: …` ze strony wydarzenia, `wystawia: …` ze strony spektaklu (`Strona klubowa: Lechia Gdańsk`
  to nie organizator → `null`).
- **bookingUrl**: znany serwis zapisów (forms.gle, bilety24 …) albo jedyny link w „Informacji o biletach”
  (`https://fpalma.pl/produkt/juli-deak/`), inaczej jedyny przycisk „Kup bilet”; kilka różnych → `null`.
- **isOnline**: `true` tylko przy `eventAttendanceMode: Online…` w JSON-LD; `Offline` jest na każdej stronie (szablon),
  więc nie traktujemy go jako informacji → `null`.
- **Odwołane** (`eventStatus: EventCancelled`) – pomijane (ostrzeżenie `cancelled`).

### Znane ograniczenia źródła
- **Brak**: języka wydarzenia, dostępności (żadnych informacji o wózkach, pętli itp.), minimalnego wieku. Koniec
  wydarzeń jednodniowych tylko z nagłówka („19:00 - 21:00”), z opisu („Czas trwania : 17:00-19:00”) albo z czasu trwania
  („Czas trwania pokazu 109 min”, metryczka spektaklu „czas trwania: 2 godziny”) – inaczej `end: null`. `indoor: true` nigdy – źródło oznacza tylko plenerowe.
- **Zakresy z godziną** („26 maja - 31 grudnia 2026, godz. 19:00”, „sobota - niedziela, Godz. 10:00, 15:00”) –
  bez reguły / listy terminów w opisie nie wiadomo, czy codziennie → jedno wydarzenie `timeKnown: false`
  (np. „Skrzypek na dachu”: nagłówek „15 listopada - 6 grudnia, godz. 11:00”, a pokaz 6.12 jest o 12:00).
  `data-term` na karcie kina wymienia każdy dzień zakresu (także przy seansach tylko w poniedziałki) – to nie potwierdzenie.
  Wystawy z „godz. 10:00 - 17:00” → `openingHours` (patrz „Godziny – `scrapers/core/hours.py`”). Moduł biletów na stronie wymienia czasem konkretne
  terminy, ale bywa sprzeczny z nagłówkiem (19:00 vs 19:15, terminy innych dni) – nie używamy go.
- **Te same wydarzenia co w GAK** (np. „Bursztyn przynosi szczęście, ale”, seanse w GAK Winda) – Trojmiasto.pl agreguje
  inne źródła; deduplikacja między źródłami nie jest zadaniem adaptera (id mają różne prefiksy).
- **Karty bez strony szczegółów** (landing festiwalu) – brak adresu i opisu, `venue.name` = `Gdańsk`.
- Jak w GAK: wielodniowe wydarzenia zaczęte przed `from` mają `start` spoza `range` (backend usuwa nieaktualne po `start_at`).

---

## Adapter WBP Gdańsk (Biblioteka)

```bash
python -m scrapers.wbp --from 2026-12-01 --to 2026-12-08 --out data/events_wbp.json --debug
python -m scrapers.wbp --from 2026-12-01 --to 2026-12-08 --push --dry-run
python -m scrapers.wbp --url https://wbpg.org.pl/wydarzenia/lets-talk-konwersacje-po-angielsku/
python -m scrapers.wbp --html scrapers/tests/fixtures/wbp/list_nadchodzace_trimmed.html \
                              scrapers/tests/fixtures/wbp/event_lets-talk-konwersacje-po-angielsku.html
```
Źródło: **Wojewódzka i Miejska Biblioteka Publiczna w Gdańsku** – wydarzenia ~30 filii w Gdańsku
(`https://wbpg.org.pl/nadchodzace-wydarzenia/`; domena `bibliotekagdanska.pl` nie istnieje). Prefiks id: `wbp`
(`wbp-31093-2026-12-03`, przedział bez sufiksu: `wbp-37104`). Uzupełnia luki GAK/Trojmiasto.pl: prawie same
**bezpłatne** wydarzenia, dużo dla **dzieci i seniorów**, wszystko **pod dachem** w filiach o stałych adresach.
Przebieg tygodnia (2026-12-01..08, zmierzony): 1 lista + 309 stron wydarzeń + 24 strony filii ≈ 15 min bez cache
(1 req/s, serwer odpowiada ~1,3 s); powtórka z cache ~6 s. Wynik: 52 wydarzenia, 15 z `timeKnown: false`, 100% ze
współrzędnymi, kompletny.

### Źródło: HTML, ale z indeksem kalendarza
- **robots.txt** (sprawdzone 2026-12-01): Yoast, `Disallow:` puste – wszystko dozwolone. Regulaminy na
  `/regulaminy-2/` dotyczą usług biblioteki (zbiory, komputery, książkomaty), nie zakazują pobierania stron.
- **Brak danych strukturalnych o wydarzeniach**: typ wpisu `wydarzenia` nie jest wystawiony w WP REST
  (`/wp-json/wp/v2/types` – tylko posts, pages, ciz_item, product…), JSON-LD to tylko Yoast `WebPage`, brak RSS/iCal.
- **Indeks**: lista `/nadchodzace-wydarzenia/` ma skrypt kalendarza `var data = {RRRR:{MM:{DD:[{text,link}]}}}` ze
  **wszystkimi** wydarzeniami serwisu (~3000, od 2021) pod **datą rozpoczęcia**. Karty HTML tej strony pokazują tylko
  15 najbliższych (paginacja `paged1`) i nie obejmują trwających wystaw – dlatego indeksem jest skrypt.
- **Strona wydarzenia**: pasek boczny z polami „Filia” (link do strony filii), „Data wydarzenia” (`03.12.2026`),
  „Godzina wydarzenia” (`17:30`, `11.45`), „Data zakończenia wydarzenia” (`03/12/2026`); grupy odbiorców
  (`.post-taxonomy-for`); treść.
- **Strona filii** (`/filia/<slug>/`): „Adres” (`ul. Opata J. Rybińskiego 9 80-320 Gdańsk Oliwa`) i linki
  „Jak dojechać?” (jakdojade / Google Maps) ze **współrzędnymi podanymi przez bibliotekę** (`tc=54.4099275:18.5642134`).
  Takie współrzędne bierzemy wprost (zgodne we wszystkich linkach, w bbox Gdańska) – bez Nominatim; inaczej
  `geo_queries` = `ulica, dzielnica, Gdańsk` jak w GAK.

### Przebieg
1. Lista → kalendarz → pozycje z datą startu w `[from − 92 dni, to]` (`LOOKBACK_DAYS`: wystawy i cykle zaczęte
   wcześniej, które trwają w zakresie; najpierw pozycje startujące w zakresie).
2. Strony wydarzeń (wszystkie), z pasków bocznych – spis filii nazwa → URL (+ nazwy wszystkich filii z filtra listy).
3. Normalizacja z filtrem okna **przed** wymaganiem miejsca: strona spoza zakresu nie generuje błędów.
4. Strona filii pobierana raz na filię (cache w adapterze).

### Wystąpienia
| Pola strony | Wynik |
|---|---|
| data = data zakończenia (lub brak), godzina `17:30` / `11.45` / `12;00` / `18: 00` | jedno wydarzenie, `timeKnown: true`, `end: null` |
| j.w. bez godziny | `timeKnown: false`, `start` 00:00 |
| data ≠ data zakończenia, bez godziny | jedno wydarzenie od–do, `timeKnown: false`, `end` = ostatni dzień 23:59 (wystawy) |
| data ≠ data zakończenia + godzina | j.w. + `time-range-ambiguous` (np. EUROSHORTS 2–4.12 „18:00” – seanse o różnych godzinach); harmonogram z opisu jak w GAK (`core.occurrences`) |
| data zakończenia < data rozpoczęcia | ignorujemy datę zakończenia + `date-unparsed` |

Wpisy cykliczne („w każdy wtorek o 17:00”) biblioteka publikuje jako jeden wpis z datą **najbliższego** spotkania
(np. `wbp-19669` „Gratka dla gracza” ma datę 01.12.2026) – bierzemy tylko tę datę, **reguły z opisu nie rozwijamy**
(opis bywa nieaktualny: „2. i 4. czwartek”, a w grudniu „tylko 3 grudnia”). Dlatego `seriesId` jest zawsze `null`.

### Mapowania
- **Kategoria**: taksonomia „Wydarzenia literackie” → `literatura`; poza nią źródło nie ma kategorii, więc
  **słowa kluczowe tytułu** (pierwsze trafienie): wernisaż/finisaż/wystaw → `wystawa`, koncert/muzyk/śpiew/kolęd →
  `muzyka`, spektakl/teatr/kamishibai → `teatr`, film/seans/kino/projekcj/euroshorts → `film`, spacer/gra miejska →
  `spacer`, gimnastyk/joga/ćwicze/szach/demi-plié → `sport`, taniec → `taniec`, warsztat/zajęcia plastyczne/kreatywn/
  origami → `warsztaty`, spotkanie autorskie/DKK/poezj/czytan/bajk/książk → `literatura`, wykład/konsultacj/kurs/
  porady/konwersacj/język → `nauka`, spotkani/klub/planszów/piknik/mikołaj → `spotkanie`, inaczej `inne`.
  `sourceCategory` = taksonomie strony („Wydarzenia dla dorosłych, Wydarzenia dla seniorów”).
- **Odbiorcy**: „Wydarzenia dla dzieci/młodzieży/dorosłych/seniorów” → `audience.groups`; seniorzy →
  `seniorFriendly: true`; `familyFriendly: true` tylko przy „rodzin…/familij…” w tytule. `ageMin` z tekstu
  („w wieku 7-12 lat”, „od lat 16”, „powyżej 7 lat”, „50+”) – tylko gdy w tytule/opisie jest jedna taka liczba.
- **Cena**: tylko zdania o cenie/wstępie („Wstęp wolny!”, „Wstęp: Wolny!”, „Zajęcia są bezpłatne”, „💰Bezpłatnie”,
  „bezpłatny bilet”, kwoty „zł”); pomijamy konkursy/nagrody („Do wygrania 500 zł”), regulaminy i linie hashtagów.
  Brak takiego zdania → `price.*` = `null` (73% wydarzeń: strona nie pisze o cenie, choć biblioteka zwykle jest bezpłatna –
  nie dopisujemy tego).
- **Zapisy**: „zapisy”, „obowiązują zapisy”, „deklaracja udziału”, „KONIEC ZAPISÓW” → `registrationRequired: true`;
  „bez zapisów” → `false`. `bookingUrl` – jedyny formularz (forms.gle itd. + Nextcloud Forms biblioteki `nc.wbpg.org.pl/…/apps/forms/`).
- **Język**: `en`/`uk` tylko, gdy tytuł mówi „po angielsku / w języku …” albo opis wiąże język z zajęciami
  („konwersacje w języku angielskim”, „we meet to talk in English”), albo opis jest po ukraińsku (≥ 40 znaków
  cyrylicy z literami і/ї/є/ґ). „Książki po angielsku” w opisie American Corner nie ustawia języka.
- **indoor** (reguła): `true`, gdy miejscem jest **filia biblioteki** (sala w budynku) i tytuł/opis nie wspomina
  pleneru („plener”, „spacer”, „wycieczka”, „w parku”, „w ogrodzie”, „piknik”…) ani innego miejsca (linia 📍/📌/„Miejsce:”
  bez słowa „bibliotek”/nazwy/ulicy filii → `venue-other`). Inaczej `null`.
- **Miejsce**: `venue.name` = filia z paska bocznego, `venue.address` = adres ze strony filii, `district` z adresu.
  Brak pola „Filia” → filia wymieniona z nazwy w tytule, a jeśli nie – w opisie („w siedzibie Biblioteki Babie Lato”),
  tylko gdy dokładnie jedna (`venue-from-text`); inaczej wydarzenie pomijamy (`no-venue`, nie blokuje `--push` – to stały
  brak w źródle). Roboczy link filii (`?post_type=filia&p=N`, 404) → URL filii ze spisu.
- **Pomijane** (ostrzeżenia, nie blokują `--push`): „ODWOŁANE” w tytule (`cancelled`); komunikaty (`not-event`): wpisy
  bez grupy odbiorców albo z tytułem „Ankieta…”, „godziny otwarcia/działania”, „przerwa … w pracy”, „będzie nieczynna”.
- **Dostępność**: zawsze `null` – strony filii mają tylko ogólne teksty („dostępna dla osób z niepełnosprawnościami”
  w opisie jednej filii), a „Opis dostępności architektonicznej” to osobny dokument. Uzupełni ją krok miejsc (OSM).

### Znane ograniczenia źródła
- Wydarzenie zaczęte ponad 92 dni przed `from` (np. całoroczne zajęcia) nie zostanie znalezione.
- Pierwszy przebieg jest wolny (~300 stron po ~1,3 s); kolejne z cache.
- Cykle „co tydzień” – tylko najbliższy termin (patrz wyżej); zakresy z godziną (`time-range-ambiguous`, 16 w tygodniu)
  → `timeKnown: false`, więc planner ich nie układa.
- Kategoria z tytułu bywa niedokładna (np. „Zabawa świąteczna dla dzieci” → `inne`).
- Duplikaty z Trojmiasto.pl: w tygodniu 2026-12-01..08 – 1 tytuł („Spotkanie autorskie z Pauliną Hendel”).

### Testy
`scrapers/tests/test_wbp.py`, fixtures `scrapers/tests/fixtures/wbp/` (zapisane 2026-12-01): 12 stron wydarzeń (konwersacje
po angielsku z formularzem zapisów, wystawa bez godziny, festiwal 3-dniowy z godziną, „11.45”, komunikat bez grup,
spotkanie autorskie, warsztaty „KONIEC ZAPISÓW”, wykład z „bezpłatnym biletem”, cykl z Panią Bajką, strona bez pola
„Filia” w zakresie i poza nim, EUROSHORTS z „książkami po angielsku”), lista z **przyciętym** skryptem kalendarza
(tylko 09–12.2026) i 3 przycięte strony filii (tylko `<body>`, `h1` i bloki `.details-column` 1:1).

---

## Słownik miejsc (OpenStreetMap): `indoor` i dostępność

Źródła prawie nie podają `indoor` (GAK 0/28, Trojmiasto.pl 7/502) ani dostępności, a wydarzenia odbywają się w
miejscach, o których wiadomo, czym są. `data/venues.json` to słownik miejsc z **OpenStreetMap** (każdy wpis ma link
do obiektu OSM); krok wzbogacania w `cli.py` uzupełnia nim pola, których źródło wydarzenia nie podaje.

```bash
python -m scrapers.venues build -v      # data/events_*.json → data/venues.json (Nominatim, 1 zapytanie/s, cache)
python -m scrapers.venues build --offline   # tylko z cache (.cache/osm_venues.json)
python -m scrapers.venues report        # raport: wpisy, przykłady z linkami OSM, miejsca bez dopasowania
python -m scrapers.gak --no-venues …    # adapter bez wzbogacania
```

### Zasady
- **Uzupełniamy tylko `null`.** Wartość ze źródła wydarzenia ma zawsze pierwszeństwo i nigdy nie jest nadpisywana.
- **Nie zgadujemy** z nazwy ani kategorii wydarzenia (koncert bywa w plenerze) – tylko fakt o miejscu z tagów OSM.
- **Brak pewnego dopasowania = brak wpisu** (lepiej mniej, ale pewnie). Bez LLM, tylko reguły poniżej.
- **Ślad pochodzenia** w `tags` wydarzenia (backend zapisuje `tags` bez zmian, więc ślad przeżywa import):
  `venue:indoor:osm`, `venue:wheelchair:osm`, `venue:accessibleToilet:osm` – to pole pochodzi z OSM, nie ze źródła;
  `osm:<typ>/<id>` – obiekt, z którego pochodzi (`https://www.openstreetmap.org/<typ>/<id>`).
- Wydarzenia `isOnline: true` pomijamy. `stepFree`, `elevator`, `inductionLoop` **nie** są wyprowadzane (OSM nie mówi tego wprost).

### Reguły (`scrapers/core/venues.py`: `INDOOR_TRUE`, `INDOOR_FALSE`, `derive`)
| Pole | Tag OSM | Wynik |
|---|---|---|
| `indoor` | `amenity` ∈ {cinema, theatre, arts_centre, library, community_centre, concert_hall, nightclub, events_venue, exhibition_centre, social_centre, restaurant, cafe, pub, bar}, `tourism` ∈ {museum, gallery}, `shop=mall`, `building` ∈ {church, cathedral, school, university, civic, sports_hall}, `leisure` ∈ {sports_hall, fitness_centre} | `true` |
| `indoor` | `leisure` ∈ {park, garden, playground, pitch}, `natural=beach`, dowolne `highway=*`, `place=square` | `false` |
| `indoor` | tagi z obu grup (sprzeczne) albo żadna reguła | `null` |
| `accessibility.wheelchair` | `wheelchair=yes` / `no` / `limited` lub brak | `true` / `false` / `null` |
| `accessibility.accessibleToilet` | `toilets:wheelchair=yes` / `no` / inne lub brak | `true` / `false` / `null` |

### Budowa słownika (`scrapers/venues/build.py`)
1. Unikalne miejsca z `data/events_*.json`: klucz = znormalizowana nazwa (małe litery, bez polskich znaków,
   dopisków w nawiasach i interpunkcji) + znormalizowany adres; kolejność wg liczby wydarzeń. Miejsca bez
   współrzędnych są pomijane (trafiają do `unmatched`).
2. Kandydaci z **Nominatim** (`extratags=1`, `namedetails=1`): `/search` po nazwie i po każdym jej nieogólnym słowie
   w oknie ±300 m wokół punktu (`viewbox`, `bounded=1`) + `/reverse` w punkcie. Tagi kandydata = klasa główna
   (`amenity=theatre`) + `extratags`.
   *Dlaczego nie Overpass:* `nwr(around:80)[name]` byłby naturalny (wszystkie obiekty w promieniu z pełnymi tagami),
   ale serwery Overpass były z naszego środowiska nieosiągalne; Nominatim jest już używany przez `core/geocode.py`.
3. Dopasowanie: nazwa zgodna (`name`, `name:pl`, `alt_name`, `short_name`, `official_name`; zbiory słów równe albo
   jeden zawiera drugi, a wspólne słowa obejmują co najmniej jedno nieogólne – „Klub ŻAK” ↔ „Klub Żak”,
   „GAK. Winda” ↔ „Winda”, ale nie „Kino X” ↔ „Kino Y”) **i** obiekt ≤ 100 m od punktu (odległość do bboxa obiektu,
   bo adres duże budynki geokoduje przy innym wejściu – np. Filharmonia ~85 m).
   Ulice, place, dzielnice (`highway`, `place`, `boundary`, `landuse`) pasują tylko przy **identycznej** nazwie
   i bez numeru domu w nazwie miejsca („Długi Targ” tak; „Wajdeloty 12A”, „GCSW Piwna”, „GAK Stacja Orunia” nie –
   to budynek przy ulicy / w dzielnicy, nie ulica). Przystanki (`public_transport`, `highway=bus_stop`, stacje) – nigdy.
4. Wygrywa najlepsza zgodność nazwy; przy remisie kilku obiektów (np. „Helios Forum Gdańsk”: kino Helios i galeria
   Forum) wynik ma tylko pola, w których wszystkie się zgadzają, reszta `null`; brak zgodnych pól → brak wpisu.
5. Wpis: `key` (nazwa, adres, lat/lng), `venue` (oryginał), `osm` (typ, id, URL, nazwa, użyte tagi, odległość),
   `osmAlso` (pozostałe obiekty remisu), `match`, `result` (`indoor`, `wheelchair`, `accessibleToilet`, `rules`),
   `fetchedAt`. `unmatched` – miejsca bez wpisu z powodem.

### Wzbogacanie (`scrapers/core/venues.py: enrich`, krok w `cli.py` po geokodowaniu)
Dopasowanie wydarzenia do wpisu: ta sama znormalizowana nazwa i adres **albo** zgodna nazwa (także z nazwą OSM)
i ≤ 80 m od punktu wpisu. Działa automatycznie dla każdego adaptera (nowe źródło nie musi nic dodawać).
`--report` pokazuje, ile pól uzupełniono; `--no-venues` wyłącza krok.

Dodatkowo (audyt `docs/DATA_QUALITY.md`):
- **Współrzędne ze słownika**, gdy geokoder nic nie dał: ten sam wpis (nazwa + adres, np. „Drizzly Grizzly,
  Elektryków 1”, którą Nominatim zna tylko jako ulicę) albo – gdy źródło nie podaje adresu z numerem (strony
  spektakli: samo „Opera Bałtycka”) – wpis o **dokładnie** tej nazwie, jednoznacznie jeden obiekt OSM. Punkt = obiekt OSM.
  Ślad: `venue:latlng:osm` + `osm:<typ>/<id>`.
- **Ulica nie opisuje lokalu pod numerem**: wpis dopasowany do obiektu `highway=*` („Targ Rybny” – ulica) nie jest
  stosowany do wydarzenia z adresem z numerem („Targ Rybny 6C” – restauracja), bo dawałby `indoor: false`.

## Geokodowanie – weryfikacja wyniku (`scrapers/core/geocode.py`)
Nominatim, gdy nie zna budynku, zwraca **środek ulicy** (np. „Jaśkowa Dolina 9/4” → punkt 1,8 km od budynku).
Dlatego wynik jest przyjmowany tylko, gdy (`accept`): leży w Gdańsku (bbox **i** „Gdańsk” w adresie wyniku – bbox
obejmuje też Borkowo, Kowale) oraz ma numer domu albo jest obiektem-miejscem (`amenity`, `building`, `tourism`, …).
Ulica / dzielnica / miasto → `null` (lepiej brak punktu niż zły). Adres „budynek/lokal” („9/4”) odrzucony na poziomie
ulicy jest ponawiany jako sam budynek („9”). Zapytanie (`geocode_query`) wymaga numeru domu i wyciąga ulicę z dłuższego
opisu („Centrum Dolna Brama, ul. Dolna Brama 8 sala nr 32” → „Dolna Brama 8”; obcina „| …” i kod pocztowy).
Cache `.cache/geocode.json` trzyma typ wyniku (`category`, `houseNumber`, `displayName`), więc reguły można zmieniać bez
ponownych zapytań; stare wpisy `[lat, lng]` są przy dostępie do sieci pobierane ponownie.

## Grupy odbiorców i dostępność z tekstu (`scrapers/core/audience.py`, `scrapers/core/access_text.py`)
Wszystkie adaptery dokładają do etykiet źródła (pole „dla kogo”, taksonomia WBP, ikona „dla dzieci” Trojmiasto.pl)
grupy wykryte z **jawnych fraz** tytułu i opisu: „dla seniorek i seniorów”, „Kino Seniora”, „UTW”, „50+”, „dla dzieci
w wieku 5–9 lat”, „warsztaty rodzinne”, „dla całej rodziny”, „dzieci i rodzice”, „Spotkania Młodzieżowe”, „dla dorosłych”,
„18+”, „tłumaczenie na PJM”. Suma, nigdy usuwanie; `seniorFriendly`/`familyFriendly` = `true` tylko przy grupie,
nigdy `false` z braku frazy. Wiek (`ageMin`) tylko z fraz zakotwiczonych w odbiorcach („Wiek: 4+”, „od 18. roku życia”).
Odrzucane: zdania o cenie („bilety ulgowe dla seniorów”), zaprzeczenia („nie dla dzieci”, „Nie zapewniamy PJM” → 
`signLanguage: false`), przedmioty i biografie („książki dla dzieci”, „seria dla młodzieży”, „prowadzi warsztaty dla
dzieci” w notce o prowadzącym), liczby niebędące wiekiem („80+ km”, „grup powyżej 10 osób”, „w wieku 16 lat” w biografii),
„seniorzy” w kontekście sportowym. Ślad: `audience:<grupa>:text`, `audience:ageMin:text`, `wiek:<od>-<do>`,
`accessibility:signLanguage:text`. GAK: sekcja „Dostępność” → `wheelchair`/`stepFree`/`accessibleToilet`/`inductionLoop`
tylko ze zdań o całym miejscu (`accessibility:<pole>:text`). WBP: wpis bez taksonomii, ale z jawną grupą w tekście
(„warsztaty dla dzieci 10+”) nie jest już odrzucany jako komunikat.

---

## Godziny – `scrapers/core/hours.py` (wspólne dla adapterów)

Audyt i liczby przed/po: `docs/DATA_QUALITY.md` („Godziny”). Wszystko zachowawcze – brak godziny jest lepszy niż zła.

| Co | Skąd | Kiedy NIE |
|---|---|---|
| reguła dni tygodnia → wystąpienia (`extract_day_rules`, `apply_description_rules`) | „codziennie o 19:00”, „w każdą środę i piątek o godzinie 12:00”, „wtorek-piątek, godz. 17.30”, „Sobota: 9:00 - 21:00”, „w soboty godz. 18.00 - 20.00” | „w niedzielę o 19:00” (pojedynczy termin), godzina reguły ≠ nagłówek, dwie reguły dla jednego dnia, „może ulegać zmianom”, wystawy |
| lista terminów (`core.pl.extract_schedule`) | „07.12 20:00”, „5 i 6 grudnia w godzinach 12:00-20:00”, „Sobota, 5 grudnia, 10:00 lub 13:30”, program „4 grudnia (piątek) 16:15 – …” | „do 16 grudnia … 18:00” (granica cyklu), godzina przy zakresie dat „29.11-1.12, 10:00” (unieważnia cały harmonogram), dzień tygodnia niezgodny z datą |
| `end` (`apply_end_inference`) | jedyny przedział „start–koniec” w opisie, „Czas trwania: 90 min”, „2 godziny (z przerwą)”, „19:00 - 02:00” (następny dzień, koniec ≤ 06:00) | późniejsze godziny w opisie (program), kilka różnych czasów trwania, „około 60 minut” |
| `openingHours` (`extract_opening_hours`) | wystawa: nagłówek „godz. 10:00 - 17:00” albo „Wystawa czynna: …, godz. 12:00–20:00 (z wyłączeniem poniedziałków)” | różne godziny w różne dni, sam wernisaż, „w godzinach otwarcia biblioteki” |

Ostrzeżenia w raporcie: `time-from-rule`, `time-from-repertoire`, `time-from-description`, `end-from-description`,
`rule-mismatch`, `rule-conflict`, `schedule-partial`.

## Testy
```bash
pytest scrapers -q
```
Bez sieci (autouse fixture blokuje `requests`, `responses` udaje backend). Fixtures: `scrapers/tests/fixtures/` –
strony z `zadanie/` (`*_saved.html`) + strony zapisane 2026-12-01 (listy 10-2026, 12-2026, 01-2027 i 14 stron wydarzeń:
cykl tygodniowy, lista dat, wystawa z wernisażem przez Nowy Rok, dwie sesje jednego dnia, godziny per data,
płatne, mieszana cena, online, „różne godziny”, adres wielu placówek).
Nową stronę do testów: `python -m scrapers.gak --url <URL> --save-fixtures scrapers/tests/fixtures/`.

Trojmiasto.pl (`fixtures/trojmiasto/`, `test_trojmiasto.py`): 4 strony z `zadanie/trojmiatopl/` (`*_saved.html`) + zapisane
2026-12-01: pełna lista dnia 2026-12-01 (2 strony, 78 kart) i „Plenerowe”, 16 stron wydarzeń (cykl „w każdy wtorek (do 15.12)”,
cykl „od … do …”, zakres bez godziny, zakres z godziną, „różne godziny”, 3 godziny jednego dnia, „20.00”, strona spektaklu,
landing bez szczegółów, brak nazwy miejsca, organizator, dzielnica w nawiasie, forms.gle, „na zaproszenie”, mecz).
Testy adaptera budują okrojoną listę dnia z prawdziwej i sprawdzają blokadę `--push` (błąd strony, zła liczba kart, `--limit`).
