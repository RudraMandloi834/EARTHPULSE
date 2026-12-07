import logging
from contextlib import contextmanager
from typing import Generator
import psycopg
from psycopg.rows import dict_row
from config.settings import settings

logger = logging.getLogger(__name__)


class DatabaseConnectionPool:
    """
    Manages direct PostgreSQL connection lifecycle using psycopg v3.
    """

    def __init__(self, db_url: str):
        self.db_url = db_url

    @contextmanager
    def get_connection(self) -> Generator[psycopg.Connection, None, None]:
        conn = None
        try:
            conn = psycopg.connect(self.db_url, row_factory=dict_row)
            yield conn
        except psycopg.Error as e:
            logger.error(f"[Database] PostgreSQL connection or query error: {e}")
            if conn:
                conn.rollback()
            raise
        finally:
            if conn and not conn.closed:
                conn.close()


# Singleton connection pool instance
db_pool = DatabaseConnectionPool(settings.database_url)


def get_db_connection():
    return db_pool.get_connection()
