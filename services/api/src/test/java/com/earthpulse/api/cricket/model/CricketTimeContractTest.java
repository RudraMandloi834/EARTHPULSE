package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class CricketTimeContractTest {

    @Test
    @DisplayName("Provider timestamps preserve the instant and are normalized to explicit UTC")
    void parsesAndNormalizesToUtc() {
        OffsetDateTime parsed = CricketTimeContract.parseOffsetDateTimeUtc("2026-12-17T08:30:00+05:30");

        assertThat(parsed).isNotNull();
        assertThat(parsed.getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(parsed.toInstant()).isEqualTo(Instant.parse("2026-12-17T03:00:00Z"));

        OffsetDateTime instant = CricketTimeContract.parseOffsetDateTimeUtc("2026-12-17T03:00:00Z");
        assertThat(instant).isNotNull();
        assertThat(instant.getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(instant.toInstant()).isEqualTo(Instant.parse("2026-12-17T03:00:00Z"));
    }

    @Test
    @DisplayName("Malformed or missing provider timestamps are rejected rather than guessed")
    void rejectsMalformedTimestamps() {
        assertThat(CricketTimeContract.parseOffsetDateTimeUtc(null)).isNull();
        assertThat(CricketTimeContract.parseOffsetDateTimeUtc("   ")).isNull();
        assertThat(CricketTimeContract.parseOffsetDateTimeUtc("2026-12-17")).isNull();
        assertThat(CricketTimeContract.parseOffsetDateTimeUtc("not-a-timestamp")).isNull();
    }

    @Test
    @DisplayName("Venue timezone is only accepted when it is a valid IANA zone and is never inferred")
    void validatesVenueTimezoneWithoutInference() {
        assertThat(CricketTimeContract.normalizeVenueTimezone("Asia/Kolkata")).isEqualTo("Asia/Kolkata");
        assertThat(CricketTimeContract.normalizeVenueTimezone("  Europe/London ")).isEqualTo("Europe/London");
        assertThat(CricketTimeContract.normalizeVenueTimezone("Asia/Not_A_City")).isNull();
        assertThat(CricketTimeContract.normalizeVenueTimezone("Mumbai")).isNull();
        assertThat(CricketTimeContract.normalizeVenueTimezone(null)).isNull();
        assertThat(CricketTimeContract.normalizeVenueTimezone("  ")).isNull();
    }

    @Test
    @DisplayName("Display timezone defaults explicitly to Asia/Kolkata / IST")
    void displayTimezoneContractDefaultsExplicitly() {
        assertThat(CricketTimeContract.normalizeDisplayTimezone(null)).isEqualTo("Asia/Kolkata");
        assertThat(CricketTimeContract.normalizeDisplayTimezone("Invalid/Zone")).isEqualTo("Asia/Kolkata");
        assertThat(CricketTimeContract.normalizeDisplayTimezoneLabel("Asia/Kolkata", null)).isEqualTo("IST");
        assertThat(CricketTimeContract.normalizeDisplayTimezoneLabel("Asia/Kolkata", "IST")).isEqualTo("IST");
    }
}
