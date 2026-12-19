package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * A cricket scorecard for a match.
 */
public record CricketScorecard(String matchId, CricketAvailability availability, List<CricketInnings> innings) {
}
