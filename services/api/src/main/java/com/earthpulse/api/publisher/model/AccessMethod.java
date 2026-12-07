package com.earthpulse.api.publisher.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum AccessMethod {
    RSS("rss", "RSS Feed"),
    ATOM("atom", "Atom Feed"),
    OFFICIAL_API("official_api", "Official API"),
    PERMITTED_HTML("permitted_html", "Permitted Web Crawl");

    private final String key;
    private final String displayName;

    AccessMethod(String key, String displayName) {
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
    public static AccessMethod fromKey(String value) {
        if (value == null || value.isBlank()) return RSS;
        for (AccessMethod am : values()) {
            if (am.key.equalsIgnoreCase(value.trim()) || am.name().equalsIgnoreCase(value.trim())) {
                return am;
            }
        }
        return RSS;
    }
}
