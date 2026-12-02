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
