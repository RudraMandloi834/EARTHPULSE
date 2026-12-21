package com.earthpulse.api.cricket.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketStatusAuthorityTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");

    @Test
    @DisplayName("Australia vs New Zealand dated 17 Dec 2026 is never LIVE on 21 Dec without a recent authoritative observation")
    void staleAustraliaNewZealandFixtureIsDowngraded() {
        CricketMatch match = aussieNz("STUMPS",
                Instant.parse("2026-12-17T10:00:00Z"), CricketProvider.HIGHLIGHTLY);

        CricketMatch verified = CricketStatusAuthority.verify(match, NOW);

        assertThat(verified.status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(verified.statusVerification()).isEqualTo(CricketStatusVerification.STALE);
        assertThat(verified.statusObservedAt()).isEqualTo(Instant.parse("2026-12-17T10:00:00Z"));
        assertThat(verified.statusProvider()).isEqualTo(CricketProvider.HIGHLIGHTLY);
        assertThat(verified.matchPhase()).isEqualTo("STUMPS");
        assertThat(CricketStatusAuthority.isConfirmedActive(verified, NOW)).isFalse();
    }

    @Test
    @DisplayName("Missing observation timestamp or provider is UNVERIFIED and never presented as active")
    void missingProvenanceIsUnverified() {
        CricketMatch noTimestamp = aussieNz("LIVE", null, CricketProvider.BIGBALLS);
        CricketMatch noProvider = aussieNz("LIVE", NOW.minusSeconds(60), null);

        assertThat(CricketStatusAuthority.verify(noTimestamp, NOW).status())
                .isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(CricketStatusAuthority.verify(noTimestamp, NOW).statusVerification())
                .isEqualTo(CricketStatusVerification.UNVERIFIED);
        assertThat(CricketStatusAuthority.verify(noProvider, NOW).status())
                .isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(CricketStatusAuthority.verify(noProvider, NOW).statusVerification())
                .isEqualTo(CricketStatusVerification.UNVERIFIED);
    }

    @Test
    @DisplayName("Future observations beyond tolerance are not trusted as confirmed live")
    void futureObservationIsUnverified() {
        CricketMatch future = aussieNz("LIVE", NOW.plusSeconds(600), CricketProvider.BIGBALLS);

        CricketMatch verified = CricketStatusAuthority.verify(future, NOW);

        assertThat(verified.status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(verified.statusVerification()).isEqualTo(CricketStatusVerification.UNVERIFIED);
    }

    @Test
    @DisplayName("Recent authoritative observation may genuinely confirm active play regardless of fixture date")
    void recentAuthoritativeObservationConfirmsActive() {
        CricketMatch confirmed = aussieNz("STUMPS", NOW.minusSeconds(120), CricketProvider.BIGBALLS);

        CricketMatch verified = CricketStatusAuthority.verify(confirmed, NOW);

        assertThat(verified.status()).isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(verified.statusVerification()).isEqualTo(CricketStatusVerification.CONFIRMED);
        assertThat(CricketStatusAuthority.isConfirmedActive(verified, NOW)).isTrue();
    }

    @Test
    @DisplayName("Terminal and scheduled statuses are not downgraded by the active-status window")
    void nonActiveStatusesAreUnaffected() {
        CricketMatch completed = new CricketMatch(
                "completed", "India vs Australia",
                List.of(new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null)),
                CricketMatchFormat.TEST, "Series", "Venue",
                OffsetDateTime.parse("2026-12-17T00:30:00Z"),
                CricketMatchStatus.COMPLETED, null, List.of(), false,
                CricketProvider.BIGBALLS, "COMPLETED",
                null, null, null, null, null, null, null,
                Instant.parse("2026-12-17T10:00:00Z"), CricketProvider.BIGBALLS, null);
        CricketMatch scheduled = aussieNz("SCHEDULED", null, null);

        assertThat(CricketStatusAuthority.verify(completed, NOW).status())
                .isEqualTo(CricketMatchStatus.COMPLETED);
        assertThat(CricketStatusAuthority.verify(completed, NOW).statusVerification())
                .isEqualTo(CricketStatusVerification.CONFIRMED);
        assertThat(CricketStatusAuthority.verify(scheduled, NOW).status())
                .isEqualTo(CricketMatchStatus.SCHEDULED);
        assertThat(CricketStatusAuthority.verify(scheduled, NOW).statusVerification())
                .isEqualTo(CricketStatusVerification.CONFIRMED);
    }

    private CricketMatch aussieNz(String status, Instant observedAt, CricketProvider provider) {
        return new CricketMatch(
                "8663b145-14d8-4107-83dc-e8ad4e27603e",
                "Australia vs New Zealand",
                List.of(new TeamRef("Australia", "AUS", null), new TeamRef("New Zealand", "NZ", null)),
                CricketMatchFormat.TEST,
                "Australia tour of New Zealand",
                "Adelaide Oval",
                OffsetDateTime.parse("2026-12-17T00:30:00Z"),
                CricketMatchStatus.valueOf(status),
                null,
                List.of(),
                true,
                provider,
                status,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                observedAt,
                provider,
                null);
    }
}
