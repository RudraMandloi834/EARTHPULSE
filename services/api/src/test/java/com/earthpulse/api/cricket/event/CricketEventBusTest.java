package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CricketEventBusTest {

    @Mock private CricketSseService sseService;
    @Mock private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final CricketSseProperties properties = new CricketSseProperties();

    @Test
    @DisplayName("Local delivery always happens, even when cross-instance notify fails")
    void localDeliverySurvivesNotifyFailure() {
        properties.setCrossInstanceEnabled(true);
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
                .when(jdbcTemplate).execute(any(org.springframework.jdbc.core.ConnectionCallback.class));
        CricketEventBus bus = new CricketEventBus(sseService, jdbcTemplate, objectMapper, properties);
        CricketChangeEvent event = event("event-1");

        assertThatCode(() -> bus.publish(event)).doesNotThrowAnyException();

        verify(sseService).deliver(event);
    }

    @Test
    @DisplayName("Cross-instance notify is skipped when disabled")
    void notifySkippedWhenDisabled() {
        properties.setCrossInstanceEnabled(false);
        CricketEventBus bus = new CricketEventBus(sseService, jdbcTemplate, objectMapper, properties);

        bus.publish(event("event-2"));

        verify(sseService).deliver(any());
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("Remote events are handed to the local SSE service")
    void remoteEventsAreDeliveredLocally() {
        properties.setCrossInstanceEnabled(false);
        CricketEventBus bus = new CricketEventBus(sseService, jdbcTemplate, objectMapper, properties);

        bus.deliverRemote(event("event-3").toWire());

        verify(sseService).deliverRemote(any(CricketChangeEvent.class));
    }

    private CricketChangeEvent event(String id) {
        Instant at = Instant.parse("2026-12-13T12:00:00Z");
        return new CricketChangeEvent(id, CricketChangeType.SCORE_UPDATED, "match-1", "BIGBALLS",
                at, at, new CricketEventPayload("match-1", "Alpha vs Beta",
                com.earthpulse.api.cricket.model.CricketMatchFormat.ODI, "Series", "Ground",
                at.atOffset(java.time.ZoneOffset.UTC),
                com.earthpulse.api.cricket.model.CricketMatchStatus.LIVE,
                new com.earthpulse.api.cricket.model.CricketScore("10.0", 80, 2, null, 80, 60),
                false, null, at, at));
    }
}
