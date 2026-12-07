import datetime
import logging
from typing import Optional
import scrapy
from scrapy.http import Response
from crawler.extractors.metadata_extractor import MetadataExtractor
from crawler.items.article_item import ArticleItem
from crawler.policies.publisher_config import PublisherCrawlConfig

logger = logging.getLogger(__name__)


class BaseNewsSpider(scrapy.Spider):
    """
    Base Spider class establishing shared publisher identity, politeness constraints,
    telemetry hooks, and metadata extraction for news crawlers.
    """
    name = "base_news_spider"

    def __init__(self, publisher_config: PublisherCrawlConfig, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.publisher_config = publisher_config
        self.allowed_domains = publisher_config.allowed_domains or [publisher_config.canonical_domain]
        self.max_articles = publisher_config.max_articles_per_run
        self.max_pages = publisher_config.max_pages_per_run

        self.metadata_extractor = MetadataExtractor()
        self.seen_url_hashes = set()
        self.persisted_articles_count = 0
        self.pages_crawled_count = 0

    @classmethod
    def update_settings(cls, settings):
        super().update_settings(settings)

    def extract_and_build_item(self, response: Response) -> Optional[ArticleItem]:
        """
        Coordinates metadata extraction through the 5-tier hierarchy and
        binds verified publisher identification onto the resulting ArticleItem.
        """
        item = self.metadata_extractor.extract(response, self.publisher_config)
        if not item:
            return None

        # Bind publisher invariants
        item["publisher_id"] = self.publisher_config.publisher_id
        item["source_id"] = self.publisher_config.source_id
        item["publisher_name"] = self.publisher_config.publisher_name
        item["canonical_domain"] = self.publisher_config.canonical_domain
        item["collected_at"] = datetime.datetime.now(datetime.timezone.utc)

        # Raw metadata bookkeeping
        raw_meta = item.get("raw_metadata") or {}
        raw_meta["collection_method"] = "WEB_CRAWLER"
        raw_meta["crawler_spider"] = self.name
        raw_meta["http_status"] = response.status
        raw_meta["response_url"] = response.url
        item["raw_metadata"] = raw_meta

        return item

    def check_crawl_limits(self) -> bool:
        """
        Enforces crawl execution budget. Returns True if limits exceeded and spider is closing.
        """
        if self.persisted_articles_count >= self.max_articles:
            logger.info(
                f"[{self.publisher_config.canonical_domain}] Reached max article target "
                f"({self.persisted_articles_count}/{self.max_articles}). Halting spider."
            )
            self.crawler.engine.close_spider(self, "max_articles_reached")
            return True

        if self.pages_crawled_count >= self.max_pages:
            logger.info(
                f"[{self.publisher_config.canonical_domain}] Reached max page budget "
                f"({self.pages_crawled_count}/{self.max_pages}). Halting spider."
            )
            self.crawler.engine.close_spider(self, "max_pages_reached")
            return True

        return False

    def closed(self, reason: str):
        logger.info(
            f"Spider '{self.name}' closed for {self.publisher_config.canonical_domain}. "
            f"Reason: {reason}. Pages crawled: {self.pages_crawled_count}. "
            f"Articles persisted: {self.persisted_articles_count}."
        )
