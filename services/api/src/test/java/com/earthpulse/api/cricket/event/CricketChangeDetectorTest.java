package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.TeamRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketChangeDetectorTest {

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-12-13T08:30:00Z");

    @Test
    @DisplayName("An identical refresh produces no event")
    void unchangedStateProducesNoEvent() {
        CricketMatch match = match(CricketMatchStatus.LIVE, 120, 3, false);

        assertThat(CricketChangeDetector.detect(match, match)).isNull();
    }

    @Test
    @DisplayName("A new match produces a created event")
    void newMatchProducesCreatedEvent() {
        assertThat(CricketChangeDetector.detect(null, match(CricketMatchStatus.SCHEDULED, 0, 0, false)))
                .isEqualTo(CricketChangeType.MATCH_CREATED);
    }

    @Test
    @DisplayName("A scheduled match becoming live produces a started event")
    void scheduledToLiveProducesStartedEvent() {
        assertThat(CricketChangeDetector.detect(
                match(CricketMatchStatus.SCHEDULED, 0, 0, false),
                match(CricketMatchStatus.LIVE, 0, 0, false)))
                .isEqualTo(CricketChangeType.MATCH_STARTED);
    }

    @Test
    @DisplayName("A score change produces a score event")
    void scoreChangeProducesScoreEvent() {
        assertThat(CricketChangeDetector.detect(
                match(CricketMatchStatus.LIVE, 120, 3, false),
                match(CricketMatchStatus.LIVE, 121, 3, false)))
                .isEqualTo(CricketChangeType.SCORE_UPDATED);
    }

    @Test
    @DisplayName("A provider correction that lowers a score is still a material event")
    void downwardCorrectionIsAccepted() {
        assertThat(CricketChangeDetector.detect(
                match(CricketMatchStatus.LIVE, 150, 4, false),
                match(CricketMatchStatus.LIVE, 140, 4, false)))
                .isEqualTo(CricketChangeType.SCORE_UPDATED);
    }

    @Test
    @DisplayName("A status change other than start produces a match update")
    void statusChangeProducesMatchUpdate() {
        assertThat(CricketChangeDetector.detect(
                match(CricketMatchStatus.LIVE, 120, 3, false),
                match(CricketMatchStatus.COMPLETED, 120, 3, false)))
                .isEqualTo(CricketChangeType.MATCH_UPDATED);
    }

    @Test
    @DisplayName("Scorecard availability change produces a scorecard event")
    void scorecardAvailabilityProducesScorecardEvent() {
        assertThat(CricketChangeDetector.detect(
                match(CricketMatchStatus.COMPLETED, 220, 8, false),
                match(CricketMatchStatus.COMPLETED, 220, 8, true)))
                .isEqualTo(CricketChangeType.SCORECARD_UPDATED);
    }

    @Test
    @DisplayName("Metadata-only changes produce a match update, not a score event")
    void metadataChangeProducesMatchUpdate() {
        CricketMatch before = match(CricketMatchStatus.SCHEDULED, 0, 0, false);
        CricketMatch after = new CricketMatch(before.id(), "Alpha vs Gamma", before.teams(),
                before.format(), before.series(), before.venue(), before.scheduledAt(),
                before.status(), before.score(), before.innings(), before.scorecardAvailable(),
                before.primaryProvider());

        assertThat(CricketChangeDetector.detect(before, after))
                .isEqualTo(CricketChangeType.MATCH_UPDATED);
    }

    @Test
    @DisplayName("Overs-only and result-only differences count as score changes")
    void oversAndResultAreMaterial() {
        CricketMatch before = match(CricketMatchStatus.LIVE, 120, 3, false);
        CricketMatch overs = new CricketMatch(before.id(), before.headline(), before.teams(),
                before.format(), before.series(), before.venue(), before.scheduledAt(),
                before.status(), new CricketScore("18.4", 120, 3, null, 120, 90),
                before.innings(), false, before.primaryProvider());
        CricketMatch result = new CricketMatch(before.id(), before.headline(), before.teams(),
                before.format(), before.series(), before.venue(), before.scheduledAt(),
                before.status(), new CricketScore("18.3", 120, 3, "Alpha won", 120, 90),
                before.innings(), false, before.primaryProvider());

        assertThat(CricketChangeDetector.detect(before, overs)).isEqualTo(CricketChangeType.SCORE_UPDATED);
        assertThat(CricketChangeDetector.detect(before, result)).isEqualTo(CricketChangeType.SCORE_UPDATED);
    }

    private CricketMatch match(CricketMatchStatus status, int total, int wickets, boolean scorecardAvailable) {
        return new CricketMatch("match-1", "Alpha vs Beta",
                List.of(new TeamRef("Alpha", "ALP", null), new TeamRef("Beta", "BET", null)),
                CricketMatchFormat.ODI, "Test ODI Series", "Ground", START, status,
                new CricketScore("18.3", total, wickets, null, total, 90),
                List.of(), scorecardAvailable, CricketProvider.BIGBALLS);
    }
}
