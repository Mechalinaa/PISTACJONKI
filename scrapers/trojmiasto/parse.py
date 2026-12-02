"""Parsowanie stron Trojmiasto.pl: czyste funkcje HTML -> dict (bez sieci, bez normalizacji).

Teksty ze źródła zostają 1:1 (po złączeniu białych znaków), żeby `--url` / `--html` mogły pokazać
„co strona mówi” obok znormalizowanego Event.

Rodzaje stron:
- lista dnia: `/imprezy/miasto,gdańsk,dzien,RRRR-MM-DD.html?strona=K&offset=30` – karty `article.event__item__container`,
- strona wydarzenia: `…-impNNN.html` – nagłówek `#imp_header`, lista szczegółów `ul.imp-details-list`, JSON-LD `Event`,
- strona spektaklu: `/kultura/…-sNNN.html?imp=NNN` – blok „Najbliższe przedstawienie” (`li.SpectacleSchedule__item`),
- inne (landing festiwalu bez szczegółów, przekierowanie na listę) → `kind: "other"`.
"""
from __future__ import annotations

import json
import re
from typing import Any
from urllib.parse import unquote, urljoin

from bs4 import BeautifulSoup, Tag
from requests.utils import requote_uri

from ..core.pl import normalize_space

BASE_URL = "https://www.trojmiasto.pl"
LIST_URL = "https://www.trojmiasto.pl/imprezy/"
CITY_FILTER = "miasto,gda%C5%84sk"
# Serwer renderuje 20 kart, a resztę strony (do 50) doładowuje JS z `/_ajax/…` (zakazane w robots.txt).
# Parametr `offset` zwykłej strony HTML („wznów od N”) renderuje od razu pełną stronę: offset=30 → 50 kart.
PAGE_SIZE = 50
OFFSET_FULL_PAGE = 30
IMP_ID = re.compile(r"-imp(\d+)\.html|[?&]imp=(\d+)")


class ParseError(Exception):
    pass


def list_url(day: str, page: int = 0, outdoor: bool = False) -> str:
    """URL listy wydarzeń w Gdańsku jednego dnia (RRRR-MM-DD); `outdoor` = filtr „Plenerowe”."""
    path = f"{LIST_URL}{CITY_FILTER},dzien,{day}{',plenerowe,1' if outdoor else ''}.html"
    query = f"?strona={page}&offset={OFFSET_FULL_PAGE}" if page else f"?offset={OFFSET_FULL_PAGE}"
    return path + query


def clean_url(url: str | None) -> str | None:
    if not url:
        return None
    return requote_uri(unquote(urljoin(BASE_URL, url.strip())))


def imp_id_from_url(url: str | None) -> str | None:
    m = IMP_ID.search(url or "")
    return (m.group(1) or m.group(2)) if m else None


def _soup(html: str) -> BeautifulSoup:
    return BeautifulSoup(html, "lxml")


def _text(el: Tag | None, sep: str = " ") -> str:
    return normalize_space(el.get_text(sep)) if el is not None else ""


def _clean(el: Tag) -> Tag:
    """Usuwa skrypty, modale z biletami i przyciski z kopii elementu (zostaje sam tekst źródła)."""
    el = BeautifulSoup(str(el), "lxml")
    for junk in el.select("script, style, div[style*='display:none'], .tickets-online, .kup_bilet_wrap, "
                          "a.ticket-buy, a.bilety_info_link, img"):
        junk.decompose()
    return el


def detect_page_type(html: str) -> str:
    if re.search(r'<article class="event__item__container"', html) and "data-event-page" in html:
        return "list"
    if 'id=\'imp_header\'' in html or 'id="imp_header"' in html or "SpectacleSchedule__item" in html:
        return "event"
    return "unknown"


