import atexit
import base64
import logging
import os
import tempfile
import threading
from contextlib import contextmanager
from typing import Any, Dict, Generator, Optional
from urllib.parse import parse_qs, urlparse
import psycopg
from psycopg.rows import dict_row
from config.settings import settings

logger = logging.getLogger(__name__)

_LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1", "postgres"}


def _resolve_sslrootcert_path(raw_ca: Optional[str]) -> Optional[str]:
    """Materializes a PEM certificate into a private temp file when needed by libpq."""
    if not raw_ca or not raw_ca.strip():
        return None
    cleaned = raw_ca.strip().strip("'\"")
    if not cleaned:
        return None
    if os.path.exists(cleaned):
        return cleaned

    pem_text: Optional[str] = None
    if "BEGIN CERTIFICATE" in cleaned:
        pem_text = cleaned.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\r\n", "\n")
    else:
        try:
            decoded = base64.b64decode("".join(cleaned.split()), validate=True).decode("utf-8")
            if "BEGIN CERTIFICATE" in decoded:
                pem_text = decoded.replace("\r\n", "\n")
        except Exception:
            pem_text = None

    if not pem_text:
        return None

    fd, path = tempfile.mkstemp(prefix="earthpulse-pg-ca-", suffix=".pem")
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        fh.write(pem_text)
    os.chmod(path, 0o600)
    atexit.register(lambda p=path: os.path.exists(p) and os.unlink(p))
    return path


def build_connect_kwargs(db_url: str, ssl_ca: Optional[str] = None) -> Dict[str, Any]:
    """Builds psycopg connection kwargs enforcing TLS on remote managed PostgreSQL hosts."""
    kwargs: Dict[str, Any] = {
        "row_factory": dict_row,
        "connect_timeout": 10,
    }
    parsed = urlparse(db_url)
    hostname = (parsed.hostname or "").lower()
    is_local = hostname in _LOCAL_HOSTS
    query = parse_qs(parsed.query)

    if not is_local and "sslmode" not in query:
        kwargs["sslmode"] = "require"

    ca_path = _resolve_sslrootcert_path(ssl_ca) if not is_local else None
    if ca_path and "sslrootcert" not in query:
        kwargs["sslrootcert"] = ca_path

    return kwargs


class DatabaseConnectionPool:
    """
    Manages a thread-safe reusable PostgreSQL connection using psycopg v3
    to avoid creating excessive TLS connections on constrained free-tier servers.
    """

    def __init__(self, db_url: str, ssl_ca: Optional[str] = None):
        self.db_url = db_url
        self.ssl_ca = ssl_ca
        self._lock = threading.RLock()
        self._conn: Optional[psycopg.Connection] = None
        self._connect_kwargs: Optional[Dict[str, Any]] = None

    def _ensure_connection(self) -> psycopg.Connection:
        if self._conn is not None and not self._conn.closed:
            return self._conn
        if self._connect_kwargs is None:
            self._connect_kwargs = build_connect_kwargs(self.db_url, self.ssl_ca)
        self._conn = psycopg.connect(self.db_url, **self._connect_kwargs)
        return self._conn

    @contextmanager
    def get_connection(self) -> Generator[psycopg.Connection, None, None]:
        with self._lock:
            conn: Optional[psycopg.Connection] = None
            try:
                conn = self._ensure_connection()
                yield conn
            except psycopg.Error as e:
                logger.error(f"[Database] PostgreSQL connection or query error: {e}")
                if conn and not conn.closed:
                    try:
                        conn.rollback()
                    except psycopg.Error:
                        pass
                # Evict potentially broken socket so next call reconnects cleanly
                self.close()
                raise
            finally:
                if conn and not conn.closed and conn.info.transaction_status != psycopg.pq.TransactionStatus.IDLE:
                    try:
                        conn.rollback()
                    except psycopg.Error:
                        self.close()

    def close(self) -> None:
        with self._lock:
            if self._conn and not self._conn.closed:
                try:
                    self._conn.close()
                except psycopg.Error:
                    pass
            self._conn = None


# Singleton connection pool instance
db_pool = DatabaseConnectionPool(settings.database_url, ssl_ca=settings.database_ssl_ca)
atexit.register(db_pool.close)


def get_db_connection():
    return db_pool.get_connection()
