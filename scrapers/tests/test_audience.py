"""Grupy odbiorców, wiek i PJM z jawnych fraz (core/audience.py) + dostępność z tekstu (core/access_text.py).

Przypadki pozytywne pochodzą z prawdziwych stron (audyt docs/DATA_QUALITY.md), negatywne – z fałszywych
trafień znalezionych podczas audytu (biografie, ceny, przedmioty „dla dzieci”, liczby niebędące wiekiem).
"""
import pytest

from scrapers.core.access_text import detect_accessibility
from scrapers.core.audience import detect_audience, merge_audience


def groups(title, text=""):
    return detect_audience(title, text).groups


# --- pozytywne ------------------------------------------------------------------------------------
@pytest.mark.parametrize("title, text, expected", [
    ("W swoim rytmie. Bezpłatne warsztaty taneczno-ruchowe dla seniorek i seniorów", "", "seniorzy"),
    ("Kino Seniora w Kameralnym bilety 15zł | grudzień", "", "seniorzy"),
    ("Warsztaty muzyczno-integracyjne dla seniorów - Muzyka nie zna wieku", "", "seniorzy"),
    ("Spotkanie", "Zapraszamy wszystkie seniorki i seniorów do udziału w zajęciach.", "seniorzy"),
    ("Wykład UTW: historia Oliwy", "", "seniorzy"),
    ("Zajęcia", "Spotkania Uniwersytetu Trzeciego Wieku.", "seniorzy"),
    ("Świąteczne warsztaty florystyczne 50+", "", "seniorzy"),
    ("Mikołajki dla dzieci na 32. piętrze", "", "dzieci"),
    ("Spotkania z Panią Bajką", "Zapraszamy dzieci w wieku przedszkolnym i wczesnoszkolnym na spotkania.", "dzieci"),
    ("Spektakl", "Dla kogo: dzieci w wieku przedszkolnym i wczesnoszkolnym", "dzieci"),
    ("Klub Malucha Karczemkowe Mamy", "", "dzieci"),
    ("Sensoplastyka", "Podczas warsztatów dzieci i rodzice będą wspólnie eksperymentować.", "rodziny"),
    ("Pomposo i... - muzyczny spektakl dla całej rodziny", "", "rodziny"),
    ("MIkołajkowe warsztaty rodzinne", "", "rodziny"),
    ("Świątecznie zaczytani - rodzinne czytania performatywne", "", "rodziny"),
    ("„Igłą, nitką, wyobraźnią” - cykl rodzinnych warsztatów rękodzielniczych", "", "rodziny"),
    ("Danka złodziejka świąt | spektakl familijny", "", "rodziny"),
    ("Klocki", "Zapraszamy dzieci, młodzież oraz całe rodziny na spotkania z klockami.", "rodziny"),
    ("GIT Spotkania Młodzieżowe | Brzeźno", "", "mlodziez"),
    ("Warsztaty z komiksu dla młodzieży – MANGA", "", "mlodziez"),
    ("Ćwiczenia z patrzenia. Warsztaty dla dorosłych", "", "dorosli"),
    ("Impreza", "Wstęp tylko dla osób pełnoletnich.", "dorosli"),
    ("Oprowadzanie w Polskim Języku Migowym po wystawie", "", "gluchi"),
    ("Czytanie performatywne", "Tłumaczenie na PJM zapewnia Fundacja.", "gluchi"),
])
def test_positive(title, text, expected):
    assert expected in groups(title, text)


@pytest.mark.parametrize("title, text, age_min, age_max", [
    ("Teatr w Blokowisku", "Dla kogo: osoby w wieku 8–99 lat, dzieci pod opieką osób dorosłych", 8, 99),
    ("Slam", "Dla kogo: osoby od 18. roku życia", 18, None),
    ("Piknik Czytelniczy", "Kreatywne spotkania z literaturą dla dzieci w wieku 5-9 lat.", 5, 9),
    ("Zumbini dla dzieci 0-3 lata", "", 0, 3),
    ("Warsztaty rodzinne", "Czas: 30 min | Wiek: 4+ Bilety: 1 bilet = wstęp dla dziecka", 4, None),
    ("Darmowy bilet dla seniorów!", "Goście powyżej 60. roku życia wejdą na Piętro Widokowe za darmo.", 60, None),
    ("GIT Spotkania Młodzieżowe", "Wstęp wolny Wiek: 12-20 lat", 12, 20),
])
def test_age(title, text, age_min, age_max):
    r = detect_audience(title, text)
    assert (r.ageMin, r.ageMax) == (age_min, age_max)


def test_age_gives_groups():
    assert "dorosli" in groups("Grinch Party", "Impreza 18+")
    assert "mlodziez" in groups("Escape room", "Wiek: 12+")
    assert "seniorzy" in groups("Wejście", "Goście powyżej 60. roku życia wchodzą za darmo")


