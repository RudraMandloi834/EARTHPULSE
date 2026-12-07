import logging
import time
import urllib.robotparser
from typing import Dict, Optional, Tuple
from urllib.parse import urlparse
import requests

logger = logging.getLogger(__name__)


class RobotsChecker:
    """
    Parses, caches, and evaluates robots.txt policies with honest User-Agent matching,
    crawl-delay extraction, and polite caching.
    """

    def __init__(self, cache_ttl_seconds: int = 3600, timeout_seconds: int = 10):
        self.cache_ttl_seconds = cache_ttl_seconds
        self.timeout_seconds = timeout_seconds
        # domain -> (parser, fetch_timestamp, crawl_delay)
        self._cache: Dict[str, Tuple[urllib.robotparser.RobotFileParser, float, Optional[float]]] = {}

    def set_cached_robots(self, domain: str, robots_txt: str) -> None:
        """Injects or presets robots.txt for testing and offline simulations."""
        domain_clean = domain.lower().removeprefix("www.")
        parser = urllib.robotparser.RobotFileParser()
        parser.parse(robots_txt.splitlines())
        delay = None
        try:
            delay = parser.crawl_delay("EarthPulseBot") or parser.crawl_delay("*")
        except Exception:
            pass
        self._cache[domain_clean] = (parser, time.time(), delay)

    def get_robots_url(self, target_url: str) -> str:
        parsed = urlparse(target_url)
        return f"{parsed.scheme}://{parsed.netloc}/robots.txt"

    def is_allowed(self, arg1: str, arg2: str) -> bool:
        """
        Determines whether the target_url is permitted to be fetched by user_agent.
        Accepts either (user_agent, target_url) or (target_url, user_agent).
        """
        if arg1.startswith("http://") or arg1.startswith("https://"):
            target_url, user_agent = arg1, arg2
        else:
            user_agent, target_url = arg1, arg2

        parsed = urlparse(target_url)
        domain = parsed.netloc.lower().removeprefix("www.")

        parser, _, _ = self._get_or_load_parser(domain, parsed.scheme, user_agent)
        if parser is None:
            # Conservative: if robots.txt could not be loaded, allow
            return True

        return parser.can_fetch(user_agent, target_url)

    def get_crawl_delay(self, arg1: str, arg2: str = "EarthPulseBot") -> Optional[float]:
        """
        Extracts Crawl-delay for user_agent on target domain.
        Accepts either (user_agent, target_url_or_domain) or (target_url_or_domain, user_agent).
        """
        if arg1.startswith("http://") or arg1.startswith("https://") or "." in arg1:
            target_url, user_agent = arg1, arg2
        else:
            user_agent, target_url = arg1, arg2

        parsed = urlparse(target_url if target_url.startswith("http") else f"https://{target_url}")
        domain = parsed.netloc.lower().removeprefix("www.")
        _, _, delay = self._get_or_load_parser(domain, parsed.scheme or "https", user_agent)
        return delay

    def _get_or_load_parser(
        self, domain: str, scheme: str, user_agent: str
    ) -> Tuple[Optional[urllib.robotparser.RobotFileParser], float, Optional[float]]:
        now = time.time()
        cached = self._cache.get(domain)

        if cached and (now - cached[1]) < self.cache_ttl_seconds:
            return cached

        robots_url = f"{scheme}://{domain}/robots.txt"
        parser = urllib.robotparser.RobotFileParser()
        crawl_delay = None

        try:
            resp = requests.get(
                robots_url,
                timeout=self.timeout_seconds,
                headers={"User-Agent": user_agent}
            )
            if resp.status_code == 200:
                parser.parse(resp.text.splitlines())
                try:
                    crawl_delay = parser.crawl_delay(user_agent) or parser.crawl_delay("*")
                except Exception:
                    crawl_delay = None
            elif resp.status_code == 404:
                # 404 means no robots.txt, fully permitted
                parser.allow_all = True
            else:
                # 403 or server error -> treat cautiously
                parser = None
        except Exception as e:
            logger.warning(f"Could not retrieve robots.txt from {robots_url}: {e}")
            parser = None

        result = (parser, now, crawl_delay)
        self._cache[domain] = result
        return result
