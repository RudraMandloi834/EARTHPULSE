package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic event evolution engine evaluating incident lifecycle progression.
 * Follows transparent, evidence-based transition rules using available sensor telemetry,
 * lifecycle metadata, and temporal reporting dynamics.
 */
@Component
public class EventEvolutionEngine {

    private static final Set<String> RESOLUTION_TOKENS = Set.of(
            "100% contained", "fully contained", "all clear", "evacuation lifted", "evacuation order lifted",
            "operations concluded", "threat passed", "downgraded to advisory", "alert cancelled",
            "all-clear", "warning lifted", "contained and extinguished"
    );

    private static final Set<String> ESCALATION_TOKENS = Set.of(
            "death toll", "casualties rise", "evacuation ordered", "evacuations ordered",
            "spreading rapidly", "state of emergency", "intensifies", "intensified",
            "aftershocks continue", "out of control", "major disaster", "mass evacuation",
            "severe destruction", "critical condition", "red alert", "emergency declared"
    );

    private static final Set<String> STABILIZATION_TOKENS = Set.of(
            "contained", "containment", "receding", "receded", "cleanup", "damage assessment",
            "restoration underway", "power restored", "rebuilding", "stabilized", "stabilizing",
            "rescue completed", "aid arrives", "relief efforts"
    );

    public record EvolutionResult(EvolutionState state, String reasoning) {}

    public EvolutionResult evaluateEvolution(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            List<NewsArticleDto> articles,
            Instant firstObserved,
            Instant lastUpdated
    ) {
        Instant now = Instant.now();

        // 1. Check for explicit authoritative resolution
        if (canonicalEvent != null && canonicalEvent.getLifecycleStatus() != null) {
            String status = canonicalEvent.getLifecycleStatus().trim().toUpperCase(Locale.ROOT);
            if ("RESOLVED".equals(status) || "EXPIRED".equals(status) || "CANCELLED".equals(status)) {
                return new EvolutionResult(
                        EvolutionState.RESOLVED,
                        "Authoritative monitoring agency explicitly transitioned alert status to " + status + "."
                );
            }
        }

        // Check if articles report explicit authoritative resolution
        if (articles != null && !articles.isEmpty()) {
            for (NewsArticleDto art : articles) {
                String title = art.title() != null ? art.title().toLowerCase(Locale.ROOT) : "";
                for (String token : RESOLUTION_TOKENS) {
                    if (title.contains(token)) {
                        return new EvolutionResult(
                                EvolutionState.RESOLVED,
                                "Authoritative news reporting confirms hazard has been contained or official advisories lifted (\"" + token + "\")."
                        );
                    }
                }
            }
        }

        // 2. Check for Escalating trajectory
        boolean hasCriticalSeverity = false;
        if (canonicalEvent != null && canonicalEvent.getSeverity() == EventSeverity.CRITICAL) {
            hasCriticalSeverity = true;
        }
        if (linkedEvents != null) {
            for (EventEntity ev : linkedEvents) {
                if (ev.getSeverity() == EventSeverity.CRITICAL) {
                    hasCriticalSeverity = true;
                    break;
                }
            }
        }

        String matchedEscalationToken = null;
        if (articles != null) {
            for (NewsArticleDto art : articles) {
                String title = art.title() != null ? art.title().toLowerCase(Locale.ROOT) : "";
                for (String token : ESCALATION_TOKENS) {
                    if (title.contains(token)) {
                        matchedEscalationToken = token;
                        break;
                    }
                }
                if (matchedEscalationToken != null) break;
            }
        }

        // Surge check: 3+ articles reported in the last 6 hours
        long recentArticlesCount = 0;
        if (articles != null) {
            recentArticlesCount = articles.stream()
                    .filter(a -> a.publishedAt() != null && Duration.between(a.publishedAt(), now).toHours() <= 6)
                    .count();
        }

        if (hasCriticalSeverity || matchedEscalationToken != null || recentArticlesCount >= 3) {
            StringBuilder reason = new StringBuilder("Incident is actively escalating: ");
            if (hasCriticalSeverity) {
                reason.append("critical hazard classification verified by physical sensors; ");
            }
            if (matchedEscalationToken != null) {
                reason.append("independent reports indicate intensifying conditions (\"").append(matchedEscalationToken).append("\"); ");
            }
            if (recentArticlesCount >= 3) {
                reason.append(recentArticlesCount).append(" fresh reports received in past 6 hours; ");
            }
            return new EvolutionResult(EvolutionState.ESCALATING, reason.toString().trim());
        }

        // 3. Check for Emerging trajectory
        long ageHours = (firstObserved != null) ? Math.max(0, Duration.between(firstObserved, now).toHours()) : 0;
        int articleCount = articles != null ? articles.size() : 0;

        if (ageHours < 12 && articleCount <= 3) {
            return new EvolutionResult(
                    EvolutionState.EMERGING,
                    "Initial detection phase; first observed " + ageHours + "h ago with early reporting and initial sensor telemetry."
            );
        }

        // 4. Check for Stabilizing trajectory
        String matchedStabilizationToken = null;
        if (articles != null) {
            for (NewsArticleDto art : articles) {
                String title = art.title() != null ? art.title().toLowerCase(Locale.ROOT) : "";
                for (String token : STABILIZATION_TOKENS) {
                    if (title.contains(token)) {
                        matchedStabilizationToken = token;
                        break;
                    }
                }
                if (matchedStabilizationToken != null) break;
            }
        }

        if (matchedStabilizationToken != null || ageHours >= 12) {
            String reason = matchedStabilizationToken != null
                    ? "Hazard peak has passed; reporting focuses on containment and recovery (\"" + matchedStabilizationToken + "\")."
                    : "No new escalation signals observed over the past " + ageHours + " hours; situation stabilizing.";
            return new EvolutionResult(EvolutionState.STABILIZING, reason);
        }

        return new EvolutionResult(
                EvolutionState.UNKNOWN,
                "Insufficient historical baseline to establish directional evolution."
        );
    }
}
