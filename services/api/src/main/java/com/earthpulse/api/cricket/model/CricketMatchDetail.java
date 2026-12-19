package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * Match detail including the latest per-innings provider live state.
 */
public record CricketMatchDetail(CricketMatch match, List<CricketScoreState> liveState) {
}
