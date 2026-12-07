import scrapy
from datetime import datetime
from typing import Dict, List, Optional, Any
from uuid import UUID
from pydantic import BaseModel, Field, HttpUrl, field_validator


class ExtractedArticle(BaseModel):
    """
    Validated Pydantic model enforcing the shared EARTHPULSE article contract.
    Ensures strict metadata validation, timestamp truthfulness, and safety invariants.
    """
    publisher_id: UUID = Field(description="Foreign key to news_publishers(id)")
    source_id: UUID = Field(description="Foreign key to publisher_sources(id)")
    publisher_name: str = Field(description="Publisher display name")
    canonical_domain: str = Field(description="Publisher canonical domain")

    canonical_url: str = Field(description="Cleaned canonical article URL")
    normalized_url_hash: Optional[str] = Field(default=None, description="SHA-256 hash of normalized URL")
    content_fingerprint: Optional[str] = Field(default=None, description="SHA-256 hash of title + domain")

    title: str = Field(min_length=3, max_length=1024, description="Article headline")
    description: Optional[str] = Field(default=None, max_length=2048, description="Short summary/excerpt only")
    author: Optional[str] = Field(default=None, max_length=255, description="Article author or byline")

    published_at: Optional[datetime] = Field(default=None, description="Original publication timestamp in UTC")
    collected_at: datetime = Field(default_factory=datetime.utcnow, description="Crawling ingestion timestamp in UTC")

    language: str = Field(default="en", max_length=16, description="ISO-639-1 language code")
    section: Optional[str] = Field(default=None, max_length=128, description="Article section or category")
    tags: List[str] = Field(default_factory=list, description="Keywords and tags")
    image_url: Optional[str] = Field(default=None, max_length=2048, description="Featured lead image URL")

    # Raw metadata JSON payload stored in PostgreSQL collected_articles.raw_metadata
    raw_metadata: Dict[str, Any] = Field(default_factory=dict, description="Diagnostic and structural metadata")

    @field_validator("title")
    @classmethod
    def clean_title(cls, v: str) -> str:
        cleaned = " ".join(v.split()).strip()
        if len(cleaned) < 3:
            raise ValueError("Article title too short after whitespace normalization")
        return cleaned

    @field_validator("description")
    @classmethod
    def clean_description(cls, v: Optional[str]) -> Optional[str]:
        if not v:
            return None
        cleaned = " ".join(v.split()).strip()
        # Strictly truncate excerpt to avoid storing full copyrighted article bodies
        if len(cleaned) > 1000:
            cleaned = cleaned[:997] + "..."
        return cleaned if cleaned else None


class ArticleItem(scrapy.Item):
    """
    Scrapy Item bridge wrapping ExtractedArticle fields for pipeline processing.
    """
    publisher_id = scrapy.Field()
    source_id = scrapy.Field()
    publisher_name = scrapy.Field()
    canonical_domain = scrapy.Field()
    canonical_url = scrapy.Field()
    normalized_url_hash = scrapy.Field()
    content_fingerprint = scrapy.Field()
    title = scrapy.Field()
    description = scrapy.Field()
    author = scrapy.Field()
    published_at = scrapy.Field()
    collected_at = scrapy.Field()
    language = scrapy.Field()
    section = scrapy.Field()
    tags = scrapy.Field()
    image_url = scrapy.Field()
    raw_metadata = scrapy.Field()
