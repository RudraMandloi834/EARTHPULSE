import json
import logging
from typing import Iterable, Optional, Set
from uuid import UUID
import psycopg
from crawler.database.connection import get_db_connection
from crawler.items.article_item import ExtractedArticle

logger = logging.getLogger(__name__)


class ArticleRepository:
    """
    Direct PostgreSQL data access repository for deduplicated article ingestion.
    Preserves exact database integrity, atomic duplicate skipping, and Phase 13I processing handoff.
    """

    def get_existing_url_hashes(self, source_id: UUID, url_hashes: Iterable[str]) -> Set[str]:
        """
        Batch-checks which normalized_url_hash values already exist for a source_id.
        Fails open (returns empty set) if DB lookup is unavailable (e.g. unit tests).
        """
        hash_list = [h for h in url_hashes if h]
        if not hash_list:
            return set()
        sql = """
            SELECT normalized_url_hash FROM collected_articles
            WHERE source_id = %s AND normalized_url_hash = ANY(%s);
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (source_id, hash_list))
                    rows = cur.fetchall()
                    return {row["normalized_url_hash"] for row in rows if row and "normalized_url_hash" in row}
        except Exception as e:
            logger.debug(f"Skipping batch pre-dedup lookup for source {source_id}: {e}")
            return set()

    def exists_by_source_and_url_hash(self, source_id: UUID, normalized_url_hash: str) -> bool:
        """
        Fast lookup against indexed (source_id, normalized_url_hash) unique constraint.
        """
        sql = """
            SELECT 1 FROM collected_articles
            WHERE source_id = %s AND normalized_url_hash = %s
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (source_id, normalized_url_hash))
                    return cur.fetchone() is not None
        except Exception as e:
            logger.error(f"Error checking article existence for {normalized_url_hash}: {e}")
            return False

    def exists_by_content_fingerprint(self, publisher_id: UUID, content_fingerprint: str) -> bool:
        """
        Checks for duplicate stories with identical title + domain fingerprint.
        """
        if not content_fingerprint:
            return False
        sql = """
            SELECT 1 FROM collected_articles
            WHERE publisher_id = %s AND content_fingerprint = %s
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (publisher_id, content_fingerprint))
                    return cur.fetchone() is not None
        except Exception as e:
            logger.error(f"Error checking fingerprint existence for {content_fingerprint}: {e}")
            return False

    def insert_collected_article(self, article: ExtractedArticle) -> Optional[UUID]:
        """
        Inserts a new article into collected_articles with processing_status = 'PENDING'.
        Returns inserted UUID or None if duplicate skipped via ON CONFLICT.
        """
        sql = """
            INSERT INTO collected_articles (
                publisher_id,
                source_id,
                canonical_url,
                normalized_url_hash,
                title,
                description,
                author,
                published_at,
                collected_at,
                content_fingerprint,
                language,
                raw_metadata,
                processing_status
            ) VALUES (
                %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, 'PENDING'
            )
            ON CONFLICT (source_id, normalized_url_hash) DO NOTHING
            RETURNING id;
        """
        raw_meta_json = json.dumps(article.raw_metadata) if article.raw_metadata else None

        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        sql,
                        (
                            article.publisher_id,
                            article.source_id,
                            article.canonical_url,
                            article.normalized_url_hash,
                            article.title,
                            article.description,
                            article.author,
                            article.published_at,
                            article.collected_at,
                            article.content_fingerprint,
                            article.language,
                            raw_meta_json,
                        ),
                    )
                    row = cur.fetchone()
                    conn.commit()
                    if row and "id" in row:
                        return row["id"]
                    return None
        except Exception as e:
            logger.error(f"Failed to insert article '{article.canonical_url}': {e}")
            return None
