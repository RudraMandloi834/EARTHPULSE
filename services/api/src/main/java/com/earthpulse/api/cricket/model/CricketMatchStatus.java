package com.earthpulse.api.cricket.model;

/**
 * Normalized cricket match statuses.
 *
 * <p>Terminal statuses ({@link #COMPLETED}, {@link #ABANDONED},
 * {@link #CANCELLED}, {@link #POSTPONED}, {@link #NO_RESULT}) must never revert
 * to active play or scheduled states when a stale provider indicator still
 * reports LIVE.</p>
 */
public enum CricketMatchStatus {
    SCHEDULED,
    LIVE,
    INNINGS_BREAK,
    DELAYED,
    INTERRUPTED,
    STUMPS,
    COMPLETED,
    ABANDONED,
    CANCELLED,
    POSTPONED,
    NO_RESULT,
    UNKNOWN;

    /** True when the match outcome or non-play closure is final. */
    public boolean isTerminal() {
        return this == COMPLETED
                || this == ABANDONED
                || this == CANCELLED
                || this == POSTPONED
                || this == NO_RESULT;
    }

    /** True when play is actively ongoing or paused mid-match (eligible for live feed). */
    public boolean isActivePlay() {
        return this == LIVE
                || this == INNINGS_BREAK
                || this == DELAYED
                || this == INTERRUPTED
                || this == STUMPS;
    }

    /**
     * Direct canonical database status string supported by V18+ constraints
     * ({@code chk_cricket_matches_status} and {@code chk_cricket_live_state_match_status}).
     */
    public String toDbStatus() {
        return name();
    }

    /**
     * Legacy V17 compatibility mapper prior to V18 adding {@code STUMPS} and
     * {@code UNKNOWN} to {@code chk_cricket_matches_status}.
     */
    public String toV17DbStatus() {
        return switch (this) {
            case STUMPS -> LIVE.name();
            case UNKNOWN -> null;
            default -> name();
        };
    }

    /**
     * Hydrates the normalized status from stored DB {@code status} and
     * {@code match_phase}. Missing or invalid stored values map to
     * {@link #UNKNOWN}, never {@link #LIVE}.
     */
    public static CricketMatchStatus fromStored(String storedStatus, String storedPhase) {
        if (storedStatus == null || storedStatus.isBlank()) {
            return UNKNOWN;
        }
        String upper = storedStatus.trim().toUpperCase(java.util.Locale.ROOT);
        CricketMatchStatus parsed;
        try {
            parsed = CricketMatchStatus.valueOf(upper);
        } catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
        if (parsed == LIVE && storedPhase != null
                && "STUMPS".equalsIgnoreCase(storedPhase.trim())) {
            return STUMPS;
        }
        return parsed;
    }
}
