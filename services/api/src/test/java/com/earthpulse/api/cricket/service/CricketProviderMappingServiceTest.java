package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
class CricketProviderMappingServiceTest {

    private static final String TEAMS = """
            [{"name":"Alpha","shortName":"ALP","color":null},
             {"name":"Beta","shortName":"BET","color":null}]
            """;

    @Mock
    private CricketMatchRepository matchRepository;

    @Mock
    private CricketProviderMappingRepository mappingRepository;

    @Mock
    private CricketConflictService conflictService;

    private CricketProviderMappingService service;

    @BeforeEach
    void setUp() {
        service = new CricketProviderMappingService(matchRepository, mappingRepository, conflictService,
                new ObjectMapper());
        lenient().when(mappingRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.findByProviderAndProviderId(anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of());
        lenient().when(mappingRepository.save(any(CricketProviderMappingEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("Provider IDs resolve through an existing mapping without rewriting it")
    void usesExistingMapping() {
        CricketProviderMappingEntity mapping = mapping("BIGBALLS", "bb-1", "internal-1");
        when(mappingRepository.findByProviderAndProviderId("BIGBALLS", "bb-1"))
                .thenReturn(Optional.of(mapping));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isEqualTo("internal-1");
        verify(mappingRepository, never()).save(any());
    }

    @Test
    @DisplayName("Reuses an existing provider match row when no mapping row exists yet")
    void reusesExistingProviderRow() {
        CricketMatchEntity existing = match("internal-1", "BIGBALLS", "bb-1", "2026-12-13T08:30:00Z", "ODI",
                "Test ODI Series");
        when(matchRepository.findByProviderAndProviderId("BIGBALLS", "bb-1"))
                .thenReturn(Optional.of(existing));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isEqualTo("internal-1");
        verify(mappingRepository).save(any(CricketProviderMappingEntity.class));
    }

    @Test
    @DisplayName("Maps to exactly one cross-provider candidate when teams, time, format and series all agree")
    void mapsSingleStrongCandidate() {
        CricketMatchEntity candidate = match("internal-1", "HIGHLIGHTLY", "hl-1",
                "2026-12-13T08:30:00Z", "ODI", "Test ODI Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(candidate));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isEqualTo("internal-1");
        ArgumentCaptor<CricketProviderMappingEntity> captor =
                ArgumentCaptor.forClass(CricketProviderMappingEntity.class);
        verify(mappingRepository).save(captor.capture());
        assertThat(captor.getValue().getConfidence()).isGreaterThanOrEqualTo(0.9);
        verify(conflictService, never()).recordMappingAmbiguity(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("Does not merge when more than one strong candidate exists")
    void doesNotMergeAmbiguousCandidates() {
        CricketMatchEntity first = match("internal-a", "HIGHLIGHTLY", "hl-1",
                "2026-12-13T08:30:00Z", "ODI", "Test ODI Series");
        CricketMatchEntity second = match("internal-b", "HIGHLIGHTLY", "hl-2",
                "2026-12-13T08:30:00Z", "ODI", "Test ODI Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(first, second));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isNotEqualTo("internal-a").isNotEqualTo("internal-b");
        verify(conflictService).recordMappingAmbiguity(
                org.mockito.ArgumentMatchers.eq(CricketProvider.BIGBALLS),
                org.mockito.ArgumentMatchers.eq("bb-1"),
                any(MatchIdentity.class),
                org.mockito.ArgumentMatchers.eq(List.of("internal-a", "internal-b")));
    }

    @Test
    @DisplayName("Phase 4.1: merges two different provider IDs from the same provider only with strong corroboration")
    void mergesSameProviderDifferentIdsWithStrongEvidence() {
        CricketMatchEntity candidate = match("internal-x", "BIGBALLS", "bb-other",
                "2026-12-13T08:30:00Z", "ODI", "Test ODI Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(candidate));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-new", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isEqualTo("internal-x");
        verify(conflictService, never()).recordMappingAmbiguity(any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("Does not merge same-provider IDs on teams and date alone when doubleheader kickoff time differs")
    void doesNotMergeSameProviderDoubleheaderOnTeamsAndDateAlone() {
        CricketMatchEntity candidate = match("internal-x", "BIGBALLS", "bb-other",
                "2026-12-13T10:00:00Z", "T20", "Syed Mushtaq Ali Trophy");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(candidate));

        MatchIdentity secondGame = new MatchIdentity(List.of("Alpha", "Beta"), CricketMatchFormat.T20,
                OffsetDateTime.parse("2026-12-13T14:30:00Z"), "Syed Mushtaq Ali Trophy");
        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-new", secondGame);

        assertThat(internalId).isNotEqualTo("internal-x");
    }

    @Test
    @DisplayName("Does not merge on matching team names alone when the scheduled date differs")
    void doesNotMergeTeamsAlone() {
        CricketMatchEntity candidate = match("internal-1", "HIGHLIGHTLY", "hl-1",
                "2026-12-14T08:30:00Z", "ODI", "Test ODI Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(candidate));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isNotEqualTo("internal-1");
    }

    @Test
    @DisplayName("Does not merge when the competition disagrees")
    void doesNotMergeWhenSeriesConflicts() {
        CricketMatchEntity candidate = match("internal-1", "HIGHLIGHTLY", "hl-1",
                "2026-12-13T08:30:00Z", "ODI", "Another Series");
        when(matchRepository.findCandidatesInTimeWindow(any(), any())).thenReturn(List.of(candidate));

        String internalId = service.resolveInternalId(CricketProvider.BIGBALLS, "bb-1", identity("2026-12-13T08:30:00Z"));

        assertThat(internalId).isNotEqualTo("internal-1");
    }

    private MatchIdentity identity(String scheduledAt) {
        return new MatchIdentity(List.of("Alpha", "Beta"), CricketMatchFormat.ODI,
                OffsetDateTime.parse(scheduledAt), "Test ODI Series");
    }

    private CricketMatchEntity match(String id, String provider, String providerId, String scheduledAt,
                                     String format, String series) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(provider);
        entity.setProviderId(providerId);
        entity.setTeams(TEAMS);
        entity.setScheduledAt(OffsetDateTime.parse(scheduledAt));
        entity.setFormat(format);
        entity.setSeries(series);
        return entity;
    }

    private CricketProviderMappingEntity mapping(String provider, String providerId, String internalId) {
        CricketProviderMappingEntity entity = new CricketProviderMappingEntity();
        entity.setProvider(provider);
        entity.setProviderId(providerId);
        entity.setInternalId(internalId);
        return entity;
    }
}
