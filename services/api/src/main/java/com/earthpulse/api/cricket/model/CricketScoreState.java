package com.earthpulse.api.cricket.model;

import java.time.Instant;

/**
 * Cricket score state for a single innings. Batting team, DLS target, result
 * method and innings number are exposed only when supplied by the provider;
 * {@code target} is never silently treated as a DLS target.
 */
public record CricketScoreState(String inningsId, Integer runs, Integer wickets, String overs, String runRate,
                                Integer target, String requiredRunRate, CricketMatchStatus matchStatus,
                                CricketProvider provider, Instant providerRecordedAt,
                                Instant earthpulseFetchedAt, Instant earthpulseUpdatedAt,
                                CricketAvailability dataAvailability, String battingTeam,
                                Integer dlsTarget, String resultMethod, Integer inningsNumber,
                                String matchPhase) {

    /** Backward-compatible 13-arg constructor. */
    public CricketScoreState(String inningsId, Integer runs, Integer wickets, String overs, String runRate,
                             Integer target, String requiredRunRate, CricketMatchStatus matchStatus,
                             CricketProvider provider, Instant providerRecordedAt,
                             Instant earthpulseFetchedAt, Instant earthpulseUpdatedAt,
                             CricketAvailability dataAvailability) {
        this(inningsId, runs, wickets, overs, runRate, target, requiredRunRate, matchStatus, provider,
                providerRecordedAt, earthpulseFetchedAt, earthpulseUpdatedAt, dataAvailability,
                null, null, null, null, null);
    }
}
