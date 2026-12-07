package com.earthpulse.api.discovery.dto;

/**
 * Transparent, deterministic explanation describing why an article was recommended or prioritized.
 * Distinguishes personal preference alignment from objective factual intelligence signals.
 */
public record RelevanceReasonDto(
        String code,
        String label,
        String detail,
        String signalType
) {
    public static final String TYPE_PERSONALIZATION = "PERSONALIZATION";
    public static final String TYPE_FACTUAL_INTELLIGENCE = "FACTUAL_INTELLIGENCE";
}
