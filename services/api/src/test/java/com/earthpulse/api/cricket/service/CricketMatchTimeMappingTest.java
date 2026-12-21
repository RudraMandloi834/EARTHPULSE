package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchSummaryProjection;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketMatchTimeMappingTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("Match API model normalizes scheduled/actual times to UTC and exposes explicit display timezone")
    void mapsUnitedTimeContractWithoutFabrication() throws Exception {
        CricketMatchEntity entity = baseEntity();
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-17T08:30:00+05:30"));

        CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);

        assertThat(model.scheduledAt()).isNotNull();
        assertThat(model.scheduledAt().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(model.scheduledAt().toInstant()).isEqualTo(Instant.parse("2026-12-17T03:00:00Z"));
        // No provider actual-start or venue-timezone value is never copied/inferred.
        assertThat(model.actualStartAt()).isNull();
        assertThat(model.venueTimezone()).isNull();
        assertThat(model.displayTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(model.displayTimezoneLabel()).isEqualTo("IST");
    }

    @Test
    @DisplayName("Persisted actual-start and valid venue timezone are mapped when genuinely supplied")
    void mapsActualStartAndVenueTimezoneWhenSupplied() throws Exception {
        CricketMatchEntity entity = baseEntity();
        entity.setScheduledAt(OffsetDateTime.parse("2026-12-17T03:00:00Z"));
        entity.setActualStartAt(OffsetDateTime.parse("2026-12-17T03:22:00Z"));
        entity.setVenueTimezone("Asia/Kolkata");

        CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);

        assertThat(model.actualStartAt()).isNotNull();
        assertThat(model.actualStartAt().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(model.actualStartAt().toInstant()).isEqualTo(Instant.parse("2026-12-17T03:22:00Z"));
        assertThat(model.actualStartAt().toInstant()).isNotEqualTo(model.scheduledAt().toInstant());
        assertThat(model.venueTimezone()).isEqualTo("Asia/Kolkata");
    }

    @Test
    @DisplayName("Invalid venue timezone is dropped instead of guessed from venue text")
    void dropsInvalidVenueTimezone() throws Exception {
        CricketMatchEntity entity = baseEntity();
        entity.setVenue("Eden Gardens, Kolkata");
        entity.setVenueTimezone("Kolkata Local");

        CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);

        assertThat(model.venue()).isEqualTo("Eden Gardens, Kolkata");
        assertThat(model.venueTimezone()).isNull();
    }

    @Test
    @DisplayName("Projection mapping sanitizes invalid scores and applies the same time contract")
    void mapsProjectionSafely() throws Exception {
        CricketMatchSummaryProjection row = new CricketMatchSummaryProjection(
                "proj-1",
                "BIGBALLS",
                "BIGBALLS",
                "LIVE",
                "LIVE",
                "T20I",
                "Series",
                "Eden Gardens",
                "India vs Australia",
                objectMapper.writeValueAsString(List.of(
                        new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null))),
                "{\"overs\":\"12.6\",\"total\":-10,\"wickets\":11,\"result\":\"  India won by 2 runs  \"}",
                null,
                true,
                OffsetDateTime.parse("2026-12-17T08:30:00+05:30"),
                null,
                null,
                null,
                "MENS",
                "INTERNATIONAL",
                true,
                "MENS_INTERNATIONAL",
                Instant.parse("2026-12-21T00:00:00Z"),
                Instant.parse("2026-12-20T23:58:00Z"),
                "BIGBALLS",
                OffsetDateTime.parse("2026-12-17T03:10:00+00:00"),
                "Asia/Kolkata");

        CricketMatch model = CricketModelMapper.toModel(row, objectMapper);

        assertThat(model.scheduledAt().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(model.scheduledAt().toInstant()).isEqualTo(Instant.parse("2026-12-17T03:00:00Z"));
        assertThat(model.actualStartAt().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(model.actualStartAt().toInstant()).isEqualTo(Instant.parse("2026-12-17T03:10:00Z"));
        assertThat(model.venueTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(model.displayTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(model.displayTimezoneLabel()).isEqualTo("IST");
        assertThat(model.score()).isNotNull();
        assertThat(model.score().overs()).isNull();
        assertThat(model.score().total()).isNull();
        assertThat(model.score().wickets()).isNull();
        assertThat(model.score().result()).isEqualTo("India won by 2 runs");
    }

    @Test
    @DisplayName("Read-boundary score parsing drops invalid persisted score values")
    void sanitizesStoredScoreJson() {
        assertThat(CricketModelMapper.parseScore(
                objectMapper, "{\"overs\":\"12.3\",\"total\":-5,\"wickets\":4,\"homeScore\":99}"))
                .isEqualTo(new CricketScore("12.3", null, 4, null, 99, null));
        assertThat(CricketModelMapper.parseScore(
                objectMapper, "{\"overs\":\"12.6\",\"total\":-1,\"wickets\":12}"))
                .isNull();
    }

    private CricketMatchEntity baseEntity() throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId("phase3-map-1");
        entity.setProvider("BIGBALLS");
        entity.setProviderId("bb-phase3-map-1");
        entity.setPrimaryProvider("BIGBALLS");
        entity.setStatus("SCHEDULED");
        entity.setMatchPhase("NOT_STARTED");
        entity.setFormat("T20I");
        entity.setSeries("Series");
        entity.setVenue("Eden Gardens");
        entity.setHeadline("India vs Australia");
        entity.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("India", "IND", null), new TeamRef("Australia", "AUS", null))));
        entity.setCreatedAt(Instant.parse("2026-12-16T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-12-16T00:00:00Z"));
        return entity;
    }
}
