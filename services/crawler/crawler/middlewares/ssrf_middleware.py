import logging
from scrapy.exceptions import IgnoreRequest
from config.settings import settings
from crawler.middlewares.security_validator import SecurityValidator, SecurityValidationError

logger = logging.getLogger(__name__)


class SSRFProtectionMiddleware:
    """
    Downloader middleware that validates every outbound HTTP request and redirect target
    against strict SSRF prevention rules before any socket connection is attempted.
    """

    def __init__(
        self,
        allowed_schemes=None,
        allowed_ports=None,
        enabled=True,
        allow_localhost=False
    ):
        self.enabled = enabled
        schemes = allowed_schemes if allowed_schemes is not None else settings.allowed_schemes
        ports = allowed_ports if allowed_ports is not None else settings.allowed_ports

        self.validator = SecurityValidator(
            allowed_schemes=schemes,
            allowed_ports=ports,
            allow_localhost=allow_localhost
        )

    @classmethod
    def from_crawler(cls, crawler):
        enabled = crawler.settings.getbool("SSRF_PROTECTION_ENABLED", settings.ssrf_protection_enabled)
        allowed_schemes = crawler.settings.getlist("ALLOWED_SCHEMES", settings.allowed_schemes)
        allowed_ports = crawler.settings.getlist("ALLOWED_PORTS", settings.allowed_ports)
        allow_localhost = crawler.settings.getbool("ALLOW_LOCALHOST_FOR_TESTS", False)

        return cls(
            allowed_schemes=allowed_schemes,
            allowed_ports=allowed_ports,
            enabled=enabled,
            allow_localhost=allow_localhost
        )

    def process_request(self, request, spider):
        if not self.enabled:
            return None

        # Allow test mock requests if spider sets allow_localhost attribute
        if getattr(spider, "allow_localhost", False):
            self.validator.allow_localhost = True

        url = request.url
        try:
            self.validator.validate_url(url)
            return None  # Request is safe, proceed
        except SecurityValidationError as e:
            logger.warning(
                f"[SSRF Blocked] Request to prohibited destination '{url}': {e}"
            )
            spider.crawler.stats.inc_value("crawler/ssrf_blocked_requests")
            raise SecurityValidationError(f"SSRF violation: {e}")
