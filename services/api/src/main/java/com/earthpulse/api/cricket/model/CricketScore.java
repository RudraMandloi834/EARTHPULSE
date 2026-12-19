package com.earthpulse.api.cricket.model;

/**
 * Aggregate cricket score for a match. {@code total}, {@code wickets},
 * {@code overs}, {@code homeScore} and {@code awayScore} remain null when not
 * supplied by a provider rather than defaulting to zero.
 */
public record CricketScore(String overs, Integer total, Integer wickets, String result,
                           Integer homeScore, Integer awayScore) {
}
