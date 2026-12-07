package com.earthpulse.api.intelligence.model;

/**
 * Deterministic breaking news classification states based on coverage velocity,
 * authoritative sensor telemetry, and cluster lifecycle dynamics.
 */
public enum BreakingNewsState {
    /** Baseline coverage pace; no sudden surges in reporting. */
    NORMAL("Normal", false),

    /** Steady increase in reporting; event is gathering coverage. */
    DEVELOPING("Developing", false),

    /** Rapid influx of independent reporting outlets within a tight time window. */
    BREAKING("Breaking", true),

    /** High-severity event with widespread international reporting and multi-source surge. */
    MAJOR_DEVELOPING("Major Developing", true),

    /** Reporting frequency is tapering off; containment or recovery underway. */
    STABILIZING("Stabilizing", false);

    private final String label;
    private final boolean isBreakingTier;

    BreakingNewsState(String label, boolean isBreakingTier) {
        this.label = label;
        this.isBreakingTier = isBreakingTier;
    }

    public String getLabel() {
        return label;
    }

    public boolean isBreakingTier() {
        return isBreakingTier;
    }
}
