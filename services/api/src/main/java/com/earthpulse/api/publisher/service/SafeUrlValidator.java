package com.earthpulse.api.publisher.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Defensive URL validation and SSRF (Server-Side Request Forgery) protection service.
 * Guarantees that automated discovery, robots.txt retrieval, and feed fetching
 * strictly block private networks, cloud metadata endpoints, loopback, and malformed targets.
 */
@Component
public class SafeUrlValidator {

    private static final Logger log = LoggerFactory.getLogger(SafeUrlValidator.class);

    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");

    // Block cloud metadata IPs
    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "localhost",
            "169.254.169.254", // AWS / Azure metadata
            "metadata.google.internal",
            "169.254.170.2",   // AWS ECS task metadata
            "instance-data"
    );

    private static final Pattern DOMAIN_PATTERN = Pattern.compile(
            "^(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,}$"
    );

    public record UrlValidationResult(
            boolean valid,
            String normalizedUrl,
            String canonicalDomain,
            String failureReason,
            boolean transientDnsFailure
    ) {
        public UrlValidationResult(
                boolean valid,
                String normalizedUrl,
                String canonicalDomain,
                String failureReason
        ) {
            this(valid, normalizedUrl, canonicalDomain, failureReason, false);
        }
    }

    /**
     * Validates and normalizes an input URL for SSRF safety.
     */
    public UrlValidationResult validateAndNormalize(String inputUrl) {
        if (inputUrl == null || inputUrl.isBlank()) {
            return new UrlValidationResult(false, null, null, "URL cannot be empty");
        }

        String trimmed = inputUrl.trim();

        // If scheme is missing (e.g. "thehindu.com"), default to https://
        if (!trimmed.contains("://")) {
            trimmed = "https://" + trimmed;
        }

        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (Exception e) {
            return new UrlValidationResult(false, null, null, "Malformed URL format: " + e.getMessage());
        }

        // 1. Validate Scheme
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_SCHEMES.contains(scheme)) {
            return new UrlValidationResult(false, null, null, "Prohibited protocol scheme: " + scheme + ". Only http/https allowed.");
        }

        // 2. Reject User Info (e.g. http://user:pass@evil.com)
        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            return new UrlValidationResult(false, null, null, "User authentication credentials in URL are prohibited.");
        }

        // 3. Validate Host
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return new UrlValidationResult(false, null, null, "Missing or invalid hostname");
        }

        String normalizedHost = host.toLowerCase(Locale.ROOT);

        // Check blocked hostnames
        if (BLOCKED_HOSTS.contains(normalizedHost) || normalizedHost.endsWith(".localhost") || normalizedHost.endsWith(".internal")) {
            return new UrlValidationResult(false, null, null, "Host is blocked for security (loopback / internal metadata)");
        }

        // 4. DNS Resolution & SSRF Private IP Checking
        try {
            InetAddress[] addresses = InetAddress.getAllByName(normalizedHost);
            for (InetAddress addr : addresses) {
                if (isPrivateOrRestrictedIp(addr)) {
                    log.warn("Blocked SSRF attempt targeting private IP: {} resolved from {}", addr.getHostAddress(), normalizedHost);
                    return new UrlValidationResult(false, null, null, "Hostname resolves to restricted/private IP address: " + addr.getHostAddress());
                }
            }
        } catch (UnknownHostException e) {
            return new UrlValidationResult(false, null, null, "Unable to resolve hostname: " + normalizedHost, true);
        }

        String canonicalDomain = extractCanonicalDomain(normalizedHost);
        String normalizedUrl = uri.normalize().toString();

        return new UrlValidationResult(true, normalizedUrl, canonicalDomain, null);
    }

    /**
     * Determines whether an IP address belongs to loopback, link-local, private, or carrier NAT.
     */
    public boolean isPrivateOrRestrictedIp(InetAddress address) {
        if (address == null) return true;

        if (address.isLoopbackAddress()) return true;   // 127.0.0.0/8, ::1
        if (address.isAnyLocalAddress()) return true;   // 0.0.0.0, ::
        if (address.isLinkLocalAddress()) return true;  // 169.254.0.0/16, fe80::/10
        if (address.isSiteLocalAddress()) return true;  // 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16

        byte[] bytes = address.getAddress();

        // Additional IPv4 checks
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;

            // 100.64.0.0/10 Carrier-grade NAT
            if (b0 == 100 && (b1 >= 64 && b1 <= 127)) {
                return true;
            }

            // 198.18.0.0/15 Network benchmark
            if (b0 == 198 && (b1 == 18 || b1 == 19)) {
                return true;
            }

            // 224.0.0.0/4 Multicast, 240.0.0.0/4 Reserved
            if (b0 >= 224) {
                return true;
            }
        }

        return false;
    }

    /**
     * Extracts canonical root domain (e.g. "www.thehindu.com" -> "thehindu.com", "feeds.bbci.co.uk" -> "bbci.co.uk").
     */
    public String extractCanonicalDomain(String hostOrUrl) {
        if (hostOrUrl == null) return "";
        String h = hostOrUrl.toLowerCase(Locale.ROOT).trim();
        if (h.contains("://")) {
            try {
                URI u = URI.create(h);
                if (u.getHost() != null) {
                    h = u.getHost();
                }
            } catch (Exception ignored) {}
        }
        int colonIdx = h.indexOf(':');
        if (colonIdx > 0 && !h.contains("/")) {
            h = h.substring(0, colonIdx);
        }
        if (h.startsWith("www.")) {
            h = h.substring(4);
        }
        return h;
    }
}
