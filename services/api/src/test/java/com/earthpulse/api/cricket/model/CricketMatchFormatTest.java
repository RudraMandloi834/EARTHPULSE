package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.assertj.core.api.Assertions.assertThat;

class CricketMatchFormatTest {

    @ParameterizedTest
    @CsvSource({
            "TEST, TEST",
            "Test Cricket, TEST",
            "Test Match, TEST",
            "test, TEST",
            "ODI, ODI",
            "ODI Cricket, ODI",
            "One Day International, ODI",
            "one-day international, ODI",
            "odm, ODI",
            "T20, T20",
            "T20 Cricket, T20",
            "Twenty20, T20",
            "Twenty 20, T20",
            "T20I, T20I",
            "t20i, T20I",
            "Twenty20 International, T20I",
            "T20 International, T20I",
            "WT20I, T20I",
            "FIRST_CLASS, FIRST_CLASS",
            "First-Class, FIRST_CLASS",
            "First Class, FIRST_CLASS",
            "FC, FIRST_CLASS",
            "LIST_A, LIST_A",
            "List A, LIST_A",
            "List-A, LIST_A",
            "50-over, LIST_A",
            "T10, T10",
            "T10 Cricket, T10",
            "THE_HUNDRED, THE_HUNDRED",
            "The Hundred, THE_HUNDRED",
            "100-ball, THE_HUNDRED",
            "DOMESTIC_T20, DOMESTIC_T20",
            "Domestic T20, DOMESTIC_T20",
            "UNKNOWN, UNKNOWN",
            "Unknown, UNKNOWN"
    })
    @DisplayName("Normalizes every cricket format and provider alias without confusing T20 and T20I")
    void parsesAllFormatsAndAliases(String raw, CricketMatchFormat expected) {
        assertThat(CricketMatchFormat.from("  " + raw + "  ")).isEqualTo(expected);
        assertThat(CricketMatchFormat.from(expected.name())).isEqualTo(expected);
        assertThat(CricketMatchFormat.from(expected.value())).isEqualTo(expected);
    }

    @Test
    @DisplayName("T20 does not automatically imply T20I or international status")
    void doesNotConfuseT20WithT20I() {
        assertThat(CricketMatchFormat.from("T20")).isEqualTo(CricketMatchFormat.T20);
        assertThat(CricketMatchFormat.from("T20 Cricket")).isEqualTo(CricketMatchFormat.T20);
        assertThat(CricketMatchFormat.from("T20I")).isEqualTo(CricketMatchFormat.T20I);
        assertThat(CricketMatchFormat.from("Twenty20 International")).isEqualTo(CricketMatchFormat.T20I);
    }

    @Test
    @DisplayName("Series names with Test word do not shadow explicit ODI")
    void testWordInsideSeriesNameDoesNotOverrideOdi() {
        assertThat(CricketMatchFormat.from("Test ODI Series")).isEqualTo(CricketMatchFormat.ODI);
    }

    @Test
    @DisplayName("Preserves original raw format for diagnostics when unrecognized")
    void preservesOriginalFormatForDiagnostics() {
        CricketMatchFormat.NormalizedFormat result =
                CricketMatchFormat.normalize("  Exhibition_Custom_90 ", "Friendly Cup");

        assertThat(result.format()).isEqualTo(CricketMatchFormat.UNKNOWN);
        assertThat(result.rawProviderFormat()).isEqualTo("Exhibition_Custom_90");
    }

    @Test
    @DisplayName("Falls back to series context when explicit format is blank")
    void fallsBackToSeriesContext() {
        CricketMatchFormat.NormalizedFormat result =
                CricketMatchFormat.normalize(null, "ODI Cricket");

        assertThat(result.format()).isEqualTo(CricketMatchFormat.ODI);
        assertThat(result.rawProviderFormat()).isEqualTo("ODI Cricket");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("Null or blank values remain null on direct from()")
    void blankInputsReturnNull(String raw) {
        assertThat(CricketMatchFormat.from(raw)).isNull();
    }
}