# --- lista -------------------------------------------------------------------
def _parse_card(art: Tag) -> dict[str, Any] | None:
    item = art.select_one("[data-imp-id]")
    title_a = art.select_one("a.event__item__title")
    if item is None or title_a is None or not title_a.get("href"):
        return None
    date_p = art.select_one("p.event__item__date")
    hour_el = date_p.select_one(".event__item__date__hour") if date_p else None
    hour_text = _text(hour_el) or None
    day_text = None
    if date_p is not None:
        dp = BeautifulSoup(str(date_p), "lxml")
        for x in dp.select(".event__item__date__hour, .event__item__date__cyclic"):
            x.decompose()
        day_text = normalize_space(dp.get_text(" ")).rstrip(", ").strip() or None
    cat_a = art.select_one(".event__item__category a")
    price_el = art.select_one(".event__item__offers__price")
    city = _text(art.select_one(".event__item__location__city")).rstrip(",").strip() or None
    term = art.select_one("[data-term]")
    img = art.select_one("img[itemprop=image]")
    return {
        "id": item["data-imp-id"],
        "url": clean_url(title_a["href"]),
        "title": _text(title_a),
        "listDate": date_p.get("content") if date_p is not None else None,
        "dayText": day_text,
        "timeText": hour_text,
        "dateText": _text(date_p) or None,
        "cyclic": bool(date_p is not None and date_p.select_one(".event__item__date__cyclic")),
        "category": _text(cat_a) or None,
        "types": [_text(a) for a in art.select(".event__item__types a")],
        "priceText": _text(_clean(price_el)) or None if price_el is not None else None,
        "place": _text(art.select_one(".event__item__location__place")) or None,
        "city": city,
        "kids": art.select_one(".event__item__title__kids") is not None,
        "imageUrl": img.get("src") if img is not None else None,
        "terms": [t for t in term["data-term"].split(",") if t] if term is not None else None,
    }


def parse_list_page(html: str) -> dict[str, Any]:
    """Lista dnia → {total, eventCount, pageCount, pageComplete, filterLabel, cards, invalidCards}.

    Bierzemy TYLKO karty z `#events-wrap` (bez „Podobnych”, polecanych i listy zastępczej przy braku wyników).
    """
    soup = _soup(html)
    wrap = soup.select_one("#events-wrap")
    if wrap is None:
        raise ParseError("brak #events-wrap – to nie jest strona listy")
    m = re.search(r"Znaleziono\s*<strong>(\d+)</strong>", html)
    total = int(m.group(1)) if m else None
    page = wrap.select_one("[data-event-page]")

    def num(attr: str) -> int | None:
        v = page.get(attr) if page is not None else None
        return int(v) if v is not None and str(v).isdigit() else None

    cards, invalid = [], 0
    for art in wrap.select("article.event__item__container"):
        c = _parse_card(art)
        if c is None:
            invalid += 1
        else:
            cards.append(c)
    label = _text(soup.select_one(".tips__result h2")) or None
    return {
        "total": total,
        "eventCount": num("data-event-count"),
        "pageCount": num("data-page-count"),
        "pageComplete": num("data-page-complete"),
        "pageOffset": num("data-page-offset"),
        "filterLabel": label,
        "cards": cards,
        "invalidCards": invalid,
    }


# --- JSON-LD ------------------------------------------------------------------
def _ld_events(soup: BeautifulSoup) -> list[dict[str, Any]]:
    out = []
    for s in soup.select('script[type="application/ld+json"]'):
        try:
            data = json.loads(s.string or "")
        except ValueError:
            continue
        for it in data if isinstance(data, list) else [data]:
            if isinstance(it, dict) and it.get("@type") == "Event":
                out.append(it)
    return out


def _ld_summary(ev: dict[str, Any] | None) -> dict[str, Any] | None:
    if not ev:
        return None
    loc = ev.get("location") if isinstance(ev.get("location"), dict) else {}
    addr = loc.get("address") if isinstance(loc.get("address"), dict) else {}
    offers = ev.get("offers") if isinstance(ev.get("offers"), dict) else {}
    image = ev.get("image")
    if isinstance(image, list):
        image = image[0] if image else None
    if isinstance(image, dict):
        image = image.get("url")
    return {
        "name": ev.get("name"),
        "url": ev.get("url"),
        "startDate": ev.get("startDate"),
        "endDate": ev.get("endDate"),
        "eventStatus": ev.get("eventStatus"),
        "attendanceMode": ev.get("eventAttendanceMode"),
        "image": image,
        "postalCode": addr.get("postalCode"),
        "offerUrl": offers.get("url"),
    }


# --- strona wydarzenia --------------------------------------------------------
def _description(soup: BeautifulSoup) -> str | None:
    parts = []
    lead = soup.select_one("#article-content p.lead")
    if lead is not None:
        parts.append(_text(lead))
    body = soup.select_one("#article-content .text-contents")
    if body is not None:
        body = BeautifulSoup(str(body), "lxml")
        for junk in body.select(".calendar-info-box, .imp__textInfo, script, style"):
            junk.decompose()
        t = _text(body)
        if t:
            parts.append(t)
    return normalize_space(" ".join(parts)) or None


