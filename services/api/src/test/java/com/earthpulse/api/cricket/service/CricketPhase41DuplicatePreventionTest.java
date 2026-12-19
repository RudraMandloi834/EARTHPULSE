package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 4.1 regression suite covering same-provider duplicate prevention,
 * doubleheader/competition/format/gender/canonical-team safeguards, idempotent
 * repeated ingestion, ambiguity holdback, and orphan-safe mapping reconciliation.
 */
@ExtendWith(MockitoExtension.class)
class CricketPhase41DuplicatePreventionTest {

    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketProviderMappingRepository mappingRepository;
    @Mock private CricketConflictService conflictService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CricketTeamIdentityService teamIdentityService;
    private CricketProviderMappingService service;

    @BeforeEach
    void setUp() {
        teamIdentityService = CricketTeamIdentityService.inMemoryFallback();
        service = new CricketProviderMappingService(
                matchRepository, mappingRepository, conflictService, objectMapper, teamIdentityService);
        lenient().when(mappingRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(mappingRepository.findByInternalId(anyString())).thenReturn(List.of());
        lenient().when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of());
        lenient().when(mappingRepository.save(any(CricketProviderMappingEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        lenient().when(matchRepository.save(any(CricketMatchEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("1. Same Big Balls fixture arriving under two different provider IDs resolves to the existing canonical match")
    void sameBigBallsFixtureUnderTwoProviderIds() throws Exception {
        CricketMatchEntity canonical = match("bb-canon-1", "BIGBALLS", "bb-uuid-1",
                "team-in-india-mens-senior", "team-au-australia-mens-senior",
                "India", "Australia", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "India tour of Australia", "Adelaide Oval");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(canonical));

        MatchIdentity duplicateIncoming = new MatchIdentity(
                List.of("India", "Australia"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T08:30:00Z"),
                "India tour of Australia",
                List.of("team-in-india-mens-senior", "team-au-australia-mens-senior"),
                "MENS", "INTERNATIONAL", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-uuid-2", duplicateIncoming);

        assertThat(resolved).isEqualTo("bb-canon-1");
        ArgumentCaptor<CricketProviderMappingEntity> savedCap = ArgumentCaptor.forClass(CricketProviderMappingEntity.class);
        verify(mappingRepository).save(savedCap.capture());
        assertThat(savedCap.getValue().getProvider()).isEqualTo("BIGBALLS");
        assertThat(savedCap.getValue().getProviderId()).isEqualTo("bb-uuid-2");
        assertThat(savedCap.getValue().getInternalId()).isEqualTo("bb-canon-1");
        assertThat(savedCap.getValue().getEvidence()).contains("same_provider_duplicate_candidate");
    }

    @Test
    @DisplayName("2. Same Highlightly fixture arriving under two different provider IDs resolves to the existing canonical match")
    void sameHighlightlyFixtureUnderTwoProviderIds() throws Exception {
        CricketMatchEntity canonical = match("hl-canon-1", "HIGHLIGHTLY", "hl-54091592",
                "team-sydney-thunder", "team-adelaide-strikers",
                "Sydney Thunder", "Adelaide Strikers", "2026-12-16T08:15:00Z", "T20", "MENS", "FRANCHISE",
                "Big Bash League", "Manuka Oval, Canberra");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(canonical));

        MatchIdentity duplicateIncoming = new MatchIdentity(
                List.of("Sydney Thunder", "Adelaide Strikers"),
                CricketMatchFormat.T20,
                OffsetDateTime.parse("2026-12-16T08:15:00Z"),
                "Big Bash League",
                List.of("team-sydney-thunder", "team-adelaide-strikers"),
                "MENS", "FRANCHISE", "Manuka Oval");

        String resolved = service.resolveInternalId(CricketProvider.HIGHLIGHTLY, "hl-99999999", duplicateIncoming);

        assertThat(resolved).isEqualTo("hl-canon-1");
        verify(conflictService, never()).recordMappingAmbiguity(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("3. Big Balls and Highlightly representing the same match continue to reconcile cross-provider")
    void crossProviderMatchingPreserved() throws Exception {
        CricketMatchEntity hlExisting = match("cross-1", "HIGHLIGHTLY", "hl-100",
                "team-in-india-mens-senior", "team-lk-sri-lanka-mens-senior",
                "Sri Lanka", "India", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "Sri Lanka in India", "M Chinnaswamy Stadium");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(hlExisting));

        MatchIdentity bbIncoming = new MatchIdentity(
                List.of("Sri Lanka", "India"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T08:30:00Z"),
                "Sri Lanka tour of India",
                List.of("team-lk-sri-lanka-mens-senior", "team-in-india-mens-senior"),
                "MENS", "INTERNATIONAL", "M Chinnaswamy Stadium, Bengaluru");

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-sl-ind-2", bbIncoming);

        assertThat(resolved).isEqualTo("cross-1");
    }

    @Test
    @DisplayName("4. Reversed home/away ordering merges cleanly for both same-provider and cross-provider duplicates")
    void reversedHomeAwayOrderingMatches() throws Exception {
        CricketMatchEntity existing = match("rev-canon-1", "BIGBALLS", "bb-rev-1",
                "team-in-dom-punjab", "team-in-dom-delhi",
                "Punjab", "Delhi", "2026-12-21T03:30:00Z", "ODI", "MENS", "DOMESTIC",
                "Vijay Hazare Trophy", null);
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(existing));

        MatchIdentity swappedIncoming = new MatchIdentity(
                List.of("Delhi", "Punjab"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-21T03:30:00Z"),
                "ODI Cricket",
                List.of("team-in-dom-delhi", "team-in-dom-punjab"),
                "MENS", "DOMESTIC", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-rev-2", swappedIncoming);

        assertThat(resolved).isEqualTo("rev-canon-1");
    }

    @Test
    @DisplayName("5. Genuine same-day doubleheaders (>= 3h separation) never merge")
    void genuineDoubleheaderPreserved() throws Exception {
        CricketMatchEntity afternoonMatch = match("dh-1", "BIGBALLS", "bb-dh-1",
                "team-in-fran-mi", "team-in-fran-csk",
                "Mumbai Indians", "Chennai Super Kings", "2026-12-16T10:00:00Z", "T20", "MENS", "FRANCHISE",
                "IPL", "Wankhede Stadium");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(afternoonMatch));

        MatchIdentity eveningMatch = new MatchIdentity(
                List.of("Mumbai Indians", "Chennai Super Kings"),
                CricketMatchFormat.T20,
                OffsetDateTime.parse("2026-12-16T14:30:00Z"),
                "IPL",
                List.of("team-in-fran-mi", "team-in-fran-csk"),
                "MENS", "FRANCHISE", "Wankhede Stadium");

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-dh-2", eveningMatch);

        assertThat(resolved).isNotEqualTo("dh-1");
        verify(conflictService, never()).recordMappingAmbiguity(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("6. Same teams playing in different competitions never merge")
    void sameTeamsDifferentCompetitionsPreserved() throws Exception {
        CricketMatchEntity vijayHazare = match("comp-1", "BIGBALLS", "bb-comp-1",
                "team-in-dom-mumbai", "team-in-dom-delhi",
                "Mumbai", "Delhi", "2026-12-16T08:00:00Z", "ODI", "MENS", "DOMESTIC",
                "Vijay Hazare Trophy", null);
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(vijayHazare));

        MatchIdentity deodharTrophy = new MatchIdentity(
                List.of("Mumbai", "Delhi"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T08:00:00Z"),
                "Deodhar Trophy",
                List.of("team-in-dom-mumbai", "team-in-dom-delhi"),
                "MENS", "DOMESTIC", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-comp-2", deodharTrophy);

        assertThat(resolved).isNotEqualTo("comp-1");
    }

    @Test
    @DisplayName("7. Different formats or gender/age categories at identical kickoffs never merge")
    void differentFormatsOrGendersNeverMerge() throws Exception {
        CricketMatchEntity mensOdi = match("fmt-1", "BIGBALLS", "bb-fmt-odi",
                "team-in-india-mens-senior", "team-gb-england-mens-senior",
                "India", "England", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "England tour of India", null);
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(mensOdi));

        MatchIdentity mensT20i = new MatchIdentity(
                List.of("India", "England"),
                CricketMatchFormat.T20I,
                OffsetDateTime.parse("2026-12-16T08:30:00Z"),
                "England tour of India",
                List.of("team-in-india-mens-senior", "team-gb-england-mens-senior"),
                "MENS", "INTERNATIONAL", null);
        assertThat(service.resolveInternalId(CricketProvider.BIGBALLS, "bb-fmt-t20i", mensT20i))
                .isNotEqualTo("fmt-1");

        MatchIdentity womensOdi = new MatchIdentity(
                List.of("India Women", "England Women"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T08:30:00Z"),
                "England Women tour of India",
                List.of("team-in-india-womens-senior", "team-gb-england-womens-senior"),
                "WOMENS", "INTERNATIONAL", null);
        assertThat(service.resolveInternalId(CricketProvider.BIGBALLS, "bb-fmt-women", womensOdi))
                .isNotEqualTo("fmt-1");
    }

    @Test
    @DisplayName("8. Similar team names resolving to distinct canonical teams never merge")
    void similarNamesDifferentCanonicalTeamsNeverMerge() throws Exception {
        CricketMatchEntity domesticTitans = match("sim-1", "BIGBALLS", "bb-sim-1",
                "team-za-titans-domestic", "team-za-knights-domestic",
                "Titans", "Knights", "2026-12-16T08:00:00Z", "T20", null, "DOMESTIC",
                "CSA T20 Challenge", null);
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(domesticTitans));

        MatchIdentity franchiseTitans = new MatchIdentity(
                List.of("Gujarat Titans", "Knights"),
                CricketMatchFormat.T20,
                OffsetDateTime.parse("2026-12-16T08:00:00Z"),
                "CSA T20 Challenge",
                List.of("team-in-fran-gt", "team-za-knights-domestic"),
                "MENS", "FRANCHISE", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-sim-2", franchiseTitans);

        assertThat(resolved).isNotEqualTo("sim-1");
    }

    @Test
    @DisplayName("9. Conflicting scheduled times (00:00Z placeholder vs 14:00Z kickoff or multi-hour gap) reject auto-merge")
    void conflictingScheduledTimesRejected() throws Exception {
        CricketMatchEntity midnightPlaceholder = match("time-1", "BIGBALLS", "bb-time-1",
                "team-in-fran-rcb", "team-in-fran-kkr",
                "Royal Challengers Bengaluru", "Kolkata Knight Riders",
                "2026-05-13T00:00:00Z", "T20", "MENS", "FRANCHISE",
                "IPL", null);
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(midnightPlaceholder));

        MatchIdentity eveningKickoff = new MatchIdentity(
                List.of("Royal Challengers Bengaluru", "Kolkata Knight Riders"),
                CricketMatchFormat.T20,
                OffsetDateTime.parse("2026-05-13T14:00:00Z"),
                "IPL",
                List.of("team-in-fran-rcb", "team-in-fran-kkr"),
                "MENS", "FRANCHISE", "M Chinnaswamy Stadium");

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-time-2", eveningKickoff);

        assertThat(resolved).isNotEqualTo("time-1");
    }

    @Test
    @DisplayName("10. Repeated ingestion via CricketMatchRefreshService remains idempotent and preserves canonical series/providerId")
    void repeatedIngestionIdempotentAndPreservesCanonicalMetadata() {
        Map<String, CricketMatchEntity> matchStore = new LinkedHashMap<>();
        Map<String, CricketProviderMappingEntity> mappingStore = new LinkedHashMap<>();

        when(mappingRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenAnswer(inv -> Optional.ofNullable(mappingStore.get(inv.getArgument(0) + ":" + inv.getArgument(1))));
        lenient().when(mappingRepository.findByInternalId(anyString()))
                .thenAnswer(inv -> mappingStore.values().stream()
                        .filter(m -> inv.getArgument(0).equals(m.getInternalId()))
                        .toList());
        when(mappingRepository.save(any(CricketProviderMappingEntity.class)))
                .thenAnswer(inv -> {
                    CricketProviderMappingEntity m = inv.getArgument(0);
                    mappingStore.put(m.getProvider() + ":" + m.getProviderId(), m);
                    return m;
                });
        when(matchRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(matchStore.get(inv.getArgument(0))));
        when(matchRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenAnswer(inv -> matchStore.values().stream()
                        .filter(e -> inv.getArgument(0).equals(e.getProvider()) && inv.getArgument(1).equals(e.getProviderId()))
                        .findFirst());
        when(matchRepository.findCandidatesInTimeWindow(any(), any()))
                .thenAnswer(inv -> List.copyOf(matchStore.values()));
        when(matchRepository.save(any(CricketMatchEntity.class)))
                .thenAnswer(inv -> {
                    CricketMatchEntity e = inv.getArgument(0);
                    matchStore.put(e.getId(), e);
                    return e;
                });

        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        CricketQuotaGuard quotaGuard = mock(CricketQuotaGuard.class);
        when(quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)).thenReturn(true);
        CricketCacheService cacheService = mock(CricketCacheService.class);
        when(cacheService.get(anyString(), any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(2)).get());

        BigBallsMatchDto canonicalDto = new BigBallsMatchDto(
                "bb-bbl-1", "cricket", "Big Bash League", "T20", "Manuka Oval, Canberra",
                new TeamDto("t-st", "Sydney Thunder", "ST", null),
                new TeamDto("t-as", "Adelaide Strikers", "AS", null),
                "2026-12-16T08:15:00Z", "scheduled", null, null, null);
        BigBallsMatchDto aliasDto = new BigBallsMatchDto(
                "bb-bbl-alias-2", "cricket", "T20I Cricket", "T20I", null,
                new TeamDto("t-as", "Adelaide Strikers", "AS", null),
                new TeamDto("t-st", "Sydney Thunder", "ST", null),
                "2026-12-16T08:15:00Z", "live", new BigBallsScoreDto(223, 0), null, null);

        when(bbClient.fetchMatchesByDate(anyString(), anyInt()))
                .thenReturn(List.of(canonicalDto, aliasDto));

        CricketMatchRefreshService refresh = new CricketMatchRefreshService(
                registry,
                mappingServiceFor(matchStore, mappingStore),
                conflictService,
                mock(CricketProviderHealthService.class),
                cacheService,
                matchRepository,
                mock(CricketLiveStateRepository.class),
                mock(CricketScorecardRepository.class),
                mock(CricketSeriesRepository.class),
                mock(CricketStandingRepository.class),
                mock(CricketPlayerRepository.class),
                objectMapper,
                quotaGuard,
                mock(CricketChangePublisher.class),
                teamIdentityService,
                mock(CricketSeriesProviderMappingRepository.class));
        try {
            refresh.refreshUpcomingDiscovery(50, 0, true, false);
            refresh.refreshUpcomingDiscovery(50, 0, true, false);
        } finally {
            refresh.shutdown();
        }

        assertThat(matchStore).hasSize(1);
        CricketMatchEntity stored = matchStore.values().iterator().next();
        assertThat(stored.getProviderId()).isEqualTo("bb-bbl-1");
        assertThat(stored.getSeries()).isEqualTo("Big Bash League");
        assertThat(stored.getFormat()).isEqualTo("T20");
        assertThat(stored.getVenue()).isEqualTo("Manuka Oval, Canberra");
        assertThat(stored.getStatus()).isEqualTo("LIVE");
        assertThat(mappingStore).containsKeys("BIGBALLS:bb-bbl-1", "BIGBALLS:bb-bbl-alias-2");
        assertThat(mappingStore.get("BIGBALLS:bb-bbl-1").getInternalId()).isEqualTo(stored.getId());
        assertThat(mappingStore.get("BIGBALLS:bb-bbl-alias-2").getInternalId()).isEqualTo(stored.getId());
    }

    @Test
    @DisplayName("11. Secondary mapping reconciliation re-points all secondary mappings without deletion and redirects direct reads to canonical")
    void secondaryMappingReconciliationWithoutOrphans() throws Exception {
        CricketMatchEntity primary = match("canon-primary", "BIGBALLS", "bb-prim",
                "team-in-india-mens-senior", "team-au-australia-mens-senior",
                "India", "Australia", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "ODI Cricket", null);
        CricketMatchEntity secondary = match("canon-secondary", "HIGHLIGHTLY", "hl-sec",
                "team-in-india-mens-senior", "team-au-australia-mens-senior",
                "India", "Australia", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "India in Australia", "Melbourne Cricket Ground");

        CricketProviderMappingEntity secMap = mapping("HIGHLIGHTLY", "hl-sec", "canon-secondary");
        CricketProviderMappingEntity extraSecMap = mapping("HIGHLIGHTLY", "hl-sec-extra", "canon-secondary");

        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(primary, secondary));
        when(mappingRepository.findByInternalId("canon-secondary")).thenReturn(List.of(secMap, extraSecMap));
        when(mappingRepository.findByProviderAndProviderId("HIGHLIGHTLY", "hl-sec")).thenReturn(Optional.of(secMap));

        service.reconcileStoredMatches(
                OffsetDateTime.parse("2026-12-16T00:00:00Z"),
                OffsetDateTime.parse("2026-12-16T23:59:00Z"));

        // Neither row is deleted; primary receives non-destructive series/venue enrichment
        verify(matchRepository, never()).delete(any());
        verify(matchRepository, never()).deleteById(anyString());
        assertThat(primary.getSeries()).isEqualTo("India in Australia");
        assertThat(primary.getVenue()).isEqualTo("Melbourne Cricket Ground");

        // All secondary mappings now point to canonical primary with explicit lifecyclePolicy
        assertThat(secMap.getInternalId()).isEqualTo("canon-primary");
        assertThat(secMap.getEvidence()).contains("SUPERSEDED_CANONICAL_LINK");
        assertThat(extraSecMap.getInternalId()).isEqualTo("canon-primary");

        // Direct read & scorecard lookup using secondary ID resolves transparently to canonical primary
        when(matchRepository.findById("canon-secondary")).thenReturn(Optional.of(secondary));
        when(matchRepository.findById("canon-primary")).thenReturn(Optional.of(primary));
        CricketLiveStateRepository liveStateRepo = mock(CricketLiveStateRepository.class);
        when(liveStateRepo.findByMatchIdOrderByInningsIdAsc("canon-primary")).thenReturn(List.of());
        CricketCacheService cacheService = new CricketCacheService(256);
        CricketMatchReadService readService = new CricketMatchReadService(
                matchRepository, liveStateRepo, cacheService, null, null, objectMapper, service);

        CricketResponse<CricketMatchDetail> detailResp = readService.getMatch("canon-secondary");
        assertThat(detailResp.data().match().id()).isEqualTo("canon-primary");

        CricketScorecardRepository scorecardRepo = mock(CricketScorecardRepository.class);
        CricketScorecardEntity cardEntity = new CricketScorecardEntity();
        cardEntity.setMatchId("canon-primary");
        cardEntity.setAvailability(CricketAvailability.AVAILABLE.toDbValue());
        cardEntity.setInnings("[]");
        when(scorecardRepo.findById("canon-primary")).thenReturn(Optional.of(cardEntity));
        CricketScorecardService scorecardService = new CricketScorecardService(
                matchRepository, scorecardRepo, service, cacheService, null, null, objectMapper);
        CricketResponse<CricketScorecard> scResp = scorecardService.getScorecard("canon-secondary");
        assertThat(scResp.data().matchId()).isEqualTo("canon-primary");
    }

    @Test
    @DisplayName("12. Ambiguous candidates (multi-candidate OR conflicting venue / reschedule offset) remain unresolved and log ambiguity")
    void ambiguousCandidatesHeldForManualReview() throws Exception {
        // Case A: conflicting non-blank venues at identical kickoff timestamp from same provider
        CricketMatchEntity venueConflict = match("ambig-venue", "BIGBALLS", "bb-amb-v1",
                "team-in-india-mens-senior", "team-au-australia-mens-senior",
                "India", "Australia", "2026-12-16T08:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "India tour of Australia", "Adelaide Oval");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(venueConflict));

        MatchIdentity incomingDifferentVenue = new MatchIdentity(
                List.of("India", "Australia"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T08:30:00Z"),
                "India tour of Australia",
                List.of("team-in-india-mens-senior", "team-au-australia-mens-senior"),
                "MENS", "INTERNATIONAL", "Sydney Cricket Ground");

        String unresolvedA = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-amb-v2", incomingDifferentVenue);
        assertThat(unresolvedA).isNotEqualTo("ambig-venue");
        verify(conflictService).recordMappingAmbiguity(
                eq(CricketProvider.BIGBALLS), eq("bb-amb-v2"), eq(incomingDifferentVenue), eq(List.of("ambig-venue")));

        // Case B: suspicious 90-minute kickoff offset within same series/format -> unresolved & logged
        MatchIdentity incomingRescheduled = new MatchIdentity(
                List.of("India", "Australia"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-16T10:00:00Z"),
                "India tour of Australia",
                List.of("team-in-india-mens-senior", "team-au-australia-mens-senior"),
                "MENS", "INTERNATIONAL", "Adelaide Oval");

        String unresolvedB = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-amb-time", incomingRescheduled);
        assertThat(unresolvedB).isNotEqualTo("ambig-venue");
        verify(conflictService).recordMappingAmbiguity(
                eq(CricketProvider.BIGBALLS), eq("bb-amb-time"), eq(incomingRescheduled), eq(List.of("ambig-venue")));
    }

    private CricketProviderMappingService mappingServiceFor(Map<String, CricketMatchEntity> matchStore,
                                                              Map<String, CricketProviderMappingEntity> mappingStore) {
        return new CricketProviderMappingService(
                matchRepository, mappingRepository, conflictService, objectMapper, teamIdentityService);
    }

    private CricketMatchEntity match(String id, String provider, String providerId,
                                     String homeId, String awayId,
                                     String homeName, String awayName,
                                     String scheduledAt, String format, String category,
                                     String scope, String series, String venue) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider(provider);
        e.setProviderId(providerId);
        e.setHomeTeamId(homeId);
        e.setAwayTeamId(awayId);
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(homeName, null, null),
                new TeamRef(awayName, null, null))));
        e.setScheduledAt(OffsetDateTime.parse(scheduledAt));
        e.setFormat(format);
        e.setCategory(category);
        e.setScope(scope);
        e.setSeries(series);
        e.setVenue(venue);
        return e;
    }

    private CricketProviderMappingEntity mapping(String provider, String providerId, String internalId) {
        CricketProviderMappingEntity entity = new CricketProviderMappingEntity();
        entity.setProvider(provider);
        entity.setProviderId(providerId);
        entity.setInternalId(internalId);
        entity.setConfidence(0.95);
        return entity;
    }
}
