package com.earthpulse.api.cricket.model;

import java.time.Instant;

/**
 * Honest description of what statistics coverage Earthpulse actually holds
 * for a player. Values are derived only from stored provider fields; absent
 * scopes stay false instead of being estimated or fabricated.
 */
public record CricketPlayerCoverage(
        Scope statsScope,
        boolean providerStatsAvailable,
        boolean careerBattingAvailable,
        boolean careerBowlingAvailable,
        boolean seasonBreakdownAvailable,
        boolean tournamentBreakdownAvailable,
        boolean earthpulseMatchHistoryOnly,
        Instant updatedAt) {

    public enum Scope {
        CAREER,
        SEASON,
        TOURNAMENT,
        NONE
    }

    /** Backward-compatible constructor without timestamp. */
    public CricketPlayerCoverage(Scope statsScope, boolean providerStatsAvailable,
                                 boolean careerBattingAvailable, boolean careerBowlingAvailable,
                                 boolean seasonBreakdownAvailable, boolean tournamentBreakdownAvailable,
                                 boolean earthpulseMatchHistoryOnly) {
        this(statsScope, providerStatsAvailable, careerBattingAvailable, careerBowlingAvailable,
                seasonBreakdownAvailable, tournamentBreakdownAvailable, earthpulseMatchHistoryOnly, null);
    }
}
