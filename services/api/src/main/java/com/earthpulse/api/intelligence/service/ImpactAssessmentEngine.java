package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.intelligence.dto.ImpactAssessmentDto;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Transparent, explainable impact scoring engine.
 * Computes deterministic impact assessments in [0.0, 100.0] derived purely from
 * verified physical telemetry, corroborating independent press coverage, and spatial spread.
 * Strictly avoids fabricating casualty or demographic metrics.
 */
@Component
public class ImpactAssessmentEngine {

    public ImpactAssessmentDto evaluateImpact(
            EventEntity canonicalEvent,
            List<EventEntity> linkedEvents,
            List<NewsArticleDto> articles,
            Double geographicRadiusKm,
            Instant lastUpdated
    ) {
        List<String> signals = new ArrayList<>();
        List<String> missingData = new ArrayList<>();
        double totalScore = 0.0;

        // 1. Hazard Severity Weight (0 - 30 points)
        EventSeverity maxSeverity = EventSeverity.LOW;
        if (canonicalEvent != null) {
            maxSeverity = canonicalEvent.getSeverity();
        }
        if (linkedEvents != null) {
            for (EventEntity ev : linkedEvents) {
                if (ev.getSeverity().ordinal() > maxSeverity.ordinal()) {
                    maxSeverity = ev.getSeverity();
                }
            }
        }

        double severityPts = 10.0;
        if (maxSeverity == null) {
            signals.add("Hazard Severity: Standard baseline assessment (+10 pts)");
        } else {
            switch (maxSeverity) {
                case CRITICAL -> {
                    severityPts = 30.0;
                    signals.add("Hazard Severity: CRITICAL rating verified by telemetry (+30 pts)");
                }
                case HIGH -> {
                    severityPts = 22.0;
                    signals.add("Hazard Severity: HIGH classification (+22 pts)");
                }
                case MEDIUM -> {
                    severityPts = 15.0;
                    signals.add("Hazard Severity: MODERATE/MEDIUM classification (+15 pts)");
                }
                case LOW -> {
                    severityPts = 8.0;
                    signals.add("Hazard Severity: LOW alert tier (+8 pts)");
                }
            }
        }
        totalScore += severityPts;

        // 2. Corroboration Weight (0 - 25 points)
        Set<String> distinctDomains = new HashSet<>();
        if (articles != null) {
            for (NewsArticleDto art : articles) {
                if (art.domain() != null && !art.domain().isBlank()) {
                    distinctDomains.add(art.domain().toLowerCase(Locale.ROOT));
                }
            }
        }
        int publisherCount = distinctDomains.size();
        double corroborationPts;

        if (publisherCount >= 5) {
            corroborationPts = 25.0;
            signals.add("Corroboration: Extensive reporting across " + publisherCount + " independent news domains (+25 pts)");
        } else if (publisherCount >= 3) {
            corroborationPts = 18.0;
            signals.add("Corroboration: Multi-source reporting across " + publisherCount + " independent news domains (+18 pts)");
        } else if (publisherCount >= 2) {
            corroborationPts = 12.0;
            signals.add("Corroboration: Two independent news publishers reporting incident (+12 pts)");
        } else if (publisherCount == 1) {
            corroborationPts = 6.0;
            signals.add("Corroboration: Single publisher report (+6 pts)");
            missingData.add("Corroboration is limited to a single reporting source.");
        } else {
            // 0 news articles, but physical sensor verified
            corroborationPts = canonicalEvent != null ? 10.0 : 0.0;
            signals.add("Corroboration: Direct physical sensor telemetry without mainstream press articles (+10 pts)");
            missingData.add("Mainstream media corroboration not yet indexed.");
        }
        totalScore += corroborationPts;

        // 3. Geographic Spread Weight (0 - 20 points)
        double spreadPts;
        if (geographicRadiusKm != null && geographicRadiusKm > 100.0) {
            spreadPts = 20.0;
            signals.add("Geographic Spread: Multi-jurisdictional impact radius (" + Math.round(geographicRadiusKm) + " km) (+20 pts)");
        } else if (geographicRadiusKm != null && geographicRadiusKm > 25.0) {
            spreadPts = 14.0;
            signals.add("Geographic Spread: Sub-regional footprint (" + Math.round(geographicRadiusKm) + " km) (+14 pts)");
        } else {
            spreadPts = 8.0;
            signals.add("Geographic Spread: Localized incident epicenter (+8 pts)");
            if (geographicRadiusKm == null) {
                missingData.add("Exact geographic perimeter polygon unmapped; point coordinates only.");
            }
        }
        totalScore += spreadPts;

        // 4. Temporal Recency Weight (0 - 15 points)
        Instant now = Instant.now();
        long ageHours = (lastUpdated != null) ? Math.max(0, Duration.between(lastUpdated, now).toHours()) : 48;
        double recencyPts;

        if (ageHours <= 6) {
            recencyPts = 15.0;
            signals.add("Recency: Active telemetry or reports received within past 6 hours (+15 pts)");
        } else if (ageHours <= 24) {
            recencyPts = 10.0;
            signals.add("Recency: Updated within past 24 hours (" + ageHours + "h ago) (+10 pts)");
        } else if (ageHours <= 48) {
            recencyPts = 5.0;
            signals.add("Recency: Reporting within past 48 hours (" + ageHours + "h ago) (+5 pts)");
        } else {
            recencyPts = 2.0;
            signals.add("Recency: Established historical incident (>48h ago) (+2 pts)");
            missingData.add("No new situational reports received in the past 48 hours.");
        }
        totalScore += recencyPts;

        // 5. Reported Exposure / Telemetry Metric (0 - 10 points)
        Double populationEstimate = null;
        boolean hasCasualties = false;
        String casualtiesSummary = null;

        if (canonicalEvent != null && canonicalEvent.getMeasurementValue() != null) {
            double val = canonicalEvent.getMeasurementValue();
            String unit = canonicalEvent.getMeasurementUnit() != null ? canonicalEvent.getMeasurementUnit() : "";

            // For earthquakes, magnitude >= 6.5 is severe
            if (val >= 7.0) {
                totalScore += 10.0;
                signals.add("Physical Magnitude: Extreme reading (" + val + " " + unit + ") (+10 pts)");
            } else if (val >= 6.0) {
                totalScore += 6.0;
                signals.add("Physical Magnitude: Significant reading (" + val + " " + unit + ") (+6 pts)");
            }
        } else {
            missingData.add("Official casualty and structural damage telemetry pending agency verification.");
        }

        // Bounded final score
        double finalScore = Math.max(0.0, Math.min(100.0, Math.round(totalScore * 10.0) / 10.0));

        // Impact level categorization
        String level;
        if (finalScore >= 80.0) level = "CRITICAL";
        else if (finalScore >= 60.0) level = "HIGH";
        else if (finalScore >= 40.0) level = "MEDIUM";
        else if (finalScore >= 20.0) level = "LOW";
        else level = "MINIMAL";

        // Confidence classification
        ConfidenceLevel confidence;
        if (canonicalEvent != null && publisherCount >= 3) {
            confidence = ConfidenceLevel.HIGH;
        } else if (canonicalEvent != null || publisherCount >= 3) {
            confidence = ConfidenceLevel.MEDIUM;
        } else {
            confidence = ConfidenceLevel.LOW;
        }

        return new ImpactAssessmentDto(
                finalScore,
                level,
                confidence,
                signals,
                missingData,
                populationEstimate,
                hasCasualties,
                casualtiesSummary
        );
    }
}
