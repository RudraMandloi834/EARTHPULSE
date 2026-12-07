package com.earthpulse.api.intelligence.model;

/**
 * Deterministic corroboration strength tiers based on independent publisher confirmation.
 * Multiple syndicated copies of the same wire story are strictly excluded from independent counts.
 */
public enum CorroborationStrength {
    /** 0 independent reporting sources (telemetry only or unverified). */
    UNCONFIRMED("Unconfirmed", 0.0),

    /** Exactly 1 independent reporting source. */
    SINGLE_SOURCE("Single Source", 20.0),

    /** 2 independent reporting sources confirming the incident. */
    DEVELOPING("Developing Corroboration", 45.0),

    /** 3-4 independent reporting sources confirming the incident. */
    MODERATE("Moderate Corroboration", 70.0),

    /** 5-7 independent reporting sources confirming the incident. */
    STRONG("Strong Corroboration", 88.0),

    /** 8+ independent reporting sources confirming the incident across multiple outlets. */
    HIGHLY_CORROBORATED("Highly Corroborated", 100.0);

    private final String label;
    private final double baseScore;

    CorroborationStrength(String label, double baseScore) {
        this.label = label;
        this.baseScore = baseScore;
    }

    public String getLabel() {
        return label;
    }

    public double getBaseScore() {
        return baseScore;
    }

    public static CorroborationStrength fromCount(int independentCount) {
        if (independentCount <= 0) return UNCONFIRMED;
        if (independentCount == 1) return SINGLE_SOURCE;
        if (independentCount == 2) return DEVELOPING;
        if (independentCount <= 4) return MODERATE;
        if (independentCount <= 7) return STRONG;
        return HIGHLY_CORROBORATED;
    }
}
