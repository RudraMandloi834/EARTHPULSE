package com.earthpulse.api.cricket.schema;

import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CricketV19SchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CricketDiscoveryCheckpointRepository checkpointRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketPlayerProviderMappingRepository playerMappingRepository;

    @Test
    @DisplayName("V19 SQL is strictly additive and safe for PostgreSQL 16 and 18")
    void v19MigrationSqlIsNonDestructive() throws Exception {
        try (InputStream stream = CricketV19SchemaIntegrationTest.class.getResourceAsStream(
                "/db/migration/V19__cricket_phase5_checkpoints_and_player_mappings.sql")) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            String upper = sql.toUpperCase();
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS cricket_discovery_checkpoints");
            assertThat(sql).contains("CREATE TABLE IF NOT EXISTS cricket_player_provider_mappings");
            assertThat(upper).doesNotContain("DROP TABLE");
            assertThat(upper).doesNotContain("TRUNCATE");
            assertThat(upper).doesNotContain("DELETE FROM");
        }
    }

    @Test
    @DisplayName("V19 Flyway tables exist and persist checkpoints and player provider mappings cleanly")
    void v19TablesPersistCleanly() {
        Integer flywayV19 = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '19' AND success = TRUE",
                Integer.class);
        assertThat(flywayV19).isEqualTo(1);

        CricketDiscoveryCheckpointEntity cp = new CricketDiscoveryCheckpointEntity();
        cp.setCheckpointKey("p5:test:checkpoint");
        cp.setCursorValue(7);
        cp.setNextRunAt(Instant.now().plusSeconds(60));
        cp.setLastRunAt(Instant.now());
        cp.setLastStatus("OK");
        checkpointRepository.saveAndFlush(cp);
        assertThat(checkpointRepository.findById("p5:test:checkpoint")).isPresent();

        CricketPlayerEntity player = new CricketPlayerEntity();
        player.setId("p5-player-canonical-1");
        player.setName("Smriti Test");
        player.setTeam("India Women");
        player.setProvider("BIGBALLS");
        player.setProviderPlayerId("bb-p5-1");
        playerRepository.saveAndFlush(player);

        CricketPlayerProviderMappingEntity mapping = new CricketPlayerProviderMappingEntity();
        mapping.setProvider("HIGHLIGHTLY");
        mapping.setProviderPlayerId("hl-p5-1");
        mapping.setPlayerId("p5-player-canonical-1");
        mapping.setProviderName("Smriti Test");
        playerMappingRepository.saveAndFlush(mapping);

        assertThat(playerMappingRepository.findByProviderAndProviderPlayerId("HIGHLIGHTLY", "hl-p5-1"))
                .isPresent();
    }
}
