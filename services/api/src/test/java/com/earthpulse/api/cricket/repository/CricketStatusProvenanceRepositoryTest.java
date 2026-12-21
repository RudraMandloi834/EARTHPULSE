package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.TeamRef;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CricketStatusProvenanceRepositoryTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("SQL active-status query excludes stale/unverified active rows and includes fresh confirmed rows")
    void activeQueryRequiresFreshObservation() throws Exception {
        String token = "prov-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        CricketMatchEntity stale = match(token + "-stale", "LIVE", "LIVE",
                now.minusSeconds(2 * 3600L), "HIGHLIGHTLY");
        CricketMatchEntity unverified = match(token + "-unverified", "STUMPS", "STUMPS",
                null, null);
        CricketMatchEntity fresh = match(token + "-fresh", "LIVE", "LIVE",
                now.minusSeconds(60), "BIGBALLS");
        matchRepository.saveAllAndFlush(List.of(stale, unverified, fresh));

        CricketMatchFilter filter = new CricketMatchFilter(null, null, null, token, null);
        var page = matchRepository.queryMatches(CricketMatchStatus.LIVE, filter, 10).orElseThrow();

        assertThat(page.rows()).extracting(CricketMatchSummaryProjection::id)
                .containsExactly(token + "-fresh");
        assertThat(page.totalItems()).isEqualTo(1);
        assertThat(page.rows().get(0).statusObservedAt()).isNotNull();
        assertThat(page.rows().get(0).statusProvider()).isEqualTo("BIGBALLS");
    }

    private CricketMatchEntity match(String id, String status, String phase,
                                     Instant observedAt, String statusProvider) throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(statusProvider == null ? "BIGBALLS" : statusProvider);
        entity.setProviderId("pid-" + id);
        entity.setPrimaryProvider(entity.getProvider());
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setFormat("T20I");
        entity.setSeries("Series " + id.substring(0, id.lastIndexOf('-')));
        entity.setSeries("Provenance Test " + id.substring(0, id.lastIndexOf('-')));
        entity.setVenue("Test Ground");
        entity.setHeadline("Australia vs New Zealand");
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("Australia", "AUS", null), new TeamRef("New Zealand", "NZ", null))));
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-17T00:30:00Z"));
        entity.setStatusProvider(statusProvider);
        entity.setStatusObservedAt(observedAt);
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        return entity;
    }
}
