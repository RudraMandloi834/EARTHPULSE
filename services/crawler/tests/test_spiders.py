from unittest.mock import MagicMock, patch
from scrapy.http import HtmlResponse, Request, TextResponse
from crawler.pipelines.deduplication_pipeline import normalize_url, sha256_hex
from crawler.spiders.listing_spider import NewsListingSpider
from crawler.spiders.sitemap_spider import NewsSitemapSpider


def test_sitemap_spider_parse_index(mock_publisher_config):
    spider = NewsSitemapSpider(publisher_config=mock_publisher_config)
    spider.crawler = MagicMock()

    xml_index = """<?xml version="1.0" encoding="UTF-8"?>
    <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
        <sitemap>
            <loc>https://testnews.example.com/sitemaps/2026-news.xml</loc>
            <lastmod>2026-11-10T12:00:00Z</lastmod>
        </sitemap>
    </sitemapindex>
    """
    response = TextResponse(
        url="https://testnews.example.com/sitemap.xml",
        body=xml_index.encode("utf-8"),
        encoding="utf-8"
    )

    requests = list(spider.parse_sitemap(response))
    assert len(requests) == 1
    assert requests[0].url == "https://testnews.example.com/sitemaps/2026-news.xml"


def test_sitemap_spider_parse_urlset_filters_patterns(mock_publisher_config):
    spider = NewsSitemapSpider(publisher_config=mock_publisher_config)
    spider.crawler = MagicMock()

    xml_urlset = """<?xml version="1.0" encoding="UTF-8"?>
    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
            xmlns:news="http://www.google.com/schemas/sitemap-news/0.9">
        <url>
            <loc>https://testnews.example.com/news/1001/monsoon-forecast</loc>
            <news:news>
                <news:publication_date>2026-11-10T09:00:00Z</news:publication_date>
            </news:news>
        </url>
        <url>
            <loc>https://testnews.example.com/video/1002/interview</loc>
        </url>
        <url>
            <loc>https://testnews.example.com/other/random</loc>
        </url>
    </urlset>
    """
    response = TextResponse(
        url="https://testnews.example.com/sitemaps/2026-news.xml",
        body=xml_urlset.encode("utf-8"),
        encoding="utf-8"
    )

    requests = list(spider.parse_sitemap(response))
    # /video/ is denied by deny_url_patterns; /other/ does not match article pattern
    # Only /news/1001/monsoon-forecast matches
    assert len(requests) == 1
    assert requests[0].url == "https://testnews.example.com/news/1001/monsoon-forecast"
    assert requests[0].meta.get("sitemap_published_at") == "2026-11-10T09:00:00Z"


def test_listing_spider_discovers_articles_and_pagination(mock_publisher_config):
    spider = NewsListingSpider(publisher_config=mock_publisher_config)
    spider.crawler = MagicMock()

    html = """
    <!DOCTYPE html>
    <html>
    <body>
        <div class="news-list">
            <a href="/news/2001/energy-transition">Energy Story</a>
            <a href="/video/2002/clip">Denied Video</a>
            <a href="https://external.com/news/3001/ext">External Story</a>
        </div>
        <div class="pagination">
            <a rel="next" href="/news/world?page=2">Next Page</a>
        </div>
    </body>
    </html>
    """
    response = HtmlResponse(
        url="https://testnews.example.com/news/world",
        body=html.encode("utf-8"),
        encoding="utf-8"
    )

    requests = list(spider.parse_listing(response))
    article_reqs = [r for r in requests if not r.meta.get("is_listing")]
    pagination_reqs = [r for r in requests if r.meta.get("is_listing")]

    assert len(article_reqs) == 1
    assert article_reqs[0].url == "https://testnews.example.com/news/2001/energy-transition"

    assert len(pagination_reqs) == 1
    assert pagination_reqs[0].url == "https://testnews.example.com/news/world?page=2"


def test_sitemap_spider_prioritizes_newest_and_skips_existing_db_hashes(mock_publisher_config):
    spider = NewsSitemapSpider(publisher_config=mock_publisher_config)
    spider.crawler = MagicMock()

    xml_urlset = """<?xml version="1.0" encoding="UTF-8"?>
    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
            xmlns:news="http://www.google.com/schemas/sitemap-news/0.9">
        <url>
            <loc>https://testnews.example.com/news/1001/older-already-stored</loc>
            <news:news>
                <news:publication_date>2026-12-03T08:00:00Z</news:publication_date>
            </news:news>
        </url>
        <url>
            <loc>https://testnews.example.com/news/1002/older-fresh</loc>
            <news:news>
                <news:publication_date>2026-12-04T09:00:00Z</news:publication_date>
            </news:news>
        </url>
        <url>
            <loc>https://testnews.example.com/news/1003/newest-fresh</loc>
            <news:news>
                <news:publication_date>2026-12-05T07:30:00Z</news:publication_date>
            </news:news>
        </url>
    </urlset>
    """
    existing_hash = sha256_hex(normalize_url("https://testnews.example.com/news/1001/older-already-stored"))
    response = TextResponse(
        url="https://testnews.example.com/sitemaps/2026-news.xml",
        body=xml_urlset.encode("utf-8"),
        encoding="utf-8"
    )

    with patch(
        "crawler.spiders.sitemap_spider.ArticleRepository.get_existing_url_hashes",
        return_value={existing_hash},
    ):
        requests = list(spider.parse_sitemap(response))

    assert [r.url for r in requests] == [
        "https://testnews.example.com/news/1003/newest-fresh",
        "https://testnews.example.com/news/1002/older-fresh",
    ]


def test_listing_spider_skips_existing_db_hashes(mock_publisher_config):
    spider = NewsListingSpider(publisher_config=mock_publisher_config)
    spider.crawler = MagicMock()

    existing_url = "https://testnews.example.com/news/2001/already-stored"
    fresh_url = "https://testnews.example.com/news/2002/brand-new"
    existing_hash = sha256_hex(normalize_url(existing_url))

    html = f"""
    <!DOCTYPE html>
    <html><body>
        <a href="{existing_url}">Already Stored</a>
        <a href="{fresh_url}">Brand New</a>
    </body></html>
    """
    response = HtmlResponse(
        url="https://testnews.example.com/news/world",
        body=html.encode("utf-8"),
        encoding="utf-8",
    )

    with patch("crawler.spiders.listing_spider.ArticleRepository") as mock_repo_cls:
        mock_repo_cls.return_value.get_existing_url_hashes.return_value = {existing_hash}
        requests = list(spider.parse_listing(response))

    article_reqs = [r for r in requests if not r.meta.get("is_listing")]
    assert len(article_reqs) == 1
    assert article_reqs[0].url == fresh_url
