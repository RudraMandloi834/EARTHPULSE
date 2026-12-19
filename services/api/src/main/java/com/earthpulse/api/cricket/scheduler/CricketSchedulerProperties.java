package com.earthpulse.api.cricket.scheduler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;

/**
 * Configuration for the cricket-only adaptive scheduler. Every value has a
 * conservative default; the scheduler itself is disabled unless
 * {@code earthpulse.cricket.scheduler.enabled=true} (via
 * {@code CRICKET_SCHEDULER_ENABLED=true} in runtime configuration).
 */
@Component
public class CricketSchedulerProperties {

    @Value("${earthpulse.cricket.scheduler.enabled:false}")
    private boolean enabled = false;

    @Value("${CRICKET_SCHEDULER_TICK_MS:30000}")
    private long tickMs = 30_000L;

    @Value("${CRICKET_SCHEDULER_INITIAL_DELAY_MS:15000}")
    private long initialDelayMs = 15_000L;

    @Value("${CRICKET_SCHEDULER_LEASE_TTL_SECONDS:300}")
    private long leaseTtlSeconds = 300L;

    @Value("${CRICKET_SCHEDULER_OWNER_ID:}")
    private String ownerId = "";

    @Value("${CRICKET_SCHEDULER_LIVE_LIMIT:50}")
    private int livePollLimit = 50;

    @Value("${CRICKET_SCHEDULER_LIVE_STATE_LIMIT:10}")
    private int liveStatePollLimit = 10;

    @Value("${CRICKET_SCHEDULER_FIXTURE_LIMIT:50}")
    private int fixturePollLimit = 50;

    @Value("${CRICKET_REFRESH_EMPTY_MS:900000}")
    private long emptyRefreshMs = 900_000L;

    @Value("${CRICKET_REFRESH_UPCOMING_FAR_MS:43200000}")
    private long upcomingFarMs = 43_200_000L;

    @Value("${CRICKET_REFRESH_UPCOMING_24H_MS:1800000}")
    private long upcomingWithin24hMs = 1_800_000L;

    @Value("${CRICKET_REFRESH_STARTING_SOON_MS:300000}")
    private long startingSoonMs = 300_000L;

    @Value("${CRICKET_REFRESH_LIVE_MS:60000}")
    private long liveMs = 60_000L;

    @Value("${CRICKET_REFRESH_LIVE_PRIORITY_MS:30000}")
    private long livePriorityMs = 30_000L;

    @Value("${CRICKET_REFRESH_BREAK_MS:240000}")
    private long breakMs = 240_000L;

    @Value("${CRICKET_REFRESH_INTERMISSION_MS:720000}")
    private long intermissionMs = 720_000L;

    @Value("${CRICKET_PRIORITY_SERIES:}")
    private String prioritySeries = "";

    @Value("${CRICKET_RETENTION_ENABLED:true}")
    private boolean retentionEnabled = true;

    @Value("${CRICKET_RETENTION_INTERVAL_MS:86400000}")
    private long retentionIntervalMs = 86_400_000L;

    @Value("${CRICKET_DISCOVERY_COMPLETED_MS:3600000}")
    private long completedRefreshMs = 3_600_000L;

    @Value("${CRICKET_DISCOVERY_SERIES_MS:21600000}")
    private long seriesRefreshMs = 21_600_000L;

    @Value("${CRICKET_RECONCILE_INTERVAL_MS:3600000}")
    private long reconcileIntervalMs = 3_600_000L;

    @Value("${CRICKET_HIGHLIGHTLY_DISCOVERY_INTERVAL_MS:5400000}")
    private long highlightlyDiscoveryIntervalMs = 5_400_000L;

    @Value("${CRICKET_STALE_SCHEDULED_GRACE_MS:7200000}")
    private long staleScheduledGraceMs = 7_200_000L;

