package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketLinescore;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketPlayerCoverage;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.model.PlayerStat;
import com.earthpulse.api.cricket.model.PlayerSummary;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CricketMatchCentreCoverageTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Player coverage stays honest and empty when provider supplies no career or summary stats")
    void emptyPlayerCoverageIsExplicitlyUnavailable() {
        Instant updatedAt = Instant.parse("2026-12-18T10:00:00Z");
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(Map.of(), List.of(), updatedAt);

        assertThat(coverage.statsScope()).isEqualTo(CricketPlayerCoverage.Scope.NONE);
        assertThat(coverage.providerStatsAvailable()).isFalse();
        assertThat(coverage.careerBattingAvailable()).isFalse();
        assertThat(coverage.careerBowlingAvailable()).isFalse();
        assertThat(coverage.seasonBreakdownAvailable()).isFalse();
        assertThat(coverage.tournamentBreakdownAvailable()).isFalse();
        assertThat(coverage.earthpulseMatchHistoryOnly()).isTrue();
        assertThat(coverage.updatedAt()).isEqualTo(updatedAt);
    }

    @Test
    @DisplayName("Persisted career fields yield career coverage without inventing bowling or season stats")
    void careerBattingCoverageReflectsOnlyStoredFields() {
        Map<String, Object> profile = Map.of(
                "career", Map.of("matches", 24),
                "batting", Map.of("runs", 318));
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(profile, List.of(), null);

        assertThat(coverage.statsScope()).isEqualTo(CricketPlayerCoverage.Scope.CAREER);
        assertThat(coverage.providerStatsAvailable()).isTrue();
        assertThat(coverage.careerBattingAvailable()).isTrue();
        assertThat(coverage.careerBowlingAvailable()).isFalse();
        assertThat(coverage.seasonBreakdownAvailable()).isFalse();
        assertThat(coverage.earthpulseMatchHistoryOnly()).isFalse();
    }

    @Test
    @DisplayName("Season summary groups are labelled as season coverage, never as a full career career aggregate")
    void summaryOnlyStatsYieldSeasonScope() {
        List<PlayerSummary> summary = List.of(new PlayerSummary(2026, List.of(
                new PlayerStat("Batting runs", 145))));
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(Map.of(), summary, null);

        assertThat(coverage.statsScope()).isEqualTo(CricketPlayerCoverage.Scope.SEASON);
        assertThat(coverage.providerStatsAvailable()).isTrue();
        assertThat(coverage.careerBattingAvailable()).isTrue();
        assertThat(coverage.careerBowlingAvailable()).isFalse();
        assertThat(coverage.seasonBreakdownAvailable()).isTrue();
        assertThat(coverage.tournamentBreakdownAvailable()).isFalse();
        assertThat(coverage.earthpulseMatchHistoryOnly()).isFalse();
    }

    @Test
    @DisplayName("Match mapper preserves provider-supplied round and linescore without deriving values")
    void matchMapperPreservesRoundAndLinescore() {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId("mc-1");
        entity.setProvider("BIGBALLS");
        entity.setPrimaryProvider("BIGBALLS");
        entity.setStatus("COMPLETED");
        entity.setMatchPhase("COMPLETED");
        entity.setFormat("T20");
        entity.setHeadline("India vs Australia");
        entity.setTeams("[{\"name\":\"India\",\"shortName\":\"IND\"},{\"name\":\"Australia\",\"shortName\":\"AUS\"}]");
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-18T08:00:00Z"));
        entity.setRound("Final");
        entity.setLinescore("{\"home\":[171],\"away\":[167]}");

        CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);

        assertThat(model.round()).isEqualTo("Final");
        assertThat(model.linescore()).isNotNull();
        assertThat(model.linescore().home()).containsExactly(171);
        assertThat(model.linescore().away()).containsExactly(167);
    }

    @Test
    @DisplayName("Live state mapper preserves nullable match-centre fields exactly as persisted")
    void liveStateMapperPreservesAdditiveFields() {
        CricketLiveStateEntity entity = new CricketLiveStateEntity();
        entity.setMatchId("mc-1");
        entity.setInningsId("2");
        entity.setRuns(120);
        entity.setWickets(4);
        entity.setOvers("15.2");
        entity.setMatchStatus("LIVE");
        entity.setProvider("BIGBALLS");
        entity.setInningsNumber(2);
        entity.setBattingTeam("Australia");
        entity.setDlsTarget(190);
        entity.setResultMethod("DLS");
        entity.setMatchPhase("LIVE");

        CricketScoreState model = CricketModelMapper.toScoreState(entity);

        assertThat(model.inningsNumber()).isEqualTo(2);
        assertThat(model.battingTeam()).isEqualTo("Australia");
        assertThat(model.dlsTarget()).isEqualTo(190);
        assertThat(model.resultMethod()).isEqualTo("DLS");
        assertThat(model.matchPhase()).isEqualTo("LIVE");
    }

    @Test
    @DisplayName("V21 migration is additive and keeps historical highlight storage untouched")
    void v21MigrationIsAdditiveOnly() throws Exception {
        try (InputStream stream = CricketMatchCentreCoverageTest.class.getResourceAsStream(
                "/db/migration/V21__cricket_match_centre_fields.sql")) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            String upper = sql.toUpperCase();
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS round");
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS linescore");
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS innings_number");
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS batting_team");
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS dls_target");
            assertThat(sql).contains("ADD COLUMN IF NOT EXISTS result_method");
            assertThat(upper).doesNotContain("DROP TABLE");
            assertThat(upper).doesNotContain("DROP COLUMN");
            assertThat(upper).doesNotContain("DELETE FROM");
            assertThat(upper).doesNotContain("TRUNCATE");
            assertThat(upper).doesNotContain("ALTER TABLE CRICKET_HIGHLIGHTS");
        }
    }
}
