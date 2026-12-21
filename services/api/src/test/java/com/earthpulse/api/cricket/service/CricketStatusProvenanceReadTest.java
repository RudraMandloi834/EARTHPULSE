package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Deterministic-clock read-path tests for status provenance enforcement.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CricketStatusProvenanceReadTest {

    private static final Instant NOW = Instant.parse("2026-12-21T00:00:00Z");
    private static final String STALE_ID = "8663b145-14d8-4107-83dc-e8ad4e27603e";
    private static final String FRESH_ID = "fresh-live-match";

    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketLiveStateRepository liveStateRepository;
    @Mock private CricketMatchRefreshService refreshService;
    @Mock private CricketProviderHealthService healthService;

    private CricketMatchReadService readService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        readService = new CricketMatchReadService(
                matchRepository,
                liveStateRepository,
                new CricketCacheService(64, clock),
                refreshService,
                healthService,
                objectMapper,
                null,
                clock);
        lenient().when(healthService.findHealth(any())).thenReturn(Optional.empty());
        lenient().when(liveStateRepository.findByMatchIdOrderByInningsIdAsc(anyString()))
                .thenReturn(List.of());
        lenient().when(matchRepository.queryMatchesForStatuses(any(), any(), anyInt()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.queryMatches(any(), any(), anyInt()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList()))
                .thenReturn(List.of());
    }

    @Test
    @DisplayName("Stale Australia vs New Zealand STUMPS row is excluded from LIVE and downgraded to UNKNOWN")
    void staleActiveRowsExcludedFromLiveAndDowngraded() throws Exception {
        CricketMatchEntity stale = aussieNzEntity(
                STALE_ID, "STUMPS", "STUMPS",
                Instant.parse("2026-12-17T10:00:00Z"), "HIGHLIGHTLY");
        CricketMatchEntity fresh = aussieNzEntity(
                FRESH_ID, "LIVE", "LIVE",
                NOW.minus(Duration.ofMinutes(5)), "BIGBALLS");
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(fresh));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList())).thenReturn(List.of(stale));
        when(matchRepository.findAllByOrderByScheduledAtAsc()).thenReturn(List.of(stale, fresh));
        when(matchRepository.findById(STALE_ID)).thenReturn(Optional.of(stale));
        when(matchRepository.findById(FRESH_ID)).thenReturn(Optional.of(fresh));

        var live = readService.getLive(5);
        assertThat(live.data()).extracting(CricketMatch::id).containsExactly(FRESH_ID);
        assertThat(live.data().get(0).statusVerification()).isEqualTo(CricketStatusVerification.CONFIRMED);

        var staleDetail = readService.getMatch(STALE_ID);
        assertThat(staleDetail.data().match().status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(staleDetail.data().match().statusVerification())
                .isEqualTo(CricketStatusVerification.STALE);
        assertThat(staleDetail.data().match().statusObservedAt())
                .isEqualTo(Instant.parse("2026-12-17T10:00:00Z"));
        assertThat(staleDetail.data().match().statusProvider()).isEqualTo(CricketProvider.HIGHLIGHTLY);
        assertThat(staleDetail.dataStatus().stale()).isTrue();

        var stumps = readService.getMatches(CricketMatchStatus.STUMPS, 5);
        // Stale STUMPS row must be downgraded and omitted; a fresh LIVE row may
        // still appear because STUMPS queries include active-play rows.
        assertThat(stumps.data()).extracting(CricketMatch::id).doesNotContain(STALE_ID);

        var all = readService.getMatches(null, 5);
        assertThat(all.data()).extracting(CricketMatch::id).containsExactlyInAnyOrder(STALE_ID, FRESH_ID);
        CricketMatch downgraded = all.data().stream()
                .filter(match -> match.id().equals(STALE_ID)).findFirst().orElseThrow();
        assertThat(downgraded.status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(downgraded.statusVerification()).isEqualTo(CricketStatusVerification.STALE);
        assertThat(all.dataStatus().stale()).isTrue();
    }

    @Test
    @DisplayName("A genuinely confirmed recent provider observation remains LIVE on the same read path")
    void recentAuthoritativeObservationIsConfirmedLive() throws Exception {
        CricketMatchEntity fresh = aussieNzEntity(
                STALE_ID, "LIVE", "LIVE",
                NOW.minus(Duration.ofMinutes(2)), "BIGBALLS");
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(fresh));

        var live = readService.getLive(5);

        assertThat(live.data()).extracting(CricketMatch::id).containsExactly(STALE_ID);
        assertThat(live.data().get(0).status()).isEqualTo(CricketMatchStatus.LIVE);
        assertThat(live.data().get(0).statusVerification())
                .isEqualTo(CricketStatusVerification.CONFIRMED);
        assertThat(live.data().get(0).statusProvider()).isEqualTo(CricketProvider.BIGBALLS);
    }

    private CricketMatchEntity aussieNzEntity(String id, String status, String phase,
                                               Instant observedAt, String provider) throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(provider);
        entity.setProviderId("provider-" + id);
        entity.setPrimaryProvider(provider);
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setFormat("TEST");
        entity.setSeries("Australia tour of New Zealand");
        entity.setVenue("Adelaide Oval");
        entity.setHeadline("Australia vs New Zealand");
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Australia", "AUS", null), new TeamRef("New Zealand", "NZ", null))));
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-17T00:30:00Z"));
        entity.setStatusProvider(provider);
        entity.setStatusObservedAt(observedAt);
        entity.setCreatedAt(Instant.parse("2026-12-16T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-12-20T11:18:00Z"));
        return entity;
    }
}
