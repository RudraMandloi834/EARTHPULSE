import ipaddress
import socket
from typing import List, Optional, Tuple
from urllib.parse import urlparse

# IPv4 blocked networks (RFC 1918, RFC 3927, RFC 5735, RFC 1112)
BLOCKED_IPV4_NETWORKS = [
    ipaddress.ip_network("0.0.0.0/8"),          # Current network (only valid as source)
    ipaddress.ip_network("10.0.0.0/8"),         # Private-use (RFC 1918)
    ipaddress.ip_network("100.64.0.0/10"),      # Shared address space / Carrier-grade NAT
    ipaddress.ip_network("127.0.0.0/8"),        # Loopback
    ipaddress.ip_network("169.254.0.0/16"),     # Link-local / Cloud metadata (AWS, GCP, Azure)
    ipaddress.ip_network("172.16.0.0/12"),      # Private-use (RFC 1918)
    ipaddress.ip_network("192.0.0.0/24"),       # IETF Protocol Assignments
    ipaddress.ip_network("192.0.2.0/24"),       # TEST-NET-1 (documentation)
    ipaddress.ip_network("192.168.0.0/16"),     # Private-use (RFC 1918)
    ipaddress.ip_network("198.18.0.0/15"),      # Network benchmark testing
    ipaddress.ip_network("198.51.100.0/24"),    # TEST-NET-2 (documentation)
    ipaddress.ip_network("203.0.113.0/24"),     # TEST-NET-3 (documentation)
    ipaddress.ip_network("224.0.0.0/4"),        # Multicast
    ipaddress.ip_network("240.0.0.0/4"),        # Reserved / Future use
    ipaddress.ip_network("255.255.255.255/32"), # Limited broadcast
]

# IPv6 blocked networks (RFC 4291, RFC 4193)
BLOCKED_IPV6_NETWORKS = [
    ipaddress.ip_network("::1/128"),            # Loopback
    ipaddress.ip_network("::/128"),             # Unspecified
    ipaddress.ip_network("fc00::/7"),           # Unique Local Address (ULA)
    ipaddress.ip_network("fe80::/10"),          # Link-local unicast
    ipaddress.ip_network("ff00::/8"),           # Multicast
    ipaddress.ip_network("2001:db8::/32"),      # Documentation
]

BLOCKED_HOSTNAMES = {
    "localhost",
    "metadata.google.internal",
    "metadata",
    "instance-data",
}

BLOCKED_HOSTNAME_SUFFIXES = (
    ".local",
    ".internal",
    ".localhost",
    ".lan",
    ".corp",
    ".home",
)


class SecurityValidationError(ValueError):
    """Raised when a URL violates SSRF, scheme, port, or network safety constraints."""
    pass


