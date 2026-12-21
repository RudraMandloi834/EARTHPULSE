package com.earthpulse.api.cricket.schema;

import com.earthpulse.api.cricket.entity.CricketDiscrepancyEntity;
import com.earthpulse.api.cricket.entity.CricketHighlightEntity;
import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.entity.CricketStandingEntity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketSchemaMigrationTest {

    @Test
    @DisplayName("V15 creates the ten compact cricket tables and required indexes")
    void migrationCreatesExpectedSchema() throws Exception {
        String sql = migrationSql();

        for (String table : List.of(
                "cricket_matches", "cricket_provider_mappings", "cricket_live_state",
                "cricket_scorecards", "cricket_series", "cricket_standings",
                "cricket_players", "cricket_highlights", "cricket_provider_health",
                "cricket_discrepancies")) {
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS " + table);
        }
        assertThat(sql).contains("uq_cricket_match_provider_provider_id");
        assertThat(sql).contains("uq_cricket_provider_mapping_provider_provider_id");
        assertThat(sql).contains("idx_cricket_matches_status");
        assertThat(sql).contains("idx_cricket_live_state_match_id");
        assertThat(sql).contains("idx_cricket_highlights_match_id");
        assertThat(sql).contains("idx_cricket_discrepancies_match_id");
    }

    @Test
    @DisplayName("V15 contains no destructive SQL")
    void migrationIsNonDestructive() throws Exception {
        String sql = migrationSql().toUpperCase();
        assertThat(sql).doesNotContain("DROP TABLE");
        assertThat(sql).doesNotContain("TRUNCATE");
        assertThat(sql).doesNotContain("DELETE FROM");
    }

    @Test
    @DisplayName("Every cricket JPA entity maps to a table created by V15")
    void entityTablesExistInMigration() throws Exception {
        String sql = migrationSql();
        for (Class<?> entity : List.of(
                CricketMatchEntity.class, CricketProviderMappingEntity.class, CricketLiveStateEntity.class,
                CricketScorecardEntity.class, CricketSeriesEntity.class, CricketStandingEntity.class,
                CricketPlayerEntity.class, CricketHighlightEntity.class, CricketProviderHealthEntity.class,
                CricketDiscrepancyEntity.class)) {
            Table table = entity.getAnnotation(Table.class);
            assertThat(table).as("Missing @Table on %s", entity.getSimpleName()).isNotNull();
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS " + table.name());
        }
    }

    @Test
    @DisplayName("V16 adds scheduler phases, quota accounting and a scheduler lease additively")
    void v16AddsSchedulerSupport() throws Exception {
        String sql = migrationSql("V16__cricket_scheduler_sse.sql");

        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS match_phase");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS cricket_provider_usage");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS cricket_scheduler_leases");
    }

    @Test
    @DisplayName("V16 contains no destructive SQL")
    void v16IsNonDestructive() throws Exception {
        String sql = migrationSql("V16__cricket_scheduler_sse.sql").toUpperCase();
        assertThat(sql).doesNotContain("DROP TABLE");
        assertThat(sql).doesNotContain("TRUNCATE");
        assertThat(sql).doesNotContain("DELETE FROM");
        assertThat(sql).doesNotContain("ALTER TABLE CRICKET_MATCHES DROP");
    }

    @Test
    @DisplayName("V17 creates canonical identity tables, mappings PK, FKs, and indexes cleanly")
    void v17HardensSchemaAndIdentity() throws Exception {
        String sql = migrationSql("V17__cricket_schema_hardening_and_indexes.sql");

        for (String table : List.of(
                "cricket_teams",
                "cricket_team_aliases",
                "cricket_team_provider_mappings",
                "cricket_series_provider_mappings")) {
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS " + table);
        }
        assertThat(sql).contains("pk_cricket_provider_mappings");
        assertThat(sql).contains("fk_cricket_provider_mappings_internal_id");
        assertThat(sql).contains("fk_cricket_live_state_match_id");
        assertThat(sql).contains("fk_cricket_scorecards_match_id");
        assertThat(sql).contains("fk_cricket_highlights_match_id");
        assertThat(sql).contains("fk_cricket_discrepancies_match_id");
        assertThat(sql).contains("idx_cricket_matches_status_scheduled_at");
        assertThat(sql).contains("idx_cricket_matches_scheduled_at");
        assertThat(sql).contains("idx_cricket_matches_format_scheduled_at");
        assertThat(sql).contains("idx_cricket_matches_india_status_scheduled");
        assertThat(sql).contains("idx_cricket_provider_mappings_internal_id");
        assertThat(sql).contains("idx_cricket_provider_mappings_match_key");
    }

    @Test
    @DisplayName("V17 contains no destructive SQL")
    void v17IsNonDestructive() throws Exception {
        String sql = migrationSql("V17__cricket_schema_hardening_and_indexes.sql").toUpperCase();
        assertThat(sql).doesNotContain("DROP TABLE");
        assertThat(sql).doesNotContain("TRUNCATE");
        assertThat(sql).doesNotContain("DELETE FROM");
        assertThat(sql).doesNotContain("ALTER TABLE CRICKET_MATCHES DROP");
    }

    @Test
    @DisplayName("V18 widens availability, adds raw metadata columns, and aligns status constraints safely")
    void v18SupportsPhase2StatusesAndAvailability() throws Exception {
        String sql = migrationSql("V18__cricket_phase2_status_and_availability.sql");

        assertThat(sql).contains("V18 audit failed");
        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS raw_status VARCHAR(64)");
        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS raw_format VARCHAR(64)");
        assertThat(sql).contains("ALTER COLUMN availability TYPE VARCHAR(32)");
        assertThat(sql).contains("ALTER COLUMN data_availability TYPE VARCHAR(32)");
        assertThat(sql).contains("chk_cricket_matches_status");
        assertThat(sql).contains("chk_cricket_live_state_match_status");
        assertThat(sql).contains("chk_cricket_scorecards_availability");
        assertThat(sql).contains("chk_cricket_live_state_data_availability");
        assertThat(sql).contains("'STUMPS'");
        assertThat(sql).contains("'NO_RESULT'");
        assertThat(sql).contains("'UNKNOWN'");
        assertThat(sql).contains("'UNAVAILABLE_ON_PROVIDER'");

        String upper = sql.toUpperCase();
        assertThat(upper).doesNotContain("DROP TABLE");
        assertThat(upper).doesNotContain("TRUNCATE");
        assertThat(upper).doesNotContain("DELETE FROM");
        assertThat(upper).doesNotContain("DROP COLUMN");
    }

    @Test
    @DisplayName("V20 makes live-state runs and wickets nullable without destructive SQL")
    void v20AllowsUnknownRunsAndWickets() throws Exception {
        String sql = migrationSql("V20__cricket_live_state_nullable_score_fields.sql");

        assertThat(sql).contains("ALTER TABLE cricket_live_state");
        assertThat(sql).contains("ALTER COLUMN runs DROP NOT NULL");
        assertThat(sql).contains("ALTER COLUMN wickets DROP NOT NULL");
        String upper = sql.toUpperCase();
        assertThat(upper).doesNotContain("DROP TABLE");
        assertThat(upper).doesNotContain("TRUNCATE");
        assertThat(upper).doesNotContain("DELETE FROM");
        assertThat(upper).doesNotContain("DROP COLUMN");
    }

    @Test
    @DisplayName("V23 adds status provenance columns additively without backfilling active statuses")
    void v23AddsStatusProvenanceColumns() throws Exception {
        String sql = migrationSql("V23__cricket_status_provenance.sql");
        String upper = sql.toUpperCase();

        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS status_provider VARCHAR(20)");
        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS status_observed_at TIMESTAMPTZ");
        assertThat(sql).contains("chk_cricket_matches_status_provider");
        assertThat(sql).contains("idx_cricket_matches_status_observed_at");
        assertThat(upper).doesNotContain("DROP TABLE");
        assertThat(upper).doesNotContain("DROP COLUMN");
        assertThat(upper).doesNotContain("DELETE FROM");
        assertThat(upper).doesNotContain("TRUNCATE");
        assertThat(upper).doesNotContain("UPDATE CRICKET_MATCHES");
    }

    @Test
    @DisplayName("V24 adds actual start and venue timezone columns additively without backfilling")
    void v24AddsTimeContractColumns() throws Exception {
        String sql = migrationSql("V24__cricket_time_contract.sql");
        String upper = sql.toUpperCase();

        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS actual_start_at TIMESTAMPTZ");
        assertThat(sql).contains("ADD COLUMN IF NOT EXISTS venue_timezone VARCHAR(64)");
        assertThat(sql).contains("chk_cricket_matches_venue_timezone");
        assertThat(sql).contains("idx_cricket_matches_actual_start_at");
        assertThat(upper).doesNotContain("DROP TABLE");
        assertThat(upper).doesNotContain("DROP COLUMN");
        assertThat(upper).doesNotContain("DELETE FROM");
        assertThat(upper).doesNotContain("TRUNCATE");
        assertThat(upper).doesNotContain("UPDATE CRICKET_MATCHES");
    }

    private String migrationSql() throws Exception {
        return migrationSql("V15__cricket_unified_schema.sql");
    }

    private String migrationSql(String file) throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/db/migration/" + file)) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
