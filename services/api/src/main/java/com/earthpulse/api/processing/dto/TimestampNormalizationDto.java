package com.earthpulse.api.processing.dto;

import com.earthpulse.api.processing.model.TimestampConfidence;

import java.time.Instant;

/**
 * Result of UTC timestamp normalization.
 */
public record TimestampNormalizationDto(
        Instant normalizedInstant,
        TimestampConfidence confidence,
        String source,
        String missingFlag
) {}
