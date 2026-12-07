package com.earthpulse.api.common;

import java.time.Instant;
import java.util.Map;

/**
 * Standard structured API error response envelope.
 */
public record ErrorResponse(
        String error,
        String message,
        int status,
        Instant timestamp,
        String path,
        Map<String, String> validationErrors
) {
    public ErrorResponse(String error, String message, int status, String path) {
        this(error, message, status, Instant.now(), path, null);
    }

    public ErrorResponse(String error, String message, int status, String path, Map<String, String> validationErrors) {
        this(error, message, status, Instant.now(), path, validationErrors);
    }
}
