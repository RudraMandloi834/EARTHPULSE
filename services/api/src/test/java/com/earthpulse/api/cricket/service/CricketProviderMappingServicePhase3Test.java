package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketProviderMappingServicePhase3Test {

    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketProviderMappingRepository mappingRepository;
    @Mock private CricketConflictService conflictService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CricketProviderMappingService service;

    @BeforeEach
    void setUp() {
        service = new CricketProviderMappingService(matchRepository, mappingRepository, conflictService,
                objectMapper, CricketTeamIdentityService.inMemoryFallback());
        lenient().when(mappingRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(mappingRepository.findByInternalId(anyString())).thenReturn(List.of());
        lenient().when(mappingRepository.save(any(CricketProviderMappingEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(matchRepository.save(any(CricketMatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("Cross-provider reconciliation uses bounded time window and joins across UTC midnight boundaries")
    void reconcilesCrossMidnightUsingBoundedWindowWithoutFullTableScan() throws Exception {
        CricketMatchEntity hlCandidate = match("internal-cross", "HIGHLIGHTLY", "hl-100",
                "team-in-india-mens-senior", "team-au-australia-mens-senior",
                "India", "Australia", "2026-12-14T23:30:00Z", "ODI", "MENS", "INTERNATIONAL",
                "Border-Gavaskar ODI Series");

        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(hlCandidate));

        MatchIdentity bbIncoming = new MatchIdentity(
                List.of("Team India", "Australia"),
                CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-15T00:30:00Z"), // Next UTC date across midnight!
                "Border-Gavaskar ODI Series",
                List.of("team-in-india-mens-senior", "team-au-australia-mens-senior"),
                "MENS", "INTERNATIONAL", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-100", bbIncoming);

        assertThat(resolved).isEqualTo("internal-cross");
        verify(matchRepository).findCandidatesInTimeWindow(any(), any());
        verify(matchRepository, never()).findAllByOrderByScheduledAtAsc();
    }

    @Test
    @DisplayName("Men's, Women's and U19 fixtures at identical time never collide")
    void preventsGenderAndYouthCollisions() throws Exception {
        CricketMatchEntity womens = match("internal-w", "HIGHLIGHTLY", "hl-w",
                "team-in-india-womens-senior", "team-au-australia-womens-senior",
                "India Women", "Australia Women", "2026-12-15T08:30:00Z", "T20I", "WOMENS", "INTERNATIONAL",
                "Women's T20I Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(womens));

        MatchIdentity mensIncoming = new MatchIdentity(
                List.of("India", "Australia"),
                CricketMatchFormat.T20I,
                OffsetDateTime.parse("2026-12-15T08:30:00Z"),
                "Men's T20I Series",
                List.of("team-in-india-mens-senior", "team-au-australia-mens-senior"),
                "MENS", "INTERNATIONAL", null);

        String resolved = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-m", mensIncoming);

        assertThat(resolved).isNotEqualTo("internal-w");
    }

    @Test
    @DisplayName("Format mismatch rejects merge, while UNKNOWN format merges only with strong canonical + series evidence")
    void unknownFormatMergesOnlyOnStrongEvidence() throws Exception {
        CricketMatchEntity existingOdi = match("internal-odi", "BIGBALLS", "bb-odi",
                "team-in-india-mens-senior", "team-gb-england-mens-senior",
                "India", "England", "2026-12-15T08:00:00Z", "ODI", "MENS", "INTERNATIONAL",
                "England tour of India");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(existingOdi));

        // 1. Verified incompatible format (T20I vs ODI) must NOT merge
        MatchIdentity mismatchFormat = new MatchIdentity(
                List.of("India", "England"), CricketMatchFormat.T20I,
                OffsetDateTime.parse("2026-12-15T08:00:00Z"), "England tour of India",
                List.of("team-in-india-mens-senior", "team-gb-england-mens-senior"), "MENS", "INTERNATIONAL", null);
        assertThat(service.resolveInternalId(CricketProvider.HIGHLIGHTLY, "hl-t20", mismatchFormat))
                .isNotEqualTo("internal-odi");

        // 2. UNKNOWN format with WEAK/generic series must NOT merge
        MatchIdentity weakUnknown = new MatchIdentity(
                List.of("India", "England"), CricketMatchFormat.UNKNOWN,
                OffsetDateTime.parse("2026-12-15T08:00:00Z"), "ODI Cricket",
                List.of("team-in-india-mens-senior", "team-gb-england-mens-senior"), "MENS", "INTERNATIONAL", null);
        assertThat(service.resolveInternalId(CricketProvider.HIGHLIGHTLY, "hl-weak", weakUnknown))
                .isNotEqualTo("internal-odi");

        // 3. UNKNOWN format with strong canonical teams, tight time, and matching tour name DOES merge
        MatchIdentity strongUnknown = new MatchIdentity(
                List.of("India", "England"), CricketMatchFormat.UNKNOWN,
                OffsetDateTime.parse("2026-12-15T08:00:00Z"), "England tour of India 2026",
                List.of("team-in-india-mens-senior", "team-gb-england-mens-senior"), "MENS", "INTERNATIONAL", null);
        assertThat(service.resolveInternalId(CricketProvider.HIGHLIGHTLY, "hl-strong", strongUnknown))
                .isEqualTo("internal-odi");
    }

    @Test
    @DisplayName("Reconciliation audit backfills missing canonical team IDs and logs duplicate pairs without deleting rows")
    void reconcileBackfillsAndRecordsDuplicatesWithoutDeleting() throws Exception {
        CricketMatchEntity bb = match("internal-a", "BIGBALLS", "bb-1",
                null, null, "India", "Australia", "2026-12-15T08:00:00Z", "ODI", null, null,
                "Border-Gavaskar Trophy");
        CricketMatchEntity hl = match("internal-b", "HIGHLIGHTLY", "hl-1",
                null, null, "Team India", "Australia", "2026-12-15T08:15:00Z", "ODI", null, null,
                "Border-Gavaskar Trophy");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(bb, hl));

        CricketProviderMappingService.ReconciliationReport report = service.reconcileStoredMatches(
                OffsetDateTime.parse("2026-12-14T00:00:00Z"),
                OffsetDateTime.parse("2026-12-16T00:00:00Z"));

        assertThat(report.scanned()).isEqualTo(2);
        assertThat(report.canonicalBackfilled()).isEqualTo(2);
        assertThat(report.potentialDuplicatesRecorded()).isEqualTo(1);
        assertThat(bb.getHomeTeamId()).isEqualTo("team-in-india-mens-senior");
        assertThat(hl.getHomeTeamId()).isEqualTo("team-in-india-mens-senior");
        verify(matchRepository, never()).delete(any());
        verify(matchRepository, never()).deleteById(any());
    }

    private CricketMatchEntity match(String id, String provider, String providerId,
                                     String homeId, String awayId,
                                     String homeName, String awayName,
                                     String scheduledAt, String format, String category,
                                     String scope, String series) throws Exception {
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
        return e;
    }
}
