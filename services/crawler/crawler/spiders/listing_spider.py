import logging
from typing import AsyncGenerator, Generator, List, Tuple
from urllib.parse import urlparse
import scrapy
from scrapy.http import Response
from crawler.database.article_repository import ArticleRepository
from crawler.pipelines.deduplication_pipeline import normalize_url, sha256_hex
from crawler.spiders.base_news_spider import BaseNewsSpider

logger = logging.getLogger(__name__)


class NewsListingSpider(BaseNewsSpider):
    """
    HTML Section and Category Listing crawler.
    Navigates index pages, discovers article links matching publisher regex patterns,
    and conducts bounded traversal.
    Supports Scrapy 2.13+ async start() generator and synchronous start_requests().
    """
    name = "news_listing"

    async def start(self) -> AsyncGenerator[scrapy.Request, None]:
        for url in self.publisher_config.listing_urls:
            yield scrapy.Request(
                url=url,
                callback=self.parse_listing,
                meta={"is_listing": True, "download_timeout": 20},
                dont_filter=True,
            )

    def start_requests(self) -> Generator[scrapy.Request, None, None]:
        for url in self.publisher_config.listing_urls:
            yield scrapy.Request(
                url=url,
                callback=self.parse_listing,
                meta={"is_listing": True, "download_timeout": 20},
                dont_filter=True,
            )

    def parse_listing(self, response: Response) -> Generator[scrapy.Request, None, None]:
        if self.check_crawl_limits():
            return

        self.pages_crawled_count += 1
        self.crawler.stats.inc_value("crawler/listing_pages_parsed")

        links = response.css("a::attr(href)").getall()
        logger.info(
            f"[{self.publisher_config.canonical_domain}] Found {len(links)} links on listing: {response.url}"
        )

        candidates: List[Tuple[str, str]] = []
        seen_hashes = set()
        for raw_link in links:
            if not raw_link or raw_link.startswith(("#", "javascript:", "mailto:")):
                continue

            full_url = response.urljoin(raw_link).strip()
            parsed = urlparse(full_url)

            # Ensure link stays strictly within publisher's allowed domains
            host = (parsed.hostname or "").lower().removeprefix("www.")
            canonical = self.publisher_config.canonical_domain.lower().removeprefix("www.")
            if host != canonical and host not in [d.lower().removeprefix("www.") for d in self.allowed_domains]:
                continue

            # Verify against publisher's article patterns
            if self.publisher_config.is_url_allowed(full_url):
                clean_url = normalize_url(full_url)
                url_hash = sha256_hex(clean_url) if clean_url else ""
                if url_hash and url_hash in seen_hashes:
                    continue
                if url_hash:
                    seen_hashes.add(url_hash)
                candidates.append((full_url, url_hash))

        logger.info(
            f"[{self.publisher_config.canonical_domain}] Discovered {len(candidates)} article URLs."
        )

        existing_hashes = set()
        if self.publisher_config.source_id and candidates:
            existing_hashes = ArticleRepository().get_existing_url_hashes(
                self.publisher_config.source_id,
                [url_hash for _u, url_hash in candidates if url_hash],
            )

        for article_url, url_hash in candidates:
            if self.check_crawl_limits():
                break

            if url_hash and url_hash in existing_hashes:
                self.crawler.stats.inc_value("crawler/articles_duplicate_pre_skipped")
                continue

            self.crawler.stats.inc_value("crawler/articles_discovered")
            yield scrapy.Request(
                url=article_url,
                callback=self.parse_article,
                meta={"download_timeout": 15},
            )

        # Bounded pagination: look for next-page link
        if self.pages_crawled_count < self.max_pages and not self.check_crawl_limits():
            next_page = (
                response.css("a[rel='next']::attr(href)").get()
                or response.css("a.next::attr(href)").get()
                or response.css("a.pagination__next::attr(href)").get()
            )
            if next_page:
                next_url = response.urljoin(next_page)
                yield scrapy.Request(
                    url=next_url,
                    callback=self.parse_listing,
                    meta={"is_listing": True},
                )

    def parse_article(self, response: Response):
        if self.check_crawl_limits():
            return

        self.pages_crawled_count += 1
        self.crawler.stats.inc_value("crawler/article_pages_fetched")

        item = self.extract_and_build_item(response)
        if not item:
            self.crawler.stats.inc_value("crawler/articles_extraction_failed")
            return

        self.crawler.stats.inc_value("crawler/articles_extracted")
        yield item
