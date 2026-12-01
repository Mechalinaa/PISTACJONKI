"""HTTP z cache na dysku i limitem zapytań – wspólne dla wszystkich adapterów.

- max 1 zapytanie / s na host (konfigurowalne),
- cache odpowiedzi 200 na dysku (`.cache/http/<host>/<sha1>.{body,json}`),
- ogólny User-Agent bez danych osobowych,
- logi: URL, HIT/MISS, czas, rozmiar.
"""
from __future__ import annotations

import hashlib
import json
import logging
import time
from dataclasses import dataclass
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit

import requests

log = logging.getLogger("scrapers.http")

DEFAULT_UA = "Mozilla/5.0 (compatible; GdanskNaDzisBot/0.1; +hackathon event aggregator)"
REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CACHE_DIR = REPO_ROOT / ".cache" / "http"


class FetchError(Exception):
    """Nie udało się pobrać strony (sieć, status != 200)."""


@dataclass
class Response:
    url: str
    status: int
    text: str
    from_cache: bool
    elapsed: float


@dataclass
class HttpStats:
    requests: int = 0
    cache_hits: int = 0
    errors: int = 0
    bytes: int = 0


class CachedHttp:
    def __init__(
        self,
        cache_dir: Path | str | None = DEFAULT_CACHE_DIR,
        use_cache: bool = True,
        refresh: bool = False,
        min_interval: float = 1.0,
        max_age: float | None = 6 * 3600,
        timeout: float = 30.0,
        user_agent: str = DEFAULT_UA,
        session: requests.Session | None = None,
        retries: int = 2,
        save_dir: Path | str | None = None,
    ):
        """
        use_cache=False  -> nie czyta i nie zapisuje cache (--no-cache)
        refresh=True     -> nie czyta cache, ale zapisuje świeże odpowiedzi (--refresh)
        max_age          -> wpisy starsze niż tyle sekund traktujemy jak MISS (None = bez limitu)
        """
        self.cache_dir = Path(cache_dir) if cache_dir else None
        self.use_cache = use_cache and self.cache_dir is not None
        self.refresh = refresh
        self.min_interval = min_interval
        self.max_age = max_age
        self.timeout = timeout
        self.retries = retries
        self.save_dir = Path(save_dir) if save_dir else None
        self.session = session or requests.Session()
        self.session.headers.update({"User-Agent": user_agent, "Accept-Language": "pl,en;q=0.5"})
        self._last_request: dict[str, float] = {}
        self.stats = HttpStats()

    # --- cache -------------------------------------------------------------
    def _paths(self, url: str) -> tuple[Path, Path]:
        host = urlsplit(url).netloc or "local"
        key = hashlib.sha1(url.encode("utf-8")).hexdigest()
        base = self.cache_dir / host / key  # type: ignore[operator]
        return base.with_suffix(".body"), base.with_suffix(".json")

    def _read_cache(self, url: str) -> str | None:
        if not self.use_cache or self.refresh:
            return None
        body, meta = self._paths(url)
        if not body.exists() or not meta.exists():
            return None
        try:
            fetched = json.loads(meta.read_text("utf-8")).get("fetched", 0)
            text = body.read_text("utf-8")
        except (ValueError, OSError) as e:  # uszkodzony wpis (np. przerwany zapis) = MISS
            log.warning("uszkodzony wpis cache %s (%s) – pobieram ponownie", url, e)
            return None
        if self.max_age is not None and time.time() - fetched > self.max_age:
            return None
        return text

    def _write_cache(self, url: str, text: str, status: int) -> None:
        if not self.use_cache:
            return
        body, meta = self._paths(url)
        body.parent.mkdir(parents=True, exist_ok=True)
        # zapis atomowy (tmp + replace): przerwany przebieg nie zostawi uciętego wpisu
        for path, content in ((body, text), (meta, json.dumps({"url": url, "status": status, "fetched": time.time()}))):
            tmp = path.with_name(path.name + ".tmp")
            tmp.write_text(content, "utf-8")
            tmp.replace(path)

    def _save_fixture(self, url: str, text: str) -> None:
        """--save-fixtures: czytelna nazwa pliku z URL-a (slug + parametry)."""
        if not self.save_dir:
            return
        parts = urlsplit(url)
        name = parts.path.strip("/").replace("/", "_") or "index"
        if parts.query:
            name += "__" + parts.query
        name = re.sub(r"[^\w.=-]+", "_", unquote(name))[:150] + ".html"
        self.save_dir.mkdir(parents=True, exist_ok=True)
        (self.save_dir / name).write_text(text, "utf-8")
        log.debug("fixture → %s", self.save_dir / name)

    # --- sieć --------------------------------------------------------------
    def _throttle(self, url: str) -> None:
        host = urlsplit(url).netloc
        last = self._last_request.get(host)
        if last is not None:
            wait = self.min_interval - (time.monotonic() - last)
            if wait > 0:
                time.sleep(wait)
        self._last_request[host] = time.monotonic()

    def get(self, url: str, params: dict | None = None) -> Response:
        if params:
            url = requests.Request("GET", url, params=params).prepare().url  # type: ignore[assignment]
        t0 = time.monotonic()
        cached = self._read_cache(url)
        if cached is not None:
            self.stats.cache_hits += 1
            log.debug("HIT  %s (%d B)", url, len(cached))
            self._save_fixture(url, cached)
            return Response(url, 200, cached, True, time.monotonic() - t0)

        r = None
        for attempt in range(self.retries + 1):
            self._throttle(url)
            self.stats.requests += 1
            try:
                r = self.session.get(url, timeout=self.timeout)
            except requests.RequestException as e:
                if attempt < self.retries:
                    log.info("retry %s po błędzie: %s", url, e)
                    time.sleep(2 * (attempt + 1))
                    continue
                self.stats.errors += 1
                raise FetchError(f"{url}: {e}") from e
            if r.status_code >= 500 and attempt < self.retries:
                log.info("retry %s po HTTP %d", url, r.status_code)
                time.sleep(2 * (attempt + 1))
                continue
            break
        assert r is not None
        elapsed = time.monotonic() - t0
        if r.status_code != 200:
            self.stats.errors += 1
            log.debug("MISS %s -> HTTP %d (%.2fs)", url, r.status_code, elapsed)
            raise FetchError(f"{url}: HTTP {r.status_code}")
        r.encoding = r.encoding if r.encoding and r.encoding.lower() != "iso-8859-1" else "utf-8"
        text = r.text
        self.stats.bytes += len(r.content)
        log.debug("MISS %s -> 200 (%d B, %.2fs)", url, len(r.content), elapsed)
        self._write_cache(url, text, r.status_code)
        self._save_fixture(url, text)
        return Response(url, 200, text, False, elapsed)
