package com.earthpulse.api.news.client;

import com.earthpulse.api.news.TheNewsApiProperties;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsTopicCategory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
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
 * Secondary news provider client interfacing with TheNewsAPI (https://thenewsapi.com).
 * Provides resilient multi-provider failover when primary upstream (GDELT) encounters
 * rate limits (429), timeouts, or service degradation.
 *
 * Implements strict credential protection, request throttling (350ms interval),
 * and graceful inactive degradation when unconfigured.
 */
@Component("theNewsApiClient")
public class TheNewsApiClient implements NewsProviderClient {

    private static final Logger log = LoggerFactory.getLogger(TheNewsApiClient.class);

    public static final String PROVIDER_ID = "thenewsapi";
    public static final String DEFAULT_ATTRIBUTION = "TheNewsAPI (Global News Aggregation Service)";
    public static final String DEFAULT_ATTRIBUTION_URL = "https://thenewsapi.com";

    private static final DateTimeFormatter SEENDATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final TheNewsApiProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final CountryRegistry countryRegistry;

    // Rate limiter lock to enforce burst intervals
    private final ReentrantLock rateLimitLock = new ReentrantLock();
    private final AtomicLong lastRequestTimeMs = new AtomicLong(0);
    private final AtomicLong cooldownUntilMs = new AtomicLong(0);
    private final AtomicReference<String> cooldownReason = new AtomicReference<>("RATE_LIMITED");

    @Autowired
    public TheNewsApiClient(
            TheNewsApiProperties properties,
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

    public TheNewsApiClient(
            TheNewsApiProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper,
            CountryRegistry countryRegistry
    ) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
    }

    @Override
    public String getProviderId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isAvailable() {
        return properties.isConfigured() && cooldownUntilMs.get() <= System.currentTimeMillis();
    }

    @Override
    public NewsResponse fetchNews(String region, String topic, String q, String timespan, int limit) {
        return fetchNews(null, region, topic, q, timespan, limit);
    }

    @Override
    public NewsResponse fetchNews(String country, String region, String topic, String q, String timespan, int limit) {
        String normalizedRegion = (region == null || region.isBlank()) ? "global" : region.trim().toLowerCase(Locale.ROOT);
        String normalizedTopic = (topic == null || topic.isBlank()) ? "ALL" : topic.trim().toUpperCase(Locale.ROOT);
        String normalizedTimespan = normalizeTimespan(timespan);
        int safeLimit = Math.max(1, Math.min(limit, 50));

        if (!properties.isConfigured()) {
            log.debug("TheNewsAPI is not configured or disabled. Skipping fetch.");
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "CONFIG_MISSING", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        long cooldownRemaining = cooldownUntilMs.get() - System.currentTimeMillis();
        if (cooldownRemaining > 0) {
            String reason = cooldownReason.get();
            int retrySecs = (int) Math.max(1, Math.ceil(cooldownRemaining / 1000.0));
            log.warn("TheNewsAPI upstream cooldown active ({}ms remaining, reason: {}). Throttling request.", cooldownRemaining, reason);
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, reason != null ? reason : "RATE_LIMITED", "ranked", retrySecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        // Resolve locale from country or region
        String locale = resolveLocale(country, normalizedRegion);

        // Resolve categories and search keyword
        NewsTopicCategory topicCat = NewsTopicCategory.fromString(normalizedTopic);
        String categoriesParam = mapCategory(topicCat);
        String searchParam = buildSearchParam(topicCat, q);

        Instant publishedAfter = calculatePublishedAfter(normalizedTimespan);
        String publishedAfterStr = DateTimeFormatter.ISO_INSTANT.format(publishedAfter);

        URI uri;
        try {
            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(properties.getBaseUrl())
                    .queryParam("api_token", properties.getApiKey())
                    .queryParam("language", "en")
                    .queryParam("limit", safeLimit)
                    .queryParam("published_after", publishedAfterStr);

            if (locale != null && !locale.isBlank()) {
                builder.queryParam("locale", locale);
            }
            if (categoriesParam != null && !categoriesParam.isBlank()) {
                builder.queryParam("categories", categoriesParam);
            }
            if (searchParam != null && !searchParam.isBlank()) {
                builder.queryParam("search", searchParam);
            }

            uri = builder.build().encode(StandardCharsets.UTF_8).toUri();
        } catch (Exception e) {
            log.error("Failed to construct TheNewsAPI URI: {}", e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "HTTP_ERROR", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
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
                    return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "INTERRUPTED", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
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
            int statusCode = e.getStatusCode().value();
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));

            if (statusCode == 401 || statusCode == 403) {
                cooldownReason.set("UNAUTHORIZED");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("TheNewsAPI authentication failure (HTTP {}): {}", statusCode, e.getMessage());
                return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UNAUTHORIZED", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            } else if (statusCode == 429) {
                cooldownReason.set("RATE_LIMITED");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("TheNewsAPI rate limit (429) encountered: {}", e.getMessage());
                return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "RATE_LIMITED", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            } else if (e.getStatusCode().is5xxServerError()) {
                cooldownReason.set("UPSTREAM_UNAVAILABLE");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                log.warn("TheNewsAPI server error ({}): {}", statusCode, e.getMessage());
                return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }
            log.warn("TheNewsAPI HTTP request failed with status {}: {}", statusCode, e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "HTTP_ERROR", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } catch (ResourceAccessException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("TheNewsAPI connection/timeout failure: {}", e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } catch (Exception e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            log.warn("TheNewsAPI query failed: {}", e.getMessage());
            return NewsResponse.empty(country, normalizedRegion, normalizedTopic, q, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } finally {
            rateLimitLock.unlock();
        }

        return parseTheNewsApiResponse(rawBody, country, normalizedRegion, normalizedTopic, q);
    }

    @Override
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
        int safeLimit = Math.max(1, Math.min(limit, 50));

        if (!properties.isConfigured()) {
            log.debug("TheNewsAPI is not configured or disabled. Skipping location fetch.");
            return NewsResponse.empty(country, region, "LOCATION", city, "CONFIG_MISSING", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        long cooldownRemaining = cooldownUntilMs.get() - System.currentTimeMillis();
        if (cooldownRemaining > 0) {
            String reason = cooldownReason.get();
            int retrySecs = (int) Math.max(1, Math.ceil(cooldownRemaining / 1000.0));
            log.warn("TheNewsAPI cooldown active for location query: {}", reason);
            return NewsResponse.empty(country, region, "LOCATION", city, reason != null ? reason : "RATE_LIMITED", "ranked", retrySecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        String locale = null;
        if (countryCode != null && countryCode.length() == 2) {
            locale = countryCode.toLowerCase(Locale.ROOT);
        } else if (country != null && !country.isBlank()) {
            locale = countryRegistry.resolve(country).map(c -> c.code().toLowerCase(Locale.ROOT)).orElse(null);
        }

        // Build location search query (city + primary alias)
        String searchParam = (aliases != null && !aliases.isEmpty()) ? aliases.get(0) : city;

        Instant publishedAfter = calculatePublishedAfter(normalizedTimespan);
        String publishedAfterStr = DateTimeFormatter.ISO_INSTANT.format(publishedAfter);

        URI uri;
        try {
            UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(properties.getBaseUrl())
                    .queryParam("api_token", properties.getApiKey())
                    .queryParam("language", "en")
                    .queryParam("limit", safeLimit)
                    .queryParam("search", searchParam)
                    .queryParam("published_after", publishedAfterStr);

            if (locale != null && !locale.isBlank()) {
                builder.queryParam("locale", locale);
            }

            uri = builder.build().encode(StandardCharsets.UTF_8).toUri();
        } catch (Exception e) {
            log.error("Failed to construct TheNewsAPI location URI: {}", e.getMessage());
            return NewsResponse.empty(country, region, "LOCATION", city, "HTTP_ERROR", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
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
                    return NewsResponse.empty(country, region, "LOCATION", city, "INTERRUPTED", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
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
            int statusCode = e.getStatusCode().value();
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            if (statusCode == 429) {
                cooldownReason.set("RATE_LIMITED");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                return NewsResponse.empty(country, region, "LOCATION", city, "RATE_LIMITED", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }
            if (e.getStatusCode().is5xxServerError()) {
                cooldownReason.set("UPSTREAM_UNAVAILABLE");
                cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                return NewsResponse.empty(country, region, "LOCATION", city, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }
            return NewsResponse.empty(country, region, "LOCATION", city, "HTTP_ERROR", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } catch (ResourceAccessException e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            cooldownReason.set("UPSTREAM_UNAVAILABLE");
            cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
            int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
            return NewsResponse.empty(country, region, "LOCATION", city, "UPSTREAM_UNAVAILABLE", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } catch (Exception e) {
            lastRequestTimeMs.set(System.currentTimeMillis());
            return NewsResponse.empty(country, region, "LOCATION", city, "UPSTREAM_UNAVAILABLE", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        } finally {
            rateLimitLock.unlock();
        }

        return parseTheNewsApiResponse(rawBody, country, region, "LOCATION", city);
    }

    /**
     * Parses TheNewsAPI JSON response payload defensively.
     */
    public NewsResponse parseTheNewsApiResponse(String rawBody, String country, String region, String topic, String q) {
        if (rawBody == null || rawBody.isBlank()) {
            return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        String trimmed = rawBody.trim();
        if (!trimmed.startsWith("{")) {
            log.warn("TheNewsAPI returned non-JSON payload: {}", trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed);
            return NewsResponse.empty(country, region, topic, q, "INVALID_PAYLOAD", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }

        try {
            JsonNode root = objectMapper.readTree(trimmed);

            // Check for API-level error block
            if (root.has("error")) {
                JsonNode errNode = root.path("error");
                String errMsg = errNode.path("message").asText("Unknown error");
                int errCode = errNode.path("code").asInt(0);
                log.warn("TheNewsAPI returned error (code: {}): {}", errCode, errMsg);
                if (errCode == 429 || errMsg.toLowerCase(Locale.ROOT).contains("limit")) {
                    cooldownReason.set("RATE_LIMITED");
                    cooldownUntilMs.set(System.currentTimeMillis() + properties.getCooldownBackoffMs());
                    int backoffSecs = (int) Math.max(1, Math.ceil(properties.getCooldownBackoffMs() / 1000.0));
                    return NewsResponse.empty(country, region, topic, q, "RATE_LIMITED", "ranked", backoffSecs, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
                }
                return NewsResponse.empty(country, region, topic, q, "UPSTREAM_ERROR", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }

            JsonNode dataNode = root.path("data");
            if (!dataNode.isArray() || dataNode.isEmpty()) {
                return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }

            List<NewsArticleDto> articles = new ArrayList<>();
            Set<String> seenNormalizedUrls = new HashSet<>();

            for (JsonNode item : dataNode) {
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

                String domain = extractDomain(item.path("source").asText(null), rawUrl);
                String socialImage = item.path("image_url").asText(null);
                if (socialImage != null && !isValidArticleUrl(socialImage)) {
                    socialImage = null;
                }

                String language = item.path("language").asText("en");
                String sourceCountry = item.path("locale").asText("").toUpperCase(Locale.ROOT);

                Instant publishedAt = parsePublishedDate(item.path("published_at").asText(null));
                String seendate = publishedAt != null ? SEENDATE_FORMAT.format(publishedAt) : null;
                String id = item.hasNonNull("uuid") && !item.path("uuid").asText().isBlank()
                        ? "thenewsapi-" + item.path("uuid").asText().trim()
                        : generateArticleId(rawUrl);

                // Map returned category if available
                String articleTopic = topic;
                if (item.has("categories") && item.path("categories").isArray() && !item.path("categories").isEmpty()) {
                    articleTopic = item.path("categories").get(0).asText(topic);
                }

                articles.add(new NewsArticleDto(
                        id,
                        rawTitle,
                        normalizedUrl,
                        null,
                        domain,
                        seendate,
                        publishedAt,
                        socialImage,
                        language,
                        sourceCountry,
                        articleTopic,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        PROVIDER_ID
                ));
            }

            if (articles.isEmpty()) {
                return NewsResponse.empty(country, region, topic, q, "EMPTY", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
            }

            return new NewsResponse(
                    "OK",
                    region,
                    topic,
                    q,
                    articles.size(),
                    articles,
                    DEFAULT_ATTRIBUTION,
                    DEFAULT_ATTRIBUTION_URL,
                    Instant.now(),
                    false,
                    country,
                    "ranked",
                    null,
                    PROVIDER_ID
            );
        } catch (Exception e) {
            log.error("Failed to parse TheNewsAPI response JSON: {}", e.getMessage());
            return NewsResponse.empty(country, region, topic, q, "PARSE_ERROR", "ranked", null, PROVIDER_ID, DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
        }
    }

    private String resolveLocale(String country, String region) {
        if (country != null && !country.isBlank()) {
            return countryRegistry.resolve(country)
                    .map(c -> c.code().toLowerCase(Locale.ROOT))
                    .orElse(null);
        }
        if ("india".equalsIgnoreCase(region)) {
            return "in";
        }
        return null;
    }

    private String mapCategory(NewsTopicCategory category) {
        if (category == null || category == NewsTopicCategory.ALL) {
            return null;
        }
        return switch (category) {
            case POLITICS, GEOPOLITICS -> "politics";
            case FINANCE, ECONOMY -> "business";
            case TECH -> "tech";
            case SCIENCE -> "science";
            case HEALTH -> "health";
            case ENVIRONMENT -> "science";
            case DISASTER -> "general";
            default -> null;
        };
    }

    private String buildSearchParam(NewsTopicCategory category, String q) {
        if (q != null && !q.trim().isEmpty()) {
            return q.replaceAll("[^a-zA-Z0-9\\s_-]", "").trim();
        }
        if (category == NewsTopicCategory.DISASTER) {
            return "earthquake OR disaster OR flood OR cyclone";
        }
        if (category == NewsTopicCategory.ENVIRONMENT) {
            return "climate OR environment OR emissions";
        }
        return null;
    }

    private String normalizeTimespan(String timespan) {
        if (timespan != null) {
            String ts = timespan.trim().toLowerCase(Locale.ROOT);
            if ("24h".equals(ts) || "48h".equals(ts) || "7d".equals(ts)) {
                return ts;
            }
        }
        return "24h";
    }

    private Instant calculatePublishedAfter(String timespan) {
        Instant now = Instant.now();
        if ("7d".equalsIgnoreCase(timespan)) {
            return now.minus(Duration.ofDays(7));
        } else if ("48h".equalsIgnoreCase(timespan)) {
            return now.minus(Duration.ofHours(48));
        }
        return now.minus(Duration.ofHours(24));
    }

    private boolean isValidArticleUrl(String url) {
        if (url == null || url.isBlank()) return false;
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

    private String normalizeArticleUrl(String url) {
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

    private String extractDomain(String rawSource, String url) {
        if (rawSource != null && !rawSource.isBlank()) {
            return rawSource.trim().toLowerCase(Locale.ROOT);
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

    private Instant parsePublishedDate(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(dateStr.trim());
        } catch (Exception e) {
            try {
                return DateTimeFormatter.ISO_DATE_TIME.parse(dateStr.trim(), Instant::from);
            } catch (Exception ex) {
                return null;
            }
        }
    }

    private String generateArticleId(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("thenewsapi-");
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "thenewsapi-" + Math.abs(url.hashCode());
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
}
