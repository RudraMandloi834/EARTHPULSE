from unittest.mock import MagicMock
import pytest
from scrapy.exceptions import IgnoreRequest
from scrapy.http import Request, Response
from scrapy.spiders import Spider
from crawler.middlewares.conditional_request import ConditionalRequestMiddleware
from crawler.middlewares.retry_throttle import RateLimitBackoffMiddleware
from crawler.middlewares.security_validator import SecurityValidationError
from crawler.middlewares.ssrf_middleware import SSRFProtectionMiddleware


def test_ssrf_middleware_blocks_private_request(monkeypatch):
    monkeypatch.setattr(
        "crawler.middlewares.security_validator.socket.getaddrinfo",
        lambda host, port, **kwargs: [(None, None, None, None, ("10.0.0.1", port))]
    )
    middleware = SSRFProtectionMiddleware()
    spider = Spider(name="test_spider")
    spider.crawler = MagicMock()
    req = Request("http://intranet.local/data")

    with pytest.raises(SecurityValidationError):
        middleware.process_request(req, spider)


def test_conditional_request_middleware():
    middleware = ConditionalRequestMiddleware()
    spider = Spider(name="test_spider")
    spider.crawler = MagicMock()
    req = Request("https://example.com/feed")

    # Injects conditional headers if cached
    middleware.etag_cache["https://example.com/feed"] = '"v1-etag"'
    middleware.last_mod_cache["https://example.com/feed"] = "Tue, 15 Nov 1994 12:45:26 GMT"

    middleware.process_request(req, spider)
    assert req.headers.get("If-None-Match") == b'"v1-etag"'
    assert req.headers.get("If-Modified-Since") == b"Tue, 15 Nov 1994 12:45:26 GMT"

    # Handles 304 Not Modified by raising IgnoreRequest
    resp_304 = Response("https://example.com/feed", status=304, request=req)
    with pytest.raises(IgnoreRequest):
        middleware.process_response(req, resp_304, spider)


def test_rate_limit_backoff_middleware_halts_on_403():
    spider = Spider(name="test_spider")
    spider.crawler = MagicMock()
    middleware = RateLimitBackoffMiddleware()

    req = Request("https://example.com/protected")
    resp_403 = Response("https://example.com/protected", status=403, request=req)

    with pytest.raises(IgnoreRequest):
        middleware.process_response(req, resp_403, spider)

    # Check that spider was requested to stop due to 403 Forbidden
    spider.crawler.engine.close_spider.assert_called_with(spider, "http_403_forbidden")


def test_rate_limit_backoff_parses_retry_after():
    middleware = RateLimitBackoffMiddleware()
    spider = Spider(name="test_spider")
    spider._disable_sleep_for_tests = True
    spider.crawler = MagicMock()

    req = Request("https://example.com/heavy")
    resp_429 = Response(
        "https://example.com/heavy",
        status=429,
        headers={"Retry-After": "12"},
        request=req
    )

    result_req = middleware.process_response(req, resp_429, spider)
    assert result_req is not None
    assert result_req.meta.get("retry_after_delay") == 12.0
