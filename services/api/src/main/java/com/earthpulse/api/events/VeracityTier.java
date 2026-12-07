package com.earthpulse.api.events;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum VeracityTier {
    CONFIRMED("confirmed"),
    REPORTED("reported"),
    UNVERIFIED("unverified");

    private final String key;

    VeracityTier(String key) {
        this.key = key;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    @JsonCreator
    public static VeracityTier fromKey(String value) {
        if (value == null) return null;
        for (VeracityTier tier : values()) {
            if (tier.key.equalsIgnoreCase(value.trim()) || tier.name().equalsIgnoreCase(value.trim())) {
                return tier;
            }
        }
        throw new IllegalArgumentException("Unknown veracity tier: " + value);
    }
}
