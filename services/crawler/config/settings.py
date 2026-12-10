import os
from typing import List, Optional
from urllib.parse import quote_plus, urlparse, urlunparse
from pydantic import Field, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


def normalize_postgres_url(raw_url: str, username: Optional[str] = None, password: Optional[str] = None) -> str:
    """
    Normalizes postgres://, postgresql://, or jdbc:postgresql:// URIs into a psycopg v3 URI,
    optionally injecting separate username/password secrets when missing from the URI.
    """
    cleaned = raw_url.strip()
    if cleaned.startswith("jdbc:postgresql://"):
        cleaned = "postgresql://" + cleaned[len("jdbc:postgresql://"):]
    elif cleaned.startswith("postgres://"):
        cleaned = "postgresql://" + cleaned[len("postgres://"):]

    parsed = urlparse(cleaned)
    if parsed.scheme != "postgresql":
        return cleaned

    if not parsed.username and username:
        user_enc = quote_plus(username)
        auth = f"{user_enc}:{quote_plus(password)}" if password else user_enc
        host_port = parsed.hostname or "127.0.0.1"
        if parsed.port:
            host_port = f"{host_port}:{parsed.port}"
        return urlunparse(parsed._replace(netloc=f"{auth}@{host_port}"))

    return cleaned


class CrawlerSettings(BaseSettings):
    """
    Production-grade configuration settings for EARTHPULSE Scrapy Crawler.
    Loads from environment variables or .env file with safe production defaults.
    """
    model_config = SettingsConfigDict(
        env_prefix="EARTHPULSE_CRAWLER_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore"
    )

    # Database Configuration (PostgreSQL + PostGIS)
    database_url: str = Field(
        default="postgresql://earthpulse_admin:your_secure_local_password_here@127.0.0.1:5433/earthpulse",
        description="PostgreSQL connection URI"
    )
    database_ssl_ca: Optional[str] = Field(
        default=None,
        description="Optional PEM CA certificate (or path) for Aiven PostgreSQL TLS verification"
    )

    @model_validator(mode="after")
    def resolve_shared_database_env(self) -> "CrawlerSettings":
        if not os.getenv("EARTHPULSE_CRAWLER_DATABASE_URL"):
            shared_url = os.getenv("DATABASE_URL") or os.getenv("SPRING_DATASOURCE_URL")
            if shared_url and shared_url.strip():
                self.database_url = normalize_postgres_url(
                    shared_url,
                    username=os.getenv("SPRING_DATASOURCE_USERNAME") or os.getenv("POSTGRES_USER"),
                    password=os.getenv("SPRING_DATASOURCE_PASSWORD") or os.getenv("POSTGRES_PASSWORD"),
                )
            elif os.getenv("POSTGRES_DB") and os.getenv("POSTGRES_USER") and os.getenv("POSTGRES_PASSWORD"):
                pg_host = os.getenv("POSTGRES_HOST", "127.0.0.1").strip() or "127.0.0.1"
                pg_port = os.getenv("POSTGRES_PORT", "5432").strip() or "5432"
                pg_db = os.getenv("POSTGRES_DB", "earthpulse").strip() or "earthpulse"
                pg_user = quote_plus(os.getenv("POSTGRES_USER", ""))
                pg_pass = quote_plus(os.getenv("POSTGRES_PASSWORD", ""))
                self.database_url = f"postgresql://{pg_user}:{pg_pass}@{pg_host}:{pg_port}/{pg_db}"
        else:
            self.database_url = normalize_postgres_url(
                self.database_url,
                username=os.getenv("SPRING_DATASOURCE_USERNAME") or os.getenv("POSTGRES_USER"),
                password=os.getenv("SPRING_DATASOURCE_PASSWORD") or os.getenv("POSTGRES_PASSWORD"),
            )

        if not self.database_ssl_ca:
            shared_ca = os.getenv("DATABASE_SSL_CA") or os.getenv("PGSSLROOTCERT")
            if shared_ca and shared_ca.strip():
                self.database_ssl_ca = shared_ca.strip()
        return self
    db_pool_min_size: int = Field(default=1, description="Minimum DB connection pool size")
    db_pool_max_size: int = Field(default=5, description="Maximum DB connection pool size")

    # Crawler Identification (Strict Policy & Transparency)
    crawler_name: str = Field(default="EarthPulseBot", description="Crawler bot name")
    crawler_version: str = Field(default="1.0.0", description="Crawler version")
    crawler_user_agent: str = Field(
        default="EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-indexer@earthpulse.net)",
        description="Honest, transparent User-Agent string identifying the bot"
    )
    crawler_contact_url: str = Field(
        default="https://earthpulse.net/bot",
        description="Public informational contact URL"
    )

    # Conservative Crawling & Rate Limiting
    default_download_delay: float = Field(default=3.0, description="Polite per-domain download delay in seconds")
    max_concurrent_requests_per_domain: int = Field(default=1, description="Maximum simultaneous requests per domain")
    autothrottle_enabled: bool = Field(default=True, description="Enable Scrapy AutoThrottle")
    autothrottle_start_delay: float = Field(default=3.0, description="Initial AutoThrottle delay")
    autothrottle_max_delay: float = Field(default=30.0, description="Maximum AutoThrottle delay")
    autothrottle_target_concurrency: float = Field(default=1.0, description="AutoThrottle target concurrency")

    # SSRF & Network Security
    ssrf_protection_enabled: bool = Field(default=True, description="Enforce strict SSRF & IP range blocking")
    allowed_schemes: List[str] = Field(default=["http", "https"], description="Permitted URL schemes")
    allowed_ports: List[int] = Field(default=[80, 443], description="Permitted HTTP ports")
    max_redirects: int = Field(default=5, description="Maximum HTTP redirects to follow")
    max_response_bytes: int = Field(default=5 * 1024 * 1024, description="Maximum response body size in bytes (5MB)")
    request_timeout_seconds: int = Field(default=15, description="HTTP request timeout in seconds")

    # Batch Execution & Limits
    max_articles_per_publisher: int = Field(default=30, description="Max articles to extract per publisher per run")
    max_pages_per_publisher: int = Field(default=10, description="Max listing/sitemap pages per publisher per run")
    max_crawl_duration_seconds: int = Field(default=240, description="Hard duration budget per run in seconds")
    worker_id: str = Field(default="crawler-worker-local", description="Unique worker execution identifier")

    # Publisher Configuration Path
    publishers_config_path: str = Field(
        default="config/publishers.yaml",
        description="Path to local curated publisher crawl rules YAML"
    )

    # Internal Operations REST API
    api_host: str = Field(default="127.0.0.1", description="API server bind host")
    api_port: int = Field(default=8090, description="API server bind port")
    api_key: Optional[str] = Field(default=None, description="Secret token for triggering crawls via REST")


# Global singleton settings instance
settings = CrawlerSettings()
