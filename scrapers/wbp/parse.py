"""Parsowanie stron WBP Gdańsk (wbpg.org.pl): czyste funkcje HTML -> dict (bez sieci, bez normalizacji).

Rodzaje stron:
- lista `/nadchodzace-wydarzenia/` – zawiera skrypt kalendarza `var data = {RRRR:{MM:{DD:[{text,link}]}}}`
  z WSZYSTKIMI wydarzeniami serwisu (od 2021), kluczem jest data rozpoczęcia. To nasz indeks;
  karty HTML z tej strony pokazują tylko 15 najbliższych pozycji,
- strona wydarzenia `/wydarzenia/<slug>/` (typ wpisu WordPress `wydarzenia`, niewystawiony w WP REST):
  nagłówek z grupami odbiorców (`.post-taxonomy-for`), treść `.content-place-left`, pasek boczny
  `.content-place-right` z polami „Filia”, „Data wydarzenia”, „Godzina wydarzenia”,
  „Data zakończenia wydarzenia”,
- strona filii `/filia/<slug>/` – pole „Adres” (`.details-row` + `<span>`).

Teksty zostają 1:1 (po złączeniu białych znaków), żeby `--url` / `--html` pokazywały „co mówi strona”.
"""
from __future__ import annotations

import re
from typing import Any
from urllib.parse import urljoin

from bs4 import BeautifulSoup, Tag
from requests.utils import requote_uri

from ..core.pl import normalize_space

BASE_URL = "https://wbpg.org.pl"
LIST_URL = "https://wbpg.org.pl/nadchodzace-wydarzenia/"


class ParseError(Exception):
    pass


def _soup(html: str) -> BeautifulSoup:
    return BeautifulSoup(html, "lxml")


def clean_url(url: str | None) -> str | None:
    if not url:
        return None
    return requote_uri(urljoin(BASE_URL, url.strip()))


def url_key(url: str) -> str:
    """Klucz porównania URL-i (bez schematu, z końcowym „/”, procenty wielkimi literami)."""
    u = clean_url(url) or url
    u = re.sub(r"^https?://(www\.)?", "", u).split("#")[0].split("?")[0]
    u = re.sub(r"%[0-9a-f]{2}", lambda m: m.group(0).upper(), u)
    return u if u.endswith("/") else u + "/"


def detect_page_type(html: str) -> str:
    if "single-wydarzenia" in html[:20000] or 'class="content-place-right"' in html:
        if re.search(r'<body[^>]*\bsingle-wydarzenia\b', html):
            return "event"
    if re.search(r'<body[^>]*\bsingle-filia\b', html):
        return "filia"
    if "var data = {" in html:
        return "list"
    return "other"


# --- lista: kalendarz w skrypcie -------------------------------------------
_CAL_TOKEN = re.compile(
    r"(?P<year>20\d\d):\{"
    r"|(?P<key>\d{1,2}):\s*(?P<brace>[\{\[])"
    r"|\{text:'(?P<text>(?:[^'\\]|\\.)*)',link:'(?P<link>[^']*)',?\}"
    r"|(?P<end>\}\s*;)"
)


def _js_unescape(s: str) -> str:
    return re.sub(r"\\(.)", r"\1", s)


def parse_calendar(html: str) -> list[dict[str, str]]:
    """`var data = {2026:{12: {01: [{text:'…',link:'…'},…]}}}` -> [{date, title, url}].

    Kolejność jak w źródle. Pusta lista = brak skryptu kalendarza (zmiana strony).
    """
    i = html.find("var data = {")
    if i < 0:
        return []
    body = html[i + len("var data = "):]
    out: list[dict[str, str]] = []
    year = month = day = None
    for m in _CAL_TOKEN.finditer(body):
        if m.group("end"):
            break
        if m.group("year"):
            year, month, day = m.group("year"), None, None
        elif m.group("key"):
            if m.group("brace") == "{":
                month = m.group("key")
            else:
                day = m.group("key")
        elif m.group("text") is not None and year and month and day:
            out.append({
                "date": f"{year}-{int(month):02d}-{int(day):02d}",
                "title": normalize_space(_js_unescape(m.group("text"))),
                "url": clean_url(m.group("link")) or m.group("link"),
            })
    return out


# --- strona wydarzenia -------------------------------------------------------
def _content_text(el: Tag) -> str:
    """Tekst treści z zachowaniem podziału na akapity/linie (do cen, języka, harmonogramu)."""
    el = BeautifulSoup(str(el), "lxml")  # kopia – nie psujemy oryginału
    for t in el.select("script, style, noscript, .single-tag-box"):
        t.decompose()
    for br in el.find_all("br"):
        br.replace_with("\n")
    lines: list[str] = []
    for block in el.find_all(["p", "li", "h1", "h2", "h3", "h4", "h5", "h6", "div"]):
        if block.find(["p", "li", "div"]):
            continue  # bierzemy tylko liście, żeby nie dublować tekstu
        for line in block.get_text("").split("\n"):
            line = normalize_space(line.replace("\xa0", " "))
            if line and set(line) - set("_-–—. "):
                lines.append(line)
    return "\n".join(lines)


