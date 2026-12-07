package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.ConflictCategory;
import com.earthpulse.api.intelligence.model.ConflictStatus;

import java.time.Instant;
import java.util.List;

/**
 * Structured report of a detected divergence or contradiction between reporting sources.
 */
public record ReportConflictDto(
        String conflictId,
        ConflictCategory category,
        ConflictStatus status,
        String topic,
        String description,
        List<ClaimDto> claims,
        Instant firstObserved,
        String reasoning
) {
}
