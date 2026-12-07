package com.earthpulse.api.publisher.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum PublisherType {
    INTERNATIONAL_WIRE("international_wire", "International News Agency"),
    NATIONAL_NEWSPAPER("national_newspaper", "National Newspaper"),
    REGIONAL_PRESS("regional_press", "Regional Publication"),
    LOCAL_NEWS("local_news", "Local News Publisher"),
    BROADCASTER("broadcaster", "Television / Radio Broadcaster"),
    DIGITAL_NATIVE("digital_native", "Digital-Native Publication"),
    FINANCIAL("financial", "Financial Publication"),
    SCIENCE_TECH("science_tech", "Science & Technology Publication"),
    SPORTS("sports", "Sports Publication"),
    PUBLIC_INFORMATION("public_information", "Government / Public Source");

    private final String key;
    private final String displayName;

    PublisherType(String key, String displayName) {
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
    public static PublisherType fromKey(String value) {
        if (value == null || value.isBlank()) return DIGITAL_NATIVE;
        for (PublisherType pt : values()) {
            if (pt.key.equalsIgnoreCase(value.trim()) || pt.name().equalsIgnoreCase(value.trim())) {
                return pt;
            }
        }
        return DIGITAL_NATIVE;
    }
}
