import os
import sys
from pathlib import Path
import pytest
from uuid import uuid4

# Ensure services/crawler is on PYTHONPATH
crawler_root = Path(__file__).parent.parent.resolve()
if str(crawler_root) not in sys.path:
    sys.path.insert(0, str(crawler_root))

from crawler.policies.publisher_config import PublisherCrawlConfig, PublisherSelectors


@pytest.fixture
def mock_publisher_config():
    return PublisherCrawlConfig(
        publisher_id=uuid4(),
        source_id=uuid4(),
        publisher_name="Test Daily News",
        canonical_domain="testnews.example.com",
        allowed_domains=["testnews.example.com", "m.testnews.example.com"],
        sitemap_urls=["https://testnews.example.com/sitemap.xml"],
        listing_urls=["https://testnews.example.com/news/world"],
        article_url_patterns=[r"^https://testnews\.example\.com/news/\d+/[a-z0-9\-]+$"],
        deny_url_patterns=[r"/video/", r"/gallery/", r"/tag/"],
        crawl_delay=1.0,
        max_pages_per_run=5,
        max_articles_per_run=10,
        enabled=True,
        selectors=PublisherSelectors(
            title="h1.custom-headline::text",
            summary=".custom-summary::text",
            author=".byline-name::text",
            published_at="time.published-time::attr(datetime)",
            section=".breadcrumb-category::text"
        )
    )
