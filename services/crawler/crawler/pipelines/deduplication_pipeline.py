import hashlib
import logging
from urllib.parse import parse_qsl, quote, unquote, urlencode, urlparse, urlunparse
from scrapy.exceptions import DropItem
from crawler.database.article_repository import ArticleRepository

logger = logging.getLogger(__name__)

TRACKING_PARAMS = {
    "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
    "utm_cid", "utm_reader", "utm_referrer", "utm_name",
    "fbclid", "gclid", "msclkid", "dclid",
    "mc_cid", "mc_eid",
    "ref", "referrer", "ocid", "ncid", "sr_share",
    "spjobid", "spreportid", "igshid", "cmpid", "taid", "source"
}


def normalize_url(raw_url: str) -> str:
    """
    Normalizes article URL matching Java ArticleIdentityEngine parity:
    - Strips marketing/tracking query parameters
    - Normalizes scheme and hostname to lowercase
    - Strips 'www.' prefix from hostname
    - Strips default ports (:80, :443)
    - Normalizes path slashes (no trailing slash except root)
    - Sorts remaining query parameters alphabetically
    - Strips URL fragments (#...)
    """
    if not raw_url or not raw_url.strip():
        return ""

    raw_url = raw_url.strip()
    try:
        parsed = urlparse(raw_url)

        scheme = (parsed.scheme or "https").lower()
        netloc = parsed.netloc.lower()

        # Handle host and port
        if ":" in netloc:
            host, port_str = netloc.split(":", 1)
            try:
                port = int(port_str)
                if (scheme == "http" and port == 80) or (scheme == "https" and port == 443):
                    netloc = host
            except ValueError:
                pass
        else:
            host = netloc

        if host.startswith("www."):
            netloc = host[4:]
        else:
            netloc = host

        # Normalize path
        path = parsed.path
        if not path or path == "":
            path = "/"
        elif len(path) > 1 and path.endswith("/"):
            path = path[:-1]

        # Filter tracking parameters and sort alphabetically
        query_pairs = parse_qsl(parsed.query, keep_blank_values=False)
        kept_params = []
        for k, v in sorted(query_pairs, key=lambda pair: pair[0].lower()):
            clean_k = k.lower().strip()
            if clean_k not in TRACKING_PARAMS:
                kept_params.append((clean_k, v))

        query = urlencode(kept_params) if kept_params else ""

        # urlunparse with no fragment
        return urlunparse((scheme, netloc, path, "", query, ""))
    except Exception as e:
        logger.warning(f"Error normalizing URL '{raw_url}': {e}")
        # Basic fallback: strip query and fragment
        clean = raw_url.split("#")[0].split("?")[0]
        return clean.rstrip("/") if len(clean) > 8 else clean


def sha256_hex(text: str) -> str:
    if not text:
        return ""
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def compute_content_fingerprint(title: str, canonical_domain: str) -> str:
    """
    Computes content fingerprint matching Java ArticleIdentityEngine:
    sha256(normalized_title + "|" + canonical_domain)
    """
    norm_title = " ".join((title or "").lower().split())
    norm_domain = (canonical_domain or "").strip().lower()
    return sha256_hex(f"{norm_title}|{norm_domain}")


class ArticleDeduplicationPipeline:
    """
    Ensures zero duplicate ingestion using both in-memory session cache and
    direct PostgreSQL lookups against (source_id, normalized_url_hash) and content fingerprints.
    """

    def __init__(self):
        self.article_repo = ArticleRepository()

    def process_item(self, item, spider):
        # 1. Compute normalized canonical URL
        raw_url = item.get("canonical_url", "")
        clean_url = normalize_url(raw_url)
        if not clean_url:
            spider.crawler.stats.inc_value("crawler/articles_dropped_invalid_url")
            raise DropItem("Empty or invalid URL after normalization")

        # 2. Compute hashes
        url_hash = sha256_hex(clean_url)
        title = item.get("title", "")
        domain = item.get("canonical_domain", "")
        fingerprint = compute_content_fingerprint(title, domain)

        # 3. In-memory session deduplication
        if not hasattr(spider, "seen_url_hashes"):
            spider.seen_url_hashes = set()

        if url_hash in spider.seen_url_hashes:
            spider.crawler.stats.inc_value("crawler/articles_duplicate_session")
            raise DropItem(f"Duplicate article URL in current session: {clean_url}")

        # 4. Database deduplication checks
        source_id = item.get("source_id")
        publisher_id = item.get("publisher_id")

        if source_id and self.article_repo.exists_by_source_and_url_hash(source_id, url_hash):
            spider.crawler.stats.inc_value("crawler/articles_duplicate_db_url")
            spider.seen_url_hashes.add(url_hash)
            raise DropItem(f"Article already exists in database (URL hash {url_hash})")

        if publisher_id and fingerprint and self.article_repo.exists_by_content_fingerprint(publisher_id, fingerprint):
            spider.crawler.stats.inc_value("crawler/articles_duplicate_db_fingerprint")
            spider.seen_url_hashes.add(url_hash)
            raise DropItem(f"Story already exists in database (Fingerprint {fingerprint})")

        # 5. Populate verified identities onto item
        item["canonical_url"] = clean_url
        item["normalized_url_hash"] = url_hash
        item["content_fingerprint"] = fingerprint
        spider.seen_url_hashes.add(url_hash)

        spider.crawler.stats.inc_value("crawler/articles_deduplicated_unique")
        return item