def _sidebar(right: Tag | None) -> dict[str, Any]:
    """Pasek boczny: etykiety `<span>` → wartość w kolejnym elemencie."""
    out: dict[str, Any] = {}
    if right is None:
        return out
    filia = right.select_one(".sidebar-post-filia a[href]")
    if filia:
        out["filia"] = {"name": normalize_space(filia.get_text(" ")), "url": clean_url(filia["href"])}
    for span in right.find_all("span"):
        label = normalize_space(span.get_text(" ")).lower()
        nxt = span.find_next_sibling()
        value = normalize_space(nxt.get_text(" ")) if nxt is not None else ""
        if label == "data wydarzenia":
            out["dateText"] = value or None
        elif label == "godzina wydarzenia":
            out["timeText"] = value or None
        elif label == "data zakończenia wydarzenia":
            out["endDateText"] = value or None
    return out


def parse_event_page(html: str) -> dict[str, Any]:
    s = _soup(html)
    body = s.body
    if body is None or "single-wydarzenia" not in (body.get("class") or []):
        raise ParseError("to nie jest strona wydarzenia WBP (brak body.single-wydarzenia)")
    post_id = next((c.split("-", 1)[1] for c in body.get("class", []) if re.fullmatch(r"postid-\d+", c)), None)
    canonical = s.find("link", rel="canonical")
    og_url = s.find("meta", property="og:url")
    url = clean_url((canonical or {}).get("href") or (og_url or {}).get("content"))
    title_el = s.select_one("h1.post-title")
    if title_el is None:
        raise ParseError("brak tytułu (h1.post-title)")
    left = s.select_one(".content-place-left")
    short = s.select_one(".post-short-desc")
    img = s.select_one(".event-thumb img[src]")
    og_img = s.find("meta", property="og:image")
    links = []
    if left is not None:
        for a in left.find_all("a", href=True):
            href = clean_url(a["href"])
            if href:
                links.append({"href": href, "text": normalize_space(a.get_text(" "))})
    detail: dict[str, Any] = {
        "postId": post_id,
        "url": url,
        "title": normalize_space(title_el.get_text(" ")),
        "audienceLabels": [normalize_space(d.get_text(" ")) for d in s.select(".post-category .post-taxonomy-for")],
        "headerDate": normalize_space((s.select_one(".post-tile-box .post-date") or Tag(name="x")).get_text(" ")) or None,
        "shortDescription": normalize_space(short.get_text(" ")) if short else None,
        "description": _content_text(left) if left is not None else None,
        "tags": [normalize_space(a.get_text(" ")) for a in s.select(".single-tag-box a")],
        "links": links,
        "imageUrl": clean_url((img or {}).get("src") or (og_img or {}).get("content")),
    }
    detail.update({"filia": None, "dateText": None, "timeText": None, "endDateText": None})
    detail.update(_sidebar(s.select_one(".content-place-right")))
    return detail


# --- strona filii ------------------------------------------------------------
def parse_filia_page(html: str) -> dict[str, Any]:
    s = _soup(html)
    title = s.select_one("h1")
    address = None
    for row in s.select(".details-row"):
        if normalize_space(row.get_text(" ")).lower() == "adres":
            nxt = row.find_next_sibling()
            if nxt is not None:
                address = normalize_space(nxt.get_text(" ")) or None
            break
    # Linki „Jak dojechać?” (jakdojade.pl, Google Maps) niosą współrzędne filii podane przez bibliotekę:
    # `tc=54.3410215:18.6154345`, `daddr=54.3410215+18.6154345`. Bierzemy je tylko, gdy wszystkie są zgodne.
    coords: set[tuple[float, float]] = set()
    for a in s.select(".how-to-get a[href]"):
        m = re.search(r"[?&](?:tc|daddr)=(-?\d+\.\d+)[:+ ](-?\d+\.\d+)", a["href"])
        if m:
            coords.add((float(m.group(1)), float(m.group(2))))
    return {
        "name": normalize_space(title.get_text(" ")) if title else None,
        "address": address,
        "coords": list(coords.pop()) if len(coords) == 1 else None,
    }


# --- spis filii (filtr wyszukiwarki na liście) ------------------------------
def parse_branch_names(html: str) -> list[str]:
    """Nazwy wszystkich filii z filtra „Filie” na liście (`select[name="_sft_filia-cat[]"]`), bez liczników."""
    s = _soup(html)
    sel = s.find("select", attrs={"name": "_sft_filia-cat[]"})
    if sel is None:
        return []
    names = []
    for opt in sel.find_all("option"):
        name = normalize_space(re.sub(r"\(\d+\)\s*$", "", opt.get_text(" ").replace("\xa0", " ")))
        if name and name not in names:
            names.append(name)
    return names
