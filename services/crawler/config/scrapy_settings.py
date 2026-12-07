from config.settings import settings

BOT_NAME = "earthpulse-crawler"

SPIDER_MODULES = ["crawler.spiders"]
NEWSPIDER_MODULE = "crawler.spiders"

# Identification: Honest, non-disguised bot user-agent
USER_AGENT = settings.crawler_user_agent

# Strict Publisher Compliance
ROBOTSTXT_OBEY = True

# Concurrency & Conservative Rate Limits
CONCURRENT_REQUESTS = 4
CONCURRENT_REQUESTS_PER_DOMAIN = settings.max_concurrent_requests_per_domain
DOWNLOAD_DELAY = settings.default_download_delay
RANDOMIZE_DOWNLOAD_DELAY = True

# AutoThrottle Politeness
AUTOTHROTTLE_ENABLED = settings.autothrottle_enabled
AUTOTHROTTLE_START_DELAY = settings.autothrottle_start_delay
AUTOTHROTTLE_MAX_DELAY = settings.autothrottle_max_delay
AUTOTHROTTLE_TARGET_CONCURRENCY = settings.autothrottle_target_concurrency
AUTOTHROTTLE_DEBUG = False

# Security & Size Limits
DOWNLOAD_TIMEOUT = settings.request_timeout_seconds
DOWNLOAD_MAXSIZE = settings.max_response_bytes
DOWNLOAD_WARNSIZE = settings.max_response_bytes // 2
REDIRECT_MAX_TIMES = settings.max_redirects
REDIRECT_ENABLED = True

# Downloader Middlewares
DOWNLOADER_MIDDLEWARES = {
    # Custom SSRF security middleware (runs early in request flow)
    "crawler.middlewares.ssrf_middleware.SSRFProtectionMiddleware": 100,
    # Custom HTTP 304 conditional request handling
    "crawler.middlewares.conditional_request.ConditionalRequestMiddleware": 500,
    # Rate limit backoff & Retry-After handling
    "crawler.middlewares.retry_throttle.RateLimitBackoffMiddleware": 550,
}

# Item Pipelines
ITEM_PIPELINES = {
    # Validate required metadata, types, and constraints
    "crawler.pipelines.validation_pipeline.ArticleValidationPipeline": 200,
    # Compute SHA-256 URL hash and content fingerprint, local duplicate check
    "crawler.pipelines.deduplication_pipeline.ArticleDeduplicationPipeline": 300,
    # Persist directly into PostgreSQL collected_articles
    "crawler.pipelines.postgres_pipeline.PostgresIngestionPipeline": 400,
}

# Operational Telemetry & Logging
LOG_LEVEL = "INFO"
LOG_FORMAT = "%(asctime)s [%(name)s] %(levelname)s: %(message)s"
LOG_DATEFORMAT = "%Y-%m-%dT%H:%M:%SZ"

# Disable Telnet console for container security
TELNETCONSOLE_ENABLED = False

# Enable in-memory stats collection
STATS_DUMP = True
