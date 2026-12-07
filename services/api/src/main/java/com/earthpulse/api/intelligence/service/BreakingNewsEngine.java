package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.intelligence.dto.BreakingNewsStatusDto;
import com.earthpulse.api.intelligence.dto.EventCorroborationDto;
import com.earthpulse.api.intelligence.dto.PublisherCoverageDto;
import com.earthpulse.api.intelligence.model.BreakingNewsState;
import com.earthpulse.api.intelligence.model.EvolutionState;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Deterministic breaking news detection engine.
 *
 * Evaluates independent coverage velocity and authoritative physical hazard telemetry.
 * Strictly avoids false alerts triggered by syndicated duplicate article spikes.
 */
@Component
public class BreakingNewsEngine {

    private static final int VELOCITY_WINDOW_HOURS = 3;

    public BreakingNewsStatusDto evaluateBreakingStatus(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            EventCorroborationDto corroboration,
            EvolutionState evolutionState,
            double impactScore,
            Instant lastUpdated
    ) {
        Instant now = Instant.now();
        List<String> triggerSignals = new ArrayList<>();

        // 1. Check for physical telemetry alerts
        boolean hasCriticalTelemetry = false;
        if (canonicalEvent != null && canonicalEvent.getSeverity() == EventSeverity.CRITICAL) {
            Instant evTime = canonicalEvent.getEventTime() != null ? canonicalEvent.getEventTime() : canonicalEvent.getCreatedAt();
            if (evTime != null && Math.abs(Duration.between(evTime, now).toHours()) <= 6) {
                hasCriticalTelemetry = true;
                triggerSignals.add("Critical physical telemetry alert from " + canonicalEvent.getSourceName() + " within last 6 hours.");
            }
        }
        if (linkedEvents != null) {
            for (EventEntity ev : linkedEvents) {
                if (ev.getSeverity() == EventSeverity.CRITICAL) {
                    hasCriticalTelemetry = true;
                    triggerSignals.add("Linked critical sensor alert: " + ev.getTitle());
                    break;
                }
            }
        }

        // 2. Compute velocity based strictly on independent publishers
        int recentIndependentCount = 0;
        if (corroboration != null && corroboration.independentPublishers() != null) {
            for (PublisherCoverageDto pub : corroboration.independentPublishers()) {
                Instant latest = pub.latestReportedAt();
                if (latest != null && Math.abs(Duration.between(latest, now).toHours()) <= VELOCITY_WINDOW_HOURS) {
                    recentIndependentCount++;
                }
            }
        }

        double velocityScore = Math.round((recentIndependentCount / (double) VELOCITY_WINDOW_HOURS) * 100.0) / 100.0;
        if (recentIndependentCount >= 3) {
            triggerSignals.add(String.format(Locale.ROOT, "Independent coverage velocity: %d distinct news organizations in last %d hours (%.2f/hr).",
                    recentIndependentCount, VELOCITY_WINDOW_HOURS, velocityScore));
        }

        int distinctCountries = corroboration != null ? corroboration.distinctCountriesCount() : 0;
        if (distinctCountries >= 2) {
            triggerSignals.add("Multi-national reporting spread across " + distinctCountries + " countries.");
        }

        // 3. Determine breaking state
        BreakingNewsState state;
        String reasoning;

        if (evolutionState == EvolutionState.STABILIZING || evolutionState == EvolutionState.RESOLVED) {
            state = BreakingNewsState.STABILIZING;
            reasoning = "Incident is in stabilization or recovery phase; reporting frequency has slowed.";
        } else if ((recentIndependentCount >= 5 && distinctCountries >= 2 && impactScore >= 50.0)
                || (hasCriticalTelemetry && recentIndependentCount >= 4)) {
            state = BreakingNewsState.MAJOR_DEVELOPING;
            reasoning = "High-impact major developing incident with rapid multinational press coverage.";
        } else if ((recentIndependentCount >= 3 && velocityScore >= 1.0)
                || (hasCriticalTelemetry && recentIndependentCount >= 2)) {
            state = BreakingNewsState.BREAKING;
            reasoning = "Rapid influx of independent corroborating reports meeting breaking thresholds.";
        } else if (recentIndependentCount >= 2 || (corroboration != null && corroboration.independentPublisherCount() >= 2) || hasCriticalTelemetry) {
            state = BreakingNewsState.DEVELOPING;
            reasoning = "Incident coverage is actively developing with multiple sources.";
        } else {
            state = BreakingNewsState.NORMAL;
            reasoning = "Baseline reporting pace; no breaking alert conditions detected.";
        }

        return new BreakingNewsStatusDto(
                state,
                state.isBreakingTier(),
                velocityScore,
                recentIndependentCount,
                VELOCITY_WINDOW_HOURS,
                triggerSignals,
                reasoning,
                now
        );
    }
}