def test_sign_language_true_and_explicit_false():
    assert detect_audience("Oprowadzanie w Polskim Języku Migowym", "").signLanguage is True
    r = detect_audience("grupa TworzyMy", "Dostępność\nNie zapewniamy tłumaczenia na Polski Język Migowy (PJM).")
    assert r.signLanguage is False and "gluchi" not in r.groups


# --- negatywne (fałszywe trafienia z audytu) ------------------------------------------------------
@pytest.mark.parametrize("title, text, absent", [
    ("Dzieci Kapitana Granta. Wykład", "", "dzieci"),                       # słowo w tytule dzieła
    ("Koncert", "Bilety ulgowe dla seniorów i studentów: 40 zł.", "seniorzy"),  # taryfa, nie odbiorcy
    ("Sunday Brunch", "Cena: 249 PLN dorośli, 85 PLN dzieci w wieku 5 do 14 lat.", "dzieci"),
    ("Liga: mecz seniorów Lechia – Arka", "", "seniorzy"),                   # kategoria sportowa
    ("Spektakl", "Spektakl nie jest przeznaczony dla dzieci.", "dzieci"),     # zaprzeczenie
    ("Darmowe piętro widokowe", "Czekamy z ciepłą, rodzinną atmosferą!", "rodziny"),
    ("Spotkanie autorskie", "Popularna jest jej seria dla młodzieży Zapomniana księga.", "mlodziez"),
    ("Spotkania Wileńskie", "Autorka książek dla dorosłych, młodzieży i dzieci.", "dorosli"),
    ("Wystawa", "Pisarka, autorka książek dla dorosłych, młodzieży i dzieci.", "dzieci"),
    ("Zbiórka prezentów", "Przynieście grzechotki i gryzaki dla najmłodszych, upominki dla nastolatków.", "dzieci"),
    ("OKO na książkę", "Prowadzi warsztaty projektowe i ilustracyjne dla dzieci i dorosłych.", "dzieci"),
    ("Wystawa", "Kiedyś budki Ruchu były dla dzieci oknem na świat.", "dzieci"),
    ("Brydżowy Turniej Par Rodzinnych", "", "rodziny"),
    ("Hokus: Królestwo magii", "Niepokorna nastolatka o imieniu Billie.", "mlodziez"),  # bohaterka, nie widz
    ("Wystawa", "Lubisz książki? Muminki dla dorosłych, jak nazywa się tę książkę.", "dorosli"),
])
def test_negative(title, text, absent):
    assert absent not in groups(title, text)


@pytest.mark.parametrize("text", [
    "Fejká odkryty w wieku 16 lat przez Christiana Löfflera.",   # biografia
    "Dla grup powyżej 10 osób konieczne jest umówienie.",        # liczba osób
    "Dystans ok. 80+ km.",                                       # jednostka
    "Mieszkanie 2+1 w centrum.",
])
def test_age_negative(text):
    assert detect_audience("Wydarzenie", text).ageMin is None


def test_no_phrase_means_no_label():
    r = detect_audience("Fejka", "Koncert muzyki elektronicznej.")
    assert r.groups == [] and r.ageMin is None and r.signLanguage is None


# --- scalanie ze źródłem ----------------------------------------------------------------------------
def test_merge_keeps_source_and_adds_provenance():
    det = detect_audience("Kino Seniora", "Dla kogo: osoby od 18. roku życia")
    m = merge_audience(["dzieci"], None, None, None, None, det)
    assert m.groups[0] == "dzieci" and "seniorzy" in m.groups      # suma, źródło pierwsze
    assert m.seniorFriendly is True and m.familyFriendly is None    # nigdy false z braku frazy
    assert "audience:seniorzy:text" in m.tags and "audience:ageMin:text" in m.tags


def test_merge_source_wins():
    det = detect_audience("Warsztaty", "dla dzieci w wieku 5-9 lat")
    m = merge_audience(["dzieci"], 7, None, None, True, det)
    assert m.ageMin == 7 and m.signLanguage is True and "audience:dzieci:text" not in m.tags
    assert "wiek:5-9" in m.tags


# --- dostępność z tekstu ------------------------------------------------------------------------------
def test_accessibility_text():
    plama = ("Budynek nie posiada barier architektonicznych w postaci schodów ani wysokich progów. Istnieje możliwość "
             "podłączenia mobilnej pętli indukcyjnej. W budynku znajduje się toaleta dla osób z niepełnosprawnością ruchową.")
    assert detect_accessibility(plama) == {"stepFree": True, "accessibleToilet": True}  # pętla „na życzenie” → null
    assert detect_accessibility("Wejście jest wąskie. Miejsce nie jest dostępne dla osób z alternatywną motoryką.") \
        == {"wheelchair": False}
    assert detect_accessibility("W budynku jest pętla indukcyjna.") == {"inductionLoop": True}
    # zdanie o jednej sali nie rozstrzyga o wydarzeniu
    assert "wheelchair" not in detect_accessibility("Sala na piętrze jest niedostępna dla osób poruszających się na wózkach.")
    assert detect_accessibility(None) == {}
