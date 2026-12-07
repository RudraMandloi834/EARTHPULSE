package com.earthpulse.api.health;

import java.time.Instant;

/**
 * Structured response payload for health inquiries.
 *
 * @param status Overall service health status (e.g. "UP")
 * @param timestamp Current UTC timestamp
 * @param service Application service name
 * @param version Current application version
 * @param environment Current operating profile/environment
 */
public record HealthResponse(
        String status,
        Instant timestamp,
        String service,
        String version,
        String environment
) {
}
