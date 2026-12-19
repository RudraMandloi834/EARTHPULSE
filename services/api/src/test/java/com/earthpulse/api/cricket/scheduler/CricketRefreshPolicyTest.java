package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.model.CricketMatchStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CricketRefreshPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final OffsetDateTime NOW_OFFSET = NOW.atOffset(java.time.ZoneOffset.UTC);

    private final CricketSchedulerProperties properties = new CricketSchedulerProperties();
    private final CricketRefreshPolicy policy = new CricketRefreshPolicy(properties);

    @Test
    @DisplayName("No known matches triggers a low-frequency fixture discovery, never live polling")
    void noMatchesUsesFixtureDiscovery() {
        CricketRefreshPlan plan = policy.plan(List.of(), NOW);

        assertThat(plan.kind()).isEqualTo(CricketRefreshPlan.RefreshKind.FIXTURES);
        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("Only completed matches stop live polling")
    void completedMatchesStopPolling() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.COMPLETED, NOW_OFFSET.minusHours(3), CricketLivePhase.COMPLETED, false)), NOW);

        assertThat(plan.kind()).isEqualTo(CricketRefreshPlan.RefreshKind.NONE);
    }

    @Test
    @DisplayName("Upcoming more than 24 hours away refreshes every 6-12 hours")
    void upcomingFarInterval() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.SCHEDULED, NOW_OFFSET.plusHours(25), CricketLivePhase.NOT_STARTED, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofHours(12));
    }

    @Test
    @DisplayName("Upcoming exactly 24 hours away uses the 30 minute interval")
    void upcomingBoundary24h() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.SCHEDULED, NOW_OFFSET.plusHours(24), CricketLivePhase.NOT_STARTED, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("Upcoming within 24 hours refreshes every 30 minutes")
    void upcomingWithin24h() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.SCHEDULED, NOW_OFFSET.plusHours(5), CricketLivePhase.NOT_STARTED, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("Starting within 60 minutes refreshes every 5 minutes")
    void startingSoon() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.SCHEDULED, NOW_OFFSET.plusMinutes(60), CricketLivePhase.NOT_STARTED, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("A scheduled start time that has passed refreshes soon")
    void pastStartRefreshesSoon() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.SCHEDULED, NOW_OFFSET.minusMinutes(2), CricketLivePhase.NOT_STARTED, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("Live normal refreshes every 60 seconds, live priority every 30 seconds")
    void liveIntervals() {
        CricketRefreshPlan normal = policy.plan(List.of(state(
                CricketMatchStatus.LIVE, null, CricketLivePhase.LIVE, false)), NOW);
        CricketRefreshPlan priority = policy.plan(List.of(state(
                CricketMatchStatus.LIVE, null, CricketLivePhase.LIVE, true)), NOW);

        assertThat(normal.interval()).isEqualTo(Duration.ofSeconds(60));
        assertThat(priority.interval()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("Innings break and rain delay use the 3-5 minute interval")
    void breakIntervals() {
        assertThat(policy.plan(List.of(state(CricketMatchStatus.LIVE, null,
                CricketLivePhase.INNINGS_BREAK, false)), NOW).interval()).isEqualTo(Duration.ofMinutes(4));
        assertThat(policy.plan(List.of(state(CricketMatchStatus.LIVE, null,
                CricketLivePhase.RAIN_DELAY, false)), NOW).interval()).isEqualTo(Duration.ofMinutes(4));
    }

    @Test
    @DisplayName("Tea, lunch and stumps use the 10-15 minute interval")
    void intermissionIntervals() {
        for (CricketLivePhase phase : List.of(CricketLivePhase.TEA, CricketLivePhase.LUNCH,
                CricketLivePhase.STUMPS)) {
            CricketRefreshPlan plan = policy.plan(List.of(state(
                    CricketMatchStatus.LIVE, null, phase, false)), NOW);
            assertThat(plan.interval()).as("phase %s", phase).isEqualTo(Duration.ofMinutes(12));
        }
    }

    @Test
    @DisplayName("Break phases take precedence over live priority")
    void breakOverridesPriority() {
        CricketRefreshPlan plan = policy.plan(List.of(state(
                CricketMatchStatus.LIVE, null, CricketLivePhase.TEA, true)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofMinutes(12));
    }

    @Test
    @DisplayName("Multiple live matches use the shortest interval")
    void multipleLiveMatchesUseShortestInterval() {
        CricketRefreshPlan plan = policy.plan(List.of(
                state(CricketMatchStatus.LIVE, null, CricketLivePhase.LIVE, false),
                state(CricketMatchStatus.LIVE, null, CricketLivePhase.INNINGS_BREAK, false),
                state(CricketMatchStatus.LIVE, null, CricketLivePhase.LIVE, true)), NOW);

        assertThat(plan.kind()).isEqualTo(CricketRefreshPlan.RefreshKind.LIVE);
        assertThat(plan.interval()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("A live match whose phase is completed is ignored by the live interval")
    void completedPhaseOnLiveStatusIsIgnored() {
        CricketRefreshPlan plan = policy.plan(List.of(
                state(CricketMatchStatus.LIVE, null, CricketLivePhase.COMPLETED, false),
                state(CricketMatchStatus.LIVE, null, CricketLivePhase.LIVE, false)), NOW);

        assertThat(plan.interval()).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("Interrupted, delayed and innings break statuses use break intervals; terminal and unknown stop polling")
    void normalizedStatusesDriveSchedulerIntervals() {
        assertThat(policy.plan(List.of(state(
                CricketMatchStatus.INTERRUPTED, null, CricketLivePhase.LIVE, true)), NOW).interval())
                .isEqualTo(Duration.ofMinutes(4));
        assertThat(policy.plan(List.of(state(
                CricketMatchStatus.DELAYED, null, CricketLivePhase.RAIN_DELAY, false)), NOW).interval())
                .isEqualTo(Duration.ofMinutes(4));
        assertThat(policy.plan(List.of(state(
                CricketMatchStatus.INNINGS_BREAK, null, CricketLivePhase.INNINGS_BREAK, false)), NOW).interval())
                .isEqualTo(Duration.ofMinutes(4));
        assertThat(policy.plan(List.of(state(
                CricketMatchStatus.STUMPS, null, CricketLivePhase.STUMPS, false)), NOW).interval())
                .isEqualTo(Duration.ofMinutes(12));
        for (CricketMatchStatus stopStatus : List.of(
                CricketMatchStatus.ABANDONED, CricketMatchStatus.CANCELLED,
                CricketMatchStatus.POSTPONED, CricketMatchStatus.UNKNOWN)) {
            assertThat(policy.plan(List.of(state(stopStatus, null, CricketLivePhase.LIVE, true)), NOW).kind())
                    .isEqualTo(CricketRefreshPlan.RefreshKind.NONE);
        }
    }

    private CricketMatchScheduleState state(CricketMatchStatus status, OffsetDateTime scheduledAt,
                                            CricketLivePhase phase, boolean priority) {
        return new CricketMatchScheduleState("match-1", status, scheduledAt, phase, priority);
    }
}
