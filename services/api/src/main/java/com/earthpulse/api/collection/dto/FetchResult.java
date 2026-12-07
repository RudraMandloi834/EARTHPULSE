package com.earthpulse.api.collection.dto;

import java.util.Collections;
import java.util.List;

/**
 * Result of fetching an individual publisher source.
 */
public record FetchResult(
        FetchStatus status,
        Integer httpStatus,
        String etag,
        String lastModified,
        List<RawFeedItem> items,
        long durationMs,
        String errorMessage,
        Long retryAfterSeconds
) {
    public enum FetchStatus {
        SUCCESS,
        NOT_MODIFIED,
        RATE_LIMITED,
        FORBIDDEN,
        SERVER_ERROR,
        NETWORK_ERROR,
        POLICY_RESTRICTED,
        MALFORMED_CONTENT
    }

    public static FetchResult success(
            int httpStatus,
            String etag,
            String lastModified,
            List<RawFeedItem> items,
            long durationMs
    ) {
        return new FetchResult(FetchStatus.SUCCESS, httpStatus, etag, lastModified, items, durationMs, null, null);
    }

    public static FetchResult notModified(String etag, String lastModified, long durationMs) {
        return new FetchResult(FetchStatus.NOT_MODIFIED, 304, etag, lastModified, Collections.emptyList(), durationMs, null, null);
    }

    public static FetchResult rateLimited(int httpStatus, Long retryAfterSeconds, long durationMs, String message) {
        return new FetchResult(FetchStatus.RATE_LIMITED, httpStatus, null, null, Collections.emptyList(), durationMs, message, retryAfterSeconds);
    }

    public static FetchResult failure(FetchStatus status, Integer httpStatus, long durationMs, String errorMessage) {
        return new FetchResult(status, httpStatus, null, null, Collections.emptyList(), durationMs, errorMessage, null);
    }
}
