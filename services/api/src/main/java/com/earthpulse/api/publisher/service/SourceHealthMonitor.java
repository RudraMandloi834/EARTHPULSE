package com.earthpulse.api.publisher.service;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherHealthCheckEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.repository.PublisherHealthCheckRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Foundation for source health monitoring and automated domain-level isolation.
 * Tracks HTTP response latency, status codes, failure streaks, exponential backoff,
 * and Retry-After cooldowns, ensuring one failing source never blocks checks on other publishers.
 */
@Component
public class SourceHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(SourceHealthMonitor.class);

    private final PublisherRegistryProperties properties;
    private final SafeUrlValidator safeUrlValidator;
    private final FeedAutodiscoveryService feedVerifier;
    private final PublisherHealthCheckRepository healthCheckRepository;
    private final HttpClient httpClient;

    // Per-domain throttling locks and timestamps to avoid flooding any single publisher
    private final Map<String, ReentrantLock> domainLocks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastDomainRequestTimeMs = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public record SourceCheckResult(
            boolean success,
            HealthStatus healthStatus,
            Integer httpStatus,
            Long responseTimeMs,
            String errorMessage,
            int articlesDiscoveredCount,
            Instant latestArticleTimestamp,
            Instant cooldownUntil
    ) {}

    public SourceHealthMonitor(
            PublisherRegistryProperties properties,
            SafeUrlValidator safeUrlValidator,
            FeedAutodiscoveryService feedVerifier,
            PublisherHealthCheckRepository healthCheckRepository
    ) {
        this.properties = properties;
        this.safeUrlValidator = safeUrlValidator;
        this.feedVerifier = feedVerifier;
        this.healthCheckRepository = healthCheckRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Executes a controlled health check on an ingestion source.
     */
    public SourceCheckResult checkSourceHealth(PublisherEntity publisher, PublisherSourceEntity source) {
        String domain = publisher.getCanonicalDomain();
        String sourceUrl = source.getSourceUrl();

        // 1. Check if source is currently in cooldown
        if (source.isInCooldown()) {
            return new SourceCheckResult(
                    false,
                    HealthStatus.COOLDOWN,
                    null,
                    0L,
                    "Source is currently paused in cooldown until " + source.getCooldownUntil(),
                    0,
                    null,
                    source.getCooldownUntil()
            );
        }

        // 2. Per-domain throttling lock
        ReentrantLock domainLock = domainLocks.computeIfAbsent(domain, k -> new ReentrantLock());
        domainLock.lock();
        try {
            long lastTime = lastDomainRequestTimeMs.getOrDefault(domain, 0L);
            long elapsed = System.currentTimeMillis() - lastTime;
            long requiredInterval = properties.getThrottlePerDomainMs();
            if (elapsed < requiredInterval) {
                try {
                    Thread.sleep(requiredInterval - elapsed);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            lastDomainRequestTimeMs.put(domain, System.currentTimeMillis());
        } finally {
            domainLock.unlock();
        }

        // 3. SSRF URL check
        SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(sourceUrl);
        if (!safeUrl.valid()) {
            return recordHealthFailure(publisher, source, null, 0L, "URL validation failed: " + safeUrl.failureReason());
        }

        // 4. Execute HTTP check
        long startMs = System.currentTimeMillis();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(safeUrl.normalizedUrl()))
                    .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                    .header("User-Agent", properties.getUserAgent())
                    .GET()
                    .build();

            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            long latencyMs = System.currentTimeMillis() - startMs;
            int status = response.statusCode();

            // Handle HTTP 429 Too Many Requests (Respect Retry-After)
            if (status == 429) {
                long retryAfterSeconds = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null));
                Instant cooldownExpiry = Instant.now().plusSeconds(retryAfterSeconds);
                return recordCooldown(publisher, source, status, latencyMs, "HTTP 429 Too Many Requests; cooling down", cooldownExpiry);
            }

            if (status >= 200 && status < 300) {
                // Verify XML Feed structure if it's RSS / Atom
                FeedAutodiscoveryService.FeedVerificationResult feedResult = feedVerifier.verifyFeed(safeUrl.normalizedUrl());
                if (feedResult.valid()) {
                    return recordHealthSuccess(publisher, source, status, latencyMs, feedResult.itemCount(), feedResult.latestArticleTimestamp());
                } else {
                    return recordHealthFailure(publisher, source, status, latencyMs, "Feed payload invalid: " + feedResult.errorMessage());
                }
            } else if (status >= 500) {
                return recordHealthFailure(publisher, source, status, latencyMs, "Upstream server returned HTTP " + status);
            } else if (status == 403 || status == 401) {
                return recordHealthFailure(publisher, source, status, latencyMs, "Access denied by publisher (HTTP " + status + ")");
            } else {
                return recordHealthFailure(publisher, source, status, latencyMs, "Unexpected HTTP status: " + status);
            }
        } catch (Exception e) {
            long latencyMs = System.currentTimeMillis() - startMs;
            return recordHealthFailure(publisher, source, null, latencyMs, "Connection timeout or network failure: " + e.getMessage());
        }
    }

    private SourceCheckResult recordHealthSuccess(
            PublisherEntity publisher,
            PublisherSourceEntity source,
            int httpStatus,
            long latencyMs,
            int articleCount,
            Instant latestArticle
    ) {
        Instant now = Instant.now();
        HealthStatus status = (latencyMs > 3000) ? HealthStatus.DEGRADED : HealthStatus.HEALTHY;

        source.setHealthStatus(status);
        source.setLastCheckedAt(now);
        source.setLastSuccessAt(now);
        source.setFailureCount(0);
        source.setCooldownUntil(null);
        if (latestArticle != null) {
            source.setLastArticleAt(latestArticle);
        }

        publisher.setHealthStatus(status);
        publisher.setLastHealthCheckAt(now);

        PublisherHealthCheckEntity check = new PublisherHealthCheckEntity(
                publisher.getId(),
                source.getId(),
                httpStatus,
                latencyMs,
                true,
                status,
                null,
                articleCount,
                latestArticle
        );
        healthCheckRepository.save(check);

        return new SourceCheckResult(true, status, httpStatus, latencyMs, null, articleCount, latestArticle, null);
    }

    private SourceCheckResult recordHealthFailure(
            PublisherEntity publisher,
            PublisherSourceEntity source,
            Integer httpStatus,
            long latencyMs,
            String errorMessage
    ) {
        Instant now = Instant.now();
        int failures = source.getFailureCount() + 1;
        source.setFailureCount(failures);
        source.setLastCheckedAt(now);

        HealthStatus status;
        Instant cooldownExpiry = null;

        if (failures >= properties.getMaxConsecutiveFailures()) {
            status = HealthStatus.COOLDOWN;
            // Exponential backoff with jitter: 2^(failures - 1) * defaultCooldown + jitter
            long baseCooldown = properties.getDefaultCooldownMs();
            long multiplier = Math.min(16, (long) Math.pow(2, failures - properties.getMaxConsecutiveFailures()));
            long jitterMs = random.nextInt(5000);
            cooldownExpiry = now.plusMillis((baseCooldown * multiplier) + jitterMs);
            source.setCooldownUntil(cooldownExpiry);
            log.warn("Source {} placed in COOLDOWN until {} after {} consecutive failures: {}",
                    source.getSourceUrl(), cooldownExpiry, failures, errorMessage);
        } else {
            status = (failures == 1) ? HealthStatus.DEGRADED : HealthStatus.UNAVAILABLE;
        }

        source.setHealthStatus(status);
        publisher.setHealthStatus(status);
        publisher.setLastHealthCheckAt(now);

        PublisherHealthCheckEntity check = new PublisherHealthCheckEntity(
                publisher.getId(),
                source.getId(),
                httpStatus,
                latencyMs,
                false,
                status,
                errorMessage,
                0,
                null
        );
        healthCheckRepository.save(check);

        return new SourceCheckResult(false, status, httpStatus, latencyMs, errorMessage, 0, null, cooldownExpiry);
    }

    private SourceCheckResult recordCooldown(
            PublisherEntity publisher,
            PublisherSourceEntity source,
            int httpStatus,
            long latencyMs,
            String message,
            Instant cooldownExpiry
    ) {
        Instant now = Instant.now();
        source.setHealthStatus(HealthStatus.COOLDOWN);
        source.setLastCheckedAt(now);
        source.setCooldownUntil(cooldownExpiry);
        source.setFailureCount(source.getFailureCount() + 1);

        publisher.setHealthStatus(HealthStatus.COOLDOWN);
        publisher.setLastHealthCheckAt(now);

        PublisherHealthCheckEntity check = new PublisherHealthCheckEntity(
                publisher.getId(),
                source.getId(),
                httpStatus,
                latencyMs,
                false,
                HealthStatus.COOLDOWN,
                message,
                0,
                null
        );
        healthCheckRepository.save(check);

        return new SourceCheckResult(false, HealthStatus.COOLDOWN, httpStatus, latencyMs, message, 0, null, cooldownExpiry);
    }

    private long parseRetryAfter(String headerValue) {
        if (headerValue != null && !headerValue.isBlank()) {
            try {
                return Math.max(15, Long.parseLong(headerValue.trim()));
            } catch (NumberFormatException ignored) {}
        }
        return 60; // default 60s
    }
}
