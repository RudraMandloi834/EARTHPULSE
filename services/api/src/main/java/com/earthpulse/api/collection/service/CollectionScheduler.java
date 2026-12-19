package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.CollectionProperties;
import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Calculates adaptive scheduling intervals and next_fetch_at timestamps
 * based on response codes, new-article yield, feed update frequency,
 * publisher trust, crawl-delay metadata, and publisher policies.
 */
@Component
public class CollectionScheduler {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final int HTML_MINIMUM_INTERVAL_MINUTES = 30;
    private static final double HIGH_FREQ_TRUST_THRESHOLD = 0.75;

    private final CollectionProperties properties;
    private final CollectionRetryPolicy retryPolicy;

    public CollectionScheduler(CollectionProperties properties, CollectionRetryPolicy retryPolicy) {
        this.properties = properties;
        this.retryPolicy = retryPolicy;
    }

    /**
     * Backward-compatible overload when exact newly accepted article count is not provided.
     */
    public void updateSchedulingAfterFetch(PublisherSourceEntity source, FetchResult result) {
        updateSchedulingAfterFetch(source, result, -1);
    }

    /**
     * Updates source scheduling and health status based on fetch result and newly accepted article yield.
     *
     * @param acceptedNewCount Number of newly persisted unique articles (&lt; 0 when unknown)
     */
    public void updateSchedulingAfterFetch(PublisherSourceEntity source, FetchResult result, int acceptedNewCount) {
        Instant now = Instant.now();
        source.setLastAttemptAt(now);
        source.setLastHttpStatus(result.httpStatus());
        source.setLastFetchDurationMs(result.durationMs());

        switch (result.status()) {
            case SUCCESS -> {
                boolean hadPriorFailures = source.getFailureCount() > 0;
                source.setLastSuccessAt(now);
                source.setFailureCount(0);
                source.setCooldownUntil(null);
                source.setHealthStatus(HealthStatus.HEALTHY);
                source.setLastArticleCount(result.items().size());
                if (result.etag() != null) source.setCurrentEtag(result.etag());
                if (result.lastModified() != null) source.setCurrentLastModified(result.lastModified());

                int nextInterval = computeAdaptiveSuccessInterval(source, result, acceptedNewCount, hadPriorFailures);
                source.setFetchIntervalMinutes(nextInterval);
                source.setNextFetchAt(now.plus(Duration.ofMinutes(nextInterval)));
            }
            case NOT_MODIFIED -> {
                // HTTP 304: Content unchanged. Increase interval progressively to conserve requests
                source.setLastSuccessAt(now);
                source.setFailureCount(0);
                source.setCooldownUntil(null);
                source.setHealthStatus(HealthStatus.HEALTHY);
                source.setLastArticleCount(0);
                if (result.etag() != null) source.setCurrentEtag(result.etag());
                if (result.lastModified() != null) source.setCurrentLastModified(result.lastModified());

                int safeFloor = computeSafeMinimumFloor(source);
                int currentInterval = Math.max(Math.max(safeFloor, getBaselineInterval(source)), source.getFetchIntervalMinutes());
                int expandedInterval = (int) Math.min(
                        properties.getSlowRssIntervalMinutes(),
                        Math.max(safeFloor, (long) (currentInterval * properties.getNotModifiedBackoffMultiplier()))
                );
                source.setFetchIntervalMinutes(expandedInterval);
                source.setNextFetchAt(now.plus(Duration.ofMinutes(expandedInterval)));
            }
            case RATE_LIMITED -> {
                source.setFailureCount(source.getFailureCount() + 1);
                source.setHealthStatus(HealthStatus.COOLDOWN);
                CollectionRetryPolicy.BackoffCalculation backoff = retryPolicy.calculateBackoff(
                        result.httpStatus(), source.getFailureCount(),
                        result.retryAfterSeconds() != null ? String.valueOf(result.retryAfterSeconds()) : null
                );
                source.setCooldownUntil(backoff.backoffUntil());
                source.setNextFetchAt(backoff.backoffUntil());
            }
            case FORBIDDEN, POLICY_RESTRICTED -> {
                source.setFailureCount(source.getFailureCount() + 1);
                source.setHealthStatus(HealthStatus.POLICY_RESTRICTED);
                source.setEligibilityStatus(PolicyEligibility.RESTRICTED);
                CollectionRetryPolicy.BackoffCalculation backoff = retryPolicy.calculateBackoff(result.httpStatus(), source.getFailureCount(), null);
                source.setCooldownUntil(backoff.backoffUntil());
                source.setNextFetchAt(backoff.backoffUntil());
            }
            case SERVER_ERROR, NETWORK_ERROR, MALFORMED_CONTENT -> {
                source.setFailureCount(source.getFailureCount() + 1);
                source.setHealthStatus(source.getFailureCount() >= 3 ? HealthStatus.UNAVAILABLE : HealthStatus.DEGRADED);
                CollectionRetryPolicy.BackoffCalculation backoff = retryPolicy.calculateBackoff(
                        result.httpStatus(),
                        source.getFailureCount(),
                        result.retryAfterSeconds() != null ? String.valueOf(result.retryAfterSeconds()) : null
                );
                source.setCooldownUntil(backoff.backoffUntil());
                source.setNextFetchAt(backoff.backoffUntil());
            }
        }
    }

