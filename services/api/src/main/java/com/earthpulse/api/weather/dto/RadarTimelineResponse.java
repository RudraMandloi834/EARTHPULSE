package com.earthpulse.api.weather.dto;

import java.time.Instant;
import java.util.List;

/**
 * DTO for global weather radar timeline and Cesium tile templates from RainViewer.
 */
public record RadarTimelineResponse(
        String status,
        Long generatedTime,
        String host,
        Long latestFrameTime,
        String latestFramePath,
        String tileUrlTemplate,
        List<RadarFrame> pastFrames,
        List<RadarFrame> nowcastFrames,
        String dataSource,
        String attribution,
        String attributionUrl,
        String dataType,
        String dataClassification,
        Instant retrievedAt
) {
    public record RadarFrame(
            long time,
            String path
    ) {}
}