def _links(el: Tag | None) -> list[dict[str, str]]:
    if el is None:
        return []
    return [{"href": a["href"].strip(), "text": _text(a)} for a in el.select("a[href]")
            if a["href"].strip().startswith("http")]


def _parse_imp_page(soup: BeautifulSoup, html: str) -> dict[str, Any]:
    canonical = soup.select_one('link[rel="canonical"]')
    url = clean_url(canonical["href"]) if canonical is not None and canonical.get("href") else None
    header = soup.select_one("#imp_header")
    fav = soup.select_one("[data-imp-add-fav]")  # pierwszy w dokumencie = przycisk przy nagłówku wydarzenia
    imp_id = imp_id_from_url(url) or (fav.get("data-imp-add-fav") if fav is not None else None)

    name = header.select_one("h1 .name") if header is not None else None
    if name is not None:
        name = BeautifulSoup(str(name), "lxml")
        for x in name.select(".opinions"):
            x.decompose()
    details = soup.select_one("ul.imp-details-list")
    cal = details.select_one(".imp-details-list-calendar") if details is not None else None

    loc_li = None
    price_li = None
    if details is not None:
        for li in details.find_all("li", recursive=False):
            icon = li.select_one(".imp-details-list-icon img")
            alt = (icon.get("alt") or "") if icon is not None else ""
            if alt == "Lokalizacja":
                loc_li = li
            elif "imp-details-list-tickets" in (li.get("class") or []):
                price_li = li

    place = place_url = address = note = organizer = club = None
    if loc_li is not None:
        box = loc_li.select_one(".imp-details-list-text")
        pn = box.select_one("strong.place-name") if box is not None else None
        place = _text(pn) or None
        if pn is not None and pn.find_parent("a") is not None:
            place_url = clean_url(pn.find_parent("a").get("href"))
        if box is not None:
            b = BeautifulSoup(str(box), "lxml")
            nb = b.select_one(".nB")
            note = _text(nb) or None
            if nb is not None:
                nb.decompose()
            for x in b.select("strong.place-name, img"):
                x.decompose()
            text = normalize_space(b.get_text(" "))
            m = re.search(r"\b(Organizator|Strona klubowa)\s*:\s*(.+)$", text)
            if m:
                if m.group(1) == "Organizator":
                    organizer = normalize_space(m.group(2)) or None
                else:
                    club = normalize_space(m.group(2)) or None
                text = text[: m.start()].strip()
            address = normalize_space(re.sub(r"\s+,", ",", text)) or None

    price_text = None
    if price_li is not None:
        price_text = _text(_clean(price_li.select_one(".price") or price_li)) or None
        if price_text:
            price_text = normalize_space(re.sub(r"\s+,", ",", price_text))
    tickets = [(_text(li.select_one(".label")), _text(li.select_one(".nfo")))
               for li in soup.select("ul.bilety_info_main li")]
    info = soup.select_one(".bilety_info_tresc")
    buy = sorted({clean_url(a["href"]) for a in soup.select("#imp_header ~ * a.ticket-buy[href], "
                                                            ".imp-details-list a.ticket-buy[href]")
                  if a["href"].startswith("http")})
    ld_all = _ld_events(soup)
    # na stronie wydarzenia jest dokładnie jeden JSON-LD Event; więcej = to nie strona wydarzenia
    ld = _ld_summary(ld_all[0]) if len(ld_all) == 1 else None
    og_img = soup.select_one('meta[property="og:image"]')
    return {
        "kind": "event",
        "id": imp_id,
        "url": url,
        "title": _text(name) or None,
        "types": [_text(a) for a in soup.select(".imp-genere .types a")],
        # kategoria główna z linków podtypów: /imprezy/<kategoria>/<podtyp>/ (fallback, gdy brak karty z listy)
        "typeMains": [m.group(1) for a in soup.select(".imp-genere .types a[href]")
                      if (m := re.search(r"/imprezy/([a-z-]+)/[a-z0-9-]+/?$", a["href"]))],
        "dayName": _text(cal.select_one(".imp-details-list-day")) or None if cal is not None else None,
        "dateText": _text(cal.select_one(".imp-details-list-date")).rstrip(",").strip() or None if cal is not None else None,
        "timeText": _text(cal.select_one(".imp-details-list-hour")) or None if cal is not None else None,
        "place": place,
        "placeUrl": place_url,
        "addressText": address,
        "addressNote": note,
        "organizer": organizer,
        "club": club,
        "priceText": price_text,
        "tickets": [{"label": a, "value": b} for a, b in tickets if a or b],
        "ticketInfo": _text(info) or None,
        "ticketInfoLinks": _links(info),
        "buyLinks": buy,
        "description": _description(soup),
        "imageUrl": (ld or {}).get("image") or (og_img.get("content") if og_img is not None else None),
        "ld": ld,
    }


