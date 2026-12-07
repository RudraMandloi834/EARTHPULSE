package com.earthpulse.api.news.client;

import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsTopicCategory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Client for querying the authoritative GDELT DOC 2.0 API.
 * API Endpoint: https://api.gdeltproject.org/api/v2/doc/doc
 *
 * Implements strict request throttling (minimum 5.2s interval) to comply
 * with upstream rate limits, thread-safe synchronization, and defensive non-JSON parsing.
 */
@Component("gdeltNewsClient")
@Primary
public class GdeltNewsClient implements NewsProviderClient {

    private static final Logger log = LoggerFactory.getLogger(GdeltNewsClient.class);
    private static final DateTimeFormatter GDELT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final GdeltNewsProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final CountryRegistry countryRegistry;

    // Rate limiter lock to guarantee at least rateLimitIntervalMs between outbound requests
    private final ReentrantLock rateLimitLock = new ReentrantLock();
    private final AtomicLong lastRequestTimeMs = new AtomicLong(0);
    private final AtomicLong cooldownUntilMs = new AtomicLong(0);
    private final AtomicReference<String> cooldownReason = new AtomicReference<>("RATE_LIMITED");

    @Autowired
    public GdeltNewsClient(
            GdeltNewsProperties properties,
            ObjectMapper objectMapper,
            @Autowired(required = false) CountryRegistry countryRegistry
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (Earth Intelligence Platform; mailto:admin@earthpulse.local)")
                .defaultHeader("Accept", "application/json")
                .build();
    }

