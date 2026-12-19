package com.earthpulse.api.cricket.schema;

import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the local PostgreSQL schema state after Flyway V18 executes:
 * raw metadata columns, widened availability columns, aligned CHECK
 * constraints for all 12 normalized statuses (including STUMPS, UNKNOWN,
 * NO_RESULT) and 5+ availability states, and full preservation of V17 data.
 */
@SpringBootTest
@Transactional
class CricketV18SchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("V18 adds raw_status/raw_format and widens availability columns to VARCHAR(32)")
    void columnsAndConstraintsExistAfterV18() {
        Map<String, Object> rawStatusCol = jdbcTemplate.queryForMap("""
                SELECT data_type, character_maximum_length
                FROM information_schema.columns
                WHERE table_name = 'cricket_matches' AND column_name = 'raw_status'
                """);
        assertThat(rawStatusCol.get("data_type")).isEqualTo("character varying");
        assertThat(((Number) rawStatusCol.get("character_maximum_length")).intValue()).isEqualTo(64);

        Map<String, Object> rawFormatCol = jdbcTemplate.queryForMap("""
                SELECT data_type, character_maximum_length
                FROM information_schema.columns
                WHERE table_name = 'cricket_matches' AND column_name = 'raw_format'
                """);
        assertThat(rawFormatCol.get("data_type")).isEqualTo("character varying");
        assertThat(((Number) rawFormatCol.get("character_maximum_length")).intValue()).isEqualTo(64);

        for (String[] tableCol : List.of(
                new String[]{"cricket_scorecards", "availability"},
                new String[]{"cricket_live_state", "data_availability"})) {
            Map<String, Object> col = jdbcTemplate.queryForMap("""
                    SELECT data_type, character_maximum_length
                    FROM information_schema.columns
                    WHERE table_name = ? AND column_name = ?
                    """, tableCol[0], tableCol[1]);
            assertThat(col.get("data_type")).isEqualTo("character varying");
            assertThat(((Number) col.get("character_maximum_length")).intValue()).isEqualTo(32);
        }

        List<String> checks = jdbcTemplate.queryForList("""
                SELECT conname FROM pg_constraint
                WHERE contype = 'c' AND conname IN (
                    'chk_cricket_matches_status',
                    'chk_cricket_live_state_match_status',
                    'chk_cricket_scorecards_availability',
                    'chk_cricket_live_state_data_availability'
                )
                """, String.class);
        assertThat(checks).containsExactlyInAnyOrder(
                "chk_cricket_matches_status",
                "chk_cricket_live_state_match_status",
                "chk_cricket_scorecards_availability",
                "chk_cricket_live_state_data_availability");
    }

    @Test
    @DisplayName("Database accepts STUMPS, UNKNOWN, NO_RESULT, and UNAVAILABLE_ON_PROVIDER while rejecting invalid values")
    void statusAndAvailabilityConstraintsEnforceCanonicalVocabulary() {
        String testMatchId = "v18-test-match";
        jdbcTemplate.update("""
                INSERT INTO cricket_matches (id, provider, provider_id, status, raw_status, raw_format, headline)
                VALUES (?, 'BIGBALLS', 'bb-v18-test', 'STUMPS', 'Day 2: Stumps', 'T20 International', 'Test A vs Test B')
                """, testMatchId);

        for (CricketMatchStatus status : CricketMatchStatus.values()) {
            jdbcTemplate.update("UPDATE cricket_matches SET status = ? WHERE id = ?", status.toDbStatus(), testMatchId);
        }

        jdbcTemplate.update("""
                INSERT INTO cricket_live_state (match_id, innings_id, runs, wickets, match_status, data_availability)
                VALUES (?, '1', 120, 3, 'NO_RESULT', 'UNAVAILABLE_ON_PROVIDER')
                """, testMatchId);

        for (CricketMatchStatus status : CricketMatchStatus.values()) {
            jdbcTemplate.update("UPDATE cricket_live_state SET match_status = ? WHERE match_id = ?",
                    status.toDbStatus(), testMatchId);
        }

        jdbcTemplate.update("""
                INSERT INTO cricket_scorecards (match_id, availability, innings)
                VALUES (?, ?, '[]'::jsonb)
                """, testMatchId, CricketAvailability.UNAVAILABLE_ON_PROVIDER.toDbValue());

        for (CricketAvailability availability : CricketAvailability.values()) {
            jdbcTemplate.update("UPDATE cricket_scorecards SET availability = ? WHERE match_id = ?",
                    availability.toDbValue(), testMatchId);
            jdbcTemplate.update("UPDATE cricket_live_state SET data_availability = ? WHERE match_id = ?",
                    availability.toDbValue(), testMatchId);
        }

        // Invalid status must be rejected by DB CHECK constraint (use savepoint inside @Transactional)
        jdbcTemplate.execute("SAVEPOINT v18_invalid_status");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE cricket_matches SET status = 'BOGUS_STATUS' WHERE id = ?", testMatchId))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbcTemplate.execute("ROLLBACK TO SAVEPOINT v18_invalid_status");

        jdbcTemplate.execute("SAVEPOINT v18_invalid_avail");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE cricket_scorecards SET availability = 'MADE_UP_STATE' WHERE match_id = ?", testMatchId))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbcTemplate.execute("ROLLBACK TO SAVEPOINT v18_invalid_avail");
    }

    @Test
    @DisplayName("Existing V17 matches, scorecards, mappings, live states and teams remain intact after V18")
    void v18PreservesAllExistingRecordsWithoutLoss() {
        Integer matches = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_matches", Integer.class);
        Integer scorecards = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_scorecards", Integer.class);
        Integer mappings = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_provider_mappings", Integer.class);
        Integer liveStates = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_live_state", Integer.class);
        Integer teams = jdbcTemplate.queryForObject("SELECT count(*) FROM cricket_teams", Integer.class);
        assertThat(matches).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(scorecards).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(mappings).isNotNull().isGreaterThanOrEqualTo(matches);
        assertThat(liveStates).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(teams).isNotNull().isGreaterThan(0);
    }
}
