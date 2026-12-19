package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Squads for one cricket match.
 *
 * <p>{@code source} states exactly what the provider supplied:</p>
 * <ul>
 *   <li>{@code MATCH_SQUAD} — Highlightly published the team squad for this
 *       match (players with roles and styles).</li>
 *   <li>{@code TEAM_ROSTER} — only the general team player list was
 *       available. This is explicitly <em>not</em> a confirmed XI.</li>
 *   <li>{@code SCORECARD_PARTICIPANTS} — only the players that appeared in the
 *       verified Big Balls scorecard are known.</li>
 *   <li>{@code NONE} — no squad information is available.</li>
 * </ul>
 *
 * <p>{@code confirmedPlayingXi} is only ever true when the provider itself
 * marks a playing XI. Highlightly does not, so it stays false.</p>
 *
 * <p>{@code playerPerformances} carries the provider's match-specific batting
 * and bowling cards, keyed by the lower-cased player name. It is persisted with
 * the squad so a player-profile read never has to call the provider.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CricketSquad(
        List<CricketSquadTeam> teams,
        String provider,
        String source,
        String availability,
        boolean confirmedPlayingXi,
        String note,
        Instant updatedAt,
        Map<String, PlayerMatchPerformance> playerPerformances) {

    /** Backward-compatible constructor without match-specific figures. */
    public CricketSquad(List<CricketSquadTeam> teams, String provider, String source, String availability,
                        boolean confirmedPlayingXi, String note, Instant updatedAt) {
        this(teams, provider, source, availability, confirmedPlayingXi, note, updatedAt, null);
    }

    public static final String SOURCE_MATCH_SQUAD = "MATCH_SQUAD";
    public static final String SOURCE_TEAM_ROSTER = "TEAM_ROSTER";
    public static final String SOURCE_SCORECARD_PARTICIPANTS = "SCORECARD_PARTICIPANTS";
    public static final String SOURCE_NONE = "NONE";

    public static final String AVAILABILITY_AVAILABLE = "AVAILABLE";
    public static final String AVAILABILITY_PARTIAL = "PARTIAL";
    public static final String AVAILABILITY_UNAVAILABLE = "UNAVAILABLE";

    public boolean hasTeams() {
        return teams != null && !teams.isEmpty();
    }

    /** Match-specific figures of one player, when the provider published them. */
    public PlayerMatchPerformance performanceFor(String playerName) {
        if (playerPerformances == null || playerPerformances.isEmpty() || playerName == null) {
            return null;
        }
        return playerPerformances.get(playerName.trim().toLowerCase(java.util.Locale.ROOT));
    }
}
