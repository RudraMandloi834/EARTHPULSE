package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerStatDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerSummaryDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerTeamDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerYearStatsDto;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CricketHighlightlyPlayerMapperTest {

    @Test
    @DisplayName("Maps the per-format, per-year career breakdown without inventing totals")
    void mapsCareerBreakdown() {
        HighlightlyPlayerDto dto = new HighlightlyPlayerDto(
                "hl-player-1",
                "Virat Kohli",
                "M",
                594691200000L,
                List.of("rhb"),
                List.of("rm"),
                List.of("right-hand bat"),
                List.of("right-hand bat"),
                List.of(new HighlightlyPlayerTeamDto(11759092L, "RCB", "https://example.com/rcb.png", true)),
                List.of(
                        new HighlightlyPlayerSummaryDto("ODIs",
                                List.of(new HighlightlyPlayerYearStatsDto(2016, List.of(
                                        new HighlightlyPlayerStatDto("Runs", 175),
                                        new HighlightlyPlayerStatDto("Batting Average", 35.0)))),
                                List.of(),
                                List.of()),
                        new HighlightlyPlayerSummaryDto("Tests",
                                List.of(new HighlightlyPlayerYearStatsDto(2016, List.of(
                                        new HighlightlyPlayerStatDto("Runs", 146)))),
                                List.of(),
                                List.of())));

        List<PlayerFormatSummary> formats = CricketHighlightlyPlayerMapper.toFormats(dto);

        assertThat(formats).hasSize(2);
        PlayerFormatSummary odis = formats.get(0);
        assertThat(odis.format()).isEqualTo("ODIs");
        assertThat(odis.safeBatting()).hasSize(1);
        assertThat(odis.safeBatting().get(0).year()).isEqualTo(2016);
        assertThat(odis.safeBatting().get(0).statistics()).hasSize(2);
        assertThat(odis.safeBowling()).isEmpty();
        assertThat(odis.safeFielding()).isEmpty();
        assertThat(formats.get(1).format()).isEqualTo("Tests");
    }

    @Test
    @DisplayName("Keeps missing disciplines empty instead of zeroed")
    void keepsMissingDisciplinesEmpty() {
        HighlightlyPlayerDto dto = new HighlightlyPlayerDto(
                "hl-player-2", "Chirag Sisodiya", "M", 761270400000L,
                List.of("rhb"), List.of(), List.of("right-hand bat"), List.of(),
                List.of(), List.of(new HighlightlyPlayerSummaryDto("T20Is", List.of(), List.of(), List.of())));

        List<PlayerFormatSummary> formats = CricketHighlightlyPlayerMapper.toFormats(dto);

        assertThat(formats).hasSize(1);
        assertThat(formats.get(0).safeBatting()).isEmpty();
        assertThat(formats.get(0).safeBowling()).isEmpty();
        assertThat(formats.get(0).safeFielding()).isEmpty();
        assertThat(formats.get(0).hasAnyDiscipline()).isFalse();
    }

    @Test
    @DisplayName("Stores identity, styles and current team without inventing a country")
    void mapsIdentityProfile() {
        HighlightlyPlayerDto dto = new HighlightlyPlayerDto(
                "hl-player-3", "Virat Kohli", "M", 594691200000L,
                List.of("rhb"), List.of("rm"),
                List.of("right-hand bat"), List.of("right-hand bat"),
                List.of(
                        new HighlightlyPlayerTeamDto(352L, "IND", "https://example.com/ind.png", false),
                        new HighlightlyPlayerTeamDto(11759092L, "RCB", "https://example.com/rcb.png", true)),
                List.of());

        Map<String, Object> profile = CricketHighlightlyPlayerMapper.toProfile(dto);

        assertThat(profile.get("provider")).isEqualTo("HIGHLIGHTLY");
        assertThat(profile.get("longName")).isEqualTo("Virat Kohli");
        assertThat(profile.get("dateOfBirth")).isEqualTo(594691200000L);
        assertThat(profile.get("dateOfBirthIso")).isEqualTo("1988-11-05T00:00:00Z");
        assertThat(profile).doesNotContainKey("country");
        assertThat((List<?>) profile.get("teams")).hasSize(2);
        assertThat((List<?>) profile.get("currentTeams")).hasSize(1);
        assertThat(CricketHighlightlyPlayerMapper.currentTeamName(dto)).isEqualTo("RCB");
    }

    @Test
    @DisplayName("Builds the identity facts used for provider matching")
    void buildsIdentityFacts() {
        HighlightlyPlayerDto dto = new HighlightlyPlayerDto(
                "hl-player-4", "Rohit Sharma", "M", 594691200000L,
                List.of("rhb"), List.of(), List.of(), List.of(),
                List.of(new HighlightlyPlayerTeamDto(11759095L, "MI", "https://example.com/mi.png", true)),
                List.of());

        CricketPlayerIdentityService.ProviderPlayerIdentity identity =
                CricketHighlightlyPlayerMapper.toIdentity(dto);

        assertThat(identity.providerPlayerId()).isEqualTo("hl-player-4");
        assertThat(identity.name()).isEqualTo("Rohit Sharma");
        assertThat(identity.dateOfBirth()).isEqualTo(594691200000L);
        assertThat(identity.teamIds()).containsExactly("11759095");
        assertThat(identity.teamAbbreviations()).containsExactly("MI");
    }
}
