# Jakość danych – audyt etykiet względem stron źródłowych

**Data audytu:** 2.12.2026 · **Dane:** `data/events_{gak,trojmiasto,wbp}.json`, zakres 2–9.12.2026
(GAK 25, Trojmiasto.pl 502, WBP 46 wydarzeń) · **Metoda:** porównanie każdego pola z treścią strony źródłowej
(strony z cache HTTP scrapera, ten sam stan co dane), ręcznie, wydarzenie po wydarzeniu.

Zasada, którą sprawdzamy: **każda wartość pochodzi ze źródła, `null` = „źródło nie podaje”**. Audyt szukał dwóch
rodzajów błędów: **pominięć** (strona mówi, my mamy `null`/brak etykiety) i **fałszów** (mamy wartość, której strona
nie potwierdza). Pominięcie jest kosztem dla użytkownika (seniorka nie znajdzie „Tańców dla seniorów”), fałsz –
złamaniem zasady. Dlatego przy poprawkach wybieraliśmy zawsze stronę „brak etykiety” w razie wątpliwości.

## 1. Próbka

| Zbiór | Liczba | Jak wybrana |
|---|---|---|
| Trojmiasto.pl | 40 wydarzeń | losowo, `random.Random(2026)`, spośród 472 unikalnych wydarzeń (cykl = 1 wydarzenie) |
| GAK | 15 | jw., spośród 22 |
| WBP | 15 | jw., spośród 46 |
| Przypadki podejrzane (Trojmiasto.pl) | 7 „senior” w tytule, 14 „rodzin”, 2 „młodzież”, 21 z etykietą „dzieci” bez słowa o dzieciach w tytule/opisie | wszystkie |
| Współrzędne | **wszystkie** wydarzenia (573) i wszystkie 201 zapytań geokodera | systematycznie, patrz §4 |

Dla każdego wydarzenia z próbki: kategoria, odbiorcy (grupy, wiek), cena, data i godzina, miejsce i adres,
współrzędne, `indoor`, dostępność, języki.

## 2. Wyniki (stan PRZED poprawkami)

Legenda: **✓ zgodne** · **∅ null słusznie** (strona nie podaje) · **P pominięcie** (strona podaje, my nie) ·
**F fałsz** (wartość niezgodna ze stroną) · **(n)** = ile z nich poprawiliśmy w tej iteracji.

| Pole | Trojmiasto.pl (40) | GAK (15) | WBP (15) |
|---|---|---|---|
| `category` | 38 ✓ · 1 F · 1 dyskusyjne | 15 ✓ | 14 ✓ · 1 dyskusyjne |
| `audience.groups` | 34 ✓/∅ · **6 P (5)** · 0 F | 12 ✓ · **3 P (3)** · 0 F | 13 ✓ · **2 P (2)** · 0 F |
| `audience.ageMin` | 37 ∅ · **3 P (2)** | 13 ∅ · **2 P (2)** | 15 ✓/∅ |
| `price.*` | 40 ✓ | 15 ✓ | 15 ✓/∅ |
| data, godzina, `timeKnown` | 38 ✓ · 2 ∅ (konserwatywnie) | 15 ✓ | 14 ✓ · 1 ∅ (konserwatywnie) |
| `venue.name/address` | 39 ✓ · 1 niespójność w źródle | 15 ✓ | 15 ✓ |
| `venue.lat/lng` | 33 ✓ · 2 ∅ · **3 P (2)** · **2 F (2)** | 12 ✓ · 1 ∅ · **2 F (2 → null)** | 15 ✓ (współrzędne z WBP) |
| `indoor` | 39 ✓/∅ · **1 F (1)** | 15 ✓/∅ | 14 ✓ · 1 P |
| `accessibility.*` | 40 ✓/∅ (strony nie mają sekcji dostępności) | 6 ✓/∅ · **9 P (9)** | 15 ∅ |
| `languages` | 40 ∅ | 15 ∅ | 15 ✓/∅ |

**Fałsze w etykietach odbiorców: 0** w całej próbce. Problemem były **pominięcia** – i to systematyczne.

### Najważniejsze przykłady

