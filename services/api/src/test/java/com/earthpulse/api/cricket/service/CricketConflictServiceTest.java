package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketDiscrepancyEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketConflictServiceTest {

    @Mock
    private CricketDiscrepancyRepository repository;

    private CricketConflictService service;
    private Set<String> savedIds;

    @BeforeEach
    void setUp() {
        savedIds = new HashSet<>();
        service = new CricketConflictService(repository, new ObjectMapper());
        lenient().when(repository.existsById(anyString()))
                .thenAnswer(invocation -> savedIds.contains(invocation.getArgument(0)));
        lenient().when(repository.save(any(CricketDiscrepancyEntity.class))).thenAnswer(invocation -> {
            CricketDiscrepancyEntity entity = invocation.getArgument(0);
            savedIds.add(entity.getId());
            return entity;
        });
    }

    @Test
    @DisplayName("Records differing provider scores without averaging or merging them")
    void recordsDifferentScores() {
        CricketScore bigBalls = new CricketScore(null, 120, 4, null, 120, 90);
        CricketScore highlightly = new CricketScore(null, 121, 4, null, 90, 121);

        boolean recorded = service.recordScoreDiscrepancy("internal-1",
                CricketProvider.BIGBALLS, bigBalls, null,
                CricketProvider.HIGHLIGHTLY, highlightly, null);

        assertThat(recorded).isTrue();
        verify(repository, times(1)).save(any(CricketDiscrepancyEntity.class));
    }

    @Test
    @DisplayName("Does not record a discrepancy when provider scores agree")
    void doesNotRecordIdenticalScores() {
        CricketScore score = new CricketScore(null, 120, 4, null, 120, 90);

        boolean recorded = service.recordScoreDiscrepancy("internal-1",
                CricketProvider.BIGBALLS, score, null,
                CricketProvider.HIGHLIGHTLY, score, null);

        assertThat(recorded).isFalse();
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("Deduplicates the same observed conflict")
    void deduplicatesSameConflict() {
        CricketScore a = new CricketScore(null, 100, 3, null, 100, 90);
        CricketScore b = new CricketScore(null, 101, 3, null, 90, 101);

        service.recordScoreDiscrepancy("internal-1", CricketProvider.BIGBALLS, a, null,
                CricketProvider.HIGHLIGHTLY, b, null);
        service.recordScoreDiscrepancy("internal-1", CricketProvider.BIGBALLS, a, null,
                CricketProvider.HIGHLIGHTLY, b, null);

        verify(repository, times(1)).save(any(CricketDiscrepancyEntity.class));
    }

    @Test
    @DisplayName("Records ambiguous identity candidates instead of merging them")
    void recordsMappingAmbiguity() {
        MatchIdentity identity = new MatchIdentity(List.of("Alpha", "Beta"), CricketMatchFormat.ODI,
                OffsetDateTime.parse("2026-12-13T08:30:00Z"), "Test ODI Series");

        service.recordMappingAmbiguity(CricketProvider.BIGBALLS, "bb-1", identity,
                List.of("internal-a", "internal-b"));

        verify(repository, times(1)).save(any(CricketDiscrepancyEntity.class));
    }
}
