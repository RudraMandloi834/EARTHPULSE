package com.earthpulse.api.collection.service;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Normalizes article URLs, removes marketing tracking parameters, and computes
 * deterministic cryptographic identities (SHA-256 hashes and content fingerprints)
 * to prevent duplicate article ingestion.
 */
@Component
public class ArticleIdentityEngine {

    private static final Set<String> TRACKING_PARAMS = Set.of(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "utm_cid", "utm_reader", "utm_referrer", "utm_name",
            "fbclid", "gclid", "msclkid", "dclid",
            "mc_cid", "mc_eid",
            "ref", "referrer", "ocid", "ncid", "sr_share",
            "spjobid", "spreportid", "igshid", "cmpid", "taid", "source"
    );

    public record ArticleIdentity(
            String canonicalUrl,
            String normalizedUrlHash,
            String contentFingerprint
    ) {}

    /**
     * Computes the deterministic canonical URL, URL hash, and content fingerprint for an article.
     */
    public ArticleIdentity computeIdentity(String rawUrl, String title, String canonicalDomain) {
        String cleanUrl = normalizeUrl(rawUrl);
        String urlHash = sha256Hex(cleanUrl);
        String fingerprint = computeContentFingerprint(title, canonicalDomain);

        return new ArticleIdentity(cleanUrl, urlHash, fingerprint);
    }

    /**
     * Normalizes a URL: strips tracking parameters, fragments, normalizes scheme/host,
     * sorts remaining query params, and normalizes path slashes.
     */
    public String normalizeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }

        try {
            URI uri = URI.create(rawUrl.trim());

            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "https";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            if (host.startsWith("www.")) {
                host = host.substring(4);
            }

            int port = uri.getPort();
            String portPart = (port == -1 || (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443))
                    ? ""
                    : ":" + port;

            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                path = "/";
            } else if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }

            // Clean query parameters
            String cleanQuery = cleanAndSortQueryParams(uri.getQuery());
            String queryPart = (cleanQuery != null && !cleanQuery.isBlank()) ? "?" + cleanQuery : "";

            return scheme + "://" + host + portPart + path + queryPart;
        } catch (Exception e) {
            // Fallback for non-standard URIs: strip query and fragment manually
            String fallback = rawUrl.trim();
            int hashIdx = fallback.indexOf('#');
            if (hashIdx >= 0) {
                fallback = fallback.substring(0, hashIdx);
            }
            int qIdx = fallback.indexOf('?');
            if (qIdx >= 0) {
                fallback = fallback.substring(0, qIdx);
            }
            return fallback;
        }
    }

    private String cleanAndSortQueryParams(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }

        String[] pairs = rawQuery.split("&");
        Map<String, String> keptParams = new TreeMap<>(); // Sorted alphabetically

        for (String pair : pairs) {
            if (pair.isBlank()) continue;
            int eqIdx = pair.indexOf('=');
            String key = eqIdx >= 0 ? pair.substring(0, eqIdx).trim() : pair.trim();
            String val = eqIdx >= 0 ? pair.substring(eqIdx + 1).trim() : "";

            String keyDecoded = URLDecoder.decode(key, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            if (!TRACKING_PARAMS.contains(keyDecoded)) {
                keptParams.put(keyDecoded, URLDecoder.decode(val, StandardCharsets.UTF_8));
            }
        }

        if (keptParams.isEmpty()) {
            return null;
        }

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : keptParams.entrySet()) {
            if (!sb.isEmpty()) sb.append("&");
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
            if (!entry.getValue().isBlank()) {
                sb.append("=").append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
            }
        }
        return sb.toString();
    }

    public String computeContentFingerprint(String title, String canonicalDomain) {
        String t = (title != null) ? title.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ") : "";
        String d = (canonicalDomain != null) ? canonicalDomain.trim().toLowerCase(Locale.ROOT) : "";
        return sha256Hex(t + "|" + d);
    }

    public String sha256Hex(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
