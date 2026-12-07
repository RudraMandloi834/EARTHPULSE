import os
import re
import yaml
from typing import Dict, List, Optional
from uuid import UUID
from pydantic import BaseModel, Field
from config.settings import settings


class PublisherSelectors(BaseModel):
    title: Optional[str] = None
    summary: Optional[str] = None
    author: Optional[str] = None
    published_at: Optional[str] = None
    section: Optional[str] = None


class PublisherCrawlConfig(BaseModel):
    """
    Configuration profile for an individual news publisher crawling target.
    """
    publisher_id: UUID = Field(description="UUID of news_publishers record")
    source_id: UUID = Field(description="UUID of publisher_sources record")
    publisher_name: str = Field(description="Publisher display name")
    canonical_domain: str = Field(description="Canonical root domain")
    allowed_domains: List[str] = Field(default_factory=list, description="Permitted domain hostnames")
    sitemap_urls: List[str] = Field(default_factory=list, description="Target XML sitemaps or sitemap indexes")
    listing_urls: List[str] = Field(default_factory=list, description="Target HTML listing/section pages")
    article_url_patterns: List[str] = Field(default_factory=list, description="Regex patterns for valid article URLs")
    deny_url_patterns: List[str] = Field(default_factory=list, description="Regex patterns to block/skip")
    crawl_delay: float = Field(default=3.0, description="Per-publisher minimum request interval")
    max_pages_per_run: int = Field(default=10, description="Max pages/sitemaps to process per run")
    max_articles_per_run: int = Field(default=30, description="Max articles to extract per run")
    enabled: bool = Field(default=True, description="Whether this publisher is currently enabled for crawling")
    selectors: Optional[PublisherSelectors] = Field(default=None, description="Publisher-specific CSS/XPath selectors")

    def is_url_allowed(self, url: str) -> bool:
        """
        Verifies if an article URL matches allowed patterns and doesn't match deny patterns.
        """
        if not url:
            return False

        # First check deny patterns
        for deny_pat in self.deny_url_patterns:
            if re.search(deny_pat, url, re.IGNORECASE):
                return False

        # If article patterns defined, must match at least one
        if self.article_url_patterns:
            matched = any(re.search(pat, url, re.IGNORECASE) for pat in self.article_url_patterns)
            return matched

        return True


def load_publisher_configs(yaml_path: Optional[str] = None) -> List[PublisherCrawlConfig]:
    """
    Loads curated publisher configuration profiles from YAML.
    """
    path = yaml_path or settings.publishers_config_path
    if not os.path.exists(path):
        # Resolve relative to module root if not found in cwd
        module_path = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "config", "publishers.yaml"))
        if os.path.exists(module_path):
            path = module_path
        else:
            return []

    try:
        with open(path, "r", encoding="utf-8") as f:
            data = yaml.safe_load(f) or {}
            raw_pubs = data.get("publishers", [])
            return [PublisherCrawlConfig(**p) for p in raw_pubs]
    except Exception as e:
        import logging
        logging.getLogger(__name__).error(f"Failed to load publisher crawl configs from {path}: {e}")
        return []


def get_publisher_config(target: str, yaml_path: Optional[str] = None) -> Optional[PublisherCrawlConfig]:
    """
    Finds a publisher configuration profile by domain or name.
    """
    configs = load_publisher_configs(yaml_path)
    clean_target = target.lower().removeprefix("www.").strip()
    for cfg in configs:
        if cfg.canonical_domain.lower().removeprefix("www.") == clean_target:
            return cfg
        if cfg.publisher_name.lower().strip() == clean_target:
            return cfg
        for d in cfg.allowed_domains:
            if d.lower().removeprefix("www.") == clean_target:
                return cfg
    return None
