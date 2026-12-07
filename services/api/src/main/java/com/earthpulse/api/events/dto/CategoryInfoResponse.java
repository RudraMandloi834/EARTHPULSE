package com.earthpulse.api.events.dto;

import com.earthpulse.api.events.EventCategory;

public record CategoryInfoResponse(
        String key,
        String displayName,
        String description
) {
    public static CategoryInfoResponse from(EventCategory category) {
        return new CategoryInfoResponse(
                category.getKey(),
                category.getDisplayName(),
                category.getDescription()
        );
    }
}
