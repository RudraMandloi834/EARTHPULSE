package com.earthpulse.api.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.Map;

/**
 * Shared bounded HTTP client helper for Stage 0 global hazard adapters.
 * Enforces explicit connect/read timeouts, bounded transient-only retries,
 * and structured per-feed fetch telemetry (duration, retries, timeouts, bytes).
 */
final class IngestionFeedClient {

    private static final Logger log = LoggerFactory.getLogger(IngestionFeedClient.class);

    record FetchResponse(
            String body,
            long fetchDurationMs,
            int retryCount,
            int timeoutCount,
            int payloadBytes
    ) {}

    private IngestionFeedClient() {}

    static RestClient buildRestClient(IngestionProperties properties, String userAgent, Map<String, String> extraHeaders) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1000, properties.getConnectTimeoutMs()));
        factory.setReadTimeout(Math.max(1000, properties.getReadTimeoutMs()));

        RestClient.Builder builder = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", userAgent);
        if (extraHeaders != null) {
            extraHeaders.forEach(builder::defaultHeader);
        }
        return builder.build();
    }

    static FetchResponse fetchWithRetry(
            String sourceId,
            String feedUrl,
            RestClient restClient,
            IngestionProperties properties
    ) {
        int maxRetries = Math.max(0, properties.getMaxRetries());
        long baseBackoffMs = Math.max(50L, properties.getRetryBackoffMs());

        long startNs = System.nanoTime();
        int retriesUsed = 0;
        int timeoutCount = 0;
        Exception lastException = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                String body = restClient.get()
                        .uri(feedUrl)
                        .retrieve()
                        .body(String.class);
                long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
                int bytes = body != null ? body.length() : 0;
                log.info("Ingestion HTTP fetch complete [source={}]: durationMs={}, bytes={}, retries={}, timeouts={}",
                        sourceId, durationMs, bytes, retriesUsed, timeoutCount);
                return new FetchResponse(body, durationMs, retriesUsed, timeoutCount, bytes);
            } catch (Exception ex) {
                lastException = ex;
                if (isTimeoutException(ex)) {
                    timeoutCount++;
                }
                boolean transientErr = isTransientHttpOrIoError(ex);
                if (!transientErr || attempt >= maxRetries) {
                    long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
                    log.warn("Ingestion HTTP fetch failed [source={}]: durationMs={}, retries={}, timeouts={}, transient={}, error={}",
                            sourceId, durationMs, retriesUsed, timeoutCount, transientErr, ex.getMessage());
                    throw new IngestionException(
                            "Failed to fetch " + sourceId + " feed: " + ex.getMessage(),
                            ex,
                            retriesUsed,
                            timeoutCount
                    );
                }

                retriesUsed++;
                long backoffMs = baseBackoffMs * (1L << Math.min(3, attempt));
                log.warn("Transient HTTP failure for [{}] (attempt {}/{}), retrying in {}ms: {}",
                        sourceId, attempt + 1, maxRetries + 1, backoffMs, ex.getMessage());
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IngestionException("Interrupted while retrying " + sourceId + " feed", ie, retriesUsed, timeoutCount);
                }
            }
        }

        throw new IngestionException("Failed to fetch " + sourceId + " feed", lastException, retriesUsed, timeoutCount);
    }

    static boolean isTransientHttpOrIoError(Throwable ex) {
        if (ex instanceof HttpClientErrorException clientEx) {
            int code = clientEx.getStatusCode().value();
            // Retry 408 Request Timeout and 429 Too Many Requests; never retry permanent 4xx (400, 401, 403, 404)
            return code == 408 || code == 429;
        }
        if (ex instanceof HttpServerErrorException serverEx) {
            int code = serverEx.getStatusCode().value();
            return code == 500 || code == 502 || code == 503 || code == 504;
        }
        return ex instanceof ResourceAccessException || isTimeoutException(ex);
    }

    static boolean isTimeoutException(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof SocketTimeoutException || cursor instanceof java.net.http.HttpTimeoutException) {
                return true;
            }
            String msg = cursor.getMessage();
            if (msg != null && msg.toLowerCase().contains("timed out")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