**Pominięcia grup (główny problem, Trojmiasto.pl):** adapter brał grupę wyłącznie z ikony „dla dzieci” na liście
portalu. 75% wydarzeń (380/502) nie miało żadnej grupy, mimo że tytuł lub opis mówi wprost, dla kogo jest wydarzenie.
- [W swoim rytmie. Bezpłatne warsztaty taneczno-ruchowe dla seniorek i seniorów](https://www.trojmiasto.pl/imprezy/W-swoim-rytmie-Bezplatne-warsztaty-taneczno-ruchowe-dla-seniorek-i-seniorow-imp606267.html) (Klub Żak) – brak `seniorzy` (zgłoszenie zespołu).
- [Kino Seniora w Kameralnym](https://www.trojmiasto.pl/imprezy/Kino-Seniora-w-Kameralnym-bilety-15zl-grudzien-imp606977.html), [Warsztaty muzyczno-integracyjne dla seniorów](https://www.trojmiasto.pl/imprezy/Warsztaty-muzyczno-integracyjne-dla-seniorow-Muzyka-nie-zna-wieku-imp601084.html), [Darmowy bilet dla seniorów! … 32. piętro](https://www.trojmiasto.pl/imprezy/Darmowy-bilet-dla-seniorow-Wejdz-na-32-pietro-za-darmo-w-kazdy-poniedzialek-i-wtorek-imp584624.html) („powyżej 60. roku życia”) – wszystkie bez `seniorzy` (7/7 wystąpień).
- [Warsztaty rodzinne Garnizonowa Fabryka Zdobienia Piernika](https://www.trojmiasto.pl/imprezy/Warsztaty-rodzinne-Garnizonowa-Fabryka-Zdobienia-Piernika-imp606904.html) („Wiek: 4+”), [Pomposo i… – spektakl dla całej rodziny](https://www.trojmiasto.pl/kultura/Pomposo-i-muzyczny-spektakl-dla-calej-rodziny-s3196.html?imp=601488) – brak `rodziny` (0/14 tytułów z „rodzin”).
- [GIT Spotkania Młodzieżowe](https://www.trojmiasto.pl/imprezy/GIT-Spotkania-Mlodziezowe-Brzezno-imp601637.html) („Wiek: 12-20 lat”) – brak `mlodziez`.
- [Sensoplastyka](https://www.trojmiasto.pl/imprezy/Sensoplastyka-odkrywamy-swiat-imp606788.html) („dzieci i rodzice będą wspólnie…”) – brak grup.
- GAK: [„Danka złodziejka świąt”](https://gak.gda.pl/danka-zlodziejka-swiat-teatr-barnaby-spektakl-familijny/) – pole „dla kogo: familijny” daje `rodziny`, ale opis mówi „Dla kogo: dzieci w wieku przedszkolnym i wczesnoszkolnym” → brak `dzieci`; [Slam w Blokowisku](https://gak.gda.pl/slam-w-blokowisku-koniec/) „osoby od 18. roku życia” i [Harry Potter w Plamie](https://gak.gda.pl/teatr-w-blokowisku-wspolnotowe-czytanie-harryego-pottera-w-grudniu/) „osoby w wieku 8–99 lat” → brak `ageMin`.
- WBP: [Klockomania](https://wbpg.org.pl/wydarzenia/klockomania-w-bibliotece-2/) („Zapraszamy dzieci, młodzież oraz całe rodziny”) – tylko `dzieci` z taksonomii.

**„Dzieci” z ikony Trojmiasto.pl (21 podejrzanych):** wszystkie 21 mają na liście portalu ikonę
`<i title="dla dzieci" class="… event__item__title__kids">` – etykieta **pochodzi ze źródła**, nie jest zgadywana.
W 15 przypadkach opis ją potwierdza (teatr dla dzieci, „Wiek: 7+”, bajki). W 6 portal używa jej szeroko, w sensie
„odpowiednie także dla dzieci”: [Wystawa Bałtyk. Morze zielonej energii](https://www.trojmiasto.pl/imprezy/Wystawa-Baltyk-Morze-zielonej-energii-imp569223.html),
[Zakaz fotografowania (Sołdek)](https://www.trojmiasto.pl/imprezy/Zakaz-fotografowania-Morze-w-obiektywie-Karola-Przybyly-imp594621.html),
O-trening ×2 („mile widziany jest każdy, niezależnie od wieku”), [Malowanie ceramiki](https://www.trojmiasto.pl/imprezy/Malowanie-ceramiki-w-pracowni-Boropot-imp587936.html),
[Gwiazda betlejemska z krepiny](https://www.trojmiasto.pl/imprezy/Gwiazda-betlejemska-z-krepiny-warsztaty-rekodziela-imp606374.html) („osoby w każdym wieku”).
**Decyzja:** zostawiamy (usunięcie etykiety podanej przez źródło byłoby nadpisaniem źródła), ale planner powinien
traktować „dzieci” z Trojmiasto.pl bez taga `audience:dzieci:text` jako „portal oznacza jako odpowiednie dla dzieci”,
a nie „wydarzenie dla dzieci”.

**Fałsze, które znaleźliśmy:**
- `indoor: false` dla [Festiwalu krewetek w Targu Rybnym](https://www.trojmiasto.pl/imprezy/Szalenstwo-Krewetek-z-Beaujolais-imp605994.html): wydarzenie jest w restauracji „Targ Rybny” (Targ Rybny 6C), a słownik miejsc dopasował je do **ulicy** Targ Rybny w OSM (`highway=residential` → reguła „plener”).
- `category: wystawa` dla [Zielono mi. Z dziejów gdańskiej zieleni](https://www.trojmiasto.pl/imprezy/Zielono-mi-Z-dziejow-gdanskiej-zieleni-publicznej-imp606649.html) – to godzinna rozmowa; portal daje typy „spotkanie, wystawa, wykład”, a w mapowaniu „wystawa” ma pierwszeństwo przed „wykładem”. Dotyczy 9 jednorazowych oprowadzań/wykładów przy wystawach – dla użytkownika „wystawa” nie jest myląca, zostawiamy (opis w §5).
- Współrzędne: patrz §4 (punkt na środku ulicy zamiast budynku).

**Dyskusyjne, nie zmieniane:** DJ set w Hali Targowej → `taniec` (typ portalu „clubbing / disko”);
WBP „Klockomania” → `inne` (enum nie ma lepszej kategorii). Trojmiasto.pl ma 72 wydarzenia `inne`: stand-up, dni
otwarte, degustacje, kiermasze, quizy – enum nie ma dla nich kategorii, `inne` jest poprawne.

**Konserwatywne `timeKnown: false` (∅, nie błąd):** zakres dwóch dni z jedną godziną bez dni tygodnia
(„5 – 6 grudnia, godz. 12:15”) – nie wiemy, czy godzina dotyczy obu dni; reguła z `EVENT_SCHEMA.md`.

**Niespójność w źródle:** [O-trening – Złota Karczma](https://www.trojmiasto.pl/imprezy/O-trening-otwarte-spotkania-z-mapa-Zlota-Karczma-imp606170.html):
pole adresu = siedziba klubu (al. Zwycięstwa 51), a opis „5 grudnia wpadaj na Złotą Karczmę”. Trzymamy się pola
adresu (nie interpretujemy opisu), ale pinezka wskazuje siedzibę klubu, nie miejsce treningu.

**GAK – dostępność:** 9/15 stron ma sekcję „Dostępność” z jednoznacznymi zdaniami („W budynku jest pętla
indukcyjna”, „toaleta dla OzN”, „Miejsce nie jest dostępne dla osób z alternatywną motoryką”), a pola bool były
`null` (tekst trafiał tylko do `accessibility.raw`).

## 3. Poprawki i efekt (cały zbiór, nie tylko próbka)

| Poprawka | Gdzie | Efekt |
|---|---|---|
| Grupy i wiek z jawnych fraz tytułu i opisu, suma z etykietami źródła, ślad `audience:<grupa>:text` | `scrapers/core/audience.py`, wszystkie 3 adaptery | patrz tabela niżej |
| `seniorFriendly`/`familyFriendly` = `true` tylko przy grupie `seniorzy`/`rodziny` (nigdy `false` z braku frazy) | jw. | Trojmiasto: 0 → 7 / 0 → 55 |
| PJM: „tłumaczenie na PJM”, „w Polskim Języku Migowym” → `gluchi` + `signLanguage: true`; „Nie zapewniamy tłumaczenia na PJM” → `signLanguage: false` | jw. | Trojmiasto +2 `gluchi`; GAK 1× `false` |
| Dostępność z sekcji „Dostępność” GAK (tylko zdania o całym miejscu) | `scrapers/core/access_text.py`, GAK | GAK: wheelchair 0→6, stepFree 0→2, accessibleToilet 0→9, inductionLoop 0→1 |
| WBP: wpis bez taksonomii, ale z jawną grupą w tekście nie jest odrzucany jako „komunikat” | `scrapers/wbp/adapter.py` | w tym zakresie 0 zmian (dotyczyło wpisu z 16.11) |
| Geokoder odrzuca wynik „środek ulicy / dzielnica / poza miastem”, ponawia „9/4” jako „9”, wyciąga ulicę z opisu miejsca | `scrapers/core/geocode.py` | §4 |
| Słownik miejsc: współrzędne obiektu OSM dla miejsca bez adresu (dokładna nazwa, jednoznaczny obiekt) | `scrapers/core/venues.py` | +13 wydarzeń na mapie |
| Słownik miejsc: obiekt `highway` nie opisuje lokalu pod numerem | jw. | Targ Rybny: `indoor` false → null |

### Odbiorcy – przed / po

| | Trojmiasto.pl przed | po | GAK przed | po | WBP przed | po |
|---|---|---|---|---|---|---|
| wydarzenia z ≥1 grupą | 122 (24%) | **186 (37%)** | 24 (96%) | 24 (96%) | 43 (93%) | 43 (93%) |
| `seniorzy` | **0** | **7** | 7 | 7 | 11 | 11 |
| `rodziny` | 0 | 55 | 6 | 6 | 1 | 4 |
| `dzieci` | 122 | 133 | 6 | 9 | 21 | 23 |
| `mlodziez` | 0 | 14 | 10 | 13 | 9 | 10 |
| `dorosli` | 0 | 40 | 16 | 16 | 22 | 23 |
| `gluchi` | 0 | 2 | 0 | 0 | 0 | 0 |
| `ageMin` ustawione | 0 | 60 | 0 | 4 | 12 | 14 |

Przypadki podejrzane po poprawce: tytuły z „senior” 7/7 z `seniorzy`; „rodzin” 13/14 z `rodziny`
(świadomie bez: „Brydżowy Turniej Par Rodzinnych” – pary z członków rodziny, nie wydarzenie dla rodzin z dziećmi);
„młodzież” 2/2.

**Kontrola fałszywych trafień.** Każdą nową etykietę (133 wydarzenia) przejrzeliśmy z frazą, która ją dała.
Odrzucone przez reguły (i pokryte testami): taryfy („bilety ulgowe dla seniorów”, „85 PLN dzieci w wieku 5 do 14 lat”),
zaprzeczenia („nie jest przeznaczony dla dzieci”, „Nie zapewniamy tłumaczenia na PJM”), przedmioty i biografie
(„seria dla młodzieży” u autorki, „autorka książek dla dorosłych, młodzieży i dzieci”, „grzechotki i gryzaki dla
najmłodszych” w zbiórce, „prowadzi warsztaty dla dzieci i dorosłych” w notce o prowadzącym, „budki Ruchu były dla
dzieci oknem na świat”), liczby niebędące wiekiem („80+ km”, „grup powyżej 10 osób”, „odkryty w wieku 16 lat”),
bohaterowie zamiast widzów („nastolatka o imieniu Billie”), „rodzinną atmosferą”, „seniorzy” w kontekście sportowym,
samo słowo w tytule dzieła („Dzieci Kapitana Granta”). Etykiety, które zostawiliśmy, choć są szerokie:
„Mikołajki dla dorosłych? Czemu nie!” (weekend w NOMUS, 3 wydarzenia → `dorosli`), festiwal EUROSHORTS („także dla
dzieci”, osobny seans dla dzieci → `dzieci`), jarmark („atrakcje dla dzieci”).

## 4. Współrzędne – audyt systematyczny

**Klub/Kino Żak:** w obecnych danych poprawnie – 54.386996, 18.592221 = obiekt OSM „Klub Żak” (`way/28073432`),
odległość 0 m. Zgłoszony błąd pochodzi ze starej bazy (przed commitem 3f94680 Żak miał `null`) – trzeba przeładować dane.

**Metoda:** każde z 201 zapytań geokodera wysłaliśmy ponownie do Nominatim z `addressdetails` i sprawdziliśmy **typ
wyniku**; dodatkowo: te same współrzędne dla różnych miejsc, wyniki „samo Gdańsk”, odległość do obiektu OSM o tej
samej nazwie (słownik `data/venues.json`).

| Znalezisko | Skala | Przykład |
|---|---|---|
| **Wynik = środek ulicy**, nie budynek (Nominatim nie zna numeru „9/4”, „11/U3”, „15/16” i zwraca ulicę) | 19/201 zapytań (ulica albo inna gmina), 45 wydarzeń (Trojmiasto 42, GAK 3) | „Jaśkowa Dolina 9/4” → punkt 1,8 km od budynku; „Franciszka Rakoczego 11/U3” → 1,3 km; „Partyzantów 8/112” → 1,3 km |
| Ta sama para lat/lng dla różnych adresów | 1 przypadek błędny | „Jaśkowa Dolina 9/4” i „Jaśkowa Dolina 4/11” = ten sam środek ulicy (pozostałe duplikaty to ten sam budynek, np. Olivia Star / Treinta y Tres) |
| Wynik w bboxie Gdańska, ale poza miastem | 1 | „Kwietnia 39” → Aleja Ofiar 10 Kwietnia, gmina Pruszcz Gdański |
| Geokodowanie samego „Gdańsk” / dzielnicy | 0 | adapter nie geokoduje adresu bez numeru (6 wydarzeń „Gdańsk”, „różne lokalizacje” → `null` słusznie) |
| > 300 m od obiektu OSM o tej nazwie | 1 | Biblioteka Kokoszki 316 m – współrzędne podaje **sama biblioteka** na stronie filii, zostawiamy |

**Braki przed poprawką (Trojmiasto 48, GAK 4):** strony spektakli bez adresu (Opera Bałtycka 5, Stara Apteka 7,
Scena NOT 4, Teatr Miniatura 3, Malarnia 2, Mostownia 1); adres bez numeru (Targ Węglowy, Chłopska, Długa, Gradowa,
„Elektryków”, parki – 9); ulica schowana w opisie miejsca („Centrum Dolna Brama, ul. Dolna Brama 8 sala nr 32”,
„Budynek nr 13, parter ul. Dębinki 7”, „… | na holu Nowego ETI” – 6); „Gdańsk”/„różne lokalizacje” (7);
Kowale (poza Gdańskiem); GAK: wydarzenie w 3 placówkach naraz (3) i online (1) – te dwa słusznie `null`.

**Efekt poprawek:**

| | przed | po |
|---|---|---|
| Trojmiasto.pl bez współrzędnych | 48 | **37** |
| wydarzenia z punktem na środku ulicy / w innej gminie | 42 | **0** (35 poprawione na budynek lub obiekt OSM, 7 → `null`) |
| GAK bez współrzędnych | 4 | 7 (+3: GAK Gama, Starowiejska 15/16 – Nominatim zna tylko ulicę; dwa zapytania o ten sam adres dawały punkty 219 m od siebie) |
| WBP bez współrzędnych | 0 | 0 |

Na mapę wróciło 18 wydarzeń (Opera Bałtycka, Scena NOT, Teatr Miniatura, Mostownia – z obiektu OSM słownika;
Dolna Brama, Dębinki, Targ Rakowy, ETI – z wyciągniętej ulicy). Przesunięte ze środka ulicy na budynek: 35
(Natura Sztuki 248 m, Fundacja Palma 2 km, Jaśkowa Dolina 1,8 km, Good Time 1,3 km, Viva Kolor 1,3 km; drobne:
Akademia Molki 47 m, Dwór Artusa 46 m, Drizzly Grizzly 43 m – ostatni z obiektu OSM słownika). Z mapy zniknęło
10 punktów, które wskazywały środek ulicy (Jägspot ×3, GAK Gama ×4, Kartuska 31BC, „Odlewników (dawna hala 40A)”)
albo inną gminę („Kwietnia 39”) – **lepiej brak pinezki niż pinezka w złym miejscu**.
Uwaga o szumie: dla 2 wydarzeń (Piaskownica, Szczęśliwa 3: 219 m; stadion przy Pokoleń Lechii Gdańsk 1: 323 m)
Nominatim zwraca dziś inny punkt tego samego obiektu niż w poprzednim cache; przyjęliśmy nowy. Pozostałe wpisy
cache, które różniły się < 200 m, zachowały stare współrzędne (żeby nie zmieniać danych bez powodu).
WBP: 1 przesunięcie o 35 m (Łódzka 64/81 → budynek 64).

## 5. Czego nie poprawiliśmy i dlaczego

- **Szeroka ikona „dla dzieci” Trojmiasto.pl** (6/21 podejrzanych) – to etykieta źródła; opisana wyżej, decyzja po stronie plannera.
- **Kategoria przy wykładach/oprowadzaniach przy wystawach** (9 wydarzeń „wystawa”) – zmiana priorytetu typów popsułaby
  klasyfikację długich wystaw z typem „spotkanie”; dla użytkownika „wystawa” nie wprowadza w błąd.
- **Stara Apteka, Malarnia** (8 wydarzeń bez współrzędnych) – nie ma ich w słowniku miejsc (nie da się ich bezpiecznie
  dopasować bez adresu). Uzupełni je przebudowa słownika (`scripts/refresh_data.sh --rebuild-venues`), gdy któreś
  wydarzenie poda adres.
- **GAK Gama** (4 wydarzenia) – Nominatim nie zna budynku Starowiejska 15/16; słownik miejsc też go nie ma.
- **O-trening** – miejsce treningu tylko w opisie, pole adresu wskazuje siedzibę klubu (źródło).
- **Wiek zapisany bez separatora** („Single w wieku 2940 lat” – źródło zgubiło myślnik) – nie zgadujemy.
- **`ageMax`** – schemat (`EVENT_SCHEMA.md`, backend) nie ma tego pola; zakres wieku zapisujemy w tagu `wiek:<od>-<do>`
  (np. `wiek:5-9`), żeby nie zmieniać kontraktu z backendem.
- **Dostępność z opisów Trojmiasto.pl i WBP** – strony nie mają sekcji dostępności; pojedyncze wzmianki w opisach nie
  dają jednoznacznych zdań o miejscu.
- **Zdania o jednej sali** („Sala na piętrze jest niedostępna dla osób na wózkach”) nie ustawiają `wheelchair` – nie
  wiemy, w której sali jest wydarzenie.

## 6. Jak to sprawdzić samemu

```bash
python -m scrapers.trojmiasto --url https://www.trojmiasto.pl/imprezy/W-swoim-rytmie-Bezplatne-warsztaty-taneczno-ruchowe-dla-seniorek-i-seniorow-imp606267.html
# → audience.groups ["seniorzy"], tags ["audience:seniorzy:text", …]
jq '[.events[] | select(.tags | index("audience:seniorzy:text"))] | length' data/events_trojmiasto.json
pytest scrapers/tests/test_audience.py scrapers/tests/test_geocode.py scrapers/tests/test_venues.py -q
```
Każda etykieta dodana z tekstu ma ślad w `tags` (`audience:<grupa>:text`, `audience:ageMin:text`,
`accessibility:<pole>:text`, `venue:latlng:osm`), więc UI/agent mogą pokazać, skąd pochodzi.

---

# Godziny – audyt względem stron źródłowych

**Data audytu:** 2.12.2026 · **Dane:** `data/events_*.json` z 2–9.12.2026 (GAK 25, Trojmiasto.pl 502, WBP 46),
stan przed poprawkami (commit `687dfa0`, odtworzony 1:1 z cache HTTP) · **Metoda:** dla każdego wydarzenia porównanie
pól ze strony (data, godzina, lista terminów w opisie, dni tygodnia, godzina końca, czas trwania) z `start`, `end`,
`timeKnown`, `seriesId` i offsetem. Strony z cache scrapera (`.cache/http`, ten sam stan co dane).

**Próbka:** wszystkie wydarzenia z `timeKnown=false` (Trojmiasto.pl 108, GAK 6, WBP 14) + losowo
`random.seed(20261202)` po 20 wydarzeń z `timeKnown=true` z każdego źródła (GAK ma tylko 19 – wzięte wszystkie).

**Klasy:** **✓ poprawne** · **∅ słusznie bez godziny** (strona nie mówi, kiedy wydarzenie się zaczyna; dla wystaw
osobno: czy strona podaje godziny otwarcia) · **G godzina zgubiona** (strona jednoznacznie podaje godzinę wystąpień,
my mamy `timeKnown=false` albo brak terminu) · **B godzina błędna** · **K koniec zgubiony** (strona podaje koniec albo
czas trwania, my mamy `end=null`) · **(n)** = ile poprawiliśmy.

## G1. Wyniki (stan PRZED poprawkami)

| Klasa | Trojmiasto.pl `timeKnown=false` (108) | GAK `false` (6) | WBP `false` (14) | Trojmiasto.pl `true` (20) | GAK `true` (19) | WBP `true` (20) |
|---|---|---|---|---|---|---|
| ✓ poprawne | – | – | – | 18 | 15 | 17 |
| **G godzina zgubiona** | **28 (22)** | **3 (3)** | **3 (2)** | 0 | 0 | 1 (0) |
| B godzina błędna | 0 | 0 | 0 | 0 | 0 | 0 |
| **K koniec zgubiony** | – | – | – | **2 (1)** | **2 (2)** + 2 „około 60 min” | **2 (2)** |
| ∅ słusznie bez godziny – wystawa z godzinami otwarcia na stronie | 20 (18 → `openingHours`) | 2 (1) | 0 | – | – | – |
| ∅ słusznie bez godziny – pozostałe | 60 | 1 | 11 | – | – | – |
| offset niezgodny z Europe/Warsaw | 0 | 0 | 0 | 0 | 0 | 0 |

**Offsety** sprawdzone dla **wszystkich** 1311 wartości `start`/`end`/`fetchedAt` (nie tylko próbki): każdy offset
zgadza się z regułami Europe/Warsaw dla swojej daty (35 wartości letnich `+02:00`, np. start wystawy w maju i koniec
w grudniu tego samego wydarzenia mają różne offsety – poprawnie). Konwersja zawsze przez `zoneinfo`.

**Godzin błędnych: 0.** Problemem były wyłącznie **pominięcia**: godzina gubiła się przy wydarzeniach wielodniowych
(zakres dat + godzina → jedno wydarzenie `timeKnown=false`, bez sprawdzenia opisu), a koniec – bo czytaliśmy go tylko
z pola godziny („19:00 - 21:00”), a nie z opisu ani z „Czas trwania”.

## G2. Przyczyny i przykłady

| Przyczyna | Przykład (strona → dane przed) | Teraz |
|---|---|---|
| Repertuar teatru: termin „Wtorek - Piątek, 1 - 4 grudnia, godz. 10:00” na stronie spektaklu | [Tonja z Glimmerdalen](https://www.trojmiasto.pl/kultura/Tonja-z-Glimmerdalen-s3792.html?imp=604228) → 1 wydarzenie 1–4.12 `timeKnown=false` | 4 przedstawienia 10:00–12:00 („czas trwania: 2 godziny”). Portal dzieli serię na osobne terminy dokładnie tam, gdzie zmienia się godzina (5–6.12 o 12:00 to osobny imp), więc termin = codziennie o tej godzinie. Tylko serie ≤ 14 dni. |
| Reguła w opisie: „codziennie o 19:00”, „W każdą środę i piątek o godzinie 12:00”, „wtorek-piątek, godz. 17.30; sobota-niedziela, godz. 14.30”, „w każdą środę … w godzinach 18:00-20:00”, „Kiedy: każdy poniedziałek …, godz. 17:00” | [Queen Classic … By Candle Glow](https://www.trojmiasto.pl/imprezy/Queen-Classic-Grand-Piano-Concerts-By-Candle-Glow-imp604363.html) (16.10–31.03, „godz. 19:00”), [Świątecznie zaczytani](https://www.trojmiasto.pl/imprezy/Swiatecznie-zaczytani-rodzinne-czytania-performatywne-imp606963.html), [Kino Seniora](https://www.trojmiasto.pl/imprezy/Kino-Seniora-w-Kameralnym-bilety-15zl-grudzien-imp606977.html), [Otwarte Spotkania Cyrkowe](https://gak.gda.pl/otwarte-spotkania-cyrkowe-2026/), [Radio Stogi Włącza](https://gak.gda.pl/radio-stogi-wlacza-radio-stogi-connects-%D1%80%D0%B0%D0%B4%D1%96%D0%BE-%D1%81%D1%82%D0%BE%D0%B3%D0%B8-%D0%BE%D0%B1%D1%94%D0%B4%D0%BD%D1%83%D1%94/), [Ćwicz umysł (WBP)](https://wbpg.org.pl/wydarzenia/cwicz-umysl-zajecia-z-technik-pamieci-dla-seniorow-2/) | wystąpienia w pasujące dni. Warunek: godzina z reguły = godzina z nagłówka strony (dwa miejsca mówią to samo), a gdy nagłówek jej nie ma – reguła stoi przy „Kiedy:”/„Termin:”/„Data i czas:” albo nagłówek odsyła do opisu („Godz. różne - sprawdź w opisie”). |
| Lista terminów z datą liczbową („07.12 20:00”, „Daty pokazów: 15.11 11:00 06.12 12:00”), „5 i 6 grudnia w godzinach 12:00-20:00”, „Sobota, 5 grudnia, 10:00 lub 13:30” | [Skrzypek na dachu](https://www.trojmiasto.pl/imprezy/Skrzypek-na-dachu-1971-Kino-Kameralne-Cafe-imp605491.html): nagłówek „15 listopada - 6 grudnia, godz. 11:00”, a pokaz 6.12 jest o **12:00** | 6.12 12:00–15:15 (czas trwania 3 h 15 min). Rozwinięcie samego nagłówka dałoby złą godzinę – dlatego zakres + jedna godzina bez potwierdzenia **nie** jest rozwijany. |
| Program dzień po dniu z dniem tygodnia („4 grudnia (piątek) 16:15 – „Asteriks”…”, „Sobota, 5 grudnia 2026 r. 10:00-11:00 - …”) | [Weekend Mikołajkowy w Windzie](https://gak.gda.pl/weekend-mikolajkowy-w-windzie/) (GAK i Trojmiasto.pl), [Mikołajki w Sztukarium](https://www.trojmiasto.pl/imprezy/Mikolajki-w-Sztukarium-imp606103.html) | 8 i 5 wystąpień; dzień tygodnia musi zgadzać się z datą. |
| Impreza przez północ „19:00 - 02:00” odrzucana jako „koniec przed startem” | [Ugly Christmas Sweater Party](https://www.trojmiasto.pl/imprezy/Ugly-Christmas-Sweater-Party-dj-x-live-band-party-x-konkurs-sweterkowy-imp606004.html) → `timeKnown=false` | 5.12 19:00 → 6.12 02:00. Tylko gdy koniec ≤ 06:00; „18:00-17:00” dalej = błąd źródła. |
| Koniec tylko w opisie („Czas trwania : 17:00-19:00”, „w każdy czwartek w godz. 11:00-20:30”, „godz. 10:0012:00” – źródło zgubiło myślnik) albo jako czas trwania („Czas trwania pokazu 109 min”, „czas trwania: 2 godziny (z przerwą)” w metryczce spektaklu) | [Sunday Brunch](https://www.trojmiasto.pl/imprezy/Sunday-Brunch-na-33-pietrze-Nielimitowany-hiszpanski-bufet-z-widokiem-na-Trojmiasto-imp596388.html), [Let’s talk! (WBP)](https://wbpg.org.pl/wydarzenia/lets-talk-konwersacje-po-angielsku/), [Spotkania komiksowe w Gamie](https://gak.gda.pl/spotkania-komiksowe-w-gamie/) | `end` z treści strony. Tylko jedyny przedział zaczynający się o godzinie wydarzenia i bez późniejszych godzin w opisie (program „13:00-16:00 …, 16:30-19:00 …” → bez końca); czas trwania tylko jeden i dokładny („około 60 minut” pomijamy). |
| Wystawa: „godz. 10:00 - 17:00” przy zakresie „9 stycznia 2025 - 31 grudnia 2026” to godziny otwarcia | [Pobożni i cnotliwi](https://www.trojmiasto.pl/imprezy/Pobozni-i-cnotliwi-Dawni-gdanszczanie-w-zwierciadle-sztuki-imp567415.html), [Obecność miejsca: Orunia](https://gak.gda.pl/obecnosc-miejsca-orunia-miedzy-wspomnieniem-a-przyszloscia-wystawa-fotografii-wojciecha-szulca/) | dalej `timeKnown=false` (to nie seans), nowe pole `openingHours` `{from, to, days, text}`; dni tylko z jawnej frazy („od poniedziałku do piątku”, „z wyłączeniem poniedziałków”, „codziennie”). |

**Słusznie bez godziny (przykłady, celowo NIE rozwijane):** „I like Chopin” (26.05–31.12, „godz. 19:00”, opis nie
mówi, w które dni), seanse Helios „5 - 6 grudnia, godz. 10:00, 12:40” (`data-term` na karcie wymienia każdy dzień zakresu
także przy „Studenckich poniedziałkach”, które są tylko w poniedziałki – więc nie jest potwierdzeniem), „Sufit, który
ożywa. Mapping” (różne godziny w różne dni + „Harmonogram może ulegać zmianom”), Jarmark Bożonarodzeniowy (godziny
w opisie dotyczą części programu: okienka adwentowe, spotkania z Mikołajem), Konkurs Pianistyczny („29.11-1.12.2026,
10:00 i 16:00” – godzina przy zakresie dat, nie wiadomo, czy codziennie), „Choinki w dzielnicach” (każdy termin w innym
miejscu – jedno `venue` byłoby fałszem), wystawy z samą godziną wernisażu („godz. 18:00”).

## G3. Efekt na całym zbiorze (2–9.12.2026)

| | GAK przed → po | Trojmiasto.pl przed → po | WBP przed → po | Razem |
|---|---|---|---|---|
| wydarzeń | 25 → **33** | 502 → **545** | 46 → **46** | 573 → **624** |
| `timeKnown=true` | 19 → **30** | 394 → **459** | 32 → **34** | 445 → **523** |
| `timeKnown=false` | 6 → 3 | 108 → 86 | 14 → 12 | 128 → 101 |
| `timeKnown=true` z `end` | 4 → **8** | 33 → **127** | 1 → **4** | 38 → **139** |
| `openingHours` (wystawy) | 0 → 1 | 0 → 18 | 0 → 0 | 0 → 19 |

Liczba wydarzeń rośnie, bo 25 wydarzeń-przedziałów zamieniło się w wystąpienia (id `<id>-RRRR-MM-DD`, przy kilku
godzinach `-HHMM`, wspólne `seriesId`); stare id przedziałów (np. `gak-30067`, `trojmiasto-604228`) znikają.
Jedno wydarzenie WBP („Poetycka jesień w Oliwskiej”) zniknęło z zakresu: lista terminów z opisu (3.11, 20.11, 24.11,
11.12, 18.12) nie ma żadnego dnia w 2–9.12, a wcześniej było pokazywane jako trwające przez cały tydzień.
Wszystkie pozostałe pola nowych wystąpień (etykiety, ceny, współrzędne, opisy) są identyczne z polami starego
przedziału; w wydarzeniach o niezmienionym id zmieniły się tylko `end` (70), `openingHours` (19) i dla jednego
(Ugly Christmas Sweater Party) `start`/`timeKnown`.

## G4. Czego nie poprawiliśmy i dlaczego

- **Trojmiasto.pl, 6 wydarzeń z godziną na stronie** w formatach zbyt rzadkich na regułę: „Nocowisko Mikołajkowe”
  (4–5.12 to jedna noc 19:30–09:00, nie dwa wieczory), PANATO („sob. 11:00 - 19:00 ndz. 11:00 - 18:00” – skróty dni),
  Etnokiermasz i Konkurs Pianistyczny (godzina przy zakresie dat), „Pachnące warsztaty” (data po godzinie),
  „Dialog Gdański” (harmonogram zaczyna się przed zakresem karty; w 2–9.12 nie ma żadnego spotkania).
- **WBP EUROSHORTS** – program „Środa 2.12. … O 18.00 … O 19.30” w kilku filiach (różne miejsca w jednym wydarzeniu).
- **Drugi termin tego samego dnia przy znanej godzinie** („8 grudnia (wtorek) godz. 16:30 lub 17:30”, WBP; „Terminy:
  15:00-15:45 16:15-17:00”, Trojmiasto.pl) – pole godziny podaje tylko pierwszą; harmonogram z opisu stosujemy tylko,
  gdy pole godziny nie daje odpowiedzi.
- **„Czas trwania: około 60 minut”** – przybliżony, nie ustawiamy `end` (planner przyjmie domyślny czas).
- **Godziny otwarcia różne w różne dni** („wtorek 10:00 - 17:00 środa 13:00 - 17:00 …”) – `openingHours` ma jeden
  przedział, nie spłaszczamy. Godziny tylko w module biletów („codziennie 12.00-19.00”) – poza opisem.
- **Festiwale z programem w wielu miejscach** (EURO Chamber Music Festival) – każdy punkt programu ma inne miejsce.

## G5. Przepływ źródło → JSON → backend → frontend

Sprawdzony na próbce (Tonja z Glimmerdalen, Ugly Christmas Sweater Party, wystawa „Pobożni i cnotliwi”):
- **JSON**: `start`/`end` z offsetem Europe/Warsaw (zawsze `zoneinfo`).
- **Backend** (`EventMapper`): `OffsetDateTime.toInstant()` przy imporcie, w odpowiedzi `atZone(app.time-zone=Europe/Warsaw)`
  → ta sama godzina lokalna. Planner (`EventScorer`) odrzuca `timeKnown=false` („unknownTime”), brak `end` → domyślny
  czas wg kategorii. Bez błędu.
- **Frontend** (`features/discover/utils/eventUtils.ts`): `formatTime`/`formatDay` z `timeZone: 'Europe/Warsaw'`,
  przy `timeKnown=false` godzina nie jest pokazywana. Bez błędu.
- **Możliwe źródła „złych godzin” poza scraperem:**
  1. **stara baza** – `EventSeeder.java:71-74` wczytuje `data/events_*.json` tylko do pustej bazy, więc po
     przegenerowaniu danych lokalna baza dev zostaje przy starych wydarzeniach (trzeba wyczyścić bazę albo zrobić import);
  2. **nieusuwane stare przedziały** – `EventImportService.findStale` (`EventImportService.java:129-139`) usuwa tylko
     wydarzenia z `start` w zakresie paczki; przedział `trojmiasto-604228` (start 1.12) albo `gak-30067` (start 4.03)
     zastąpiony wystąpieniami zostanie w bazie obok nich (duplikat bez godziny). Propozycja: warunek „trwa w zakresie”
     (`start <= to AND coalesce(end, start) >= from`) – zgłoszone też w `scrapers/README.md`;
  3. **tryb demo frontendu** – `frontend/src/services/eventsService.ts:58` przy pustym `VITE_API_URL`
     (`apiConfig.ts:14`) czyta wbudowaną kopię `frontend/src/features/discover/data/events_gak.json` z 1.12 (27 wydarzeń,
     10 bez godziny) zamiast aktualnych danych;
  4. drobne: `frontend/src/utils/format.ts:13-28` (`formatDate`/`formatDateTime`) formatują w strefie przeglądarki –
     dziś używane tylko dla dat konta i grup, nie wydarzeń.

```bash
python -m scrapers.trojmiasto --url 'https://www.trojmiasto.pl/kultura/Tonja-z-Glimmerdalen-s3792.html?imp=604228'
python -m pytest -q scrapers/tests/test_hours.py
jq '[.events[] | select(.openingHours)] | map({title, openingHours})' data/events_trojmiasto.json
```
