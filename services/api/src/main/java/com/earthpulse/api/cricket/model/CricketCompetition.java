package com.earthpulse.api.cricket.model;

/**
 * A competition or series discovered from persisted matches and series.
 * Counts are derived from stored records only; no provider call is made.
 */
public record CricketCompetition(String id, String name, CricketMatchFormat format, Integer season,
                                 int matchCount, int liveCount, int upcomingCount, int completedCount) {
}
