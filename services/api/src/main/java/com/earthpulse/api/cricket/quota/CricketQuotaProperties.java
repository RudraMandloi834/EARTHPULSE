package com.earthpulse.api.cricket.quota;

import com.earthpulse.api.cricket.model.CricketProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Conservative daily budgets. Verified provider limits are 2,000/day for Big
 * Balls and 100/day for Highlightly Basic; defaults stay below both and keep a
 * reserve that only high-priority live requests may consume.
 */
@Component
public class CricketQuotaProperties {

    public static final int BIGBALLS_VERIFIED_DAILY_LIMIT = 2_000;
    public static final int HIGHLIGHTLY_VERIFIED_DAILY_LIMIT = 100;

    @Value("${CRICKET_BIGBALLS_DAILY_BUDGET:1500}")
    private int bigBallsDailyBudget = 1_500;

    @Value("${CRICKET_BIGBALLS_LIVE_RESERVE:200}")
    private int bigBallsLiveReserve = 200;

    @Value("${CRICKET_HIGHLIGHTLY_DAILY_BUDGET:80}")
    private int highlightlyDailyBudget = 80;

    @Value("${CRICKET_HIGHLIGHTLY_LIVE_RESERVE:10}")
    private int highlightlyLiveReserve = 10;

    public int getDailyBudget(CricketProvider provider) {
        return switch (provider) {
            case BIGBALLS -> clamp(bigBallsDailyBudget, BIGBALLS_VERIFIED_DAILY_LIMIT);
            case HIGHLIGHTLY -> clamp(highlightlyDailyBudget, HIGHLIGHTLY_VERIFIED_DAILY_LIMIT);
        };
    }

    public int getLiveReserve(CricketProvider provider) {
        return switch (provider) {
            case BIGBALLS -> Math.max(0, Math.min(bigBallsLiveReserve, getDailyBudget(provider)));
            case HIGHLIGHTLY -> Math.max(0, Math.min(highlightlyLiveReserve, getDailyBudget(provider)));
        };
    }

    /** Budget available to ordinary (non-priority) requests. */
    public int getNormalLimit(CricketProvider provider) {
        return Math.max(0, getDailyBudget(provider) - getLiveReserve(provider));
    }

    public int getBigBallsDailyBudget() {
        return bigBallsDailyBudget;
    }

    public void setBigBallsDailyBudget(int bigBallsDailyBudget) {
        this.bigBallsDailyBudget = bigBallsDailyBudget;
    }

    public int getBigBallsLiveReserve() {
        return bigBallsLiveReserve;
    }

    public void setBigBallsLiveReserve(int bigBallsLiveReserve) {
        this.bigBallsLiveReserve = bigBallsLiveReserve;
    }

    public int getHighlightlyDailyBudget() {
        return highlightlyDailyBudget;
    }

    public void setHighlightlyDailyBudget(int highlightlyDailyBudget) {
        this.highlightlyDailyBudget = highlightlyDailyBudget;
    }

    public int getHighlightlyLiveReserve() {
        return highlightlyLiveReserve;
    }

    public void setHighlightlyLiveReserve(int highlightlyLiveReserve) {
        this.highlightlyLiveReserve = highlightlyLiveReserve;
    }

    private static int clamp(int configured, int verifiedLimit) {
        if (configured <= 0) {
            return 0;
        }
        return Math.min(configured, verifiedLimit);
    }
}
