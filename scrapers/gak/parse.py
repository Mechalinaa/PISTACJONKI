"""Parsowanie stron GAK: czyste funkcje HTML -> dict (bez sieci, bez normalizacji).

Wynik zachowuje teksty ze źródła 1:1 (po złączeniu białych znaków), żeby
`--url` / `--html` mogły pokazać „co strona mówi” obok znormalizowanego Event.
"""
from __future__ import annotations

import re
from typing import Any
from urllib.parse import unquote, urljoin

from requests.utils import requote_uri

from bs4 import BeautifulSoup, Tag

from ..core.pl import month_from_name, normalize_space

BASE_URL = "https://gak.gda.pl"
CATEGORY_CLASS = re.compile(r"gak-(?:news-category-color|event-category)--([a-z0-9_-]+)")


class ParseError(Exception):
    pass


def clean_url(url: str | None) -> str | None:
    """Jedna postać URL-a: absolutny, percent-encoded (strona podaje canonical z cyrylicą,
    a lista – zakodowany)."""
    if not url:
        return None
    return requote_uri(unquote(urljoin(BASE_URL, url.strip())))


def url_key(url: str | None) -> str:
    """Klucz do porównań URL-i niezależny od kodowania i końcowego „/”."""
    return unquote(url or "").strip().rstrip("/").lower()


def _soup(html: str) -> BeautifulSoup:
    return BeautifulSoup(html, "lxml")


def _img_src(img: Tag | None) -> str | None:
    if img is None:
        return None
    src = img.get("data-src") or img.get("src")
    if not src or str(src).startswith("data:"):
        return None
    return urljoin(BASE_URL, str(src))


def _category_from(el: Tag | None) -> str | None:
    if el is None:
        return None
    for cls in el.get("class", []):
        m = CATEGORY_CLASS.match(cls)
        if m:
            return m.group(1)
    return None


# --- strona listy -----------------------------------------------------------
def parse_date_block(block: Tag | None) -> dict[str, Any]:
    """`.gak-black-date` -> {shape, parts: [(dzień, miesiąc)], text}.

    shape: 'single' | 'list' (separator ',') | 'range' (separator '-') | 'unknown'
    """
    if block is None:
        return {"shape": "unknown", "parts": [], "text": None}
    text = normalize_space(block.get_text(" ", strip=True))
    numbers = block.select(".gak-black-date__number")
    months = block.select(".gak-black-date__text")
    seps = [normalize_space(s.get_text()) for s in block.select(".gak-date-separator")]
    parts: list[tuple[int, int]] = []
    if len(numbers) != len(months):
        return {"shape": "unknown", "parts": [], "text": text}
    for n, m in zip(numbers, months):
        mo = month_from_name(m.get_text())
        day_txt = n.get_text(strip=True)
        if mo is None or not day_txt.isdigit():
            return {"shape": "unknown", "parts": [], "text": text}
        parts.append((int(day_txt), mo))
    seps_norm = {re.sub(r"[‐‑‒–—]", "-", s).strip() for s in seps}
    if len(parts) == 1 and not seps:
        shape = "single"
    elif len(parts) == 2 and seps_norm == {"-"}:
        shape = "range"
    elif len(parts) >= 2 and seps_norm == {","} and len(seps) == len(parts) - 1:
        shape = "list"
    else:
        shape = "unknown"
    return {"shape": shape, "parts": parts, "text": text}


def parse_list_page(html: str) -> dict[str, Any]:
    s = _soup(html)
    msc = s.select_one("#calendar-filters #msc")
    month = msc.get("value") if msc else None
    cards = []
    invalid = 0
    for a in s.select("a.gak-news-card__link[href]"):
        url = clean_url(a["href"])
        if not url or url.rstrip("/") == BASE_URL:
            invalid += 1  # pusty / bezsensowny href – adapter zgłosi to jako utracone wydarzenie
            continue
        title = a.select_one(".gak-news-card-box__title")
        cards.append({
            "url": url,
            "title": normalize_space(title.get_text()) if title else None,
            "sourceCategory": _category_from(a.select_one(".gak-news-category-color")),
            "imageUrl": _img_src(a.select_one("img.gak-news-card__img")),
            "date": parse_date_block(a.select_one(".gak-black-date")),
        })
    return {"month": month, "cards": cards, "invalidCards": invalid}


