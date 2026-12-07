package com.earthpulse.api.intelligence.model;

/**
 * Categorization of factual or quantitative differences detected between reporting sources.
 */
public enum ConflictCategory {
    CASUALTIES("Casualties & Injuries"),
    FINANCIAL_DAMAGE("Financial & Economic Damage"),
    EVENT_TIMING("Event Timing & Schedule"),
    GEOGRAPHIC_LOCATION("Geographic Locus & Spread"),
    DAMAGE_SEVERITY("Structural & Environmental Damage"),
    OFFICIAL_VS_UNOFFICIAL("Official vs Unofficial Statements"),
    STATUS_DISCREPANCY("Event Evolution Status Discrepancy");

    private final String label;

    ConflictCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
