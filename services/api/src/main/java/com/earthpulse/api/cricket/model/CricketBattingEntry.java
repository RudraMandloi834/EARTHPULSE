package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A batting entry within an innings.
 *
 * <p>Runs, balls, boundaries and dismissal fields remain {@code null} when
 * the provider did not supply them. The server never substitutes zero for an
 * unavailable value.</p>
 */
public record CricketBattingEntry(String player, Integer runs, Integer balls, String strikeRate,
                                  Integer fours, Integer sixes, String dismissal,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) String playerId) {

    /** Backward-compatible constructor for callers without player IDs. */
    public CricketBattingEntry(String player, Integer runs, Integer balls, String strikeRate,
                               Integer fours, Integer sixes, String dismissal) {
        this(player, runs, balls, strikeRate, fours, sixes, dismissal, null);
    }

    /** Backward-compatible constructor for callers that only have core fields. */
    public CricketBattingEntry(String player, Integer runs, Integer balls, String strikeRate) {
        this(player, runs, balls, strikeRate, null, null, null, null);
    }
}
