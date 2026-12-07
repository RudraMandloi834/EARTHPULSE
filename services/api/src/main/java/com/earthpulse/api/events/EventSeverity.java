package com.earthpulse.api.events;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum EventSeverity {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    CRITICAL("critical");

    private final String key;

    EventSeverity(String key) {
        this.key = key;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    @JsonCreator
    public static EventSeverity fromKey(String value) {
        if (value == null) return null;
        for (EventSeverity sev : values()) {
            if (sev.key.equalsIgnoreCase(value.trim()) || sev.name().equalsIgnoreCase(value.trim())) {
                return sev;
            }
        }
        throw new IllegalArgumentException("Unknown event severity: " + value);
    }

    public static java.util.Optional<EventSeverity> findByKey(String value) {
        if (value == null || value.isBlank()) return java.util.Optional.empty();
        for (EventSeverity sev : values()) {
            if (sev.key.equalsIgnoreCase(value.trim()) || sev.name().equalsIgnoreCase(value.trim())) {
                return java.util.Optional.of(sev);
            }
        }
        return java.util.Optional.empty();
    }
}
