import logging
from scrapy.exceptions import IgnoreRequest

logger = logging.getLogger(__name__)


class ConditionalRequestMiddleware:
    """
    Downloader middleware that attaches If-None-Match and If-Modified-Since headers
    to prevent fetching unchanged content, and handles HTTP 304 Not Modified safely.
    """

    def __init__(self):
        # In-memory conditional headers cache: url -> etag, url -> last_modified
        self.etag_cache = {}
        self.last_mod_cache = {}

    @classmethod
    def from_crawler(cls, crawler):
        return cls()

    def process_request(self, request, spider):
        url = request.url
        etag = self.etag_cache.get(url)
        last_mod = self.last_mod_cache.get(url)

        if etag:
            request.headers["If-None-Match"] = etag
        if last_mod:
            request.headers["If-Modified-Since"] = last_mod

        return None

    def process_response(self, request, response, spider):
        if response.status == 304:
            if hasattr(spider, "crawler") and spider.crawler.stats:
                spider.crawler.stats.inc_value("http/304_not_modified_count")
            logger.info(f"[Conditional HTTP] 304 Not Modified for {request.url}")
            # Raise IgnoreRequest so Scrapy treats it as not needing re-processing
            raise IgnoreRequest(f"HTTP 304 Not Modified: {request.url}")

        if response.status == 200:
            etag = response.headers.get(b"ETag", b"").decode("utf-8", errors="ignore").strip()
            last_mod = response.headers.get(b"Last-Modified", b"").decode("utf-8", errors="ignore").strip()
            if etag:
                self.etag_cache[request.url] = etag
            if last_mod:
                self.last_mod_cache[request.url] = last_mod

        return response
