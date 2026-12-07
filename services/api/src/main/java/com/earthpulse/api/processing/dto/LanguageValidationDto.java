package com.earthpulse.api.processing.dto;

/**
 * Result of deterministic language identification.
 */
public record LanguageValidationDto(
        String language,
        double confidence,
        boolean isEnglish,
        String explanation
) {}
