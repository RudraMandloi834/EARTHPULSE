import json
import logging
from typing import Any, Dict, List, Optional
from scrapy.selector import Selector
from crawler.extractors.date_parser import parse_publication_date
from crawler.extractors.text_sanitizer import sanitize_text

logger = logging.getLogger(__name__)

ARTICLE_TYPES = {
    "newsarticle",
    "article",
    "report",
    "blogposting",
    "liveblogposting",
    "techarticle",
    "webpage",
}


def extract_jsonld_metadata(selector: Selector) -> Optional[Dict[str, Any]]:
    """
    Extracts structured article metadata from JSON-LD scripts (<script type="application/ld+json">).
    Handles @graph wrappers, top-level objects, author structures, and ISO-8601 timestamps.
    """
    scripts = selector.xpath("//script[@type='application/ld+json']/text()").getall()
    if not scripts:
        return None

    for script_content in scripts:
        if not script_content or not script_content.strip():
            continue

        try:
            data = json.loads(script_content)
        except Exception:
            continue

        # Look for article schema in root object or inside @graph list
        target_obj = None
        if isinstance(data, dict):
            if "@graph" in data and isinstance(data["@graph"], list):
                for item in data["@graph"]:
                    if isinstance(item, dict) and _is_article_type(item.get("@type")):
                        target_obj = item
                        break
            elif _is_article_type(data.get("@type")):
                target_obj = data
        elif isinstance(data, list):
            for item in data:
                if isinstance(item, dict) and _is_article_type(item.get("@type")):
                    target_obj = item
                    break

        if target_obj:
            extracted = _parse_article_object(target_obj)
            if extracted and extracted.get("title"):
                return extracted

    return None


def _is_article_type(type_val: Any) -> bool:
    if not type_val:
        return False
    if isinstance(type_val, str):
        return type_val.lower() in ARTICLE_TYPES
    if isinstance(type_val, list):
        return any(isinstance(t, str) and t.lower() in ARTICLE_TYPES for t in type_val)
    return False


def _parse_article_object(obj: Dict[str, Any]) -> Dict[str, Any]:
    # Title / Headline
    headline = obj.get("headline") or obj.get("name")
    title = sanitize_text(str(headline), max_length=1000) if headline else None

    # Description / Excerpt
    desc = obj.get("description") or obj.get("abstract") or obj.get("articleBody")
    summary = sanitize_text(str(desc), max_length=1000) if desc else None

    # Author
    author = _extract_author(obj.get("author"))

    # Publication Date
    pub_date_str = obj.get("datePublished") or obj.get("dateCreated")
    pub_date = parse_publication_date(str(pub_date_str)) if pub_date_str else None

    # Language
    lang = obj.get("inLanguage")
    if isinstance(lang, dict):
        lang = lang.get("name") or lang.get("alternateName") or "en"
    lang_code = str(lang)[:16] if lang else "en"

    # Section / Category
    section = obj.get("articleSection")
    if isinstance(section, list) and section:
        section = section[0]
    section_str = sanitize_text(str(section), max_length=128) if section else None

    # Tags / Keywords
    keywords = obj.get("keywords")
    tags = []
    if isinstance(keywords, str):
        tags = [k.strip() for k in keywords.split(",") if k.strip()]
    elif isinstance(keywords, list):
        tags = [str(k).strip() for k in keywords if str(k).strip()]

    # Image URL
    image_url = None
    image_val = obj.get("image")
    if isinstance(image_val, str):
        image_url = image_val
    elif isinstance(image_val, dict):
        image_url = image_val.get("url")
    elif isinstance(image_val, list) and image_val:
        first_img = image_val[0]
        image_url = first_img if isinstance(first_img, str) else (first_img.get("url") if isinstance(first_img, dict) else None)

    # Canonical URL from mainEntityOfPage or url
    canonical_url = obj.get("url")
    if not canonical_url:
        main_entity = obj.get("mainEntityOfPage")
        if isinstance(main_entity, str):
            canonical_url = main_entity
        elif isinstance(main_entity, dict):
            canonical_url = main_entity.get("@id") or main_entity.get("url")

    return {
        "title": title,
        "description": summary,
        "author": author,
        "published_at": pub_date,
        "language": lang_code,
        "section": section_str,
        "tags": tags,
        "image_url": str(image_url) if image_url else None,
        "canonical_url": str(canonical_url) if canonical_url else None,
        "raw_jsonld": obj,
    }


def _extract_author(author_val: Any) -> Optional[str]:
    if not author_val:
        return None
    if isinstance(author_val, str):
        return sanitize_text(author_val, max_length=255)
    if isinstance(author_val, dict):
        name = author_val.get("name")
        return sanitize_text(str(name), max_length=255) if name else None
    if isinstance(author_val, list) and author_val:
        first = author_val[0]
        if isinstance(first, str):
            return sanitize_text(first, max_length=255)
        if isinstance(first, dict):
            name = first.get("name")
            return sanitize_text(str(name), max_length=255) if name else None
    return None
