import logging
from scrapy.exceptions import DropItem
from crawler.database.article_repository import ArticleRepository
from crawler.items.article_item import ExtractedArticle

logger = logging.getLogger(__name__)


class PostgresIngestionPipeline:
    """
    Directly persists deduplicated and validated articles into PostgreSQL collected_articles.
    Sets processing_status = 'PENDING' to allow the Phase 13I intelligence pipeline to process them.
    """

    def __init__(self):
        self.article_repo = ArticleRepository()

    def process_item(self, item, spider):
        try:
            article = ExtractedArticle(**dict(item))
            inserted_id = self.article_repo.insert_collected_article(article)

            if inserted_id:
                spider.crawler.stats.inc_value("crawler/articles_persisted")
                if not hasattr(spider, "persisted_articles_count"):
                    spider.persisted_articles_count = 0
                spider.persisted_articles_count += 1
                logger.info(
                    f"[Persisted] {article.canonical_domain}: '{article.title[:60]}' "
                    f"(ID: {inserted_id})"
                )
            else:
                spider.crawler.stats.inc_value("crawler/articles_duplicate_db_conflict")
                logger.debug(f"[Duplicate Skipped] Conflict on {article.canonical_url}")

            return item
        except Exception as e:
            spider.crawler.stats.inc_value("crawler/articles_db_insert_error")
            logger.error(f"Error persisting article '{item.get('canonical_url')}': {e}")
            raise DropItem(f"Database insertion failed: {e}")
