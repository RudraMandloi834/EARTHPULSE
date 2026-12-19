package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * Standings for a cricket league season.
 */
public record CricketStanding(String leagueId, Integer season, List<TeamStanding> standings) {
}
