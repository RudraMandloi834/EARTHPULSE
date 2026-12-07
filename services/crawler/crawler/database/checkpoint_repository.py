import logging
import time
from typing import Any, Dict, List, Optional
from uuid import UUID
from crawler.database.connection import get_db_connection

logger = logging.getLogger(__name__)


class CheckpointRepository:
    """
    Manages collection runs and crawl checkpoints in PostgreSQL.
    Provides execution observability and lifecycle metrics matching Phase 13H standards.
    """

    def start_run(
        self,
        worker_id: str = "crawler-worker",
        execution_mode: str = "WEB_CRAWLER",
        sources_due: int = 1
    ) -> Optional[UUID]:
        """Creates a new RUNNING record in collection_runs."""
        sql = """
            INSERT INTO collection_runs (
                execution_mode,
                worker_id,
                started_at,
                status,
                sources_due,
                sources_attempted,
                sources_succeeded,
                sources_not_modified,
                sources_failed,
                articles_discovered,
                articles_accepted,
                articles_duplicate
            ) VALUES (
                %s, %s, CURRENT_TIMESTAMP, 'RUNNING', %s, 0, 0, 0, 0, 0, 0, 0
            )
            RETURNING id;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (execution_mode, worker_id, sources_due))
                    row = cur.fetchone()
                    conn.commit()
                    return row["id"] if isinstance(row, dict) else row[0]
        except Exception as e:
            logger.error(f"Error starting collection run: {e}")
            return None

    def finish_run(
        self,
        run_id: UUID,
        status: str,
        sources_attempted: int,
        sources_succeeded: int,
        sources_failed: int,
        articles_discovered: int,
        articles_accepted: int,
        articles_duplicate: int,
        error_summary: Optional[str] = None
    ) -> None:
        """Concludes a collection run with final counts, duration, and status."""
        sql = """
            UPDATE collection_runs
            SET finished_at = CURRENT_TIMESTAMP,
                duration_ms = EXTRACT(EPOCH FROM (CURRENT_TIMESTAMP - started_at)) * 1000,
                status = %s,
                sources_attempted = %s,
                sources_succeeded = %s,
                sources_failed = %s,
                articles_discovered = %s,
                articles_accepted = %s,
                articles_duplicate = %s,
                error_summary = %s
            WHERE id = %s;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(
                        sql,
                        (
                            status,
                            sources_attempted,
                            sources_succeeded,
                            sources_failed,
                            articles_discovered,
                            articles_accepted,
                            articles_duplicate,
                            error_summary,
                            run_id
                        )
                    )
                    conn.commit()
        except Exception as e:
            logger.error(f"Error finishing collection run {run_id}: {e}")

    def get_recent_runs(self, limit: int = 20) -> List[Dict[str, Any]]:
        """Retrieve recent collection runs for operational monitoring."""
        sql = """
            SELECT id, execution_mode, worker_id, started_at, finished_at,
                   duration_ms, status, sources_due, sources_attempted,
                   sources_succeeded, sources_failed, articles_discovered,
                   articles_accepted, articles_duplicate, error_summary
            FROM collection_runs
            ORDER BY started_at DESC
            LIMIT %s;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (limit,))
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
            logger.error(f"Error fetching recent runs: {e}")
            return []

    def get_run_by_id(self, run_id: UUID) -> Optional[Dict[str, Any]]:
        """Retrieve details of a single run."""
        sql = """
            SELECT id, execution_mode, worker_id, started_at, finished_at,
                   duration_ms, status, sources_due, sources_attempted,
                   sources_succeeded, sources_failed, articles_discovered,
                   articles_accepted, articles_duplicate, error_summary
            FROM collection_runs
            WHERE id = %s
            LIMIT 1;
        """
        try:
            with get_db_connection() as conn:
                with conn.cursor() as cur:
                    cur.execute(sql, (run_id,))
                    row = cur.fetchone()
                    if row:
                        if isinstance(row, dict):
                            return dict(row)
                        cols = [desc[0] for desc in cur.description]
                        return dict(zip(cols, row))
        except Exception as e:
            logger.error(f"Error fetching run {run_id}: {e}")
        return None
