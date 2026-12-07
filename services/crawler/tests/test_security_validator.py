import pytest
from crawler.middlewares.security_validator import (
    SecurityValidationError,
    validate_target_url,
    is_safe_ip_address,
)


def test_private_and_loopback_ips_blocked():
    blocked_ips = [
        "127.0.0.1",
        "127.0.0.2",
        "10.0.0.1",
        "10.254.0.1",
        "172.16.0.1",
        "172.31.255.255",
        "192.168.1.1",
        "192.168.0.254",
        "169.254.169.254",  # AWS/GCP/Azure Cloud Metadata
        "169.254.1.1",      # Link-local
        "::1",              # IPv6 loopback
        "fe80::1",          # IPv6 link-local
        "fc00::1",          # IPv6 ULA
        "0.0.0.0",
    ]
    for ip in blocked_ips:
        assert not is_safe_ip_address(ip), f"IP {ip} should be rejected"


def test_disallowed_schemes():
    bad_schemes = [
        "file:///etc/passwd",
        "ftp://ftp.example.com/files",
        "gopher://gopher.example.com/",
        "data:text/html;base64,PHNjcmlwdD4=",
        "javascript:alert(1)",
    ]
    for url in bad_schemes:
        with pytest.raises(SecurityValidationError, match="scheme"):
            validate_target_url(url)


def test_disallowed_ports():
    bad_ports = [
        "http://example.com:22/news",
        "https://example.com:8080/article",
        "http://example.com:5432/db",
        "http://example.com:3306/mysql",
        "http://example.com:6379/redis",
    ]
    for url in bad_ports:
        with pytest.raises(SecurityValidationError, match="port"):
            validate_target_url(url)


def test_url_credentials_blocked():
    credential_urls = [
        "https://admin:password@example.com/news",
        "http://user:secret@1.2.3.4/",
    ]
    for url in credential_urls:
        with pytest.raises(SecurityValidationError, match="Embedded credentials"):
            validate_target_url(url)


def test_valid_public_domain_passes(monkeypatch):
    # Mock DNS lookup to return a public IP
    monkeypatch.setattr(
        "crawler.middlewares.security_validator.socket.getaddrinfo",
        lambda host, port, **kwargs: [(None, None, None, None, ("93.184.216.34", port))]
    )
    # Public domain should succeed
    validate_target_url("https://www.example.com/world/news-story")
    validate_target_url("http://thehindu.com/news/national/")


def test_dns_resolving_to_private_ip_blocked(monkeypatch):
    monkeypatch.setattr(
        "crawler.middlewares.security_validator.socket.getaddrinfo",
        lambda host, port, **kwargs: [(None, None, None, None, ("169.254.169.254", port))]
    )
    with pytest.raises(SecurityValidationError):
        validate_target_url("http://internal-meta.example.com/latest/meta-data/")
