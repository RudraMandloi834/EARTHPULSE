import datetime
import logging
from typing import AsyncGenerator, Generator, List, Optional, Tuple
import scrapy
from scrapy.http import Response
from scrapy.selector import Selector
from crawler.database.article_repository import ArticleRepository
from crawler.extractors.date_parser import parse_publication_date
from crawler.pipelines.deduplication_pipeline import normalize_url, sha256_hex
from crawler.policies.publisher_config import PublisherCrawlConfig
from crawler.spiders.base_news_spider import BaseNewsSpider

logger = logging.getLogger(__name__)


class NewsSitemapSpider(BaseNewsSpider):
    """
    High-performance XML and News Sitemap spider.
    Traverses sitemap indexes, extracts article locations from <urlset>,
    prioritizes newest entries and skips already-collected URLs,
    extracts Google News sitemap tags, and schedules article metadata extraction.
    Supports Scrapy 2.13+ async start() generator and synchronous start_requests().
    """
    name = "news_sitemap"

    async def start(self) -> AsyncGenerator[scrapy.Request, None]:
        for url in self.publisher_config.sitemap_urls:
            yield scrapy.Request(
                url=url,
                callback=self.parse_sitemap,
                meta={"is_sitemap": True, "download_timeout": 20},
                dont_filter=True,
            )

    def start_requests(self) -> Generator[scrapy.Request, None, None]:
        for url in self.publisher_config.sitemap_urls:
            yield scrapy.Request(
                url=url,
                callback=self.parse_sitemap,
                meta={"is_sitemap": True, "download_timeout": 20},
                dont_filter=True,
            )

    def parse_sitemap(self, response: Response) -> Generator[scrapy.Request, None, None]:
        if self.check_crawl_limits():
            return

        self.pages_crawled_count += 1
        self.crawler.stats.inc_value("crawler/sitemaps_parsed")

        sel = Selector(response, type="xml")
        try:
            sel.remove_namespaces()
        except Exception:
            pass

        # 1. Check for Sitemap Index (<sitemapindex><sitemap><loc>...</loc></sitemap></sitemapindex>)
        sub_sitemaps = sel.xpath("//sitemapindex/sitemap/loc/text()").getall()
        if sub_sitemaps:
            logger.info(
                f"[{self.publisher_config.canonical_domain}] Discovered {len(sub_sitemaps)} sub-sitemaps in index."
            )
            # Prioritize news sitemaps, current year/month sitemaps
            sorted_sitemaps = sorted(
                sub_sitemaps,
                key=lambda u: (0 if "news" in u.lower() else (1 if "2026" in u or "2025" in u else 2))
            )

            for sitemap_url in sorted_sitemaps:
                if self.check_crawl_limits():
                    break
                sitemap_url = sitemap_url.strip()
                if sitemap_url.startswith("http"):
                    yield scrapy.Request(
                        url=sitemap_url,
                        callback=self.parse_sitemap,
                        meta={"is_sitemap": True},
                    )
            return

        # 2. Check for URL entries (<urlset><url><loc>...</loc></url></urlset>)
        urls = sel.xpath("//urlset/url")
        logger.info(
            f"[{self.publisher_config.canonical_domain}] Found {len(urls)} entries in sitemap: {response.url}"
        )

        candidates: List[Tuple[str, Optional[str], float, str]] = []
        for url_node in urls:
            loc = url_node.xpath("loc/text()").get()
            if not loc:
                continue
            loc = loc.strip()

            # Check if URL matches publisher's allow/deny patterns
            if not self.publisher_config.is_url_allowed(loc):
                continue

            sitemap_date_str = (
                url_node.xpath("news/publication_date/text()").get()
                or url_node.xpath("lastmod/text()").get()
            )
            parsed_dt = parse_publication_date(sitemap_date_str) if sitemap_date_str else None
            sort_ts = parsed_dt.timestamp() if isinstance(parsed_dt, datetime.datetime) else 0.0
            clean_loc = normalize_url(loc)
            url_hash = sha256_hex(clean_loc) if clean_loc else ""
            candidates.append((loc, sitemap_date_str, sort_ts, url_hash))

        # Prioritize newest entries first so limited per-run crawl budgets fetch fresh stories
        candidates.sort(key=lambda entry: entry[2], reverse=True)

        existing_hashes = set()
        if self.publisher_config.source_id and candidates:
            existing_hashes = ArticleRepository().get_existing_url_hashes(
                self.publisher_config.source_id,
                [entry[3] for entry in candidates if entry[3]],
            )

        max_to_schedule = max(self.max_articles * 3, self.max_pages * 2)
        scheduled_count = 0

        for loc, sitemap_date_str, _sort_ts, url_hash in candidates:
            if self.check_crawl_limits() or scheduled_count >= max_to_schedule:
                break

            if url_hash and url_hash in existing_hashes:
                self.crawler.stats.inc_value("crawler/articles_duplicate_pre_skipped")
                continue

            scheduled_count += 1
            self.crawler.stats.inc_value("crawler/articles_discovered")
            yield scrapy.Request(
                url=loc,
                callback=self.parse_article,
                meta={
                    "sitemap_published_at": sitemap_date_str,
                    "download_timeout": 15,
                },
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

        # Fallback to sitemap publication timestamp if HTML did not contain one
        if not item.get("published_at"):
            sitemap_ts = response.meta.get("sitemap_published_at")
            if sitemap_ts:
                parsed_dt = parse_publication_date(sitemap_ts)
                if parsed_dt:
                    item["published_at"] = parsed_dt

        self.crawler.stats.inc_value("crawler/articles_extracted")
        yield item
