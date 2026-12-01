"""Drobne wspólne funkcje tekstowe: skracanie opisu, wybór linku do zapisów/biletów."""
from __future__ import annotations

from urllib.parse import urlsplit

# porównanie z domeną (dokładnie albo subdomena), nie z całym URL-em
BOOKING_HOSTS = ("forms.office.com", "forms.cloud.microsoft", "forms.gle", "bilety24.pl",
                 "docs.google.com", "eventbrite.com", "eventbrite.pl", "evenea.pl", "biletyna.pl")

DESCRIPTION_MAX = 700


def booking_url(links: list[dict[str, str]], extra_hosts: tuple[str, ...] = ()) -> str | None:
    """Jedyny link do zapisów/biletów spośród linków opisu (kilka różnych → None).

    extra_hosts – dodatkowe domeny formularzy właściwe dla źródła (np. Nextcloud Forms biblioteki).
    """
    hosts = BOOKING_HOSTS + tuple(extra_hosts)
    found = []
    for link in links:
        href = link.get("href", "")
        parts = urlsplit(href)
        host = parts.netloc.lower().split(":")[0]
        if not href.startswith("http"):
            continue
        if host == "docs.google.com" and not parts.path.startswith("/forms/"):
            continue
        if any(host == h or host.endswith("." + h) for h in hosts):
            if href not in found:
                found.append(href)
    return found[0] if len(found) == 1 else None  # kilka różnych linków → niejednoznaczne


def truncate(text: str | None, limit: int = DESCRIPTION_MAX) -> str | None:
    if not text:
        return None
    if len(text) <= limit:
        return text
    cut = text[:limit].rsplit(" ", 1)[0]
    return cut.rstrip(" ,;:") + "…"
