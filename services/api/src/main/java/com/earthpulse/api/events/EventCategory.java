package com.earthpulse.api.events;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

public enum EventCategory {
    DISASTER("disaster", "Natural Disasters", "Seismic, volcanic, wildfire, and geophysical hazards"),
    WEATHER("weather", "Extreme Weather", "Cyclones, storms, atmospheric rivers, and extreme temperatures"),
    SPACE("space", "Space Exploration", "Orbital telemetry, rocket launches, and space phenomena"),
    TRANSPORT("transport", "Transport Disruptions", "Maritime choke points, port closures, and transit disruptions"),
    SECURITY("security", "Geopolitical Security", "Security incidents, humanitarian crises, and regional disruptions");

    private final String key;
    private final String displayName;
    private final String description;

    EventCategory(String key, String displayName, String description) {
        this.key = key;
        this.displayName = displayName;
        this.description = description;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    @JsonCreator
    public static EventCategory fromKey(String value) {
        if (value == null) return null;
        for (EventCategory cat : values()) {
            if (cat.key.equalsIgnoreCase(value.trim()) || cat.name().equalsIgnoreCase(value.trim())) {
                return cat;
            }
        }
        throw new IllegalArgumentException("Unknown event category: " + value +
                ". Supported categories: " + Arrays.toString(values()));
    }

    public static Optional<EventCategory> findByKey(String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        for (EventCategory cat : values()) {
            if (cat.key.equalsIgnoreCase(value.trim()) || cat.name().equalsIgnoreCase(value.trim())) {
                return Optional.of(cat);
            }
        }
        return Optional.empty();
    }
}
