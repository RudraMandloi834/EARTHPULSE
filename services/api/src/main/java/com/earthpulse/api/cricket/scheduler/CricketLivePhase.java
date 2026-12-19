package com.earthpulse.api.cricket.scheduler;

/**
 * Observed phase of a cricket match. Provider text is mapped here so the
 * refresh policy can slow down during breaks without interpreting free text
 * inside the scheduler.
 */
public enum CricketLivePhase {
    NOT_STARTED,
    LIVE,
    INNINGS_BREAK,
    RAIN_DELAY,
    TEA,
    LUNCH,
    STUMPS,
    COMPLETED
}
