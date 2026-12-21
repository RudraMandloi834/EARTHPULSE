package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.FeaturedLifecycle;
import com.earthpulse.api.cricket.model.FeaturedMatch;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the DB-first featured selection service. Uses the real
 * {@link CricketCacheService} so cache/invalidation behaviour is exercised
 * end-to-end, with repository and provider-health seams mocked. The service has
 * no provider or refresh dependency at all, so no provider call is even
 * representable on this path.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FeaturedMatchServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Mock
    private CricketMatchRepository matchRepository;
    @Mock
    private CricketTeamRepository teamRepository;
    @Mock
    private CricketSeriesRepository seriesRepository;
    @Mock
    private CricketProviderHealthService healthService;

    private CricketCacheService cacheService;
    private ObjectMapper objectMapper;
    private FeaturedMatchService service;
    private MutableClock cacheClock;

    @BeforeEach
    void setUp() {
        cacheClock = new MutableClock(Instant.parse("2026-12-15T09:00:00Z"));
        cacheService = new CricketCacheService(100, cacheClock);
        objectMapper = new ObjectMapper();
        service = new FeaturedMatchService(matchRepository, teamRepository, seriesRepository,
                healthService, cacheService, objectMapper, Clock.fixed(NOW, ZoneOffset.UTC));

        lenient().when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(health("UP")));
        lenient().when(healthService.findHealth(CricketProvider.HIGHLIGHTLY)).thenReturn(Optional.of(health("UP")));
        lenient().when(teamRepository.findAllById(any())).thenReturn(List.of());
        lenient().when(seriesRepository.findById(anyString())).thenReturn(Optional.empty());
    }

    private static CricketProviderHealthEntity health(String status) {
        CricketProviderHealthEntity entity = new CricketProviderHealthEntity();
        entity.setStatus(status);
        return entity;
    }

    private static CricketMatchEntity matchEntity(String id,
                                                  String status,
                                                  String phase,
                                                  OffsetDateTime scheduledAt,
                                                  String series,
                                                  String scope,
                                                  String category,
                                                  String indiaCategory,
                                                  boolean indiaMatch) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider("BIGBALLS");
        entity.setProviderId("provider-" + id);
        entity.setPrimaryProvider("BIGBALLS");
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setFormat("ODI");
        entity.setSeries(series);
        entity.setSeriesId("series-" + id);
        entity.setVenue("M Chinnaswamy Stadium, Bengaluru");
        entity.setHeadline("Sri Lanka vs India");
        entity.setHomeTeamId("team-lk");
        entity.setAwayTeamId("team-in");
        entity.setCategory(category);
        entity.setScope(scope);
        entity.setIndiaMatch(indiaMatch);
        entity.setIndiaCategory(indiaCategory);
        entity.setScheduledAt(scheduledAt);
        entity.setCreatedAt(NOW.minus(Duration.ofHours(6)));
        entity.setUpdatedAt(NOW.minus(Duration.ofMinutes(2)));
        return entity;
    }

    private static CricketMatchEntity indiaOdi(String id, Duration offsetFromNow) {
        return matchEntity(id, "SCHEDULED", "NOT_STARTED", NOW.plus(offsetFromNow).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "INTERNATIONAL", "MENS", "MENS_INTERNATIONAL", true);
    }

    private void teamsJson(CricketMatchEntity entity) throws Exception {
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Sri Lanka", "SL", null),
                new TeamRef("India", "IND", null))));
    }

    // ------------------------------------------------------------------
    // Selection + DTO
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Selects the top-ranked candidate and returns the full approved DTO")
    void selectsTopRankedCandidate() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        CricketMatchEntity domestic = matchEntity("dom-t20", "SCHEDULED", "NOT_STARTED",
                NOW.plus(Duration.ofHours(3)).atOffset(ZoneOffset.UTC),
                "Vijay Hazare Trophy", "DOMESTIC", "MENS", "DOMESTIC_INDIA", true);
        teamsJson(domestic);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(domestic, india));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        assertThat(response.data()).isNotNull();
        FeaturedMatch featured = response.data();
        assertThat(featured.matchId()).isEqualTo("india-odi");
        assertThat(featured.format()).isNotNull();
        assertThat(featured.seriesName()).isEqualTo("Sri Lanka tour of India");
        assertThat(featured.seriesId()).isEqualTo("series-india-odi");
        assertThat(featured.venue()).contains("Chinnaswamy");
        assertThat(featured.scheduledAtUtc()).isNotNull();
        assertThat(featured.scheduledAtUtc().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(featured.displayTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(featured.displayTimezoneLabel()).isEqualTo("IST");
        assertThat(featured.matchStatus()).isEqualTo(CricketMatchStatus.SCHEDULED);
        assertThat(featured.lifecycleState()).isEqualTo(FeaturedLifecycle.UPCOMING);
        assertThat(featured.ranking().tier()).isEqualTo(FeaturedMatchRanker.TIER_INDIA_SENIOR_INTERNATIONAL);
        assertThat(featured.ranking().explanation()).contains("India senior international");
        assertThat(featured.homeTeam().name()).isEqualTo("Sri Lanka");
        assertThat(featured.awayTeam().name()).isEqualTo("India");
        // Unlicensed provider logos are never exposed.
        assertThat(featured.homeTeam().logoUrl()).isNull();
        assertThat(featured.awayTeam().logoUrl()).isNull();

        assertThat(response.dataStatus().availability()).isEqualTo("AVAILABLE");
        assertThat(response.dataStatus().providers()).containsExactly("BIGBALLS");
        assertThat(response.dataStatus().lastUpdatedAt()).isEqualTo(NOW.minus(Duration.ofMinutes(2)));
    }

    @Test
    @DisplayName("Active featured candidates require a recent authoritative status observation")
    void liveFeaturedRequiresRecentStatusObservation() throws Exception {
        CricketMatchEntity live = matchEntity("india-live", "LIVE", "LIVE",
                NOW.minus(Duration.ofMinutes(30)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "INTERNATIONAL", "MENS", "MENS_INTERNATIONAL", true);
        teamsJson(live);
        live.setStatusProvider("BIGBALLS");
        live.setStatusObservedAt(NOW.minus(Duration.ofMinutes(2)));
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of(live));

        FeaturedMatch featured = service.getFeaturedMatch().data();

        assertThat(featured).isNotNull();
        assertThat(featured.matchId()).isEqualTo("india-live");
        assertThat(featured.lifecycleState()).isEqualTo(FeaturedLifecycle.LIVE_NOW);
    }

    @Test
    @DisplayName("Stale active featured candidates are excluded even when updated_at is recent")
    void staleLiveCandidateIsExcluded() throws Exception {
        CricketMatchEntity staleLive = matchEntity("india-stale-live", "LIVE", "LIVE",
                NOW.minus(Duration.ofMinutes(30)).atOffset(ZoneOffset.UTC),
                "Sri Lanka tour of India", "INTERNATIONAL", "MENS", "MENS_INTERNATIONAL", true);
        teamsJson(staleLive);
        staleLive.setStatusProvider("HIGHLIGHTLY");
        staleLive.setStatusObservedAt(NOW.minus(Duration.ofHours(2)));
        staleLive.setUpdatedAt(NOW.minus(Duration.ofMinutes(2)));
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(staleLive));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().availability()).isEqualTo("EMPTY");
    }

    @Test
    @DisplayName("Series season is resolved from the linked series record when present")
    void resolvesSeriesSeason() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of(india));
        CricketSeriesEntity series = new CricketSeriesEntity();
        series.setId("series-india-odi");
        series.setName("Sri Lanka tour of India");
        series.setSeason(2026);
        when(seriesRepository.findById("series-india-odi")).thenReturn(Optional.of(series));

        assertThat(service.getFeaturedMatch().data().seriesSeason()).isEqualTo(2026);
    }

    // ------------------------------------------------------------------
    // Caching
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Serves the dedicated featured cache key and avoids repeated DB ranking")
    void cachesSelection() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(india));

        service.getFeaturedMatch();
        CricketResponse<FeaturedMatch> second = service.getFeaturedMatch();

        verify(matchRepository, times(1)).findFeaturedCandidates(any(), any(), anyCollection());
        assertThat(second.dataStatus().dataFreshness()).isEqualTo(CricketDataFreshness.CACHED);
    }

    @Test
    @DisplayName("invalidateMatchRelated drops the featured cache so the next read re-ranks")
    void invalidationThroughMatchRelated() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(india));

        service.getFeaturedMatch();
        // Simulates any persisted match change (local upsert or cross-instance event).
        cacheService.invalidateMatchRelated("some-other-match");
        service.getFeaturedMatch();

        verify(matchRepository, times(2)).findFeaturedCandidates(any(), any(), anyCollection());
    }

    // ------------------------------------------------------------------
    // Stale selection guards
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A stale cached selection whose match turned terminal is invalidated and re-ranked")
    void terminalSelectionReloads() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(india))
                .thenReturn(List.of());
        service.getFeaturedMatch();

        // Age the cached generation past the soft TTL (e.g. degraded providers):
        // the stale-served selection is re-checked against current DB state.
        cacheClock.advance(Duration.ofSeconds(30));
        CricketMatchEntity completed = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(completed);
        completed.setStatus("COMPLETED");
        completed.setMatchPhase("COMPLETED");
        when(matchRepository.findById("india-odi")).thenReturn(Optional.of(completed));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        verify(matchRepository, times(2)).findFeaturedCandidates(any(), any(), anyCollection());
        // Completed matches are never featured: the reload finds the pool empty
        // because the only row is terminal.
        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().availability()).isEqualTo("EMPTY");
    }

    @Test
    @DisplayName("A stale SCHEDULED selection that crossed the overdue grace is re-ranked")
    void overdueSelectionReloads() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofMinutes(-30));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection()))
                .thenReturn(List.of(india))
                .thenReturn(List.of());
        assertThat(service.getFeaturedMatch().data().lifecycleState())
                .isEqualTo(FeaturedLifecycle.AWAITING_CONFIRMATION);

        // The persisted row has since slipped past the platform overdue grace.
        cacheClock.advance(Duration.ofSeconds(30));
        when(matchRepository.findById("india-odi"))
                .thenReturn(Optional.of(indiaOdi("india-odi", Duration.ofHours(-4))));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();
        verify(matchRepository, times(2)).findFeaturedCandidates(any(), any(), anyCollection());
        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().availability()).isEqualTo("EMPTY");
    }

    // ------------------------------------------------------------------
    // Empty pool / degraded providers
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Empty candidate pool returns no payload with availability=EMPTY")
    void emptyPool() {
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of());

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().availability()).isEqualTo("EMPTY");
        assertThat(response.dataStatus().degraded()).isFalse();
        assertThat(response.dataStatus().dataFreshness()).isEqualTo(CricketDataFreshness.FRESH);
    }

    @Test
    @DisplayName("Down providers mark the empty payload UNAVAILABLE without inventing a fixture")
    void degradedEmptyPool() {
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of());
        when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(health("DOWN")));
        when(healthService.findHealth(CricketProvider.HIGHLIGHTLY)).thenReturn(Optional.of(health("DOWN")));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().degraded()).isTrue();
        assertThat(response.dataStatus().unavailableProviders()).containsExactly("BIGBALLS", "HIGHLIGHTLY");
        assertThat(response.dataStatus().dataFreshness()).isEqualTo(CricketDataFreshness.UNAVAILABLE);
        assertThat(response.dataStatus().availability()).isEqualTo("UNAVAILABLE");
    }

    @Test
    @DisplayName("Down providers degrade a non-empty payload without dropping verified data")
    void degradedWithPayload() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofHours(22));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of(india));
        when(healthService.findHealth(CricketProvider.HIGHLIGHTLY)).thenReturn(Optional.of(health("DOWN")));

        CricketResponse<FeaturedMatch> response = service.getFeaturedMatch();

        assertThat(response.data()).isNotNull();
        assertThat(response.dataStatus().degraded()).isTrue();
        assertThat(response.dataStatus().unavailableProviders()).containsExactly("HIGHLIGHTLY");
        assertThat(response.dataStatus().availability()).isEqualTo("AVAILABLE");
    }

    // ------------------------------------------------------------------
    // Lifecycle at response time
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Awaiting confirmation is surfaced when the start passed but play is unverified")
    void awaitingConfirmationLifecycle() throws Exception {
        CricketMatchEntity india = indiaOdi("india-odi", Duration.ofMinutes(-30));
        teamsJson(india);
        when(matchRepository.findFeaturedCandidates(any(), any(), anyCollection())).thenReturn(List.of(india));

        FeaturedMatch featured = service.getFeaturedMatch().data();
        assertThat(featured.lifecycleState()).isEqualTo(FeaturedLifecycle.AWAITING_CONFIRMATION);
        assertThat(featured.matchStatus()).isEqualTo(CricketMatchStatus.SCHEDULED);
    }

    /**
     * Controllable clock for the real cache service so tests can age a cached
     * generation past the soft TTL (STALE serve) without sleeping.
     */
    private static final class MutableClock extends Clock {

        private volatile Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
