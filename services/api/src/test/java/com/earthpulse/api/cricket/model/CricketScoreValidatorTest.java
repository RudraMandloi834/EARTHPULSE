package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CricketScoreValidatorTest {

    @Test
    @DisplayName("Valid provider scores and result text are retained")
    void keepsValidScoreFields() {
        CricketScore valid = new CricketScore("12.3", 210, 4, "  India won by 6 wickets  ", 210, 189);

        CricketScore cleaned = CricketScoreValidator.sanitize(valid);

        assertThat(cleaned).isNotNull();
        assertThat(cleaned.overs()).isEqualTo("12.3");
        assertThat(cleaned.total()).isEqualTo(210);
        assertThat(cleaned.wickets()).isEqualTo(4);
        assertThat(cleaned.result()).isEqualTo("India won by 6 wickets");
        assertThat(cleaned.homeScore()).isEqualTo(210);
        assertThat(cleaned.awayScore()).isEqualTo(189);
    }

    @Test
    @DisplayName("Negative runs, out-of-range wickets, malformed overs and control characters are dropped")
    void dropsInvalidFields() {
        CricketScore invalid = new CricketScore("12.6", -5, 11, "\u0000\u0007", -1, 120);

        CricketScore cleaned = CricketScoreValidator.sanitize(invalid);

        assertThat(cleaned).isNotNull();
        assertThat(cleaned.overs()).isNull();
        assertThat(cleaned.total()).isNull();
        assertThat(cleaned.wickets()).isNull();
        assertThat(cleaned.result()).isNull();
        assertThat(cleaned.homeScore()).isNull();
        assertThat(cleaned.awayScore()).isEqualTo(120);
    }

    @Test
    @DisplayName("A score with no usable field is discarded instead of surfaced as a blank placeholder")
    void discardsUnusableScore() {
        assertThat(CricketScoreValidator.sanitize(
                new CricketScore("abc", -10, -2, "   ", -1, null))).isNull();
        assertThat(CricketScoreValidator.sanitize(null)).isNull();
    }

    @Test
    @DisplayName("Overs notation accepts whole overs and legal partial overs only")
    void validatesOversNotation() {
        assertThat(CricketScoreValidator.validOvers("50")).isEqualTo("50");
        assertThat(CricketScoreValidator.validOvers("12.5")).isEqualTo("12.5");
        assertThat(CricketScoreValidator.validOvers(" 4.0 ")).isEqualTo("4.0");
        assertThat(CricketScoreValidator.validOvers("12.6")).isNull();
        assertThat(CricketScoreValidator.validOvers("-1.2")).isNull();
        assertThat(CricketScoreValidator.validOvers("12.3.4")).isNull();
        assertThat(CricketScoreValidator.validOvers("")).isNull();
    }
}
