package com.earthpulse.api.publisher.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Evaluates the public policy and legal eligibility for automated ingestion.
 */
public enum PolicyEligibility {
    ALLOWED("allowed", "Permitted for automated collection"),
    RESTRICTED("restricted", "Explicitly prohibited by robots.txt or terms"),
    UNCERTAIN("uncertain", "Insufficient evidence to establish permission"),
    TEMPORARILY_UNAVAILABLE("temporarily_unavailable", "Technical timeout, 5xx server error, or network outage"),
    DISABLED("disabled", "Administratively deactivated");

    private final String key;
    private final String description;

    PolicyEligibility(String key, String description) {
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

    public boolean isIngestionPermitted() {
        return this == ALLOWED;
    }

    @JsonCreator
    public static PolicyEligibility fromKey(String value) {
        if (value == null || value.isBlank()) return UNCERTAIN;
        for (PolicyEligibility pe : values()) {
            if (pe.key.equalsIgnoreCase(value.trim()) || pe.name().equalsIgnoreCase(value.trim())) {
                return pe;
            }
        }
        return UNCERTAIN;
    }
}
