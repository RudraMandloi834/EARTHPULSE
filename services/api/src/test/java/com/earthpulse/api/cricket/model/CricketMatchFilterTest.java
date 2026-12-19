package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketMatchFilterTest {

    @Test
    @DisplayName("An empty filter accepts every non-null match")
    void emptyFilterAcceptsEverything() {
        assertThat(CricketMatchFilter.EMPTY.matches(sampleMatch())).isTrue();
        assertThat(CricketMatchFilter.EMPTY.matches(null)).isFalse();
    }

    @Test
    @DisplayName("Format and scheduled-date boundaries are applied inclusively")
    void filtersByFormatAndDate() {
        CricketMatch match = sampleMatch();

        assertThat(new CricketMatchFilter(CricketMatchFormat.ODI, null, null, null, null)
                .matches(match)).isTrue();
        assertThat(new CricketMatchFilter(CricketMatchFormat.T20, null, null, null, null)
                .matches(match)).isFalse();

        assertThat(new CricketMatchFilter(null, LocalDate.parse("2026-12-13"),
                LocalDate.parse("2026-12-13"), null, null).matches(match)).isTrue();
        assertThat(new CricketMatchFilter(null, LocalDate.parse("2026-12-14"), null, null, null)
                .matches(match)).isFalse();
        assertThat(new CricketMatchFilter(null, null, LocalDate.parse("2026-12-12"), null, null)
                .matches(match)).isFalse();
    }

    @Test
    @DisplayName("A date filter rejects a match without a scheduled start")
    void rejectsMissingDateWhenDateFiltered() {
        CricketMatch match = new CricketMatch("m", "Alpha vs Beta", List.of(), CricketMatchFormat.ODI,
                "Series", "Ground", null, CricketMatchStatus.SCHEDULED, null, List.of(), false,
                CricketProvider.BIGBALLS, null);

        assertThat(new CricketMatchFilter(null, LocalDate.parse("2026-12-01"), null, null, null)
                .matches(match)).isFalse();
        assertThat(CricketMatchFilter.EMPTY.matches(match)).isTrue();
    }

    @Test
    @DisplayName("Series and free-text search are case-insensitive and cover teams and headline")
    void filtersBySeriesAndQuery() {
        CricketMatch match = sampleMatch();

        assertThat(new CricketMatchFilter(null, null, null, "test odi", null)
                .matches(match)).isTrue();
        assertThat(new CricketMatchFilter(null, null, null, "other series", null)
                .matches(match)).isFalse();

        assertThat(new CricketMatchFilter(null, null, null, null, "alpha").matches(match)).isTrue();
        assertThat(new CricketMatchFilter(null, null, null, null, "ALP").matches(match)).isTrue();
        assertThat(new CricketMatchFilter(null, null, null, null, "Test Ground").matches(match))
                .isTrue();
        assertThat(new CricketMatchFilter(null, null, null, null, "gamma").matches(match)).isFalse();
    }

    @Test
    @DisplayName("Blank text filters are treated as absent")
    void blankFiltersAreIgnored() {
        assertThat(new CricketMatchFilter(null, null, null, " ", "  ").matches(sampleMatch())).isTrue();
    }

    @Test
    @DisplayName("A multi-format selection matches any member of the family, never a foreign format")
    void multiFormatFamilyMatchesAnyMember() {
        CricketMatchFilter family = new CricketMatchFilter(
                CricketMatchFormat.T20, null, null, null, null, null, null, null, null, null, null, 0,
                null, null, List.of(CricketMatchFormat.ODI, CricketMatchFormat.T20));
        assertThat(family.effectiveFormats())
                .containsExactly(CricketMatchFormat.ODI, CricketMatchFormat.T20);
        assertThat(family.matches(sampleMatch())).isTrue();

        CricketMatchFilter t20Only = new CricketMatchFilter(
                null, null, null, null, null, null, null, null, null, null, null, 0,
                null, null, List.of(CricketMatchFormat.T20, CricketMatchFormat.T20I));
        assertThat(t20Only.effectiveFormats())
                .containsExactly(CricketMatchFormat.T20, CricketMatchFormat.T20I);
        assertThat(t20Only.matches(sampleMatch())).isFalse();
    }

    @Test
    @DisplayName("The multi-format list takes precedence over the single primary format")
    void multiFormatListTakesPrecedence() {
        CricketMatchFilter filter = new CricketMatchFilter(
                CricketMatchFormat.T20, null, null, null, null, null, null, null, null, null, null, 0,
                null, null, List.of(CricketMatchFormat.ODI));
        assertThat(filter.effectiveFormats()).containsExactly(CricketMatchFormat.ODI);
        assertThat(filter.matches(sampleMatch())).isTrue();
    }

    private CricketMatch sampleMatch() {
        return new CricketMatch("match-1", "Alpha vs Beta",
                List.of(new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null)),
                CricketMatchFormat.ODI, "Test ODI Series", "Test Ground",
                OffsetDateTime.parse("2026-12-13T08:30:00Z"), CricketMatchStatus.LIVE,
                new CricketScore("12.3", 120, 4, "Alpha need 20 runs", 120, 90),
                List.of(), false, CricketProvider.BIGBALLS, "LIVE");
    }
}