    public GdeltNewsClient(GdeltNewsProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, null);
    }

    public GdeltNewsClient(
            GdeltNewsProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper,
            CountryRegistry countryRegistry
    ) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
    }

    public GdeltNewsClient(GdeltNewsProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this(properties, restClient, objectMapper, null);
    }

    /**
     * Executes a news query against GDELT DOC 2.0 with default global context.
     */
    public NewsResponse fetchNews(String region, String topic, String q, String timespan, int limit) {
        return fetchNews(null, region, topic, q, timespan, limit);
    }

    /**
     * Executes a news query against GDELT DOC 2.0 with validated country, region, topic, and keyword constraints.
     * Enforces rate limiting, builds the contextual query, and parses results defensively.
     */
    public NewsResponse fetchNews(String country, String region, String topic, String q, String timespan, int limit) {
        String normalizedRegion = (region == null || region.isBlank()) ? "global" : region.trim().toLowerCase(Locale.ROOT);
        String normalizedTopic = (topic == null || topic.isBlank()) ? "ALL" : topic.trim().toUpperCase(Locale.ROOT);
        String normalizedTimespan = "24h";
        if (timespan != null) {
            String ts = timespan.trim().toLowerCase(Locale.ROOT);
            if ("24h".equals(ts) || "48h".equals(ts) || "7d".equals(ts)) {
                normalizedTimespan = ts;
            }
        }
        int safeLimit = Math.max(1, Math.min(limit, 100));

        String gdeltQuery = buildGdeltQuery(country, normalizedRegion, normalizedTopic, q);

        long cooldownRemaining = cooldownUntilMs.get() - System.currentTimeMillis();
        if (cooldownRemaining > 0) {
            String reason = cooldownReason.get();
            log.warn("GDELT upstream cooldown active ({}ms remaining, reason: {}). Throttling request.", cooldownRemaining, reason);
            int retrySecs = (int) Math.max(1, Math.ceil(cooldownRemaining / 1000.0));
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, reason != null ? reason : "RATE_LIMITED", "ranked", retrySecs);
        }

        URI uri;
        try {
            uri = UriComponentsBuilder.fromHttpUrl(properties.getGdeltUrl())
                    .queryParam("query", gdeltQuery)
                    .queryParam("mode", "artlist")
                    .queryParam("format", "json")
                    .queryParam("maxrecords", safeLimit)
                    .queryParam("timespan", normalizedTimespan)
                    .queryParam("sort", "datedesc")
                    .build()
                    .encode(StandardCharsets.UTF_8)
                    .toUri();
        } catch (Exception e) {
            log.error("Failed to construct GDELT URI: {}", e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "HTTP_ERROR", "ranked");
        }

        rateLimitLock.lock();
        String rawBody = null;
        try {
            long elapsed = System.currentTimeMillis() - lastRequestTimeMs.get();
            long waitMs = properties.getRateLimitIntervalMs() - elapsed;
            if (waitMs > 0 && waitMs <= properties.getRateLimitIntervalMs()) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "INTERRUPTED", "ranked");
                }
            }

            try {
                rawBody = restClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(String.class);
            } finally {
                lastRequestTimeMs.set(System.currentTimeMillis());
            }
        } catch (RestClientResponseException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            String responseBody = e.getResponseBodyAsString();
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            if (e.getStatusCode().value() == 429 || (responseBody != null && (responseBody.contains("limit requests") || responseBody.contains("Too Many Requests")))) {
                cooldownReason.set("RATE_LIMITED");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("GDELT rate limit (429) encountered (activating {}s backoff): {}", backoffSecs, e.getMessage());
                return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "RATE_LIMITED", "ranked", backoffSecs);
            }
            if (e.getStatusCode().is5xxServerError()) {
                cooldownReason.set("UPSTREAM_UNAVAILABLE");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("GDELT server error ({}) encountered (activating {}s backoff): {}", e.getStatusCode(), backoffSecs, e.getMessage());
                return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs);
            }
            log.warn("GDELT HTTP query failed with status {}: {}", e.getStatusCode(), e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "HTTP_ERROR", "ranked", backoffSecs);
        } catch (ResourceAccessException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("GDELT connection/timeout failure (activating {}s backoff): {}", backoffSecs, e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs);
        } catch (Exception e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("GDELT query failed: {}", e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs);
        } finally {
            rateLimitLock.unlock();
        }

        NewsResponse parsed = parseNewsResponse(rawBody, country, normalizedRegion, normalizedTopic, q);
        if ("RATE_LIMITED".equalsIgnoreCase(parsed.status())) {
            cooldownReason.set("RATE_LIMITED");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
        } else if ("UPSTREAM_UNAVAILABLE".equalsIgnoreCase(parsed.status())) {
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
        }
        return parsed;
    }

    /**
     * Parses raw response from GDELT, gracefully handling rate limits, plain text, and empty payloads.
     */
    public NewsResponse parseNewsResponse(String rawBody, String region, String topic, String q) {
        return parseNewsResponse(rawBody, null, region, topic, q);
    }

    public NewsResponse parseNewsResponse(String rawBody, String country, String region, String topic, String q) {
        if (rawBody == null || rawBody.isBlank()) {
            return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked");
        }

        String trimmed = rawBody.trim();

        // GDELT returns plain text when rate limited
        if (trimmed.contains("limit requests") || trimmed.contains("Too Many Requests")) {
            log.warn("GDELT rate limit encountered: {}", trimmed);
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            return NewsResponse.empty(country, region, topic, q, "RATE_LIMITED", "ranked", backoffSecs);
        }

        // Defensive HTML check (e.g. Cloudflare / gateway 502 / 503 pages)
        if (trimmed.startsWith("<") || trimmed.contains("<html") || trimmed.contains("<!DOCTYPE")) {
            log.warn("GDELT returned HTML payload (upstream error): {}", trimmed.length() > 200 ? trimmed.substring(0, 200) + "..." : trimmed);
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            return NewsResponse.empty(country, region, topic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs);
        }

        // Defensive non-JSON check
        if (!trimmed.startsWith("{")) {
            log.warn("GDELT returned non-JSON payload: {}", trimmed.length() > 200 ? trimmed.substring(0, 200) + "..." : trimmed);
            return NewsResponse.empty(region, topic, q, "INVALID_PAYLOAD");
        }

        try {
            JsonNode root = objectMapper.readTree(trimmed);
            if (root.has("error")) {
                log.warn("GDELT JSON returned error: {}", root.path("error").asText());
                return NewsResponse.empty(region, topic, q, "UPSTREAM_ERROR");
            }

            JsonNode articlesNode = root.path("articles");

            if (!articlesNode.isArray() || articlesNode.isEmpty()) {
                return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked");
            }

            List<NewsArticleDto> articles = new ArrayList<>();
            Set<String> seenNormalizedUrls = new HashSet<>();

            for (JsonNode item : articlesNode) {
                String rawUrl = item.path("url").asText("").trim();
                if (!isValidArticleUrl(rawUrl)) {
                    continue;
                }
                String normalizedUrl = normalizeArticleUrl(rawUrl);
                if (seenNormalizedUrls.contains(normalizedUrl)) {
                    continue;
                }
                seenNormalizedUrls.add(normalizedUrl);

                String rawTitle = item.path("title").asText("").trim();
                if (rawTitle.isBlank()) {
                    continue;
                }

                String urlMobile = item.path("url_mobile").asText(null);
                if (urlMobile != null && !isValidArticleUrl(urlMobile)) {
                    urlMobile = null;
                }

                String rawDomain = item.path("domain").asText("").trim();
                String domain = extractDomain(rawDomain, rawUrl);
                String seendate = item.path("seendate").asText(null);
                String socialImage = item.path("socialimage").asText(null);
                if (socialImage != null && !isValidArticleUrl(socialImage)) {
                    socialImage = null;
                }
                String language = item.path("language").asText("English");
                String sourceCountry = item.path("sourcecountry").asText("");

                Instant publishedAt = parsePublishedDate(seendate);
                String id = generateArticleId(rawUrl);

                // Coordinates are strictly null unless reliable point coordinates are verified (truth in data)
                Double latitude = null;
                Double longitude = null;
                String locationName = null;

                articles.add(new NewsArticleDto(
                        id,
                        rawTitle,
                        rawUrl,
                        urlMobile,
                        domain,
                        seendate,
                        publishedAt,
                        socialImage,
                        language,
                        sourceCountry,
                        topic,
                        latitude,
                        longitude,
                        locationName
                ));
            }

            if (articles.isEmpty()) {
                return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked");
            }

            return new NewsResponse(
                    "OK",
                    region,
                    topic,
                    q,
                    articles.size(),
                    articles,
                    NewsResponse.DEFAULT_ATTRIBUTION,
                    NewsResponse.DEFAULT_ATTRIBUTION_URL,
                    Instant.now(),
                    false,
                    country,
                    "ranked"
            );
        } catch (Exception e) {
            log.error("Failed to parse GDELT response JSON: {}", e.getMessage());
            return NewsResponse.empty(country, region, topic, q, "PARSE_ERROR", "ranked");
        }
    }

    /**
     * Builds the GDELT DOC 2.0 query syntax from region, topic, and optional keyword.
     */
    public String buildGdeltQuery(String region, String topic, String q) {
        return buildGdeltQuery(null, region, topic, q);
    }

    /**
     * Builds the GDELT DOC 2.0 query syntax from validated country, region, topic, and optional keyword.
     */
    public String buildGdeltQuery(String country, String region, String topic, String q) {
        List<String> parts = new ArrayList<>();

        // 1. Country / Region filter
        if (country != null && !country.isBlank()) {
            Optional<CountryRegistry.CountryDefinition> countryOpt = countryRegistry.resolve(country);
            if (countryOpt.isPresent()) {
                parts.add(countryOpt.get().buildGdeltClause());
            }
        } else if ("india".equalsIgnoreCase(region)) {
            parts.add("sourcecountry:IN");
        }

        // 2. Topic filter
        NewsTopicCategory topicCat = NewsTopicCategory.fromString(topic);
        if (topicCat != NewsTopicCategory.ALL && topicCat.getGdeltClause() != null) {
            parts.add(topicCat.getGdeltClause());
        }

        // 3. Keyword filter
        if (q != null && !q.trim().isEmpty()) {
            String sanitized = q.replaceAll("[^a-zA-Z0-9\\s_-]", "").trim();
            if (!sanitized.isEmpty()) {
                parts.add("(" + sanitized + ")");
            }
        }

        if (parts.isEmpty()) {
            // GDELT requires non-empty query; default to broad global news
            return "world";
        }

        return String.join(" ", parts);
    }

    public String buildLocationGdeltQuery(String city, String region, String country, List<String> aliases) {
        if (city == null || city.isBlank()) {
            return "world";
        }

        List<String> cityTokens = new ArrayList<>();
        if (aliases != null && !aliases.isEmpty()) {
            for (String alias : aliases) {
                String clean = alias.trim();
                if (!clean.isEmpty()) {
                    if (clean.contains(" ")) {
                        cityTokens.add("\"" + clean + "\"");
                    } else {
                        cityTokens.add(clean);
                    }
                }
            }
        } else {
            String clean = city.trim();
            if (clean.contains(" ")) {
                cityTokens.add("\"" + clean + "\"");
            } else {
                cityTokens.add(clean);
            }
        }

        return cityTokens.size() > 1
                ? "(" + String.join(" OR ", cityTokens) + ")"
                : cityTokens.get(0);
    }

    public NewsResponse fetchLocationNews(
            String city,
            String region,
            String country,
            String countryCode,
            String timespan,
            int limit,
            List<String> aliases
    ) {
        String normalizedTimespan = (timespan == null || timespan.isBlank()) ? "48h" : timespan.trim().toLowerCase(Locale.ROOT);
        int safeLimit = Math.max(1, Math.min(limit, 100));

        String gdeltQuery = buildLocationGdeltQuery(city, region, country, aliases);

        long cooldownRemaining = cooldownUntilMs.get() - System.currentTimeMillis();
        if (cooldownRemaining > 0) {
            String reason = cooldownReason.get();
            log.warn("GDELT upstream cooldown active ({}ms remaining, reason: {}). Throttling location request.", cooldownRemaining, reason);
            int retrySecs = (int) Math.max(1, Math.ceil(cooldownRemaining / 1000.0));
            return NewsResponse.empty("location", "LOCATION", city, reason != null ? reason : "RATE_LIMITED", retrySecs);
        }

        URI uri;
        try {
            uri = UriComponentsBuilder.fromHttpUrl(properties.getGdeltUrl())
                    .queryParam("query", gdeltQuery)
                    .queryParam("mode", "artlist")
                    .queryParam("format", "json")
                    .queryParam("maxrecords", safeLimit)
                    .queryParam("timespan", normalizedTimespan)
                    .queryParam("sort", "datedesc")
                    .build()
                    .encode(StandardCharsets.UTF_8)
                    .toUri();
        } catch (Exception e) {
            log.error("Failed to construct GDELT location URI: {}", e.getMessage());
            return NewsResponse.empty("location", "LOCATION", city, "HTTP_ERROR");
        }

        rateLimitLock.lock();
        String rawBody = null;
        try {
            long elapsed = System.currentTimeMillis() - lastRequestTimeMs.get();
            long waitMs = properties.getRateLimitIntervalMs() - elapsed;
            if (waitMs > 0 && waitMs <= properties.getRateLimitIntervalMs()) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return NewsResponse.empty("location", "LOCATION", city, "INTERRUPTED");
                }
            }

            try {
                rawBody = restClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(String.class);
            } finally {
                lastRequestTimeMs.set(System.currentTimeMillis());
            }
        } catch (RestClientResponseException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            String responseBody = e.getResponseBodyAsString();
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            if (e.getStatusCode().value() == 429 || (responseBody != null && (responseBody.contains("limit requests") || responseBody.contains("Too Many Requests")))) {
                cooldownReason.set("RATE_LIMITED");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("GDELT location rate limit (429) encountered (activating {}s backoff): {}", backoffSecs, e.getMessage());
                return NewsResponse.empty("location", "LOCATION", city, "RATE_LIMITED", backoffSecs);
            }
            if (e.getStatusCode().is5xxServerError()) {
                cooldownReason.set("UPSTREAM_UNAVAILABLE");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("GDELT location server error ({}) encountered (activating {}s backoff): {}", e.getStatusCode(), backoffSecs, e.getMessage());
                return NewsResponse.empty("location", "LOCATION", city, "UPSTREAM_UNAVAILABLE", backoffSecs);
            }
            log.warn("GDELT location HTTP query failed with status {}: {}", e.getStatusCode(), e.getMessage());
            return NewsResponse.empty("location", "LOCATION", city, "HTTP_ERROR", backoffSecs);
        } catch (ResourceAccessException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("GDELT location connection/timeout failure (activating {}s backoff): {}", backoffSecs, e.getMessage());
            return NewsResponse.empty("location", "LOCATION", city, "UPSTREAM_UNAVAILABLE", backoffSecs);
        } catch (Exception e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("GDELT location query failed: {}", e.getMessage());
            return NewsResponse.empty("location", "LOCATION", city, "UPSTREAM_UNAVAILABLE", backoffSecs);
        } finally {
            rateLimitLock.unlock();
        }

        NewsResponse parsed = parseNewsResponse(rawBody, "location", "LOCATION", city);
        if ("RATE_LIMITED".equalsIgnoreCase(parsed.status())) {
            cooldownReason.set("RATE_LIMITED");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
        } else if ("UPSTREAM_UNAVAILABLE".equalsIgnoreCase(parsed.status())) {
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
        }
        return parsed;
    }

    public boolean isValidArticleUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return false;
            }
            return uri.getHost() != null && !uri.getHost().isBlank();
        } catch (Exception e) {
            return false;
        }
    }

    public String normalizeArticleUrl(String url) {
        if (url == null) return "";
        String trimmed = url.trim();
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "https";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            int port = uri.getPort();
            String portPart = (port != -1 && port != 80 && port != 443) ? ":" + port : "";
            String path = uri.getRawPath() != null ? uri.getRawPath() : "";
            if (path.endsWith("/") && path.length() > 1) {
                path = path.substring(0, path.length() - 1);
            }
            String query = uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "";
            return scheme + "://" + host + portPart + path + query;
        } catch (Exception e) {
            return trimmed;
        }
    }

    public String extractDomain(String domain, String url) {
        if (domain != null && !domain.isBlank()) {
            return domain.trim().toLowerCase(Locale.ROOT);
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getHost() != null && !uri.getHost().isBlank()) {
                String host = uri.getHost().toLowerCase(Locale.ROOT);
                return host.startsWith("www.") ? host.substring(4) : host;
            }
        } catch (Exception ignored) {
        }
        return "News Source";
    }

    public Instant parsePublishedDate(String seendate) {
        if (seendate == null || seendate.isBlank()) {
            return null;
        }
        try {
            return Instant.from(GDELT_DATE_FORMAT.parse(seendate.trim()));
        } catch (Exception e) {
            return null;
        }
    }

    public long getCooldownRemainingMs() {
        return Math.max(0, cooldownUntilMs.get() - System.currentTimeMillis());
    }

    public void setCooldownUntilMs(long timestampMs) {
        cooldownUntilMs.set(timestampMs);
    }

    public void resetCooldown() {
        cooldownUntilMs.set(0);
        cooldownReason.set("RATE_LIMITED");
    }

    public String getCooldownReason() {
        return cooldownReason.get();
    }

    public void setCooldownReason(String reason) {
        this.cooldownReason.set(reason != null ? reason : "RATE_LIMITED");
    }

    @Override
    public String getProviderId() {
        return "gdelt";
    }

    @Override
    public boolean isAvailable() {
        return cooldownUntilMs.get() <= System.currentTimeMillis();
    }

    private String generateArticleId(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("news-");
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "news-" + Math.abs(url.hashCode());
        }
    }
}
