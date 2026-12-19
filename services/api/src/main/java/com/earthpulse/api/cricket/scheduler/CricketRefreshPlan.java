package com.earthpulse.api.cricket.scheduler;

import java.time.Duration;

/**
 * Result of interval selection. {@code FIXTURES} means "refresh the fixture
 * list" (never a live bulk poll); {@code LIVE} means "refresh live scores".
 */
public record CricketRefreshPlan(RefreshKind kind, Duration interval, String reason) {

    public enum RefreshKind {
        NONE,
        FIXTURES,
        LIVE
    }

    public static CricketRefreshPlan none(String reason) {
        return new CricketRefreshPlan(RefreshKind.NONE, null, reason);
    }

    public static CricketRefreshPlan fixtures(Duration interval, String reason) {
        return new CricketRefreshPlan(RefreshKind.FIXTURES, interval, reason);
    }

    public static CricketRefreshPlan live(Duration interval, String reason) {
        return new CricketRefreshPlan(RefreshKind.LIVE, interval, reason);
    }
}
