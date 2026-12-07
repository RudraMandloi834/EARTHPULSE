package com.earthpulse.api.events.dto;

import java.time.Instant;

/**
 * High-veracity aggregate summary of planetary events.
 * Derived strictly from authentic persisted event records.
 */
public record EventSummaryResponse(
        long totalEvents,
        long realEventsCount,
        long simulatedEventsCount,
        long earthquakes24hCount,
        long activeDisastersCount,
        long criticalCount,
        long highCount,
        long mediumCount,
        long lowCount,
        Instant earliestEventTime,
        Instant latestEventTime
) {}
