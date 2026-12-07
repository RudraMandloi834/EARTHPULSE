package com.earthpulse.api.events.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ViewportQueryRequest(
        @NotNull(message = "West longitude bound is required")
        @DecimalMin(value = "-180.0", message = "West longitude must be between -180.0 and 180.0")
        @DecimalMax(value = "180.0", message = "West longitude must be between -180.0 and 180.0")
        Double west,

        @NotNull(message = "South latitude bound is required")
        @DecimalMin(value = "-90.0", message = "South latitude must be between -90.0 and 90.0")
        @DecimalMax(value = "90.0", message = "South latitude must be between -90.0 and 90.0")
        Double south,

        @NotNull(message = "East longitude bound is required")
        @DecimalMin(value = "-180.0", message = "East longitude must be between -180.0 and 180.0")
        @DecimalMax(value = "180.0", message = "East longitude must be between -180.0 and 180.0")
        Double east,

        @NotNull(message = "North latitude bound is required")
        @DecimalMin(value = "-90.0", message = "North latitude must be between -90.0 and 90.0")
        @DecimalMax(value = "90.0", message = "North latitude must be between -90.0 and 90.0")
        Double north,

        @Min(value = 0, message = "Zoom level must be >= 0")
        @Max(value = 24, message = "Zoom level must be <= 24")
        Integer zoom,

        @Min(value = 1, message = "Limit must be at least 1")
        @Max(value = 500, message = "Maximum limit is 500")
        Integer limit,

        String category
) {
    public ViewportQueryRequest {
        if (limit == null || limit <= 0) {
            limit = 100;
        }
        if (south != null && north != null && south > north) {
            throw new IllegalArgumentException(
                    String.format("Invalid latitude bounds: south (%.4f) cannot be greater than north (%.4f)", south, north)
            );
        }
    }

    /**
     * Determines whether this viewport crosses the 180-degree Antimeridian (International Date Line).
     * When west > east, the viewport spans across the antimeridian.
     */
    public boolean crossesAntimeridian() {
        return west != null && east != null && west > east;
    }
}
