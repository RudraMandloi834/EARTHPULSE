package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Highlightly match record.
 *
 * <p>{@code GET /matches} returns the general fixture shape; {@code GET
 * /matches/{id}} additionally returns the team squad and the innings-level
 * statistics cards. All fields are nullable because the provider omits what it
 * does not hold.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyMatchDto(
        String id,
        String format,
        @JsonProperty("startTime") String startTime,
        String status,
        HighlightlyLeagueDto league,
        TeamDto homeTeam,
        TeamDto awayTeam,
        HighlightlyVenueDto venue,
        HighlightlyMatchStateDto state,
        @JsonProperty("startDate") String startDate,
        @JsonProperty("endDate") String endDate,
        String dayType,
        List<HighlightlySquadDto> squad,
        List<HighlightlyMatchStatisticsDto> statistics) {

    /** Backward-compatible constructor for the original general fixture shape. */
    public HighlightlyMatchDto(String id, String format, String startTime, String status,
                               HighlightlyLeagueDto league, TeamDto homeTeam, TeamDto awayTeam,
                               HighlightlyVenueDto venue, HighlightlyMatchStateDto state) {
        this(id, format, startTime, status, league, homeTeam, awayTeam, venue, state,
                null, null, null, null, null);
    }
}
