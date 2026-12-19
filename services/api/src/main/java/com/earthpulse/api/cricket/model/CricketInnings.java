package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * A cricket innings. Runs, wickets, overs, extras, fall of wickets and
 * partnerships remain null whenever the provider did not supply them.
 */
public record CricketInnings(
        String teamName,
        String overs,
        Integer runs,
        Integer wickets,
        List<CricketBattingEntry> batting,
        List<CricketBowlingEntry> bowling,
        CricketExtras extras,
        List<CricketFallOfWicket> fallOfWickets,
        List<CricketPartnership> partnerships,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer inningsNumber) {

    /** Backward-compatible constructor for callers without provider innings numbering. */
    public CricketInnings(String teamName, String overs, Integer runs, Integer wickets,
                          List<CricketBattingEntry> batting, List<CricketBowlingEntry> bowling,
                          CricketExtras extras, List<CricketFallOfWicket> fallOfWickets,
                          List<CricketPartnership> partnerships) {
        this(teamName, overs, runs, wickets, batting, bowling, extras, fallOfWickets, partnerships, null);
    }

    /** Backward-compatible constructor for callers without extras/FOW/partnerships. */
    public CricketInnings(String teamName, String overs, Integer runs, Integer wickets,
                          List<CricketBattingEntry> batting, List<CricketBowlingEntry> bowling) {
        this(teamName, overs, runs, wickets, batting, bowling, null, null, null, null);
    }
}
