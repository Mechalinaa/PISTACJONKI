"""Grupy odbiorców i wiek z JAWNYCH fraz tytułu i opisu wydarzenia (wspólne dla wszystkich adapterów).

Uzupełnienie etykiet ze źródła, nie ich zamiennik: adapter dokłada to, co wykryje ten moduł,
do grup podanych przez źródło (pole „dla kogo”, taksonomia, ikona „dla dzieci”) i niczego nie usuwa.

Zasady (patrz docs/DATA_QUALITY.md):
- etykieta tylko z frazy, która mówi wprost, DLA KOGO jest wydarzenie: „dla seniorek i seniorów”,
  „Kino Seniora”, „dla dzieci w wieku 5–9 lat”, „warsztaty rodzinne”, „dla całej rodziny”, „Wiek: 12-20 lat”,
  „tłumaczenie na PJM”. Nigdy z nazwy miejsca, kategorii ani samego słowa „dzieci” w tytule
  („Dzieci Kapitana Granta. Wykład” – brak etykiety);
- frazy w zdaniu o cenie („bilety ulgowe dla seniorów”, „wstęp dla dzieci bezpłatny”) nie są grupą odbiorców;
- zaprzeczenia („nie dla dzieci”, „Nie zapewniamy tłumaczenia na PJM”) nie dają etykiety;
- wiek tylko z fraz zakotwiczonych w odbiorcach („dzieci w wieku 4–6 lat”, „od 18. roku życia”, „Wiek: 4+”),
  a nie z biografii („odkryty w wieku 16 lat”);
- brak frazy = brak informacji (nigdy `false`, nigdy usuwanie grupy).

Pochodzenie każdej dołożonej wartości zostaje w `tags` (`audience:<grupa>:text`, `audience:ageMin:text`,
`accessibility:signLanguage:text`) – tak jak `venue:<pole>:osm` przy słowniku miejsc.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field

from .pl import normalize_space

GROUP_ORDER = ("dzieci", "rodziny", "mlodziez", "dorosli", "seniorzy", "gluchi")


def _rx(*parts: str) -> re.Pattern[str]:
    return re.compile("|".join(parts), re.I)


_W = r"[\w\-„”\"]+"  # słowo (także z łącznikiem / cudzysłowem)

# --- frazy grup (szukane w każdym zdaniu tytułu i opisu) ----------------------------------------
PATTERNS: dict[str, re.Pattern[str]] = {
    "seniorzy": _rx(
        rf"\bdla\s+(?:{_W}\s+){{0,3}}?senior(?:ów|ek|ki|a)\b",       # dla seniorów, dla seniorek i seniorów, dla aktywnych seniorów
        r"\bseniork\w*\s+i\s+senior\w*|\bsenior(?:zy|ów)\s+i\s+seniork\w*",  # zapraszamy seniorki i seniorów
        r"\bdla\s+os[óo]b\s+starszych\b",
        r"\b(?:kin[oa]|klub\w*|akademi\w*|strefa|kawiarenk\w*|dzień|dni|forum|rada|festiwal\w*)\s+seniora\b",
        r"\bsenioraln\w*\s+(?:warsztat|zajęci|spotkani|potańców|kino|klub)\w*",
        r"\buniwersytet\w*\s+trzeciego\s+wieku\b",
        r"\bzapraszamy\s+(?:[\w,]+\s+){0,4}?senior(?:ów|ki|ek)\b",
    ),
    "dzieci": _rx(
        rf"\bdla\s+(?:{_W}\s+){{0,2}}?(?:dzieci|dzieciaków|najmłodszych|maluchów|maluszków|przedszkolaków|milusińskich)\b",
        r"\bdzieci\s+(?:w\s+wieku|od\s+(?:lat\s+)?\d|\d{1,2}\s*(?:[-–]\s*\d{1,2}|\+))",
        r"\bdzieci\s+(?:w\s+wieku\s+)?(?:przedszkoln|wczesnoszkoln|szkoln)\w*",
        r"\bzapraszamy\s+(?:[\w,]+\s+){0,4}?(?:dzieci|najmłodszych|maluchy|przedszkolaki)\b",
        r"\bdla\s+kogo\s*[:?]\s*[^.\n|]{0,40}?\bdzieci\b",
        r"\b(?:rodzic\w*|opiekun\w*|mam\w*|rodzin\w*)\s+(?:i\s+opiekun\w*\s+)?z\s+dzieć\w*",
        r"\bdzieci\s+(?:i|oraz|wraz\s+z|z)\s+(?:ich\s+)?(?:rodzic\w*|opiekun\w*)",
        r"\bdzieci\s+pod\s+opiek\w+",
    ),
    "rodziny": _rx(
        r"\bdla\s+(?:cał\w+\s+)?rodzin(?:y||ami|om)\b(?!\s+zastępcz)",
        r"\bzapraszamy\s+(?:[\w,]+\s+){0,4}?(?:cał\w+\s+)?rodziny\b",
        r"\b(?:rodzic\w*|opiekun\w*|mam\w*|rodzin\w*)\s+(?:i\s+opiekun\w*\s+)?z\s+dzieć\w*",
        r"\bdzieci\s+(?:i|oraz|wraz\s+z|z)\s+(?:ich\s+)?(?:rodzic\w*|opiekun\w*)",
        r"\bfamilijn\w*",
        r"\brodzinn\w*\s+(?:\w+\s+)?(?:warsztat|spektakl|koncert|piknik|zajęci|spotkani|wydarzeni|imprez|zabaw|gr[aęy]\b"
        r"|seans|czytani|kin[oa]\b|niedziel|sobot|popołudni|poran|wycieczk|spacer|festyn|zwiedzani|przedstawieni"
        r"|oprowadzani|animacj|atrakcj|bal\b|kolędowani|potańców|mikołaj|pracowni)\w*",
        r"\b(?:warsztat|spektakl|koncert|piknik|zajęci|spotkani|wydarzeni|imprez|zabaw|seans|czytani|kin[oa]\b"
        r"|niedziel|sobot|popołudni|poran|wycieczk|spacer|festyn|zwiedzani|przedstawieni|oprowadzani|animacj"
        r"|atrakcj|potańców|pracowni)\w*\s+(?:\w+\s+)?rodzinn\w*",
    ),
    "mlodziez": _rx(
        rf"\bdla\s+(?:{_W}\s+){{0,2}}?(?:młodzieży|nastolatków|nastolatek|licealistów|uczniów\s+szkół\s+(?:średnich|ponadpodstawowych))\b",
        r"\bzapraszamy\s+(?:[\w,]+\s+){0,4}?młodzież\b",
        r"\bmłodzież\w*\s+(?:w\s+wieku|od\s+\d|\d{1,2}\s*[-–+])",
        r"\bdla\s+kogo\s*[:?]\s*[^.\n|]{0,40}?\bmłodzież",
        r"\bmłodzieżow\w*\s+(?:spotkani|klub|warsztat|zajęci|strefa|grup|kino|akademi|turniej)\w*",
        r"\b(?:spotkani|klub|warsztat|zajęci|strefa)\w*\s+młodzieżow\w*",
    ),
    "dorosli": _rx(
        rf"\bdla\s+(?:{_W}\s+){{0,2}}?dorosłych\b",
        r"\bzapraszamy\s+(?:[\w,]+\s+){0,4}?dorosłych\b",
        r"\bdla\s+kogo\s*[:?]\s*[^.\n|]{0,40}?\bdoro[sś]ł",
        r"\btylko\s+dla\s+(?:osób\s+)?pełnoletnich\b|\bosoby\s+pełnoletnie\b",
    ),
    "gluchi": _rx(
        r"\b(?:tłumacz\w*|przekład\w*)\s+(?:\w+\s+){0,3}?(?:pjm|polski\w*\s+język\w*\s+migow\w*|język\w*\s+migow\w*)",
        r"\bw\s+(?:polskim\s+)?języku\s+migowym\b",
        r"\bz\s+(?:tłumaczeniem\s+na\s+)?(?:pjm|polski\w*\s+język\w*\s+migow\w*)\b",
        r"\bdla\s+(?:os[óo]b\s+)?(?:g/)?g?łuch\w*|\bdla\s+(?:os[óo]b\s+)?niesłysząc\w*",
    ),
}
SIGN_LANGUAGE = _rx(r"\bpjm\b", r"\bjęzyk\w*\s+migow\w*")

# zdanie o cenie: grupa w nim to taryfa, nie odbiorcy („bilet ulgowy dla seniorów”, „wstęp dla dzieci bezpłatny”)
PRICE_CONTEXT = re.compile(r"\bpln\b|\bulg|\bzniż|\brabat|\bbilet|\bcen[aęy]\b|\bcennik|\d\s*zł\b|\bzł\b|\bpłatn|\bbezpłatn|\bdarmow"
                           r"|\bwstęp|\bwejściów|\bkarnet|\bza\s+darmo\b|\bgratis", re.I)
PRICE_CONTEXT_TITLE = re.compile(r"\bulg|\bzniż|\brabat", re.I)
# „dla dzieci” w opisie liczy się tylko jako odbiorcy WYDARZENIA: przed frazą (w tym samym zdaniu) musi stać
# rzeczownik wydarzenia albo zaproszenie („warsztaty dla dzieci”, „spektakl … dla całej rodziny”, „zapraszamy”),
# a nie przedmiot czy biografia („książki dla dzieci”, „seria dla młodzieży”, „prezenty dla dzieci”,
# „Muminki dla dorosłych”, „prowadzi warsztaty dla dzieci i dorosłych” w notce o prowadzącym)
EVENT_ANCHOR = re.compile(
    r"\b(?:warsztat|zajęci|spektakl|przedstawieni|seans|film|kin[oa]\b|koncert|spotkani|wydarzeni|atrakcj|program"
    r"|animacj|imprez|projekcj|pokaz|teatr|bajk|czytani|wystaw|oprowadzani|lekcj|kurs|turniej|konkurs|piknik|festyn"
    r"|strefa|kącik|wieczór|wieczor|poranek|poranki|mikołajk|zabaw[aęy]\b|escape|trening|klub|cykl|sesj"
    r"|przeznaczon|skierowan|adresowan|dedykowan|zaprasza|propozycj|ofert[ay]\b|idealn|świetn|wstęp\w*\s+dla|grup[ay]\b"
    r"|wydarzenie|edukacyjn|zadani|sensoplasty|plastyczn|felinoterapi|integracj|ćwicze|gimnasty|potańców|spacer|zwiedzani)\w*", re.I)
PERSON = re.compile(r"\b(?:prowadzi|prowadząc\w*|ilustrator\w*|pedagog\w*|animator\w*"
                    r"|twórc(?:a|y|ów|zyni)|studiował\w*|absolwent\w*)\b", re.I)
BIO = re.compile(r"\b(?:autor(?:ka|ki|em|a|zy|ów)?|książ\w*|seri[aię]"
                 r"|literatur\w*|prezent\w*|zbiórk\w*|paczk\w*|zabawk\w*|okn\w*|gryzak\w*|grzechot\w*|upomink\w*|artykuł\w*|przybor\w*|kosmetyk\w*|ubran\w*)\b", re.I)

# zaprzeczenie tuż przed frazą („nie jest przeznaczony dla dzieci”, „nie dla dzieci”)
NEGATION = re.compile(r"\b(?:nie|nieodpowiedni\w*|bez|brak|zakaz\w*)\b[^.!?]{0,30}$", re.I)
NEGATION_SIGN = re.compile(r"\bnie\s+(?:zapewniamy|ma|będzie|przewidujemy|oferujemy|jest)|\bbrak\b|\bbez\s+tłumacz", re.I)
# sport: „seniorzy” = kategoria wiekowa zawodników, nie osoby starsze
SPORT = re.compile(r"\bmecz|\bliga\b|\bligi\b|\bligow|\bturniej\w*\b|\bmistrzostw|\bzawod(?:y|ów)\b|\bpuchar|\bdrużyn", re.I)
TITLE_SENIOR = re.compile(r"\bsenior(?:zy|ki|ek|ów)\b|\bsenioralia\b|\b(?:50|55|60|65)\s*\+", re.I)
TITLE_KIDS = re.compile(r"\bmalu(?:ch|sz)\w*|\bprzedszkola\w*|\bdziecięc\w*|\bdzieciak\w*|\bdla\s+dzieci\b", re.I)
UTW = re.compile(r"\bUTW\b")  # skrót, tylko wielkie litery, tylko w tytule

# --- wiek ----------------------------------------------------------------------------------------
_AGE_ANCHOR = r"(?:dzieci\w*|osob\w*|osób|uczestni\w*|młodzież\w*|dla|wiek\w*|zapraszamy|nastolat\w*|gości\w*|widz\w*|single?)"
AGE_RANGE = re.compile(
    rf"\b(?:{_AGE_ANCHOR}\s+(?:[\w,]+\s+){{0,2}}?)?(?:w\s+wieku\s+|wiek\s*:?\s*|dla\s+dzieci\s+)(\d{{1,2}})\s*(?:[-–]|do)\s*(\d{{1,2}})\s*(?:lat|lata|roku|r\.)?",
    re.I)
AGE_RANGE_BARE = re.compile(r"\b(?:dzieci|młodzież\w*)\s+(\d{1,2})\s*[-–]\s*(\d{1,2})\s*(?:lat|lata)?\b", re.I)
AGE_FROM = re.compile(
    rf"\b{_AGE_ANCHOR}\s+(?:[\w,]+\s+){{0,3}}?(?:od|powyżej)\s+(?:lat\s+)?(\d{{1,2}})\s*(?:\.\s*)?(?:roku\s+życia|r\.\s*ż\.?|lat|lata|rż)?\b(?!\s*(?:osób|osoby|os\.|uczestnik|minut|min\b|zł|pln|km|%))"
    r"|\b(?:od|powyżej)\s+(\d{1,2})\s*(?:\.\s*)?(?:roku\s+życia|r\.\s*ż)",
    re.I)
AGE_SINGLE = re.compile(rf"\b{_AGE_ANCHOR}\s+(?:[\w,]+\s+){{0,2}}?w\s+wieku\s+(\d{{1,2}})\s*(?:lat|lata)\b", re.I)
AGE_PLUS = re.compile(rf"(?:\b{_AGE_ANCHOR}\s*:?\s+(?:[\w,]+\s+){{0,2}}?)?\b(\d{{1,2}})\s*\+(?![\d\w])", re.I)
AGE_PLUS_ANCHORED = re.compile(rf"\b{_AGE_ANCHOR}\s*:?\s+(?:[\w,]+\s+){{0,2}}?(\d{{1,2}})\s*\+(?![\d\w])", re.I)

_SENT = re.compile(r"(?<=[.!?])\s+|\n+|\s+[|/]\s+")


@dataclass
class TextAudience:
    groups: list[str] = field(default_factory=list)
    ageMin: int | None = None
    ageMax: int | None = None
    signLanguage: bool | None = None
    evidence: dict[str, str] = field(default_factory=dict)  # grupa/pole -> fraza ze źródła


def _sentences(text: str) -> list[str]:
    return [s for s in (normalize_space(x) for x in _SENT.split(text or "")) if s]


def _hits(pattern: re.Pattern[str], sent: str, is_title: bool, price_sensitive: bool = True) -> str | None:
    for m in pattern.finditer(sent):
        before = sent[max(0, m.start() - 40):m.start()]
        if NEGATION.search(before):
            continue
        if not is_title and m.group(0)[:4].lower() == "dla " and not re.match(r"dla\s+kogo", m.group(0), re.I):
            head = sent[:m.start()]
            if head.strip() and not head.rstrip().endswith(":"):
                window = head[-70:]
                anchors = [a.end() for a in EVENT_ANCHOR.finditer(window)]
                bios = [b.end() for b in BIO.finditer(window)]
                # rzeczownik wydarzenia musi być bliżej frazy niż słowo o przedmiocie/biografii
                if not anchors or (bios and bios[-1] > anchors[-1]) or PERSON.search(head):
                    continue
        if price_sensitive and "pełnolet" not in m.group(0).lower():  # „wstęp tylko dla pełnoletnich” to ograniczenie, nie taryfa
            ctx = PRICE_CONTEXT_TITLE if is_title else PRICE_CONTEXT
            # cena przed frazą w tym samym zdaniu („bilety ulgowe dla seniorów”) albo zaraz po („dzieci do 3 lat bezpłatnie”)
            if ctx.search(before) or (not is_title and ctx.search(sent[m.end():m.end() + 25])):
                continue
        return m.group(0)
    return None


def _ages(sent: str) -> list[tuple[int, int | None, str]]:
    out: list[tuple[int, int | None, str]] = []
    for m in AGE_RANGE.finditer(sent):
        a, b = int(m.group(1)), int(m.group(2))
        if a < b:
            out.append((a, b, m.group(0)))
    for m in AGE_RANGE_BARE.finditer(sent):
        a, b = int(m.group(1)), int(m.group(2))
        if a < b:
            out.append((a, b, m.group(0)))
    for m in AGE_FROM.finditer(sent):
        a = int(m.group(1) or m.group(2))
        out.append((a, None, m.group(0)))
    for m in AGE_SINGLE.finditer(sent):
        out.append((int(m.group(1)), int(m.group(1)), m.group(0)))
    for m in AGE_PLUS.finditer(sent):
        n = int(m.group(1))
        anchored = AGE_PLUS_ANCHORED.search(m.group(0)) is not None
        # „4+” bez kontekstu bywa czymkolwiek („2+1”); bez zakotwiczenia tylko 18+ i 50+/60+…
        after = sent[m.end():m.end() + 6].lower()
        if re.match(r"\s*(?:km|k\b|kg|zł|pln|%|osób|min)", after):
            continue
        if anchored or n in (18, 50, 55, 60, 65):
            out.append((n, None, m.group(0)))
    return out


def detect_audience(title: str | None, text: str | None) -> TextAudience:
    """Tytuł + opis → grupy, wiek i PJM wykryte z jawnych fraz (patrz docstring modułu)."""
    res = TextAudience()
    title = normalize_space(title)
    units = [(title, True)] + [(s, False) for s in _sentences(text or "")]
    found: dict[str, str] = {}
    ages: list[tuple[int, int | None, str]] = []
    sign_negated = False
    for sent, is_title in units:
        if not sent:
            continue
        for group, pattern in PATTERNS.items():
            if group in found:
                continue
            if group == "gluchi":
                if NEGATION_SIGN.search(sent):
                    continue
                hit = _hits(pattern, sent, is_title, price_sensitive=False)
            else:
                hit = _hits(pattern, sent, is_title)
            if hit and group == "seniorzy" and SPORT.search(sent) and not re.search(r"\bdla\b", hit, re.I):
                hit = None
            if hit:
                found[group] = hit
        if is_title:
            if "seniorzy" not in found and not SPORT.search(sent):
                m = TITLE_SENIOR.search(sent) or UTW.search(sent)
                if m and not PRICE_CONTEXT_TITLE.search(sent[:m.start()]):
                    found["seniorzy"] = m.group(0)
            if "dzieci" not in found:
                m = TITLE_KIDS.search(sent)
                if m and not NEGATION.search(sent[:m.start()]):
                    found["dzieci"] = m.group(0)
        if SIGN_LANGUAGE.search(sent) and NEGATION_SIGN.search(sent):
            sign_negated = True
        if not (PRICE_CONTEXT.search(sent) and not is_title and re.search(r"\bdo\s+(?:lat\s+)?\d", sent)):
            ages += _ages(sent)

    # wiek → ageMin/ageMax i grupy wynikające wprost z liczby lat
    if ages:
        mins = [a for a, _, _ in ages]
        maxes = [b for _, b, _ in ages if b is not None]
        adult_only = all(a >= 18 for a in mins)
        child = any(a < 18 for a in mins)
        if not (child and any(a >= 18 for a in mins)):  # sprzeczne („od 6 lat” i „18+”) → nie wiemy
            res.ageMin = min(mins)
            res.ageMax = max(maxes) if maxes and len(maxes) == len(ages) else None
            res.evidence["ageMin"] = next(t for a, _, t in ages if a == res.ageMin)
            lo, hi = res.ageMin, res.ageMax
            if lo <= 11 and "dzieci" not in found:
                found["dzieci"] = res.evidence["ageMin"]
            if lo <= 17 and (hi is None or hi >= 13) and lo >= 10 and "mlodziez" not in found:
                found["mlodziez"] = res.evidence["ageMin"]
            if adult_only and lo >= 18 and (hi is None or hi >= 18) and lo < 50 and "dorosli" not in found:
                found["dorosli"] = res.evidence["ageMin"]
            if lo >= 50 and "seniorzy" not in found:
                found["seniorzy"] = res.evidence["ageMin"]

    res.groups = [g for g in GROUP_ORDER if g in found]
    res.evidence.update({g: found[g] for g in res.groups})
    if "gluchi" in found and SIGN_LANGUAGE.search(found["gluchi"]):
        res.signLanguage = True
    elif sign_negated and "gluchi" not in found:
        res.signLanguage = False  # „Nie zapewniamy tłumaczenia na PJM” – źródło mówi to wprost
    return res


@dataclass
class AudienceMerge:
    groups: list[str]
    ageMin: int | None
    familyFriendly: bool | None
    seniorFriendly: bool | None
    signLanguage: bool | None
    tags: list[str]  # ślady pochodzenia do dopisania do Event.tags


def merge_audience(source_groups: list[str], source_age_min: int | None, family: bool | None, senior: bool | None,
                   sign_language: bool | None, detected: TextAudience) -> AudienceMerge:
    """Suma etykiet źródła i wykrytych z tekstu. Wartości ze źródła mają pierwszeństwo, nic nie jest usuwane.

    `familyFriendly`/`seniorFriendly` → true tylko, gdy grupa `rodziny`/`seniorzy` jest (ze źródła albo z frazy);
    nigdy false z braku frazy.
    """
    groups = list(source_groups)
    tags: list[str] = []
    for g in detected.groups:
        if g not in groups:
            groups.append(g)
            tags.append(f"audience:{g}:text")
    age_min = source_age_min
    if age_min is None and detected.ageMin is not None:
        age_min = detected.ageMin
        tags.append("audience:ageMin:text")
    if detected.ageMin is not None and detected.ageMax is not None and detected.ageMax < 99:
        tags.append(f"wiek:{detected.ageMin}-{detected.ageMax}")
    if family is None and "rodziny" in groups:
        family = True
    if senior is None and "seniorzy" in groups:
        senior = True
    if sign_language is None and detected.signLanguage is not None:
        sign_language = detected.signLanguage
        tags.append("accessibility:signLanguage:text")
    return AudienceMerge(groups, age_min, family, senior, sign_language, tags)
