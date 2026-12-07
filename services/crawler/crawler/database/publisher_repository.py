import logging
from typing import Any, Dict, List, Optional
from uuid import UUID
from crawler.database.connection import get_db_connection

logger = logging.getLogger(__name__)


class PublisherRepository:
    """
    Data access repository for news_publishers and publisher_sources.
    Integrates directly with Phase 13G publisher registry and Phase 13H source models.
    """

    def get_publisher_by_id(self, publisher_id: UUID) -> Optional[Dict[str, Any]]:
        """Fetch publisher metadata by UUID."""
        sql = """
            SELECT id, name, canonical_domain, website_url, country, country_code,
                   language, publisher_type, coverage_scope, trust_score, active,
                   eligibility_status, health_status, robots_status, terms_url
            FROM news_publishers
            WHERE id = %s
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (publisher_id,))
                    row = cur.fetchone()
                    if row:
                        if isinstance(row, dict):
                            return dict(row)
                        cols = [desc[0] for desc in cur.description]
                        return dict(zip(cols, row))
        except Exception as e:
            logger.error(f"Error fetching publisher {publisher_id}: {e}")
        return None

    def get_publisher_by_domain(self, domain: str) -> Optional[Dict[str, Any]]:
        """Fetch publisher by canonical domain (e.g., 'thehindu.com')."""
        normalized_domain = domain.lower().removeprefix("www.")
        sql = """
            SELECT id, name, canonical_domain, website_url, country, country_code,
                   language, publisher_type, coverage_scope, trust_score, active,
                   eligibility_status, health_status, robots_status, terms_url
            FROM news_publishers
            WHERE LOWER(canonical_domain) = %s OR LOWER(canonical_domain) = %s
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (normalized_domain, f"www.{normalized_domain}"))
                    row = cur.fetchone()
                    if row:
                        if isinstance(row, dict):
                            return dict(row)
                        cols = [desc[0] for desc in cur.description]
                        return dict(zip(cols, row))
        except Exception as e:
            logger.error(f"Error fetching publisher by domain {domain}: {e}")
        return None

    def get_all_active_publishers(self) -> List[Dict[str, Any]]:
        """Fetch all active publishers eligible for indexing."""
        sql = """
            SELECT id, name, canonical_domain, website_url, country, country_code,
                   language, publisher_type, coverage_scope, trust_score, active,
                   eligibility_status, health_status, robots_status
            FROM news_publishers
            WHERE active = TRUE
            ORDER BY trust_score DESC, name ASC;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql)
                    rows = cur.fetchall()
                    result = []
                    cols = [desc[0] for desc in cur.description] if cur.description else []
                    for r in rows:
                        if isinstance(r, dict):
                            result.append(dict(r))
                        else:
                            result.append(dict(zip(cols, r)))
                    return result
        except Exception as e:
            logger.error(f"Error fetching active publishers: {e}")
        return []

    def get_or_create_web_source(
        self,
        publisher_id: UUID,
        domain: str,
        start_url: str,
        source_name: str = "Web Crawl Source"
    ) -> UUID:
        """
        Retrieves or registers a PERMITTED_HTML source entry in publisher_sources
        associated with this publisher for web crawl operations.
        """
        find_sql = """
            SELECT id FROM publisher_sources
            WHERE publisher_id = %s AND source_type = 'PERMITTED_HTML'
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(find_sql, (publisher_id,))
                    row = cur.fetchone()
                    if row:
                        return row["id"] if isinstance(row, dict) else row[0]

                    # Create dedicated web crawl source
                    insert_sql = """
                        INSERT INTO publisher_sources (
                            publisher_id,
                            source_name,
                            source_type,
                            source_url,
                            category,
                            eligibility_status,
                            health_status,
                            active
                        ) VALUES (
                            %s, %s, 'PERMITTED_HTML', %s, 'GENERAL', 'ALLOWED', 'HEALTHY', TRUE
                        )
                        ON CONFLICT (publisher_id, source_url) DO UPDATE
                        SET active = TRUE
                        RETURNING id;
                    """
                    cur.execute(insert_sql, (publisher_id, source_name, start_url))
                    new_row = cur.fetchone()
                    conn.commit()
                    return new_row["id"] if isinstance(new_row, dict) else new_row[0]
        except Exception as e:
            logger.error(f"Error in get_or_create_web_source for publisher {publisher_id}: {e}")
            raise

    def update_source_crawl_success(
        self,
        source_id: UUID,
        article_count: int,
        duration_ms: int,
        http_status: int = 200
    ) -> None:
        """Updates source metrics after a successful crawl run."""
        sql = """
            UPDATE publisher_sources
            SET last_checked_at = CURRENT_TIMESTAMP,
                last_attempt_at = CURRENT_TIMESTAMP,
                last_success_at = CURRENT_TIMESTAMP,
                last_article_at = CASE WHEN %s > 0 THEN CURRENT_TIMESTAMP ELSE last_article_at END,
                last_article_count = %s,
                last_fetch_duration_ms = %s,
                last_http_status = %s,
                failure_count = 0,
                health_status = 'HEALTHY',
                updated_at = CURRENT_TIMESTAMP
            WHERE id = %s;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (article_count, article_count, duration_ms, http_status, source_id))
                    conn.commit()
        except Exception as e:
            logger.error(f"Error updating crawl success for source {source_id}: {e}")

    def update_source_crawl_failure(
        self,
        source_id: UUID,
        http_status: Optional[int] = None,
        duration_ms: Optional[int] = None
    ) -> None:
        """Records a crawl failure and degrades health if threshold is reached."""
        sql = """
            UPDATE publisher_sources
            SET last_checked_at = CURRENT_TIMESTAMP,
                last_attempt_at = CURRENT_TIMESTAMP,
                last_http_status = COALESCE(%s, last_http_status),
                last_fetch_duration_ms = COALESCE(%s, last_fetch_duration_ms),
                failure_count = failure_count + 1,
                health_status = CASE WHEN failure_count + 1 >= 5 THEN 'DEGRADED' ELSE health_status END,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = %s;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (http_status, duration_ms, source_id))
                    conn.commit()
        except Exception as e:
            logger.error(f"Error updating crawl failure for source {source_id}: {e}")
