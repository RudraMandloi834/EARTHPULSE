package com.earthpulse.api.cricket.schema;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CricketV20SchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CricketLiveStateRepository liveStateRepository;

    @Test
    @DisplayName("V20 SQL is non-destructive and only drops NOT NULL on live-state score fields")
    void v20MigrationSqlIsNonDestructive() throws Exception {
        try (InputStream stream = CricketV20SchemaIntegrationTest.class.getResourceAsStream(
                "/db/migration/V20__cricket_live_state_nullable_score_fields.sql")) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            String upper = sql.toUpperCase();
            assertThat(sql).contains("ALTER COLUMN runs DROP NOT NULL");
            assertThat(sql).contains("ALTER COLUMN wickets DROP NOT NULL");
            assertThat(upper).doesNotContain("DROP TABLE");
            assertThat(upper).doesNotContain("TRUNCATE");
            assertThat(upper).doesNotContain("DELETE FROM");
            assertThat(upper).doesNotContain("DROP COLUMN");
        }
    }

    @Test
    @DisplayName("V20 schema persists unknown runs/wickets as NULL while preserving known values and CHECK constraint")
    void v20NullableScoreFieldsPersist() {
        Integer flywayV20 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '20' AND success = TRUE",
                Integer.class);
        assertThat(flywayV20).isEqualTo(1);

        List<Map<String, Object>> columns = jdbcTemplate.queryForList(
                "SELECT column_name, is_nullable FROM information_schema.columns "
                        + "WHERE table_name = 'cricket_live_state' "
                        + "AND column_name IN ('runs', 'wickets') ORDER BY column_name");
        assertThat(columns).hasSize(2);
        assertThat(columns).allSatisfy(column ->
                assertThat(column.get("is_nullable")).isEqualTo("YES"));

        Integer nonnegConstraint = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_constraint WHERE conname = 'chk_cricket_live_state_nonneg'",
                Integer.class);
        assertThat(nonnegConstraint).isEqualTo(1);

        jdbcTemplate.update(
                "INSERT INTO cricket_matches (id, provider, provider_id, status, headline, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                "v20-test-match", "BIGBALLS", "v20-provider-1", "LIVE", "Alpha vs Beta");

        CricketLiveStateEntity unknown = new CricketLiveStateEntity();
        unknown.setMatchId("v20-test-match");
        unknown.setInningsId("unknown-innings");
        unknown.setRuns(null);
        unknown.setWickets(null);
        unknown.setOvers("16.4");
        unknown.setProvider("BIGBALLS");
        unknown.setMatchStatus("LIVE");
        unknown.setMatchPhase("LIVE");
        unknown.setFetchedAt(Instant.now());
        unknown.setUpdatedAt(Instant.now());
        unknown.setDataAvailability("AVAILABLE");
        liveStateRepository.saveAndFlush(unknown);

        CricketLiveStateEntity loaded = liveStateRepository
                .findById(new CricketLiveStateEntity.PK("v20-test-match", "unknown-innings"))
                .orElseThrow();
        assertThat(loaded.getRuns()).isNull();
        assertThat(loaded.getWickets()).isNull();
        assertThat(loaded.getOvers()).isEqualTo("16.4");

        CricketLiveStateEntity known = new CricketLiveStateEntity();
        known.setMatchId("v20-test-match");
        known.setInningsId("known-innings");
        known.setRuns(142);
        known.setWickets(3);
        known.setProvider("BIGBALLS");
        known.setMatchStatus("LIVE");
        known.setMatchPhase("LIVE");
        known.setFetchedAt(Instant.now());
        known.setUpdatedAt(Instant.now());
        known.setDataAvailability("AVAILABLE");
        liveStateRepository.saveAndFlush(known);

        CricketLiveStateEntity loadedKnown = liveStateRepository
                .findById(new CricketLiveStateEntity.PK("v20-test-match", "known-innings"))
                .orElseThrow();
        assertThat(loadedKnown.getRuns()).isEqualTo(142);
        assertThat(loadedKnown.getWickets()).isEqualTo(3);
    }
}
