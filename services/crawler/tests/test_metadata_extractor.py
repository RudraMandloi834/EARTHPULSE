from scrapy.http import HtmlResponse
from crawler.extractors.metadata_extractor import MetadataExtractor
from crawler.policies.publisher_config import PublisherCrawlConfig, PublisherSelectors
from uuid import uuid4


def create_html_response(url: str, html: str) -> HtmlResponse:
    return HtmlResponse(
        url=url,
        body=html.encode("utf-8"),
        encoding="utf-8"
    )


def test_extract_tier1_jsonld(mock_publisher_config):
    html = """
    <!DOCTYPE html>
    <html>
    <head>
        <script type="application/ld+json">
        {
            "@context": "https://schema.org",
            "@type": "NewsArticle",
            "headline": "Historic Climate Accord Reached at Summit",
            "description": "Delegates from 195 nations have signed a landmark climate agreement.",
            "author": [{"@type": "Person", "name": "Jane Doe"}],
            "datePublished": "2026-11-10T12:00:00Z",
            "articleSection": "Environment",
            "keywords": ["climate", "summit", "accord"]
        }
        </script>
        <meta property="og:title" content="Lesser OG Title" />
    </head>
    <body>
        <h1>Lesser H1 Title</h1>
    </body>
    </html>
    """
    response = create_html_response("https://testnews.example.com/news/123/climate-accord", html)
    extractor = MetadataExtractor()
    item = extractor.extract(response, mock_publisher_config)

    assert item is not None
    # JSON-LD takes priority over OG Title
    assert item["title"] == "Historic Climate Accord Reached at Summit"
    assert "landmark climate agreement" in item["description"]
    assert item["author"] == "Jane Doe"
    assert item["section"] == "Environment"
    assert item["published_at"].year == 2026
    assert "climate" in item["tags"]


def test_extract_tier2_opengraph(mock_publisher_config):
    html = """
    <!DOCTYPE html>
    <html>
    <head>
        <meta property="og:title" content="Earthquake Measured off the Coast" />
        <meta property="og:description" content="A 6.2 magnitude tremor was recorded by seismic monitors." />
        <meta property="og:image" content="https://testnews.example.com/img/quake.jpg" />
        <meta property="article:published_time" content="2026-11-09T08:15:00Z" />
        <meta property="article:section" content="Seismology" />
        <meta name="author" content="John Reporter" />
    </head>
    <body>
        <h1>H1 fallback headline</h1>
    </body>
    </html>
    """
    response = create_html_response("https://testnews.example.com/news/124/quake", html)
    extractor = MetadataExtractor()
    item = extractor.extract(response, mock_publisher_config)

    assert item is not None
    assert item["title"] == "Earthquake Measured off the Coast"
    assert "6.2 magnitude tremor" in item["description"]
    assert item["published_at"].year == 2026
    assert item["section"] == "Seismology"
    assert item["image_url"] == "https://testnews.example.com/img/quake.jpg"


def test_extract_tier3_custom_selectors(mock_publisher_config):
    # When JSON-LD and OG are missing, use custom selectors from config
    html = """
    <!DOCTYPE html>
    <html>
    <body>
        <div class="breadcrumb-category">Science</div>
        <h1 class="custom-headline">New Telescope Detects Exoplanet Atmosphere</h1>
        <div class="byline-name">Dr. Alex Smith</div>
        <time class="published-time" datetime="2026-11-08T10:00:00Z">Nov 8, 2026</time>
        <div class="custom-summary">Atmospheric methane observed around habitable zone planet.</div>
    </body>
    </html>
    """
    response = create_html_response("https://testnews.example.com/news/125/telescope", html)
    extractor = MetadataExtractor()
    item = extractor.extract(response, mock_publisher_config)

    assert item is not None
    assert item["title"] == "New Telescope Detects Exoplanet Atmosphere"
    assert item["author"] == "Dr. Alex Smith"
    assert item["section"] == "Science"
    assert "Atmospheric methane" in item["description"]


def test_extract_tier5_fallback():
    # Minimal HTML with no custom selectors
    empty_config = PublisherCrawlConfig(
        publisher_id=uuid4(),
        source_id=uuid4(),
        publisher_name="Minimal News",
        canonical_domain="minimal.example.com"
    )
    html = """
    <!DOCTYPE html>
    <html>
    <head><title>Minimal Article Headline - Minimal News</title></head>
    <body>
        <article>
            <h1>Minimal Article Headline</h1>
            <p>First paragraph serving as the article summary fallback text.</p>
        </article>
    </body>
    </html>
    """
    response = create_html_response("https://minimal.example.com/news/story-1", html)
    extractor = MetadataExtractor()
    item = extractor.extract(response, empty_config)

    assert item is not None
    assert item["title"] == "Minimal Article Headline"
    assert "First paragraph serving" in item["description"]
