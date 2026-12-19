package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.model.CricketMatchStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;

/**
 * Pure adaptive refresh policy. It never calls a provider and never reads the
 * database, which makes every state transition directly testable.
 */
@Component
public class CricketRefreshPolicy {

    private static final Duration STARTING_SOON_WINDOW = Duration.ofMinutes(60);
    private static final Duration WITHIN_24H_WINDOW = Duration.ofHours(24);

    private final CricketSchedulerProperties properties;

    public CricketRefreshPolicy(CricketSchedulerProperties properties) {
        this.properties = properties;
    }

    public CricketRefreshPlan plan(Collection<CricketMatchScheduleState> matches, Instant now) {
        if (matches == null || matches.isEmpty()) {
            // No known matches: a low-frequency fixture refresh discovers the
            // next fixtures. There is deliberately no live polling here.
            return CricketRefreshPlan.fixtures(properties.getEmptyRefresh(), "no matches");
        }

        Duration liveInterval = null;
        String liveReason = null;
        Duration fixtureInterval = null;
        String fixtureReason = null;
        boolean hasScheduled = false;

        OffsetDateTime nowOffset = now.atOffset(java.time.ZoneOffset.UTC);

        for (CricketMatchScheduleState match : matches) {
            if (match == null || match.status() == null) {
                continue;
            }
            if (match.status().isActivePlay()) {
                Duration interval = liveInterval(match);
                if (interval == null) {
                    continue;
                }
                if (liveInterval == null || interval.compareTo(liveInterval) < 0) {
                    liveInterval = interval;
                    liveReason = reasonFor(match);
                }
            } else if (match.status() == CricketMatchStatus.SCHEDULED) {
                hasScheduled = true;
                Duration interval = upcomingInterval(match.scheduledAt(), nowOffset);
                if (fixtureInterval == null || interval.compareTo(fixtureInterval) < 0) {
                    fixtureInterval = interval;
                    fixtureReason = upcomingReason(match.scheduledAt(), nowOffset);
                }
            }
        }

        if (liveInterval != null) {
            return CricketRefreshPlan.live(liveInterval, liveReason);
        }
        if (hasScheduled && fixtureInterval != null) {
            return CricketRefreshPlan.fixtures(fixtureInterval, fixtureReason);
        }
        return CricketRefreshPlan.none("no active or upcoming matches");
    }

    /**
     * Interval for one live match. Break phases take precedence over priority
     * because there is no new ball-by-ball data while play is stopped.
     */
    public Duration liveInterval(CricketMatchScheduleState match) {
        if (match.status() == null || match.status().isTerminal()
                || match.status() == CricketMatchStatus.UNKNOWN
                || match.status() == CricketMatchStatus.SCHEDULED) {
            return null;
        }
        CricketLivePhase phase = match.phase() == null ? CricketLivePhase.LIVE : match.phase();
        if (phase == CricketLivePhase.COMPLETED) {
            return null;
        }
        if (match.status() == CricketMatchStatus.STUMPS) {
            return properties.getIntermission();
        }
        if (match.status() == CricketMatchStatus.INNINGS_BREAK
                || match.status() == CricketMatchStatus.DELAYED
                || match.status() == CricketMatchStatus.INTERRUPTED) {
            return properties.getBreak();
        }
        return switch (phase) {
            case COMPLETED -> null;
            case TEA, LUNCH, STUMPS -> properties.getIntermission();
            case INNINGS_BREAK, RAIN_DELAY -> properties.getBreak();
            case LIVE, NOT_STARTED -> match.priority()
                    ? properties.getLivePriority() : properties.getLive();
        };
    }

    public Duration upcomingInterval(OffsetDateTime scheduledAt, OffsetDateTime now) {
        if (scheduledAt == null) {
            return properties.getUpcomingFar();
        }
        Duration until = Duration.between(now, scheduledAt);
        if (until.isNegative()) {
            // A fixture whose start time has passed but is still marked
            // scheduled is about to be picked up as live; refresh soon.
            return properties.getStartingSoon();
        }
        if (until.compareTo(STARTING_SOON_WINDOW) <= 0) {
            return properties.getStartingSoon();
        }
        if (until.compareTo(WITHIN_24H_WINDOW) <= 0) {
            return properties.getUpcomingWithin24h();
        }
        return properties.getUpcomingFar();
    }

    private String upcomingReason(OffsetDateTime scheduledAt, OffsetDateTime now) {
        if (scheduledAt == null) {
            return "upcoming (unknown start)";
        }
        Duration until = Duration.between(now, scheduledAt);
        if (until.compareTo(STARTING_SOON_WINDOW) <= 0) {
            return "starting soon";
        }
        if (until.compareTo(WITHIN_24H_WINDOW) <= 0) {
            return "upcoming within 24h";
        }
        return "upcoming far";
    }

    private String reasonFor(CricketMatchScheduleState match) {
        CricketLivePhase phase = match.phase() == null ? CricketLivePhase.LIVE : match.phase();
        return switch (phase) {
            case TEA, LUNCH, STUMPS -> "intermission";
            case INNINGS_BREAK, RAIN_DELAY -> "break";
            default -> match.priority() ? "live priority" : "live";
        };
    }
}