    @Value("${CRICKET_STALE_SCHEDULED_RECHECK_MS:1800000}")
    private long staleScheduledRecheckMs = 1_800_000L;

    @Value("${CRICKET_STALE_SCHEDULED_LOOKUPS_PER_RUN:8}")
    private int staleScheduledLookupsPerRun = 8;

    // Completed scorecard recovery is bounded per reconcile tick. Raised from
    // 6 to 12/hour (Phase 5.2) to drain the historical Big Balls backlog within
    // the ~1,300/day normal budget while confirmed-unavailable cards back off.
    @Value("${CRICKET_COMPLETED_SCORECARD_RECOVERY_BATCH:12}")
    private int completedScorecardRecoveryBatch = 12;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getTickMs() {
        return tickMs;
    }

    public void setTickMs(long tickMs) {
        this.tickMs = Math.max(1_000L, tickMs);
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {
        this.initialDelayMs = Math.max(0L, initialDelayMs);
    }

    public long getLeaseTtlSeconds() {
        return leaseTtlSeconds;
    }

    public void setLeaseTtlSeconds(long leaseTtlSeconds) {
        this.leaseTtlSeconds = Math.max(30L, leaseTtlSeconds);
    }

    public String getOwnerId() {
        return ownerId == null || ownerId.isBlank() ? defaultOwnerId() : ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public int getLivePollLimit() {
        return livePollLimit;
    }

    public void setLivePollLimit(int livePollLimit) {
        this.livePollLimit = Math.max(1, Math.min(livePollLimit, 50));
    }

    public int getLiveStatePollLimit() {
        return liveStatePollLimit;
    }

    public void setLiveStatePollLimit(int liveStatePollLimit) {
        this.liveStatePollLimit = Math.max(0, Math.min(liveStatePollLimit, 50));
    }

    public int getFixturePollLimit() {
        return fixturePollLimit;
    }

    public void setFixturePollLimit(int fixturePollLimit) {
        this.fixturePollLimit = Math.max(1, Math.min(fixturePollLimit, 50));
    }

    public Duration getEmptyRefresh() {
        return Duration.ofMillis(emptyRefreshMs);
    }

    public void setEmptyRefreshMs(long emptyRefreshMs) {
        this.emptyRefreshMs = Math.max(60_000L, emptyRefreshMs);
    }

    public Duration getUpcomingFar() {
        return Duration.ofMillis(upcomingFarMs);
    }

    public void setUpcomingFarMs(long upcomingFarMs) {
        this.upcomingFarMs = Math.max(60_000L, upcomingFarMs);
    }

    public Duration getUpcomingWithin24h() {
        return Duration.ofMillis(upcomingWithin24hMs);
    }

    public void setUpcomingWithin24hMs(long upcomingWithin24hMs) {
        this.upcomingWithin24hMs = Math.max(60_000L, upcomingWithin24hMs);
    }

    public Duration getStartingSoon() {
        return Duration.ofMillis(startingSoonMs);
    }

    public void setStartingSoonMs(long startingSoonMs) {
        this.startingSoonMs = Math.max(30_000L, startingSoonMs);
    }

    public Duration getLive() {
        return Duration.ofMillis(liveMs);
    }

    public void setLiveMs(long liveMs) {
        this.liveMs = Math.max(10_000L, liveMs);
    }

    public Duration getLivePriority() {
        return Duration.ofMillis(livePriorityMs);
    }

    public void setLivePriorityMs(long livePriorityMs) {
        this.livePriorityMs = Math.max(10_000L, livePriorityMs);
    }

    public Duration getBreak() {
        return Duration.ofMillis(breakMs);
    }

    public void setBreakMs(long breakMs) {
        this.breakMs = Math.max(30_000L, breakMs);
    }

    public Duration getIntermission() {
        return Duration.ofMillis(intermissionMs);
    }

    public void setIntermissionMs(long intermissionMs) {
        this.intermissionMs = Math.max(60_000L, intermissionMs);
    }

    public boolean isRetentionEnabled() {
        return retentionEnabled;
    }

    public void setRetentionEnabled(boolean retentionEnabled) {
        this.retentionEnabled = retentionEnabled;
    }

    public Duration getRetentionInterval() {
        return Duration.ofMillis(retentionIntervalMs);
    }

    public void setRetentionIntervalMs(long retentionIntervalMs) {
        this.retentionIntervalMs = Math.max(60_000L, retentionIntervalMs);
    }

    public Duration getCompletedRefresh() {
        return Duration.ofMillis(completedRefreshMs);
    }

    public void setCompletedRefreshMs(long completedRefreshMs) {
        this.completedRefreshMs = Math.max(60_000L, completedRefreshMs);
    }

    public Duration getSeriesRefresh() {
        return Duration.ofMillis(seriesRefreshMs);
    }

    public void setSeriesRefreshMs(long seriesRefreshMs) {
        this.seriesRefreshMs = Math.max(60_000L, seriesRefreshMs);
    }

    public Duration getReconcileInterval() {
        return Duration.ofMillis(reconcileIntervalMs);
    }

    public void setReconcileIntervalMs(long reconcileIntervalMs) {
        this.reconcileIntervalMs = Math.max(60_000L, reconcileIntervalMs);
    }

    public Duration getHighlightlyDiscoveryInterval() {
        return Duration.ofMillis(highlightlyDiscoveryIntervalMs);
    }

    public void setHighlightlyDiscoveryIntervalMs(long highlightlyDiscoveryIntervalMs) {
        this.highlightlyDiscoveryIntervalMs = Math.max(60_000L, highlightlyDiscoveryIntervalMs);
    }

    public Duration getStaleScheduledGrace() {
        return Duration.ofMillis(staleScheduledGraceMs);
    }

    public void setStaleScheduledGraceMs(long staleScheduledGraceMs) {
        this.staleScheduledGraceMs = Math.max(60_000L, staleScheduledGraceMs);
    }

    public Duration getStaleScheduledRecheckInterval() {
        return Duration.ofMillis(staleScheduledRecheckMs);
    }

    public void setStaleScheduledRecheckMs(long staleScheduledRecheckMs) {
        this.staleScheduledRecheckMs = Math.max(60_000L, staleScheduledRecheckMs);
    }

    public int getStaleScheduledLookupsPerRun() {
        return staleScheduledLookupsPerRun;
    }

    public void setStaleScheduledLookupsPerRun(int staleScheduledLookupsPerRun) {
        this.staleScheduledLookupsPerRun = Math.max(0, staleScheduledLookupsPerRun);
    }

    public int getCompletedScorecardRecoveryBatch() {
        return completedScorecardRecoveryBatch;
    }

    public void setCompletedScorecardRecoveryBatch(int completedScorecardRecoveryBatch) {
        this.completedScorecardRecoveryBatch = Math.max(0, completedScorecardRecoveryBatch);
    }

    public boolean isPrioritySeries(String series) {
        if (series == null || series.isBlank() || prioritySeries == null || prioritySeries.isBlank()) {
            return false;
        }
        String normalized = series.toLowerCase();
        return Arrays.stream(prioritySeries.split(","))
                .map(String::trim)
                .filter(token -> !token.isEmpty())
                .map(String::toLowerCase)
                .anyMatch(normalized::contains);
    }

    public String getPrioritySeries() {
        return prioritySeries;
    }

    public void setPrioritySeries(String prioritySeries) {
        this.prioritySeries = prioritySeries;
    }

    private static String defaultOwnerId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "localhost";
        }
        String jvm = ManagementFactory.getRuntimeMXBean().getName();
        String suffix = Integer.toUnsignedString(jvm.hashCode(), 36);
        String value = host + "-" + jvm + "-" + suffix;
        return value.length() > 64 ? value.substring(0, 64) : value;
    }
}
