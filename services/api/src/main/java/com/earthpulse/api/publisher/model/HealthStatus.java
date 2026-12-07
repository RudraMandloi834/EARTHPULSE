package com.earthpulse.api.publisher.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Operational health and availability of a news publisher or ingestion source.
 */
public enum HealthStatus {
    HEALTHY("healthy", "Operational and accessible within latency thresholds"),
    DEGRADED("degraded", "Operational with elevated latency or transient errors"),
    UNAVAILABLE("unavailable", "Unreachable or failing health checks"),
    POLICY_RESTRICTED("policy_restricted", "Excluded due to robots.txt or terms restriction"),
    COOLDOWN("cooldown", "Temporarily paused due to repeated errors or rate limiting"),
    UNKNOWN("unknown", "Awaiting initial health evaluation");

    private final String key;
    private final String description;

    HealthStatus(String key, String description) {
        this.key = key;
        this.description = description;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    public String getDescription() {
        return description;
    }

    @JsonCreator
    public static HealthStatus fromKey(String value) {
        if (value == null || value.isBlank()) return UNKNOWN;
        for (HealthStatus hs : values()) {
            if (hs.key.equalsIgnoreCase(value.trim()) || hs.name().equalsIgnoreCase(value.trim())) {
                return hs;
            }
        }
        return UNKNOWN;
    }
}
