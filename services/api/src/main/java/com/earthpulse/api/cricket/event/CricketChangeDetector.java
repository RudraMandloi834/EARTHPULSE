package com.earthpulse.api.cricket.event;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;

import java.util.Objects;

/**
 * Pure material-change detection for persisted match state. A refresh that
 * returns identical data produces no event.
 */
public final class CricketChangeDetector {

    private CricketChangeDetector() {
    }

    public static CricketChangeType detect(CricketMatch before, CricketMatch after) {
        if (after == null) {
            return null;
        }
        if (before == null) {
            return CricketChangeType.MATCH_CREATED;
        }
        if (before.status() == CricketMatchStatus.SCHEDULED
                && after.status() == CricketMatchStatus.LIVE) {
            return CricketChangeType.MATCH_STARTED;
        }
        if (before.status() != after.status()) {
            return CricketChangeType.MATCH_UPDATED;
        }
        if (before.scorecardAvailable() != after.scorecardAvailable()) {
            return CricketChangeType.SCORECARD_UPDATED;
        }
        if (!sameScore(before.score(), after.score())) {
            // A provider correction may legitimately move a score down; it is
            // still a material change, never rejected as a "regression".
            return CricketChangeType.SCORE_UPDATED;
        }
        if (!Objects.equals(before.headline(), after.headline())
                || !Objects.equals(before.format(), after.format())
                || !Objects.equals(before.series(), after.series())
                || !Objects.equals(before.venue(), after.venue())
                || !Objects.equals(before.scheduledAt(), after.scheduledAt())) {
            return CricketChangeType.MATCH_UPDATED;
        }
        return null;
    }

    public static boolean sameScore(CricketScore before, CricketScore after) {
        if (before == null || after == null) {
            return before == after;
        }
        return Objects.equals(before.total(), after.total())
                && Objects.equals(before.wickets(), after.wickets())
                && Objects.equals(before.overs(), after.overs())
                && Objects.equals(before.homeScore(), after.homeScore())
                && Objects.equals(before.awayScore(), after.awayScore())
                && Objects.equals(before.result(), after.result());
    }
}