def _parse_spectacle_page(soup: BeautifulSoup, imp_id: str | None) -> dict[str, Any]:
    h1 = soup.select_one("h1.SpectacleInfo__title")
    if h1 is not None:
        h1 = BeautifulSoup(str(h1), "lxml")
        for x in h1.select("a"):
            x.decompose()
    organizer = None
    for dt in soup.select("dl.SpectacleInfo__details dt"):
        if _text(dt).rstrip(":").lower() == "wystawia":
            dd = dt.find_next_sibling("dd")
            organizer = _text(dd) or None
    items = {}
    for li in soup.select("li.SpectacleSchedule__item[data-imp_id]"):
        conts = li.select(".SpectacleSchedule__container")
        date_c = next((c for c in conts if c.select_one(".calendar-icon")), None)
        loc_c = next((c for c in conts if c.select_one("img.locationIcon")), None)
        price_c = next((c for c in conts if c.select_one("img.ticketsIcon")), None)
        dtext = _text(date_c.select_one(".SpectacleSchedule__content")) if date_c is not None else ""
        m = re.match(r"^(.*?)(?:\s*godz\.\s*(.+))?$", dtext)
        items[li["data-imp_id"]] = {
            "dateText": normalize_space(m.group(1)).rstrip(",") or None if m else None,
            "timeText": f"godz. {m.group(2)}" if m and m.group(2) else None,
            "place": _text(loc_c.select_one("b")) or None if loc_c is not None else None,
            "addressText": _text(loc_c.select_one("address")) or None if loc_c is not None else None,
            "priceText": _text(_clean(price_c.select_one(".SpectacleSchedule__content"))) or None
            if price_c is not None and price_c.select_one(".SpectacleSchedule__content") is not None else None,
        }
    canonical = soup.select_one('link[rel="canonical"]')
    og_img = soup.select_one('meta[property="og:image"]')
    desc = soup.select_one('meta[name="description"]')
    # „czas trwania: 2 godziny (z przerwą)” w metryczce spektaklu (obok ceny i daty premiery)
    info_text = _text(soup.select_one(".SpectacleInfo"))
    dur = re.search(r"czas trwania:\s*(.+?)(?=\s+data premiery|\s+\d+(?:[.,]\d+)?\s+\d+\s+ocen|$)", info_text, re.I)
    item = items.get(imp_id or "") or {}
    return {
        "kind": "spectacle",
        "id": imp_id,
        "url": clean_url(canonical["href"]) if canonical is not None else None,
        "title": _text(h1) or None,
        "types": [_text(a) for a in soup.select(".SpectacleInfo__tag a")],
        "dayName": None,
        "dateText": item.get("dateText"),
        "timeText": item.get("timeText"),
        "place": item.get("place"),
        "placeUrl": None,
        "addressText": item.get("addressText"),
        "addressNote": None,
        "organizer": organizer,
        "club": None,
        "priceText": item.get("priceText"),
        "tickets": [],
        "ticketInfo": None,
        "ticketInfoLinks": [],
        "buyLinks": [],
        # opis spektaklu w HTML-u jest ładowany osobno; meta description to tekst źródła (krótki)
        "description": normalize_space(desc.get("content")) or None if desc is not None else None,
        "imageUrl": og_img.get("content") if og_img is not None else None,
        "ld": None,
        "scheduleIds": sorted(items),
        "durationText": f"czas trwania: {dur.group(1)}" if dur else None,
    }


def parse_event_page(html: str, imp_id: str | None = None) -> dict[str, Any]:
    """Strona wydarzenia / spektaklu → dict. `imp_id` – id z karty (potrzebne na stronie spektaklu).

    Strona bez szczegółów (landing festiwalu, przekierowanie na listę) → {"kind": "other"}.
    """
    soup = _soup(html)
    if soup.select_one("#imp_header") is not None and soup.select_one("ul.imp-details-list") is not None:
        return _parse_imp_page(soup, html)
    if soup.select_one("li.SpectacleSchedule__item") is not None:
        return _parse_spectacle_page(soup, imp_id)
    canonical = soup.select_one('link[rel="canonical"]')
    return {"kind": "other", "url": clean_url(canonical["href"]) if canonical is not None else None}
