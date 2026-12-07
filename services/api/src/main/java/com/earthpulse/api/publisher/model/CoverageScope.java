package com.earthpulse.api.publisher.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum CoverageScope {
    GLOBAL("global", "Global / International"),
    NATIONAL("national", "National"),
    REGIONAL("regional", "Regional"),
    LOCAL("local", "Local");

    private final String key;
    private final String displayName;

    CoverageScope(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    @JsonCreator
    public static CoverageScope fromKey(String value) {
        if (value == null || value.isBlank()) return NATIONAL;
        for (CoverageScope cs : values()) {
            if (cs.key.equalsIgnoreCase(value.trim()) || cs.name().equalsIgnoreCase(value.trim())) {
                return cs;
            }
        }
        return NATIONAL;
    }
}
