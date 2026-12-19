package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerStatDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerSummaryDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerTeamDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerYearStatsDto;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import com.earthpulse.api.cricket.model.PlayerStat;
import com.earthpulse.api.cricket.model.PlayerSummary;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps the verified Highlightly player payload onto the Earthpulse player
 * model.
 *
 * <p>Only provider-supplied values are mapped. A discipline or year the
 * provider does not return stays an empty list, never a zero.</p>
 */
public final class CricketHighlightlyPlayerMapper {

    private CricketHighlightlyPlayerMapper() {
    }

    /** Provider payload as the stored profile document. */
    public static Map<String, Object> toProfile(HighlightlyPlayerDto dto) {
        Map<String, Object> profile = new LinkedHashMap<>();
        if (dto == null) {
            return profile;
        }
        profile.put("provider", CricketProvider.HIGHLIGHTLY.name());
        profile.put("id", dto.id());
        profile.put("longName", dto.longName());
        profile.put("name", dto.longName());
        profile.put("gender", dto.gender());
        profile.put("dateOfBirth", dto.dateOfBirth());
        if (dto.dateOfBirth() != null) {
            profile.put("dateOfBirthIso", Instant.ofEpochMilli(dto.dateOfBirth()).toString());
        }
        profile.put("battingStyles", safe(dto.battingStyles()));
        profile.put("bowlingStyles", safe(dto.bowlingStyles()));
        profile.put("longBattingStyles", safe(dto.longBattingStyles()));
        profile.put("longBowlingStyles", safe(dto.longBowlingStyles()));
        List<Map<String, Object>> teams = new ArrayList<>();
        List<Map<String, Object>> currentTeams = new ArrayList<>();
        for (HighlightlyPlayerTeamDto team : safe(dto.teams())) {
            if (team == null) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", team.id());
            entry.put("abbreviation", team.abbreviation());
            entry.put("logo", team.logo());
            entry.put("isCurrent", team.isCurrent());
            teams.add(entry);
            if (Boolean.TRUE.equals(team.isCurrent())) {
                currentTeams.add(entry);
            }
        }
        profile.put("teams", teams);
        profile.put("currentTeams", currentTeams);
        profile.put("formats", toFormats(dto));
        return profile;
    }

    /** Career breakdown per format and per year. */
    public static List<PlayerFormatSummary> toFormats(HighlightlyPlayerDto dto) {
        if (dto == null || dto.summary() == null) {
            return List.of();
        }
        List<PlayerFormatSummary> formats = new ArrayList<>();
        for (HighlightlyPlayerSummaryDto summary : dto.summary()) {
            if (summary == null || summary.format() == null || summary.format().isBlank()) {
                continue;
            }
            formats.add(new PlayerFormatSummary(
                    summary.format().trim(),
                    toYearStats(summary.batting()),
                    toYearStats(summary.bowling()),
                    toYearStats(summary.fielding())));
        }
        return List.copyOf(formats);
    }

    /** Identity facts used for provider-to-canonical player matching. */
    public static CricketPlayerIdentityService.ProviderPlayerIdentity toIdentity(HighlightlyPlayerDto dto) {
        if (dto == null) {
            return null;
        }
        List<String> teamIds = new ArrayList<>();
        List<String> abbreviations = new ArrayList<>();
        for (HighlightlyPlayerTeamDto team : safe(dto.teams())) {
            if (team == null) {
                continue;
            }
            if (team.id() != null) {
                teamIds.add(String.valueOf(team.id()));
            }
            if (team.abbreviation() != null && !team.abbreviation().isBlank()) {
                abbreviations.add(team.abbreviation().trim());
            }
        }
        return new CricketPlayerIdentityService.ProviderPlayerIdentity(
                dto.id(), dto.longName(), dto.dateOfBirth(), teamIds, abbreviations,
                currentTeamName(dto));
    }

    /** Display name of the current team, when the provider supplies one. */
    public static String currentTeamName(HighlightlyPlayerDto dto) {
        if (dto == null) {
            return null;
        }
        for (HighlightlyPlayerTeamDto team : safe(dto.teams())) {
            if (team != null && Boolean.TRUE.equals(team.isCurrent())
                    && team.abbreviation() != null && !team.abbreviation().isBlank()) {
                return team.abbreviation().trim();
            }
        }
        return null;
    }

    private static List<PlayerSummary> toYearStats(List<HighlightlyPlayerYearStatsDto> years) {
        if (years == null) {
            return List.of();
        }
        List<PlayerSummary> summaries = new ArrayList<>();
        for (HighlightlyPlayerYearStatsDto year : years) {
            if (year == null) {
                continue;
            }
            List<PlayerStat> statistics = new ArrayList<>();
            for (HighlightlyPlayerStatDto stat : year.statistics() == null
                    ? List.<HighlightlyPlayerStatDto>of() : year.statistics()) {
                if (stat == null || stat.displayName() == null || stat.displayName().isBlank()) {
                    continue;
                }
                statistics.add(new PlayerStat(stat.displayName().trim(), stat.value()));
            }
            summaries.add(new PlayerSummary(year.year(), statistics));
        }
        return List.copyOf(summaries);
    }

    private static <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }
}