class SecurityValidator:
    """
    Comprehensive network and URL security validator preventing SSRF,
    internal network probing, DNS rebinding, and credential leakage.
    """

    def __init__(
        self,
        allowed_schemes: Optional[List[str]] = None,
        allowed_ports: Optional[List[int]] = None,
        allow_localhost: bool = False
    ):
        self.allowed_schemes = set(allowed_schemes or ["http", "https"])
        self.allowed_ports = set(allowed_ports or [80, 443])
        self.allow_localhost = allow_localhost

    def validate_url(self, raw_url: str) -> str:
        """
        Validates URL syntax, scheme, credentials, port, and IP target.
        Returns the sanitized URL if valid, or raises SecurityValidationError.
        """
        if not raw_url or not isinstance(raw_url, str):
            raise SecurityValidationError("URL must be a non-empty string")

        clean_url = raw_url.strip()
        try:
            parsed = urlparse(clean_url)
        except Exception as e:
            raise SecurityValidationError(f"Invalid URL structure: {e}")

        # Scheme check
        scheme = parsed.scheme.lower()
        if scheme not in self.allowed_schemes:
            raise SecurityValidationError(
                f"Prohibited URL scheme '{scheme}'. Allowed: {sorted(self.allowed_schemes)}"
            )

        # Disallow credentials in URL
        if parsed.username or parsed.password:
            raise SecurityValidationError("Embedded credentials in URL are prohibited for security")

        hostname = parsed.hostname
        if not hostname:
            raise SecurityValidationError("Missing hostname in URL")
        hostname = hostname.lower()

        # Hostname blocklist
        if not self.allow_localhost:
            if hostname in BLOCKED_HOSTNAMES or hostname.endswith(BLOCKED_HOSTNAME_SUFFIXES):
                raise SecurityValidationError(f"Prohibited internal hostname '{hostname}'")

        # Port validation
        port = parsed.port
        if port is not None:
            if not self.allow_localhost and port not in self.allowed_ports:
                raise SecurityValidationError(
                    f"Prohibited destination port {port}. Allowed ports: {sorted(self.allowed_ports)}"
                )

        # Validate IP address or DNS resolution
        self.validate_host_ip(hostname)

        return clean_url

    def validate_host_ip(self, hostname: str) -> None:
        """
        Validates that the hostname (or literal IP) does not resolve into private,
        loopback, link-local, or cloud metadata IP ranges.
        """
        # If hostname is a literal IP address
        try:
            ip = ipaddress.ip_address(hostname)
            self._check_ip_network(ip)
            return
        except ValueError:
            pass  # Not a literal IP, proceed to DNS resolution

        if self.allow_localhost:
            return

        # Perform DNS lookup and check all resolved addresses
        try:
            addr_info = socket.getaddrinfo(hostname, None, proto=socket.IPPROTO_TCP)
        except socket.gaierror as e:
            raise SecurityValidationError(f"DNS resolution failure for '{hostname}': {e}")
        except Exception as e:
            raise SecurityValidationError(f"Network error resolving '{hostname}': {e}")

        if not addr_info:
            raise SecurityValidationError(f"No IP addresses resolved for '{hostname}'")

        for entry in addr_info:
            sockaddr = entry[4]
            ip_str = sockaddr[0]
            try:
                ip = ipaddress.ip_address(ip_str)
                self._check_ip_network(ip)
            except ValueError:
                raise SecurityValidationError(f"Invalid resolved IP '{ip_str}'")

    def _check_ip_network(self, ip: ipaddress.IPv4Address | ipaddress.IPv6Address) -> None:
        """
        Checks a single IP against blocked networks.
        """
        if self.allow_localhost and ip.is_loopback:
            return

        if ip.is_loopback:
            raise SecurityValidationError(f"SSRF blocked: Loopback address '{ip}'")
        if ip.is_private and not self.allow_localhost:
            raise SecurityValidationError(f"SSRF blocked: Private network address '{ip}'")
        if ip.is_link_local:
            raise SecurityValidationError(f"SSRF blocked: Link-local address '{ip}'")
        if ip.is_multicast:
            raise SecurityValidationError(f"SSRF blocked: Multicast address '{ip}'")
        if ip.is_reserved:
            raise SecurityValidationError(f"SSRF blocked: Reserved address '{ip}'")

        if isinstance(ip, ipaddress.IPv4Address):
            for network in BLOCKED_IPV4_NETWORKS:
                if ip in network:
                    raise SecurityValidationError(f"SSRF blocked: IPv4 address '{ip}' in restricted network {network}")
        elif isinstance(ip, ipaddress.IPv6Address):
            for network in BLOCKED_IPV6_NETWORKS:
                if ip in network:
                    raise SecurityValidationError(f"SSRF blocked: IPv6 address '{ip}' in restricted network {network}")


default_validator = SecurityValidator()


def validate_target_url(raw_url: str) -> str:
    """Convenience function validating URL with default SecurityValidator."""
    return default_validator.validate_url(raw_url)


def is_safe_ip_address(ip_str: str) -> bool:
    """Verifies whether an IP string is public and not in blocked/private ranges."""
    try:
        ip = ipaddress.ip_address(ip_str)
        default_validator._check_ip_network(ip)
        return True
    except (ValueError, SecurityValidationError):
        return False
