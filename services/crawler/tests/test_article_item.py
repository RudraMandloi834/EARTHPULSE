from datetime import datetime, timezone
from uuid import uuid4
import pytest
from pydantic import ValidationError
from crawler.items.article_item import ExtractedArticle


def test_extracted_article_normalization_and_truncation():
    article = ExtractedArticle(
        publisher_id=uuid4(),
        source_id=uuid4(),
        publisher_name="Global News",
        canonical_domain="globalnews.example.com",
        canonical_url="https://globalnews.example.com/2026/energy-revolution",
        title="  Huge Breakthrough in   Solar Energy Cells  \n",
        description="A" * 1500,  # Longer than 1000 chars
        author="  Chief Science Reporter  ",
        published_at=datetime.now(timezone.utc),
        section="Energy",
        tags=["solar", "clean energy"],
    )

    # Title whitespace normalized
    assert article.title == "Huge Breakthrough in Solar Energy Cells"
    # Description truncated to <= 1000 chars with ellipsis
    assert len(article.description) <= 1000
    assert article.description.endswith("...")
    assert article.language == "en"


def test_extracted_article_title_too_short():
    with pytest.raises(ValidationError):
        ExtractedArticle(
            publisher_id=uuid4(),
            source_id=uuid4(),
            publisher_name="Global News",
            canonical_domain="globalnews.example.com",
            canonical_url="https://globalnews.example.com/2026/short",
            title="   a   ",  # < 3 chars after strip
        )