    private int computeAdaptiveSuccessInterval(
            PublisherSourceEntity source,
            FetchResult result,
            int acceptedNewCount,
            boolean hadPriorFailures
    ) {
        int safeFloor = computeSafeMinimumFloor(source);
        int baseline = getBaselineInterval(source);

        // Legacy callers without new-article count preserve baseline interval
        if (acceptedNewCount < 0) {
            return Math.max(safeFloor, baseline);
        }

        Map<String, Object> metadata = parseMetadata(source.getMetadata());

        if (acceptedNewCount > 0) {
            metadata.put("consecutiveZeroNew", 0);
            writeMetadata(source, metadata);

            if (hadPriorFailures || source.getSourceType() == AccessMethod.PERMITTED_HTML) {
                return Math.max(safeFloor, properties.getDefaultRssIntervalMinutes());
            }

            double trustScore = readTrustScoreSafely(source);
            boolean promoteFrequent = acceptedNewCount >= 3
                    || (isHighFrequencyCategory(source) && trustScore >= HIGH_FREQ_TRUST_THRESHOLD);

            int chosen = promoteFrequent
                    ? properties.getFrequentRssIntervalMinutes()
                    : properties.getDefaultRssIntervalMinutes();
            return Math.max(safeFloor, chosen);
        }

        // acceptedNewCount == 0 (HTTP 200 returned, zero newly discovered unique items)
        int zeroStreak = readInt(metadata, "consecutiveZeroNew", 0) + 1;
        metadata.put("consecutiveZeroNew", zeroStreak);
        writeMetadata(source, metadata);

        boolean emptyChannel = result.items() == null || result.items().isEmpty();
        if (zeroStreak == 1 && !emptyChannel) {
            return Math.max(safeFloor, Math.max(baseline, properties.getDefaultRssIntervalMinutes()));
        }

        int currentBase = Math.max(
                Math.max(safeFloor, baseline),
                Math.max(properties.getDefaultRssIntervalMinutes(), source.getFetchIntervalMinutes())
        );
        int expanded = (int) Math.min(
                properties.getSlowRssIntervalMinutes(),
                Math.max(safeFloor, (long) (currentBase * properties.getNotModifiedBackoffMultiplier()))
        );
        return expanded;
    }

    private int computeSafeMinimumFloor(PublisherSourceEntity source) {
        int floor = (source.getSourceType() == AccessMethod.PERMITTED_HTML)
                ? Math.max(HTML_MINIMUM_INTERVAL_MINUTES, properties.getDefaultRssIntervalMinutes())
                : properties.getFrequentRssIntervalMinutes();

        Map<String, Object> metadata = parseMetadata(source.getMetadata());
        int crawlDelaySeconds = Math.max(
                readInt(metadata, "crawlDelaySeconds", 0),
                readInt(metadata, "crawl_delay_seconds", 0)
        );
        if (crawlDelaySeconds > 0) {
            int delayFloorMinutes = (int) Math.ceil(crawlDelaySeconds / 60.0);
            floor = Math.max(floor, delayFloorMinutes);
        }
        return floor;
    }

    private int getBaselineInterval(PublisherSourceEntity source) {
        if (isHighFrequencyCategory(source)) {
            return properties.getFrequentRssIntervalMinutes();
        }
        return properties.getDefaultRssIntervalMinutes();
    }

    private boolean isHighFrequencyCategory(PublisherSourceEntity source) {
        String category = source.getCategory() != null ? source.getCategory().toLowerCase(Locale.ROOT) : "";
        return category.contains("breaking")
                || category.contains("wire")
                || category.contains("top")
                || category.contains("national")
                || category.contains("international")
                || category.contains("world")
                || category.contains("sport");
    }

    private double readTrustScoreSafely(PublisherSourceEntity source) {
        try {
            PublisherEntity pub = source.getPublisher();
            if (pub != null && pub.getTrustScore() != null) {
                return pub.getTrustScore();
            }
        } catch (Exception ignored) {
            // Detached proxy: keep conservative high-trust default so explicitly wired sources still schedule
        }
        return 0.85;
    }

    private Map<String, Object> parseMetadata(String raw) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = MAPPER.readValue(raw, MAP_TYPE);
            return parsed != null ? new LinkedHashMap<>(parsed) : new LinkedHashMap<>();
        } catch (Exception ignored) {
            return new LinkedHashMap<>();
        }
    }

    private void writeMetadata(PublisherSourceEntity source, Map<String, Object> metadata) {
        try {
            source.setMetadata(MAPPER.writeValueAsString(metadata));
        } catch (Exception ignored) {}
    }

    private int readInt(Map<String, Object> map, String key, int defaultVal) {
        Object val = map.get(key);
        if (val instanceof Number n) {
            return n.intValue();
        }
        if (val instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {}
        }
        return defaultVal;
    }
}
