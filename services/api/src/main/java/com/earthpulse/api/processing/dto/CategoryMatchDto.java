package com.earthpulse.api.processing.dto;

import com.earthpulse.api.processing.model.ProcessingCategory;

import java.util.List;

/**
 * Result of rule-based category classification.
 */
public record CategoryMatchDto(
        ProcessingCategory category,
        double confidence,
        String explanation,
        List<String> matchedKeywords
) {}
