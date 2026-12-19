package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A bowling entry within an innings.
 *
 * <p>Maidens, runs, wickets, economy, wides and no-balls remain {@code null}
 * when the provider did not supply them. No value is fabricated on the server.</p>
 */
public record CricketBowlingEntry(String player, String overs, Integer maidens, Integer runs, Integer wickets,
                                  String economy, Integer wides, Integer noBalls,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) String playerId) {

    /** Backward-compatible constructor for callers without player IDs. */
    public CricketBowlingEntry(String player, String overs, Integer maidens, Integer runs, Integer wickets,
                               String economy, Integer wides, Integer noBalls) {
        this(player, overs, maidens, runs, wickets, economy, wides, noBalls, null);
    }

    /** Backward-compatible constructor for callers that only have core fields. */
    public CricketBowlingEntry(String player, String overs, Integer maidens, Integer runs, Integer wickets) {
        this(player, overs, maidens, runs, wickets, null, null, null, null);
    }
}
