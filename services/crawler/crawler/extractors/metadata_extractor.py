import logging
from typing import Optional
from scrapy.http import Response
from scrapy.selector import Selector
from crawler.extractors.date_parser import parse_publication_date
from crawler.extractors.jsonld_extractor import extract_jsonld_metadata
from crawler.extractors.opengraph_extractor import extract_opengraph_metadata
from crawler.extractors.text_sanitizer import sanitize_text
from crawler.items.article_item import ArticleItem
from crawler.policies.publisher_config import PublisherCrawlConfig

logger = logging.getLogger(__name__)


def _safe_query(selector: Selector, query: Optional[str]) -> Optional[str]:
    """Safely evaluates a CSS or XPath query string on selector without throwing syntax errors."""
    if not query or not query.strip():
        return None
    q = query.strip()
    if q.startswith("/") or q.startswith(".//") or q.startswith("("):
        try:
            return selector.xpath(q).get()
        except Exception:
            return None
    else:
        try:
            val = selector.css(q).get()
            if val is not None:
                return val
        except Exception:
            pass
        try:
            return selector.xpath(q).get()
        except Exception:
            return None


class MetadataExtractor:
    """
    Unified metadata extraction coordinator implementing the 5-tier priority hierarchy:
      1. JSON-LD NewsArticle metadata
      2. Open Graph & Twitter Cards metadata
      3. Publisher-specific CSS/XPath selectors
      4. Standard HTML meta tags
      5. Validated semantic HTML fallbacks
    """

    def extract(self, response: Response, publisher_config: PublisherCrawlConfig) -> Optional[ArticleItem]:
        """
        Extracts structured article metadata from Scrapy Response and yields an ArticleItem.
        """
        selector = Selector(response)

        # Tier 1: JSON-LD
        jsonld_data = extract_jsonld_metadata(selector)

        # Tier 2: OpenGraph
        og_data = extract_opengraph_metadata(selector)

        # Tier 3: Publisher-specific custom selectors
        custom_data = self._extract_custom_selectors(selector, publisher_config)

        # Tier 4: Standard HTML Metadata
        standard_data = self._extract_standard_metadata(selector)

        # Tier 5: Fallbacks
        fallback_data = self._extract_fallback_metadata(selector)

        # Resolve fields using strict priority hierarchy
        title = (
            (jsonld_data and jsonld_data.get("title"))
            or (og_data and og_data.get("title"))
            or (custom_data and custom_data.get("title"))
            or (standard_data and standard_data.get("title"))
            or (fallback_data and fallback_data.get("title"))
        )

        # Must have a valid title of at least 3 characters
        if not title or len(title) < 3:
            logger.debug(f"Skipping {response.url}: Could not extract a valid headline")
            return None

        description = (
            (jsonld_data and jsonld_data.get("description"))
            or (og_data and og_data.get("description"))
            or (custom_data and custom_data.get("description"))
            or (standard_data and standard_data.get("description"))
            or (fallback_data and fallback_data.get("description"))
        )

        author = (
            (jsonld_data and jsonld_data.get("author"))
            or (og_data and og_data.get("author"))
            or (custom_data and custom_data.get("author"))
            or (standard_data and standard_data.get("author"))
        )

        published_at = (
            (jsonld_data and jsonld_data.get("published_at"))
            or (og_data and og_data.get("published_at"))
            or (custom_data and custom_data.get("published_at"))
            or (standard_data and standard_data.get("published_at"))
            or (fallback_data and fallback_data.get("published_at"))
        )

        language = (
            (jsonld_data and jsonld_data.get("language"))
            or (og_data and og_data.get("language"))
            or (standard_data and standard_data.get("language"))
            or "en"
        )

        section = (
            (jsonld_data and jsonld_data.get("section"))
            or (og_data and og_data.get("section"))
            or (custom_data and custom_data.get("section"))
            or (standard_data and standard_data.get("section"))
        )

        # Tags: merge distinct tags from jsonld and og
        tags = []
        if jsonld_data and jsonld_data.get("tags"):
            tags.extend(jsonld_data["tags"])
        if og_data and og_data.get("tags"):
            for t in og_data["tags"]:
                if t not in tags:
                    tags.append(t)

        image_url = (
            (og_data and og_data.get("image_url"))
            or (jsonld_data and jsonld_data.get("image_url"))
        )

        # Canonical URL priority: <link rel="canonical"> -> og:url -> response.url
        canonical_url = (
            standard_data.get("canonical_url")
            or (og_data and og_data.get("canonical_url"))
            or (jsonld_data and jsonld_data.get("canonical_url"))
            or response.url
        )

        # Prepare rich raw_metadata payload
        raw_metadata = {
            "collection_method": "WEB_CRAWLER",
            "crawler": "Scrapy/2.11",
            "response_status": response.status,
            "response_url": response.url,
            "tier_selected": {
                "title": "jsonld" if jsonld_data and jsonld_data.get("title") else ("og" if og_data and og_data.get("title") else "html"),
                "published_at": "jsonld" if jsonld_data and jsonld_data.get("published_at") else ("og" if og_data and og_data.get("published_at") else "html"),
            },
            "section": section,
            "tags": tags,
            "image_url": image_url,
        }
        if jsonld_data and jsonld_data.get("raw_jsonld"):
            raw_metadata["jsonld"] = jsonld_data["raw_jsonld"]
        if og_data and og_data.get("raw_opengraph"):
            raw_metadata["opengraph"] = og_data["raw_opengraph"]

        item = ArticleItem()
        item["publisher_id"] = publisher_config.publisher_id
        item["source_id"] = publisher_config.source_id
        item["publisher_name"] = publisher_config.publisher_name
        item["canonical_domain"] = publisher_config.canonical_domain
        item["canonical_url"] = canonical_url
        item["title"] = title
        item["description"] = description
        item["author"] = author
        item["published_at"] = published_at
        item["language"] = language
        item["section"] = section
        item["tags"] = tags
        item["image_url"] = image_url
        item["raw_metadata"] = raw_metadata

        return item

    def _extract_custom_selectors(self, selector: Selector, config: PublisherCrawlConfig) -> dict:
        data = {}
        if not config.selectors:
            return data

        s = config.selectors
        if s.title:
            val = _safe_query(selector, s.title)
            if val:
                data["title"] = sanitize_text(val, max_length=1000)
        if s.summary:
            val = _safe_query(selector, s.summary)
            if val:
                data["description"] = sanitize_text(val, max_length=1000)
        if s.author:
            val = _safe_query(selector, s.author)
            if val:
                data["author"] = sanitize_text(val, max_length=255)
        if s.published_at:
            val = _safe_query(selector, s.published_at)
            if val:
                data["published_at"] = parse_publication_date(val)
        if s.section:
            val = _safe_query(selector, s.section)
            if val:
                data["section"] = sanitize_text(val, max_length=128)

        return data

    def _extract_standard_metadata(self, selector: Selector) -> dict:
        canonical = selector.xpath("//link[@rel='canonical']/@href").get()
        desc = selector.xpath("//meta[@name='description']/@content").get()
        author = selector.xpath("//meta[@name='author']/@content").get()
        pub_date_str = selector.xpath("//meta[@name='publish-date' or @name='pubdate' or @name='date']/@content").get()
        pub_date = parse_publication_date(pub_date_str) if pub_date_str else None

        # Title from <title> tag
        raw_title = selector.xpath("//title/text()").get()
        title = None
        if raw_title:
            cleaned_title = raw_title.split(" - ")[0].split(" | ")[0]
            title = sanitize_text(cleaned_title, max_length=1000)

        html_lang = selector.xpath("//html/@lang").get()
        lang_code = html_lang.split("-")[0].lower() if html_lang else "en"

        return {
            "canonical_url": canonical.strip() if canonical else None,
            "title": title,
            "description": sanitize_text(desc, max_length=1000),
            "author": sanitize_text(author, max_length=255),
            "published_at": pub_date,
            "language": lang_code,
            "section": None,
        }

    def _extract_fallback_metadata(self, selector: Selector) -> dict:
        h1 = selector.xpath("//h1/text()").get()
        title = sanitize_text(h1, max_length=1000) if h1 else None

        p = selector.xpath("//article//p/text()").get() or selector.xpath("//p/text()").get()
        desc = sanitize_text(p, max_length=1000) if p else None

        time_tag = selector.xpath("//time/@datetime").get() or selector.xpath("//time/text()").get()
        pub_date = parse_publication_date(time_tag) if time_tag else None

        return {
            "title": title,
            "description": desc,
            "published_at": pub_date,
        }
