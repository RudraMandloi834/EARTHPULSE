import logging
import random
import time
from email.utils import parsedate_to_datetime
from scrapy.exceptions import IgnoreRequest

logger = logging.getLogger(__name__)


class RateLimitBackoffMiddleware:
    """
    Downloader middleware that enforces strict politeness on HTTP 429 (Too Many Requests)
    and 403 (Forbidden), parsing Retry-After headers, applying exponential backoff with jitter,
    and never attempting IP rotation or rate-limit evasion.
    """

    def __init__(self, max_retries=3, base_delay=5.0):
        self.max_retries = max_retries
        self.base_delay = base_delay

    @classmethod
    def from_crawler(cls, crawler):
        return cls(
            max_retries=crawler.settings.getint("RETRY_TIMES", 3),
            base_delay=crawler.settings.getfloat("DOWNLOAD_DELAY", 3.0),
        )

    def process_response(self, request, response, spider):
        if response.status == 429:
            if hasattr(spider, "crawler") and spider.crawler.stats:
                spider.crawler.stats.inc_value("http/429_rate_limited_count")
            retry_count = request.meta.get("rate_limit_retry_count", 0)

            if retry_count >= self.max_retries:
                logger.warning(
                    f"[Rate Limit] Exceeded max retries ({self.max_retries}) on 429 for {request.url}. Halting request."
                )
                raise IgnoreRequest(f"Exceeded max 429 retries for {request.url}")

            # Parse Retry-After header
            retry_after = self._parse_retry_after(response)
            if retry_after is None:
                # Exponential backoff with jitter
                backoff = self.base_delay * (2 ** retry_count)
                jitter = random.uniform(0.5, 1.5)
                retry_after = min(backoff * jitter, 60.0)

            logger.info(
                f"[Rate Limit] 429 received for {request.url}. Polite backoff for {retry_after:.1f}s (retry {retry_count + 1}/{self.max_retries})"
            )

            # Sleep politely and retry (can be bypassed in unit tests via _disable_sleep_for_tests)
            if not getattr(spider, "_disable_sleep_for_tests", False):
                time.sleep(retry_after)

            retry_req = request.copy()
            retry_req.meta["rate_limit_retry_count"] = retry_count + 1
            retry_req.meta["retry_after_delay"] = retry_after
            retry_req.dont_filter = True
            return retry_req

        if response.status == 403:
            if hasattr(spider, "crawler") and spider.crawler.stats:
                spider.crawler.stats.inc_value("http/403_forbidden_count")
            logger.warning(
                f"[Policy Restriction] Received 403 Forbidden for {request.url}. Obeying publisher restriction without evasion."
            )
            if hasattr(spider, "crawler") and hasattr(spider.crawler, "engine") and spider.crawler.engine:
                spider.crawler.engine.close_spider(spider, "http_403_forbidden")
            # Never attempt to bypass 403
            raise IgnoreRequest(f"Publisher returned 403 Forbidden for {request.url}")

        return response

    def _parse_retry_after(self, response) -> float | None:
        raw_header = response.headers.get(b"Retry-After", b"").decode("utf-8", errors="ignore").strip()
        if not raw_header:
            return None
        # Check if integer seconds
        try:
            val = float(raw_header)
            return max(val, 0.0)
        except ValueError:
            pass

        # Check if HTTP-date format (RFC 1123)
        try:
            target_dt = parsedate_to_datetime(raw_header)
            now_dt = datetime.now(timezone.utc)
            delta = (target_dt - now_dt).total_seconds()
            return max(delta, 0.0)
        except Exception:
            return None
