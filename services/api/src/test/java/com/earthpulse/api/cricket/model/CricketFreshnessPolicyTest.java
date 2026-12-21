package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketFreshnessPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");

    @Test
    @DisplayName("Per-status freshness windows are explicit and ordered by lifecycle volatility")
    void definesPerStatusWindows() {
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.LIVE)).isEqualTo(Duration.ofMinutes(15));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.INNINGS_BREAK)).isEqualTo(Duration.ofMinutes(30));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.DELAYED)).isEqualTo(Duration.ofMinutes(30));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.INTERRUPTED)).isEqualTo(Duration.ofMinutes(30));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.STUMPS)).isEqualTo(Duration.ofMinutes(60));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.SCHEDULED)).isEqualTo(Duration.ofHours(6));
        assertThat(CricketFreshnessPolicy.maxAge(CricketMatchStatus.COMPLETED)).isEqualTo(Duration.ofHours(24));
        assertThat(CricketFreshnessPolicy.maxActiveAge()).isEqualTo(Duration.ofMinutes(60));
    }

    @Test
    @DisplayName("Internal freshness classification marks fresh, stale and unverified observations")
    void classifiesFreshness() {
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.LIVE, NOW.minus(Duration.ofMinutes(10)), CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.FRESH);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.LIVE, NOW.minus(Duration.ofMinutes(20)), CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.STALE);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.STUMPS, NOW.minus(Duration.ofMinutes(45)), CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.FRESH);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.STUMPS, NOW.minus(Duration.ofMinutes(61)), CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.STALE);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.LIVE, null, CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.UNVERIFIED);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.LIVE, NOW.minus(Duration.ofMinutes(1)), null, NOW))
                .isEqualTo(CricketMatchFreshness.UNVERIFIED);
        assertThat(CricketFreshnessPolicy.classify(
                CricketMatchStatus.LIVE, NOW.plus(Duration.ofMinutes(6)), CricketProvider.BIGBALLS, NOW))
                .isEqualTo(CricketMatchFreshness.UNVERIFIED);
    }

    @Test
    @DisplayName("Active-status verification uses the status-specific window while still rejecting stale play")
    void statusAuthorityUsesPerStatusWindow() {
        CricketMatch freshStumps = match(CricketMatchStatus.STUMPS, NOW.minus(Duration.ofMinutes(45)));
        CricketMatch verifiedStumps = CricketStatusAuthority.verify(freshStumps, NOW);
        assertThat(verifiedStumps.status()).isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(verifiedStumps.statusVerification()).isEqualTo(CricketStatusVerification.CONFIRMED);
        assertThat(verifiedStumps.freshness()).isEqualTo(CricketMatchFreshness.FRESH);

        CricketMatch staleLive = match(CricketMatchStatus.LIVE, NOW.minus(Duration.ofMinutes(20)));
        CricketMatch verifiedLive = CricketStatusAuthority.verify(staleLive, NOW);
        assertThat(verifiedLive.status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(verifiedLive.statusVerification()).isEqualTo(CricketStatusVerification.STALE);
        assertThat(verifiedLive.freshness()).isEqualTo(CricketMatchFreshness.STALE);
    }

    private CricketMatch match(CricketMatchStatus status, Instant observedAt) {
        return new CricketMatch(
                "phase3-" + status.name(),
                "Australia vs New Zealand",
                List.of(new TeamRef("Australia", "AUS", null), new TeamRef("New Zealand", "NZ", null)),
                CricketMatchFormat.TEST,
                "Australia tour of New Zealand",
                "Adelaide Oval",
                OffsetDateTime.parse("2026-12-20T00:30:00Z"),
                status,
                new CricketScore("42.3", 250, 4, null, 250, 240),
                List.of(),
                false,
                CricketProvider.BIGBALLS,
                status.name(),
                "MENS",
                "INTERNATIONAL",
                false,
                null,
                null,
                null,
                null,
                observedAt,
                CricketProvider.BIGBALLS,
                null);
    }
}
