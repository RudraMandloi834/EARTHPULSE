package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * One team inside a squad response.
 *
 * @param lineupStatus {@code MATCH_SQUAD} when the provider published the
 *                     squad for this match, {@code TEAM_ROSTER} when only the
 *                     general team player list was available
 */
public record CricketSquadTeam(
        String name,
        String abbreviation,
        String logo,
        String teamId,
        List<CricketSquadPlayer> players,
        String lineupStatus) {
}
