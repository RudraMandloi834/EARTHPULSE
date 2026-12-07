package com.earthpulse.api.intelligence.dto;

/**
 * Verified geographic location associated with an intelligence incident cluster.
 */
public record ClusterLocationDto(
        String name,
        Double latitude,
        Double longitude,
        boolean isPrimary
) {
    public boolean hasCoordinates() {
        return latitude != null && longitude != null
                && !latitude.isNaN() && !longitude.isNaN()
                && !latitude.isInfinite() && !longitude.isInfinite()
                && latitude >= -90.0 && latitude <= 90.0
                && longitude >= -180.0 && longitude <= 180.0
                && !(Math.abs(latitude) < 0.0001 && Math.abs(longitude) < 0.0001);
    }
}
