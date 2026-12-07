from datetime import datetime, timezone
from unittest.mock import MagicMock
from uuid import uuid4
import pytest
from scrapy.exceptions import DropItem
from crawler.items.article_item import ArticleItem
from crawler.pipelines.deduplication_pipeline import ArticleDeduplicationPipeline
from crawler.pipelines.postgres_pipeline import PostgresIngestionPipeline
from crawler.pipelines.validation_pipeline import ArticleValidationPipeline


def make_sample_item():
    return ArticleItem(
        publisher_id=uuid4(),
        source_id=uuid4(),
        publisher_name="Sample News",
        canonical_domain="samplenews.com",
        canonical_url="https://samplenews.com/article/101",
        title="Sample News Headline",
        description="A short summary of sample news.",
        author="Reporter A",
        published_at=datetime.now(timezone.utc),
        collected_at=datetime.now(timezone.utc),
        language="en",
        raw_metadata={"method": "CRAWLER"}
    )


def test_validation_pipeline_accepts_valid():
    pipeline = ArticleValidationPipeline()
    spider = MagicMock()
    item = make_sample_item()

    processed = pipeline.process_item(item, spider)
    assert processed["title"] == "Sample News Headline"


def test_validation_pipeline_drops_short_title():
    pipeline = ArticleValidationPipeline()
    spider = MagicMock()
    item = make_sample_item()
    item["title"] = "ab"  # Too short

    with pytest.raises(DropItem, match="Validation failed"):
        pipeline.process_item(item, spider)


def test_deduplication_pipeline_session_cache():
    pipeline = ArticleDeduplicationPipeline()
    pipeline.article_repo = MagicMock()
    pipeline.article_repo.exists_by_source_and_url_hash.return_value = False
    pipeline.article_repo.exists_by_content_fingerprint.return_value = False

    spider = MagicMock()
    spider.seen_url_hashes = set()
    item = make_sample_item()

    # First pass: accepted
    out = pipeline.process_item(item, spider)
    assert out["normalized_url_hash"] is not None

    # Second pass: duplicate dropped
    with pytest.raises(DropItem, match="Duplicate article URL in current session"):
        pipeline.process_item(item, spider)


def test_postgres_pipeline_persists():
    pipeline = PostgresIngestionPipeline()
    pipeline.article_repo = MagicMock()
    inserted_uuid = uuid4()
    pipeline.article_repo.insert_collected_article.return_value = inserted_uuid

    spider = MagicMock()
    spider.persisted_articles_count = 0
    item = make_sample_item()
    item["normalized_url_hash"] = "abc123"
    item["content_fingerprint"] = "def456"

    out = pipeline.process_item(item, spider)
    assert out is not None
    assert spider.persisted_articles_count == 1
