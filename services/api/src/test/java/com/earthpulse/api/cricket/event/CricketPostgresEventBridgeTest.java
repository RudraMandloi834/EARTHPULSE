package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;

import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CricketPostgresEventBridgeTest {

    @Mock private CricketSseService sseService;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final CricketSseProperties properties = new CricketSseProperties();

    @Test
    @DisplayName("A PostgreSQL notification payload is decoded and delivered to local clients")
    void decodesNotificationPayload() throws Exception {
        CricketPostgresEventBridge bridge = bridge("jdbc:postgresql://localhost/earthpulse");
        String payload = objectMapper.writeValueAsString(event("event-9").toWire());

        bridge.handlePayload(payload);

        ArgumentCaptor<CricketChangeEvent> captor = ArgumentCaptor.forClass(CricketChangeEvent.class);
        verify(sseService).deliverRemote(captor.capture());
        assertThat(captor.getValue().id()).isEqualTo("event-9");
        assertThat(captor.getValue().matchId()).isEqualTo("match-1");
    }

    @Test
    @DisplayName("Malformed notifications are ignored without failing the listener")
    void ignoresMalformedPayload() {
        CricketPostgresEventBridge bridge = bridge("jdbc:postgresql://localhost/earthpulse");

        assertThatCode(() -> bridge.handlePayload("{not-json")).doesNotThrowAnyException();
        assertThatCode(() -> bridge.handlePayload(" ")).doesNotThrowAnyException();

        verify(sseService, never()).deliverRemote(any());
    }

    @Test
    @DisplayName("The listener is not started when cross-instance delivery is disabled")
    void disabledCrossInstanceDoesNotStart() {
        properties.setCrossInstanceEnabled(false);
        CricketPostgresEventBridge bridge = bridge("jdbc:postgresql://localhost/earthpulse");

        bridge.onClientCountChanged(new CricketSseClientCountEvent(1));

        assertThat(bridge.isRunning()).isFalse();
    }

    @Test
    @DisplayName("A missing datasource URL does not start a listener thread")
    void missingDatasourceDoesNotStart() {
        CricketPostgresEventBridge bridge = bridge("");

        bridge.onClientCountChanged(new CricketSseClientCountEvent(1));

        assertThat(bridge.isRunning()).isFalse();
    }

    @Test
    @DisplayName("Stopping an inactive listener is a safe no-op")
    void stopIsIdempotent() {
        CricketPostgresEventBridge bridge = bridge("jdbc:postgresql://localhost/earthpulse");

        bridge.stop();
        bridge.stop();

        assertThat(bridge.isRunning()).isFalse();
    }

    private CricketPostgresEventBridge bridge(String url) {
        DataSourceProperties dataSourceProperties = new DataSourceProperties();
        dataSourceProperties.setUrl(url);
        dataSourceProperties.setUsername("test");
        dataSourceProperties.setPassword("test");
        return new CricketPostgresEventBridge(dataSourceProperties, objectMapper, sseService, properties);
    }

    private CricketChangeEvent event(String id) {
        Instant at = Instant.parse("2026-12-13T12:00:00Z");
        return new CricketChangeEvent(id, CricketChangeType.SCORE_UPDATED, "match-1", "BIGBALLS",
                at, at, new CricketEventPayload("match-1", "Alpha vs Beta", CricketMatchFormat.ODI,
                "Series", "Ground", at.atOffset(ZoneOffset.UTC), CricketMatchStatus.LIVE,
                new CricketScore("10.0", 80, 2, null, 80, 60), false, null, at, at));
    }
}
