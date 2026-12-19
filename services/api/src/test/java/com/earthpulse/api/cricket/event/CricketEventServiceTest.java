package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CricketEventServiceTest {

    @Mock private CricketEventBus eventBus;

    private CricketEventService service;

    @BeforeEach
    void setUp() {
        service = new CricketEventService(eventBus, new CricketEventIdGenerator(""));
    }

    @Test
    @DisplayName("Unchanged scores never reach the event bus")
    void unchangedMatchPublishesNothing() {
        CricketMatch match = match(120, CricketMatchStatus.LIVE);

        service.matchChanged(match, match, CricketProvider.BIGBALLS, Instant.parse("2026-12-13T12:00:00Z"),
                Instant.parse("2026-12-13T12:00:01Z"));

        verify(eventBus, never()).publish(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("A score change publishes a compact event with distinct provider and Earthpulse timestamps")
    void scoreChangePublishesCompactEvent() {
        Instant recordedAt = Instant.parse("2026-12-13T12:00:00Z");
        Instant fetchedAt = Instant.parse("2026-12-13T12:00:02Z");

        service.matchChanged(match(120, CricketMatchStatus.LIVE), match(121, CricketMatchStatus.LIVE),
                CricketProvider.BIGBALLS, recordedAt, fetchedAt);

        ArgumentCaptor<CricketChangeEvent> captor = ArgumentCaptor.forClass(CricketChangeEvent.class);
        verify(eventBus).publish(captor.capture());
        CricketChangeEvent event = captor.getValue();
        assertThat(event.type()).isEqualTo(CricketChangeType.SCORE_UPDATED);
        assertThat(event.matchId()).isEqualTo("match-1");
        assertThat(event.provider()).isEqualTo("BIGBALLS");
        assertThat(event.providerRecordedAt()).isEqualTo(recordedAt);
        assertThat(event.fetchedAt()).isEqualTo(fetchedAt);
        assertThat(event.payload().score().total()).isEqualTo(121);
        assertThat(event.id()).isNotBlank();
    }

    @Test
    @DisplayName("Scorecard availability publishes a scorecard event")
    void scorecardChangePublishesEvent() {
        service.scorecardChanged(match(220, CricketMatchStatus.COMPLETED), CricketProvider.BIGBALLS,
                Instant.parse("2026-12-13T12:00:03Z"));

        ArgumentCaptor<CricketChangeEvent> captor = ArgumentCaptor.forClass(CricketChangeEvent.class);
        verify(eventBus).publish(captor.capture());
        assertThat(captor.getValue().type()).isEqualTo(CricketChangeType.SCORECARD_UPDATED);
    }

    @Test
    @DisplayName("Event ids are unique even within one millisecond")
    void eventIdsAreUnique() {
        CricketEventIdGenerator generator = new CricketEventIdGenerator("");
        Instant at = Instant.parse("2026-12-13T12:00:00Z");

        assertThat(generator.next(at)).isNotEqualTo(generator.next(at));
    }

    private CricketMatch match(int total, CricketMatchStatus status) {
        return new CricketMatch("match-1", "Alpha vs Beta",
                List.of(new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null)),
                CricketMatchFormat.ODI, "Test ODI Series", "Ground",
                OffsetDateTime.parse("2026-12-13T08:30:00Z"), status,
                new CricketScore("18.3", total, 3, null, total, 90), List.of(), false,
                CricketProvider.BIGBALLS);
    }
}
