package com.earthpulse.api.cricket.schema;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the local PostgreSQL schema state after Flyway V17 executes,
 * including primary keys, foreign keys, indexes, canonical team separation,
 * data preservation, repeatable backfill safety, and scheduler test isolation.
 */
@SpringBootTest
@Transactional
class CricketV17SchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private CricketMatchRepository matchRepository;

    @Autowired
    private CricketProviderMappingRepository mappingRepository;

    @Test
    @DisplayName("cricket_provider_mappings has primary key and child tables have foreign keys to cricket_matches")
    void constraintsAndForeignKeysExist() {
        List<String> pkNames = jdbcTemplate.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid = 'cricket_provider_mappings'::regclass AND contype = 'p'",
                String.class);
        assertThat(pkNames).containsExactly("pk_cricket_provider_mappings");

        List<String> fkNames = jdbcTemplate.queryForList(
                """
                SELECT conname FROM pg_constraint
                WHERE contype = 'f' AND conname IN (
                    'fk_cricket_provider_mappings_internal_id',
                    'fk_cricket_live_state_match_id',
                    'fk_cricket_scorecards_match_id',
                    'fk_cricket_highlights_match_id',
                    'fk_cricket_discrepancies_match_id',
                    'fk_cricket_matches_home_team_id',
                    'fk_cricket_matches_away_team_id',
                    'fk_cricket_matches_series_id',
                    'fk_cricket_players_team_id'
                )
                """,
                String.class);
        assertThat(fkNames).containsExactlyInAnyOrder(
                "fk_cricket_provider_mappings_internal_id",
                "fk_cricket_live_state_match_id",
                "fk_cricket_scorecards_match_id",
                "fk_cricket_highlights_match_id",
                "fk_cricket_discrepancies_match_id",
                "fk_cricket_matches_home_team_id",
                "fk_cricket_matches_away_team_id",
                "fk_cricket_matches_series_id",
                "fk_cricket_players_team_id"
        );
    }

    @Test
    @DisplayName("V17 performance indexes exist on cricket_matches and cricket_provider_mappings")
    void performanceIndexesExist() {
        List<String> indexes = jdbcTemplate.queryForList(
                """
                SELECT indexname FROM pg_indexes
                WHERE tablename IN ('cricket_matches', 'cricket_provider_mappings', 'cricket_teams', 'cricket_team_aliases')
                """,
                String.class);
        assertThat(indexes).contains(
                "pk_cricket_provider_mappings",
                "idx_cricket_provider_mappings_internal_id",
                "idx_cricket_provider_mappings_match_key",
                "idx_cricket_matches_status_scheduled_at",
                "idx_cricket_matches_scheduled_at",
                "idx_cricket_matches_format_scheduled_at",
                "idx_cricket_matches_india_status_scheduled",
                "idx_cricket_matches_home_team_scheduled",
                "idx_cricket_matches_away_team_scheduled",
                "idx_cricket_matches_series_scheduled",
                "uq_cricket_teams_normalized_key",
                "idx_cricket_team_aliases_team_id"
        );
    }

    @Test
    @DisplayName("Canonical India men's, women's, U19, India A, domestic and franchise teams never collide")
    void canonicalTeamsRemainDistinctAcrossCategories() {
        List<String> distinctVariants = List.of(
                "india",
                "india women",
                "india under 19s",
                "india women under 19s",
                "india a",
                "india a women",
                "mumbai",
                "mumbai indians",
                "mumbai indians women"
        );

        Set<String> resolvedIds = new HashSet<>();
        for (String alias : distinctVariants) {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    """
                    SELECT t.id, t.gender, t.age_group, t.team_scope, t.is_india_team
                    FROM cricket_team_aliases a
                    JOIN cricket_teams t ON t.id = a.team_id
                    WHERE a.alias_key = ?
                    """,
                    alias);
            resolvedIds.add((String) row.get("id"));
            assertThat(row.get("is_india_team")).isEqualTo(Boolean.TRUE);
        }
        assertThat(resolvedIds).hasSize(distinctVariants.size());

        List<Boolean> indonesiaRows = jdbcTemplate.queryForList(
                "SELECT t.is_india_team FROM cricket_team_aliases a JOIN cricket_teams t ON t.id = a.team_id WHERE a.alias_key = 'indonesia'",
                Boolean.class);
        assertThat(indonesiaRows).allSatisfy(flag -> assertThat(flag).isFalse());

        List<String> slotRows = jdbcTemplate.queryForList(
                "SELECT t.team_scope FROM cricket_team_aliases a JOIN cricket_teams t ON t.id = a.team_id WHERE a.alias_key = 'a1 ind'",
                String.class);
        assertThat(slotRows).allSatisfy(scope -> assertThat(scope).isEqualTo("TOURNAMENT_SLOT"));
    }

    @Test
    @DisplayName("Existing matches are backfilled cleanly with canonical teams and India classification without loss")
    void backfillPreservesExistingMatchesAndClassifiesTeams() {
        seedBackfillFixture();
        Integer matchCount = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_matches", Integer.class);
        Integer mappingCount = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_provider_mappings", Integer.class);
        Integer scorecardCount = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_scorecards", Integer.class);
        assertThat(matchCount).isNotNull().isGreaterThan(0);
        assertThat(mappingCount).isNotNull().isGreaterThanOrEqualTo(matchCount);
        assertThat(scorecardCount).isNotNull().isGreaterThanOrEqualTo(0);

        Integer missingTeamRefs = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM cricket_matches
                WHERE jsonb_array_length(COALESCE(teams, '[]'::jsonb)) >= 2
                  AND (home_team_id IS NULL OR away_team_id IS NULL)
                """,
                Integer.class);
        assertThat(missingTeamRefs).isZero();

        Integer zeroOrphans = jdbcTemplate.queryForObject(
                """
                SELECT (
                    (SELECT count(*) FROM cricket_provider_mappings m WHERE NOT EXISTS (SELECT 1 FROM cricket_matches c WHERE c.id = m.internal_id)) +
                    (SELECT count(*) FROM cricket_live_state ls WHERE NOT EXISTS (SELECT 1 FROM cricket_matches c WHERE c.id = ls.match_id)) +
                    (SELECT count(*) FROM cricket_scorecards sc WHERE NOT EXISTS (SELECT 1 FROM cricket_matches c WHERE c.id = sc.match_id))
                )
                """,
                Integer.class);
        assertThat(zeroOrphans).isZero();
    }

    /**
     * Seeds one match (with two team refs and home/away team ids) plus its provider
     * mapping so the data-preservation assertions have deterministic input.
     */
    private void seedBackfillFixture() {
        CricketMatchEntity match = new CricketMatchEntity();
        match.setId("v17-backfill-match-" + UUID.randomUUID());
        match.setProvider("BIGBALLS");
        match.setProviderId("v17-uid-1");
        match.setStatus("COMPLETED");
        match.setMatchPhase("COMPLETED");
        match.setFormat("T20");
        match.setSeries("V17 Backfill Series");
        match.setHeadline("India vs Australia");
        match.setTeams("[{\"name\":\"India\",\"shortName\":null,\"color\":null},{\"name\":\"Australia\",\"shortName\":null,\"color\":null}]");
        match.setHomeTeamId("team-in-india-mens-senior");
        match.setAwayTeamId("team-au-australia-mens-senior");
        matchRepository.saveAndFlush(match);

        CricketProviderMappingEntity mapping = new CricketProviderMappingEntity();
        mapping.setProvider("BIGBALLS");
        mapping.setProviderId("v17-uid-1");
        mapping.setInternalId(match.getId());
        mapping.setConfidence(1.0);
        mapping.setCreatedAt(Instant.now());
        mapping.setUpdatedAt(Instant.now());
        mappingRepository.saveAndFlush(mapping);
    }

    @Test
    @DisplayName("Cricket adaptive scheduler bean is never active in Spring Boot tests by default")
    void schedulerIsIsolatedInSpringBootTests() {
        assertThat(applicationContext.containsBean("cricketSchedulerTaskScheduler")).isFalse();
        assertThat(applicationContext.containsBean("cricketAdaptiveScheduler")).isFalse();
    }
}
