package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import com.earthpulse.api.cricket.service.MatchIdentity;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rolled-back integration tests verifying JPQL canonical exclusion predicates
 * across {@link CricketMatchRepository} and {@link CricketProviderMappingService}
 * against PostgreSQL without altering persisted records.
 */
@SpringBootTest
@Transactional
class CricketPhase41RepositoryIntegrationTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketProviderMappingRepository mappingRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName("Superseded secondary rows stay in cricket_matches yet are excluded from window, status, and featured queries")
    void supersededRowsExcludedFromRepositoryQueriesWithoutDeletion() throws Exception {
        OffsetDateTime t = OffsetDateTime.of(2099, 8, 15, 14, 0, 0, 0, ZoneOffset.UTC);
        String primaryId = "p41-it-prim-" + UUID.randomUUID();
        String secondaryId = "p41-it-sec-" + UUID.randomUUID();

        CricketMatchEntity primary = entity(primaryId, "BIGBALLS", "p41-bb-" + UUID.randomUUID(), t,
                "SCHEDULED", "T20I", "T20I Cricket");
        CricketMatchEntity secondary = entity(secondaryId, "HIGHLIGHTLY", "p41-hl-" + UUID.randomUUID(), t,
                "SCHEDULED", "T20", "Phase41 Premier League");
        matchRepository.saveAllAndFlush(List.of(primary, secondary));

        mappingService.reconcileStoredMatches(t.minusHours(2), t.plusHours(2));
        entityManager.flush();
        entityManager.clear();

        // Both physical rows preserved (no destructive delete)
        assertThat(matchRepository.findById(primaryId)).isPresent();
        assertThat(matchRepository.findById(secondaryId)).isPresent();

        // Superseded secondary row is excluded from time-window, status, featured, and paginated SQL queries
        List<CricketMatchEntity> window = matchRepository.findCandidatesInTimeWindow(t.minusHours(2), t.plusHours(2));
        assertThat(window).extracting(CricketMatchEntity::getId)
                .contains(primaryId)
                .doesNotContain(secondaryId);

        List<CricketMatchEntity> byStatus = matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED");
        assertThat(byStatus).extracting(CricketMatchEntity::getId)
                .contains(primaryId)
                .doesNotContain(secondaryId);

        List<CricketMatchEntity> byStatuses = matchRepository.findByStatusInOrderByScheduledAtAsc(List.of("SCHEDULED", "LIVE"));
        assertThat(byStatuses).extracting(CricketMatchEntity::getId)
                .contains(primaryId)
                .doesNotContain(secondaryId);

        List<CricketMatchEntity> featured = matchRepository.findFeaturedCandidates(
                t.minusHours(1), t.plusHours(1),
                Set.of("LIVE", "INNINGS_BREAK", "DELAYED", "INTERRUPTED", "STUMPS"));
        assertThat(featured).extracting(CricketMatchEntity::getId)
                .contains(primaryId)
                .doesNotContain(secondaryId);

        CricketMatchPageResult page = matchRepository.queryMatches(
                CricketMatchStatus.SCHEDULED,
                new CricketMatchFilter(null, null, null, null, null, "Mumbai Indians", null, null, null, null, "Asia/Kolkata", 0),
                50).orElseThrow();
        long visible = page.rows().stream()
                .filter(r -> r.id().equals(primaryId) || r.id().equals(secondaryId))
                .count();
        assertThat(visible).isEqualTo(1L);

        // And a second provider ID from BigBalls for the same fixture resolves to primaryId (no duplicate row)
        MatchIdentity dupBb = new MatchIdentity(
                List.of("Mumbai Indians", "Chennai Super Kings"),
                com.earthpulse.api.cricket.model.CricketMatchFormat.T20,
                t,
                "Phase41 Premier League",
                List.of("team-in-fran-mi", "team-in-fran-csk"),
                "MENS",
                "FRANCHISE",
                null);
        String resolvedId = mappingService.resolveInternalId(CricketProvider.BIGBALLS, "p41-bb-dup-" + UUID.randomUUID(), dupBb);
        assertThat(resolvedId).isEqualTo(primaryId);
    }

    private CricketMatchEntity entity(String id, String provider, String providerId,
                                      OffsetDateTime scheduledAt, String status, String format, String series) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider(provider);
        e.setProviderId(providerId);
        e.setPrimaryProvider(provider);
        e.setHomeTeamId("team-in-fran-mi");
        e.setAwayTeamId("team-in-fran-csk");
        e.setHeadline("Mumbai Indians vs Chennai Super Kings");
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Mumbai Indians", "MI", null),
                new TeamRef("Chennai Super Kings", "CSK", null))));
        e.setScheduledAt(scheduledAt);
        e.setStatus(status);
        e.setMatchPhase("NOT_STARTED");
        e.setFormat(format);
        e.setSeries(series);
        e.setCategory("MENS");
        e.setScope("FRANCHISE");
        return e;
    }
}
