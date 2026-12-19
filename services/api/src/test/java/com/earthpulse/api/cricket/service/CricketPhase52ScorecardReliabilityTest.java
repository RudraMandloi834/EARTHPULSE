package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketExtras;
import com.earthpulse.api.cricket.model.CricketFallOfWicket;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketPartnership;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.quota.CricketQuotaExceededException;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 5.2 — completed scorecard reliability regression coverage.
 *
 * <p>These tests pin the fixes that keep completed scorecards truthful and
 * stable: provider-supplied totals only, unknown fields preserved as null,
 * partial provider payloads unable to overwrite richer stored cards,
 * idempotent refresh writes, honest handling of unavailable/quota responses,
 * and long bounded backoff for confirmed-unavailable scorecards.</p>
 */
@SpringBootTest
@Transactional
class CricketPhase52ScorecardReliabilityTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketStandingRepository standingRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketDiscoveryCheckpointRepository checkpointRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private CricketConflictService conflictService;
    @Autowired private CricketTeamIdentityService teamIdentityService;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Provider-supplied totals are mapped and every omitted field stays null (never derived)")
    void suppliedTotalsMappedAndUnknownsStayNull() throws Exception {
        CricketMatchEntity match = insertMatch("p52-partial", "bb-p52-partial",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-partial")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-partial",
                List.of(new BigBallsInningsDto(1, null, null,
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", 55, 32, 6, 3, "171.8", "caught", null)),
                        List.of(), null, null, null, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false)));

        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null);

        var outcome = refreshService.refreshScorecard(match.getId());

        CricketScorecard card = outcome.value();
        assertThat(card.availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(card.innings()).hasSize(1);
        CricketInnings innings = card.innings().get(0);
        // Provider omitted the innings total/overs: they must not be derived.
        assertThat(innings.runs()).isNull();
        assertThat(innings.wickets()).isNull();
        assertThat(innings.overs()).isNull();
        assertThat(innings.extras()).isNull();
        assertThat(innings.fallOfWickets()).isNullOrEmpty();
        assertThat(innings.partnerships()).isNullOrEmpty();
        // No fabricated team label: falls back to the innings ordinal.
        assertThat(innings.teamName()).isEqualTo("Innings 1");
        // Supplied batting rows are preserved verbatim.
        assertThat(innings.batting()).hasSize(1);
        assertThat(innings.batting().get(0).runs()).isEqualTo(55);
    }

    @Test
    @DisplayName("A poorer partial AVAILABLE payload cannot overwrite a richer stored scorecard")
    void partialAvailableRefreshCannotOverwriteRicherStoredCard() throws Exception {
        CricketMatchEntity match = insertMatch("p52-richer", "bb-p52-richer",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        storeScorecard("p52-richer", CricketAvailability.AVAILABLE,
                List.of(innings("India", 180, 4, "Rohit", 55),
                        innings("Australia", 172, 9, "Warner", 61)));

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-richer")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-richer",
                List.of(new BigBallsInningsDto(1, "India", null,
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", 55, 32, 6, 3, "171.8", "not out", null)),
                        List.of(), null, null, null, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false)));

        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null);

        var outcome = refreshService.refreshScorecard(match.getId());

        assertThat(outcome.stale()).isTrue();
        assertThat(outcome.value().innings()).hasSize(2);
        CricketScorecardEntity stored = scorecardRepository.findById("p52-richer").orElseThrow();
        List<CricketInnings> storedInnings = objectMapper.readValue(stored.getInnings(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, CricketInnings.class));
        assertThat(storedInnings).hasSize(2);
        assertThat(storedInnings.get(1).teamName()).isEqualTo("Australia");
    }

    @Test
    @DisplayName("Re-refreshing an unchanged completed scorecard is idempotent (no write, no event)")
    void repeatRefreshOfUnchangedCardIsIdempotent() throws Exception {
        CricketMatchEntity match = insertMatch("p52-idem", "bb-p52-idem",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-idem")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-idem",
                List.of(new BigBallsInningsDto(1, "India", null,
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", 55, 32, 6, 3, "171.8", "caught", null)),
                        List.of(), "20.0", 180, 4, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false)));

        CricketChangePublisher publisher = mock(CricketChangePublisher.class);
        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP, publisher, null);

        refreshService.refreshScorecard(match.getId());

        // Pin a marker updatedAt; a true idempotent re-refresh must not rewrite it.
        Instant marker = Instant.parse("2000-01-01T00:00:00Z");
        CricketScorecardEntity first = scorecardRepository.findById("p52-idem").orElseThrow();
        first.setUpdatedAt(marker);
        scorecardRepository.saveAndFlush(first);

        refreshService.refreshScorecard(match.getId());

        CricketScorecardEntity after = scorecardRepository.findById("p52-idem").orElseThrow();
        assertThat(after.getUpdatedAt()).isEqualTo(marker);
        assertThat(after.getAvailability()).isEqualTo("AVAILABLE");
        verify(publisher, times(1)).scorecardChanged(any(), eq(CricketProvider.BIGBALLS), any());
        verify(publisher, times(1)).matchChanged(any(), any(), eq(CricketProvider.BIGBALLS), any(), any());
    }

    @Test
    @DisplayName("A locally exhausted quota is served from storage without a provider failure or permanent mark")
    void quotaExhaustionDoesNotPoisonHealthOrMarkPermanent() throws Exception {
        CricketMatchEntity match = insertMatch("p52-quota", "bb-p52-quota",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        storeScorecard("p52-quota", CricketAvailability.AVAILABLE,
                List.of(innings("India", 180, 4, "Rohit", 55)));

        CricketProviderHealthService health = mock(CricketProviderHealthService.class);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        java.util.concurrent.atomic.AtomicBoolean budgetSpent = new java.util.concurrent.atomic.AtomicBoolean(false);
        CricketQuotaGuard exhausted = new CricketQuotaGuard() {
            @Override public void acquire(CricketProvider provider, boolean priority) {
                budgetSpent.set(true);
                throw new CricketQuotaExceededException(provider);
            }
            @Override public boolean hasNormalBudget(CricketProvider provider) {
                return !budgetSpent.get();
            }
            @Override public void recordSuccess(CricketProvider provider) { }
            @Override public void recordFailure(CricketProvider provider, boolean rateLimited) { }
        };
        CricketDiscoveryCheckpointService checkpoints = new CricketDiscoveryCheckpointService(checkpointRepository);
        CricketMatchRefreshService refreshService = refreshService(bbClient, exhausted,
                CricketChangePublisher.NO_OP, health, checkpoints);

        var outcome = refreshService.refreshScorecard(match.getId());
        assertThat(outcome.value().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(outcome.stale()).isTrue();
        verify(health, never()).markFailure(eq(CricketProvider.BIGBALLS), anyString());

        // Recovery must stop at the exhausted budget without writing a permanent
        // unavailability checkpoint or querying the provider again.
        var report = refreshService.recoverCompletedScorecards(10);
        assertThat(report.bigBallsAttempts()).isZero();
        assertThat(report.unexpectedFailures()).isZero();
        verify(bbClient, never()).fetchScorecard(anyString());
        assertThat(checkpointRepository.findById("sc:unavail:p52-quota")).isEmpty();
    }

    @Test
    @DisplayName("Confirmed-unavailable scorecards back off long instead of retrying every few hours")
    void confirmedUnavailableBacksOffLong() throws Exception {
        Instant now = Instant.parse("2026-01-15T00:00:00Z");
        insertMatch("p52-backoff", "bb-p52-backoff", OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-backoff")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-backoff", List.of(), new BigBallsScorecardMetaDto(false, "stored", false)));

        CricketDiscoveryCheckpointService checkpoints = new CricketDiscoveryCheckpointService(checkpointRepository);
        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null, checkpoints, java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));

        var first = refreshService.recoverCompletedScorecards(10);
        refreshService.recoverCompletedScorecards(10);

        verify(bbClient, times(1)).fetchScorecard("bb-p52-backoff");
        assertThat(first.confirmedUnavailable()).isGreaterThanOrEqualTo(1);
        CricketDiscoveryCheckpointEntity cp = checkpointRepository.findById("sc:unavail:p52-backoff").orElseThrow();
        assertThat(cp.getLastStatus()).isEqualTo(CricketDiscoveryCheckpointService.STATUS_UNAVAILABLE_UNSUPPORTED);
        assertThat(cp.getNextRunAt()).isAfter(now.plus(Duration.ofDays(29)));
    }

    @Test
    @DisplayName("A stored AVAILABLE card without usable innings is served as unavailable, not as empty success")
    void storedAvailableEmptyInningsIsNotServedAsAvailable() throws Exception {
        insertMatch("p52-empty", "bb-p52-empty", OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        CricketScorecardEntity empty = new CricketScorecardEntity();
        empty.setMatchId("p52-empty");
        empty.setAvailability(CricketAvailability.AVAILABLE.toDbValue());
        empty.setInnings("[]");
        empty.setUpdatedAt(Instant.parse("2020-01-01T00:00:00Z"));
        scorecardRepository.saveAndFlush(empty);

        CricketMatchRefreshService refreshService = mock(CricketMatchRefreshService.class);
        CricketScorecardService scorecardService = new CricketScorecardService(
                matchRepository, scorecardRepository, mappingService, new CricketCacheService(64),
                refreshService, mock(CricketProviderHealthService.class), objectMapper);

        var response = scorecardService.getScorecard("p52-empty");

        assertThat(response.data().availability()).isEqualTo(CricketAvailability.UNAVAILABLE_ON_PROVIDER);
        assertThat(response.data().innings()).isEmpty();
    }

    @Test
    @DisplayName("Equal-row-count payload that omits populated fields preserves stored totals, extras, FOW and partnerships")
    void equalRowCountOmittedFieldsPreserved() throws Exception {
        CricketMatchEntity match = insertMatch("p52-equalrows", "bb-p52-equalrows",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        CricketInnings rich = new CricketInnings("India", "50.0", 320, 6,
                List.of(new CricketBattingEntry("Rohit", 120, 110, "109.1", 10, 4, "caught"),
                        new CricketBattingEntry("Kohli", 85, 70, "121.4", 6, 2, "not out")),
                List.of(),
                new CricketExtras(18, 2, 5, 8, 3, 0),
                List.of(new CricketFallOfWicket(1, "Rohit", 150, "25.3")),
                List.of(new CricketPartnership(1, "Rohit", "Kohli", 150, 160)));
        storeScorecard("p52-equalrows", CricketAvailability.AVAILABLE, List.of(rich),
                Instant.parse("2025-06-01T00:00:00Z"));

        // Same number of innings and batting rows, but every previously
        // populated field is omitted by the provider.
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-equalrows")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-equalrows",
                List.of(new BigBallsInningsDto(1, "India", null,
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", null, null, null, null, null, null, null),
                                new BigBallsBattingRowDto("p-2", "Kohli", null, null, null, null, null, null, null)),
                        List.of(), null, null, null, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false)));

        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null);
        var outcome = refreshService.refreshScorecard(match.getId());

        assertThat(outcome.value().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(outcome.stale()).isTrue();
        CricketInnings merged = outcome.value().innings().get(0);
        assertThat(merged.runs()).isEqualTo(320);
        assertThat(merged.wickets()).isEqualTo(6);
        assertThat(merged.overs()).isEqualTo("50.0");
        assertThat(merged.extras()).isEqualTo(rich.extras());
        assertThat(merged.fallOfWickets()).hasSize(1);
        assertThat(merged.partnerships()).hasSize(1);
        // Richer stored batting rows are preserved rather than degraded.
        assertThat(merged.batting()).hasSize(2);
        assertThat(merged.batting().get(0).runs()).isEqualTo(120);
        assertThat(merged.batting().get(1).runs()).isEqualTo(85);
    }

    @Test
    @DisplayName("An older provider response is rejected and the stored card kept whole")
    void olderProviderResponseRejected() throws Exception {
        CricketMatchEntity match = insertMatch("p52-older", "bb-p52-older",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        Instant storedAt = Instant.parse("2025-06-01T00:00:00Z");
        storeScorecard("p52-older", CricketAvailability.AVAILABLE,
                List.of(innings("India", 180, 4, "Rohit", 55)), storedAt);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-older")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-older",
                List.of(new BigBallsInningsDto(1, "India", null,
                        List.of(new BigBallsBattingRowDto("p-9", "New", 99, 50, 5, 2, "150.0", "caught", null)),
                        List.of(), "20.0", 200, 5, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false, "2020-01-01T00:00:00Z")));

        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null);
        var outcome = refreshService.refreshScorecard(match.getId());

        assertThat(outcome.stale()).isTrue();
        assertThat(outcome.value().innings()).hasSize(1);
        assertThat(outcome.value().innings().get(0).runs()).isEqualTo(180);
        CricketScorecardEntity stored = scorecardRepository.findById("p52-older").orElseThrow();
        assertThat(stored.getUpdatedAt()).isEqualTo(storedAt);
    }

    @Test
    @DisplayName("An equal provider timestamp cannot establish freshness and falls back to field preservation")
    void equalProviderTimestampFallsBackToPreservation() throws Exception {
        CricketMatchEntity match = insertMatch("p52-equalts", "bb-p52-equalts",
                OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        Instant same = Instant.parse("2025-06-01T00:00:00Z");
        storeScorecard("p52-equalts", CricketAvailability.AVAILABLE,
                List.of(innings("India", 180, 4, "Rohit", 55)), same);

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-equalts")).thenReturn(new BigBallsScorecardResponseDto(
                "bb-p52-equalts",
                List.of(new BigBallsInningsDto(1, "India", null,
                        List.of(new BigBallsBattingRowDto("p-1", "Rohit", 55, 32, 6, 3, "171.8", "caught", null)),
                        List.of(), null, null, null, null, null, null)),
                new BigBallsScorecardMetaDto(true, "stored", false, same.toString())));

        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null);
        var outcome = refreshService.refreshScorecard(match.getId());

        assertThat(outcome.value().innings().get(0).runs()).isEqualTo(180);
        assertThat(outcome.value().innings().get(0).wickets()).isEqualTo(4);
        assertThat(outcome.stale()).isTrue();
    }

    @Test
    @DisplayName("An unexpected runtime failure is counted separately and never marked permanently unavailable")
    void unexpectedRuntimeFailureIsNotConfirmedUnavailable() throws Exception {
        insertMatch("p52-runtime", "bb-p52-runtime", OffsetDateTime.parse("2025-01-01T10:00:00Z"));
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(bbClient.fetchScorecard("bb-p52-runtime")).thenThrow(new IllegalStateException("boom"));

        CricketDiscoveryCheckpointService checkpoints = new CricketDiscoveryCheckpointService(checkpointRepository);
        CricketMatchRefreshService refreshService = refreshService(bbClient, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, null, checkpoints);

        var report = refreshService.recoverCompletedScorecards(10);

        assertThat(report.unexpectedFailures()).isGreaterThanOrEqualTo(1);
        assertThat(report.confirmedUnavailable()).isZero();
        assertThat(checkpointRepository.findById("sc:unavail:p52-runtime")).isEmpty();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private CricketMatchRefreshService refreshService(BigBallsCricketClient bbClient,
                                                      CricketQuotaGuard quotaGuard,
                                                      CricketChangePublisher publisher,
                                                      CricketProviderHealthService health) {
        return refreshService(bbClient, quotaGuard, publisher, health, null, java.time.Clock.systemUTC());
    }

    private CricketMatchRefreshService refreshService(BigBallsCricketClient bbClient,
                                                      CricketQuotaGuard quotaGuard,
                                                      CricketChangePublisher publisher,
                                                      CricketProviderHealthService health,
                                                      CricketDiscoveryCheckpointService checkpoints) {
        return refreshService(bbClient, quotaGuard, publisher, health, checkpoints, java.time.Clock.systemUTC());
    }

    private CricketMatchRefreshService refreshService(BigBallsCricketClient bbClient,
                                                      CricketQuotaGuard quotaGuard,
                                                      CricketChangePublisher publisher,
                                                      CricketProviderHealthService health,
                                                      CricketDiscoveryCheckpointService checkpoints,
                                                      java.time.Clock clock) {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        CricketMatchRefreshService service = new CricketMatchRefreshService(
                registry, mappingService, conflictService,
                health == null ? mock(CricketProviderHealthService.class) : health,
                new CricketCacheService(64), matchRepository, liveStateRepository, scorecardRepository,
                seriesRepository, standingRepository, playerRepository,
                objectMapper, quotaGuard, publisher, teamIdentityService, seriesMappingRepository,
                Runnable::run, clock);
        if (checkpoints != null) {
            service.setCheckpointService(checkpoints);
        }
        return service;
    }

    private CricketMatchEntity insertMatch(String id, String providerId, OffsetDateTime scheduledAt) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("BIGBALLS");
        e.setProviderId(providerId);
        e.setPrimaryProvider("BIGBALLS");
        e.setStatus("COMPLETED");
        e.setMatchPhase("COMPLETED");
        e.setFormat("T20I");
        e.setSeries("T20I Cricket");
        e.setHeadline("India vs Australia");
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("India", null, null), new TeamRef("Australia", null, null))));
        e.setHomeTeamId("team-in-india-mens-senior");
        e.setAwayTeamId("team-au-australia-mens-senior");
        e.setScheduledAt(scheduledAt);
        e.setUpdatedAt(Instant.now());
        return matchRepository.saveAndFlush(e);
    }

    private void storeScorecard(String matchId, CricketAvailability availability, List<CricketInnings> innings)
            throws Exception {
        storeScorecard(matchId, availability, innings, Instant.now());
    }

    private void storeScorecard(String matchId, CricketAvailability availability, List<CricketInnings> innings,
                                Instant updatedAt) throws Exception {
        CricketScorecardEntity entity = new CricketScorecardEntity();
        entity.setMatchId(matchId);
        entity.setAvailability(availability.toDbValue());
        entity.setInnings(objectMapper.writeValueAsString(innings));
        entity.setUpdatedAt(updatedAt);
        scorecardRepository.saveAndFlush(entity);
    }

    private CricketInnings innings(String team, Integer runs, Integer wickets, String batter, Integer batterRuns) {
        return new CricketInnings(team, "20.0", runs, wickets,
                List.of(new CricketBattingEntry(batter, batterRuns, 30, "120.0", 4, 2, "caught", null)),
                List.of(), null, List.of(), List.of());
    }
}