# --- strona wydarzenia ------------------------------------------------------
def _label(text: str) -> str:
    return normalize_space(text).lower().rstrip(":?").strip()


def _sections(container: Tag | None) -> dict[str, str]:
    """Dzieli blok na sekcje po nagłówkach h2–h4 → {nagłówek: tekst}."""
    out: dict[str, str] = {}
    if container is None:
        return out
    current = "_"
    buf: list[str] = []
    for el in container.find_all(["h2", "h3", "h4", "p", "ul", "ol", "blockquote"], recursive=False):
        if el.name in ("h2", "h3", "h4"):
            if buf:
                out[current] = normalize_space(" ".join(buf))
            current, buf = normalize_space(el.get_text(" ")).rstrip(":"), []
        else:
            buf.append(el.get_text(" "))
    if buf:
        out[current] = normalize_space(" ".join(buf))
    return out


def _description(editable: Tag | None) -> str | None:
    if editable is None:
        return None
    root = editable.find("section", recursive=False) or editable
    chunks = []
    for el in root.find_all(["h1", "h2", "h3", "h4", "p", "ul", "ol", "blockquote"], recursive=False):
        if "gak-event-extra-info" in (el.get("class") or []):
            continue
        if el.name == "header":
            continue
        txt = normalize_space(el.get_text(" "))
        if txt:
            chunks.append(txt)
    if root.name == "section":
        header = root.find("header", recursive=False)
        if header:
            chunks.insert(0, normalize_space(header.get_text(" ")))
    return "\n".join(chunks) or None


def parse_event_page(html: str) -> dict[str, Any]:
    s = _soup(html)
    h1 = s.select_one("h1.gak-event-header__text")
    if h1 is None:
        raise ParseError("brak h1.gak-event-header__text – to nie jest strona wydarzenia GAK")

    canonical = s.select_one('link[rel="canonical"]')
    og_url = s.select_one('meta[property="og:url"]')
    url = (canonical.get("href") if canonical else None) or (og_url.get("content") if og_url else None)

    post_id = None
    body = s.body
    for cls in (body.get("class", []) if body else []):
        m = re.fullmatch(r"postid-(\d+)", cls)
        if m:
            post_id = int(m.group(1))
    if post_id is None:
        alt = s.select_one('link[rel="alternate"][type="application/json"][href*="/wp/v2/posts/"]')
        if alt:
            m = re.search(r"/posts/(\d+)", alt["href"])
            post_id = int(m.group(1)) if m else None

    header = s.select_one(".gak-event-header")
    details: dict[str, str] = {}
    logo = None
    for el in (header.select(".gak-event-details__element") if header else []):
        ps = el.find_all("p", recursive=False)
        if len(ps) >= 2:
            details[_label(ps[0].get_text())] = normalize_space(ps[1].get_text(" "))
        else:
            src = _img_src(el.select_one("img"))
            if src:
                logo = unquote(src.rsplit("/", 1)[-1])

    og_img = s.select_one('meta[property="og:image"]')
    editable = s.select_one(".gak-event-editable")
    extra = s.select_one(".gak-event-extra-info")
    extra_text = normalize_space(extra.get_text(" ")) if extra else None
    if extra_text in ("—", "-", ""):
        extra_text = None
    links = []
    if editable is not None:
        for a in editable.select("a[href]"):
            if extra is not None and extra in a.parents:
                continue
            links.append({"text": normalize_space(a.get_text()), "href": a["href"].strip()})

    return {
        "postId": post_id,
        "url": clean_url(url),
        "title": normalize_space(h1.get_text()),
        "sourceCategory": _category_from(s.select_one(".gak-event-category")),
        "logo": logo,
        "details": details,
        "dateText": details.get("data"),
        "timeText": details.get("godzina"),
        "priceText": details.get("wstęp"),
        "addressText": details.get("adres"),
        "audienceText": details.get("dla kogo"),
        "description": _description(editable),
        "extraInfo": _sections(extra),
        "extraText": extra_text,
        "imageUrl": og_img.get("content") if og_img else None,
        "links": links,
    }


def detect_page_type(html: str) -> str:
    """'list' | 'event' | 'unknown' – dla trybu --html."""
    if "gak-event-header__text" in html:
        return "event"
    if "gak-news-card__link" in html or 'id="calendar-filters"' in html:
        return "list"
    return "unknown"
