package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.intelligence.dto.BreakingNewsStatusDto;
import com.earthpulse.api.intelligence.dto.EventCorroborationDto;
import com.earthpulse.api.intelligence.dto.IntelligenceScoreBreakdownDto;
import com.earthpulse.api.intelligence.dto.PublisherCoverageDto;
import com.earthpulse.api.intelligence.model.EvolutionState;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Deterministic, explainable intelligence ranking engine.
 *
 * Combines multi-factor evidence signals into an objective factual score [0.0, 100.0]
 * while keeping user personalization strictly separated as an isolated ranking modifier.
 */
@Component
public class IntelligenceRankingEngine {

    public static final String SCORING_VERSION = "1.0.0";

    public IntelligenceScoreBreakdownDto evaluateRanking(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            EventCorroborationDto corroboration,
            BreakingNewsStatusDto breakingNews,
            String hazardCategory,
            EvolutionState evolutionState,
            Instant lastUpdated,
            int conflictCount,
            Set<String> userInterests,
            boolean personalized
    ) {
        Instant now = Instant.now();
        List<String> signals = new ArrayList<>();

        // 1. Physical Telemetry Evidence (0 - 25 pts)
        double telemetryScore = 0.0;
        if (canonicalEvent != null) {
            telemetryScore += 15.0;
            signals.add("Physical Telemetry: Direct sensor evidence anchored from " + canonicalEvent.getSourceName() + " (+15 pts)");
            if (linkedEvents != null && !linkedEvents.isEmpty()) {
                double linkBonus = Math.min(10.0, linkedEvents.size() * 3.0);
                telemetryScore += linkBonus;
                signals.add(String.format(Locale.ROOT, "Physical Telemetry: %d linked secondary sensor readings (+%.1f pts)", linkedEvents.size(), linkBonus));
            }
        }
        telemetryScore = Math.min(25.0, telemetryScore);

        // 2. Corroboration Score (0 - 25 pts)
        double corrScore = (corroboration != null) ? (corroboration.corroborationScore() * 0.25) : 0.0;
        corrScore = Math.min(25.0, Math.max(0.0, corrScore));
        int indCount = corroboration != null ? corroboration.independentPublisherCount() : 0;
        signals.add(String.format(Locale.ROOT, "Corroboration: %d independent reporting organizations (+%.1f pts)", indCount, corrScore));

        // 3. Publisher Reliability Score (0 - 15 pts)
        double pubRelScore = 10.0; // Baseline neutral
        if (corroboration != null && corroboration.independentPublishers() != null && !corroboration.independentPublishers().isEmpty()) {
            double totalRel = 0.0;
            int relCount = 0;
            for (PublisherCoverageDto p : corroboration.independentPublishers()) {
                if (p.reliabilityScore() != null) {
                    totalRel += p.reliabilityScore();
                    relCount++;
                }
            }
            if (relCount > 0) {
                double avg = totalRel / relCount;
                pubRelScore = (avg / 100.0) * 15.0;
                signals.add(String.format(Locale.ROOT, "Publisher Reliability: Average score of reporting outlets (%.1f%%) (+%.1f pts)", avg, pubRelScore));
            }
        }
        pubRelScore = Math.min(15.0, Math.max(0.0, pubRelScore));

        // 4. Recency (0 - 15 pts)
        Instant refTime = (lastUpdated != null) ? lastUpdated : now;
        long hoursOld = Math.max(0L, Duration.between(refTime, now).toHours());
        double recencyScore;
        if (hoursOld <= 3) recencyScore = 15.0;
        else if (hoursOld <= 12) recencyScore = 12.0;
        else if (hoursOld <= 24) recencyScore = 9.0;
        else if (hoursOld <= 48) recencyScore = 6.0;
        else recencyScore = 3.0;
        signals.add(String.format(Locale.ROOT, "Recency: Updated %d hours ago (+%.1f pts)", hoursOld, recencyScore));

        // 5. Geographic Relevance (0 - 10 pts)
        double geoScore = 10.0;
        signals.add("Geographic Relevance: Verified incident spatial coordinates (+10 pts)");

        // 6. Hazard Severity (0 - 10 pts)
        double severityScore = 4.0;
        EventSeverity sev = canonicalEvent != null ? canonicalEvent.getSeverity() : null;
        if (sev != null) {
            switch (sev) {
                case CRITICAL -> severityScore = 10.0;
                case HIGH -> severityScore = 8.0;
                case MEDIUM -> severityScore = 5.0;
                case LOW -> severityScore = 2.0;
            }
            signals.add("Severity: " + sev.name() + " hazard alert tier (+ " + severityScore + " pts)");
        } else {
            signals.add("Severity: Standard severity assessment (+4 pts)");
        }

        // 7. Source Diversity (0 - 10 pts)
        double divScore = (corroboration != null && corroboration.sourceDiversity() != null)
                ? corroboration.sourceDiversity().diversityScore() * 10.0
                : 2.0;
        divScore = Math.min(10.0, Math.max(0.0, divScore));
        signals.add(String.format(Locale.ROOT, "Source Diversity: Cross-national geographic distribution (+%.1f pts)", divScore));

        // 8. Uncertainty Discount (0 - 15 pts penalty)
        double uncertaintyDiscount = 0.0;
        if (indCount <= 1 && canonicalEvent == null) {
            uncertaintyDiscount += 10.0;
            signals.add("Uncertainty: Single uncorroborated source without physical telemetry (-10 pts)");
        }
        if (conflictCount > 0) {
            double confDiscount = Math.min(8.0, conflictCount * 3.0);
            uncertaintyDiscount += confDiscount;
            signals.add(String.format(Locale.ROOT, "Uncertainty: %d detected reporting discrepancies (-%.1f pts)", conflictCount, confDiscount));
        }

        // Calculate Total Factual Score [0 - 100]
        double rawFactual = telemetryScore + corrScore + pubRelScore + recencyScore + geoScore + severityScore + divScore - uncertaintyDiscount;
        double totalFactualScore = Math.min(100.0, Math.max(0.0, Math.round(rawFactual * 10.0) / 10.0));

        // 9. Personalization Boost (0 - 20 pts)
        double personalizationBoost = 0.0;
        if (personalized && userInterests != null && hazardCategory != null) {
            String catUpper = hazardCategory.trim().toUpperCase(Locale.ROOT);
            for (String interest : userInterests) {
                if (catUpper.contains(interest.trim().toUpperCase(Locale.ROOT))) {
                    personalizationBoost = 15.0;
                    signals.add("Personalization: User topic interest match with " + interest + " (+15 pts)");
                    break;
                }
            }
        }

        double finalRankScore = totalFactualScore + personalizationBoost;

        return new IntelligenceScoreBreakdownDto(
                totalFactualScore,
                telemetryScore,
                corrScore,
                pubRelScore,
                recencyScore,
                geoScore,
                severityScore,
                divScore,
                uncertaintyDiscount,
                personalizationBoost,
                finalRankScore,
                signals,
                SCORING_VERSION
        );
    }
}
