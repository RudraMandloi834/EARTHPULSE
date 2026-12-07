from typing import Any, Dict, Optional
from scrapy.selector import Selector
from crawler.extractors.date_parser import parse_publication_date
from crawler.extractors.text_sanitizer import sanitize_text


def extract_opengraph_metadata(selector: Selector) -> Optional[Dict[str, Any]]:
    """
    Extracts article metadata from OpenGraph and Twitter Cards meta tags.
    """
    def meta_prop(prop: str) -> Optional[str]:
        val = selector.xpath(f"//meta[@property='{prop}']/@content").get()
        return val.strip() if val else None

    def meta_name(name: str) -> Optional[str]:
        val = selector.xpath(f"//meta[@name='{name}']/@content").get()
        return val.strip() if val else None

    # Title
    raw_title = meta_prop("og:title") or meta_name("twitter:title") or meta_prop("twitter:title")
    title = sanitize_text(raw_title, max_length=1000)

    # Description
    raw_desc = meta_prop("og:description") or meta_name("twitter:description") or meta_prop("twitter:description")
    description = sanitize_text(raw_desc, max_length=1000)

    # Author
    raw_author = meta_prop("article:author") or meta_name("author") or meta_name("twitter:creator")
    author = sanitize_text(raw_author, max_length=255)

    # Published timestamp
    raw_pub = (
        meta_prop("article:published_time")
        or meta_name("publish-date")
        or meta_name("pubdate")
        or meta_prop("og:pubdate")
    )
    published_at = parse_publication_date(raw_pub)

    # Section / category
    raw_section = meta_prop("article:section") or meta_name("section")
    section = sanitize_text(raw_section, max_length=128)

    # Tags
    raw_tags = selector.xpath("//meta[@property='article:tag']/@content").getall()
    tags = [t.strip() for t in raw_tags if t.strip()]

    # Canonical URL
    canonical_url = meta_prop("og:url") or meta_name("twitter:url")

    # Image
    image_url = meta_prop("og:image") or meta_name("twitter:image")

    # Locale / Language
    locale = meta_prop("og:locale")
    language = locale.split("_")[0].lower() if locale else "en"

    if not title:
        return None

    return {
        "title": title,
        "description": description,
        "author": author,
        "published_at": published_at,
        "language": language,
        "section": section,
        "tags": tags,
        "image_url": image_url,
        "canonical_url": canonical_url,
        "raw_opengraph": {
            "og_title": raw_title,
            "og_description": raw_desc,
            "og_url": canonical_url,
            "og_image": image_url,
        },
    }
