import logging
from scrapy.exceptions import DropItem
from crawler.items.article_item import ArticleItem, ExtractedArticle

logger = logging.getLogger(__name__)


class ArticleValidationPipeline:
    """
    Validates article metadata integrity, length constraints, and required fields.
    Drops low-quality, malformed, or incomplete article records.
    """

    def process_item(self, item, spider):
        if not isinstance(item, (ArticleItem, dict)):
            raise DropItem(f"Unrecognized item type: {type(item)}")

        # Convert Scrapy Item to dictionary for Pydantic validation
        raw_data = dict(item)

        try:
            # Pydantic validation ensures invariants (title length, clean description, etc.)
            validated_article = ExtractedArticle(**raw_data)
        except Exception as e:
            spider.crawler.stats.inc_value("crawler/articles_dropped_validation")
            raise DropItem(f"Validation failed for article '{raw_data.get('canonical_url', 'UNKNOWN')}': {e}")

        # Update item with validated and normalized fields
        for field, value in validated_article.model_dump().items():
            if field in item.fields if hasattr(item, "fields") else True:
                item[field] = value

        spider.crawler.stats.inc_value("crawler/articles_validated")
        return item
