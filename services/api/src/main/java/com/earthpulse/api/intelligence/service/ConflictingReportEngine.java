package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.intelligence.dto.ClaimDto;
import com.earthpulse.api.intelligence.dto.ReportConflictDto;
import com.earthpulse.api.intelligence.model.ConflictCategory;
import com.earthpulse.api.intelligence.model.ConflictStatus;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Conservative report comparison engine.
 *
 * Detects discrepancies across casualty claims, financial numbers, timing, geography,
 * and official vs unofficial statements. Different reporting times are never automatically
 * treated as contradictions.
 */
@Component
public class ConflictingReportEngine {

    private static final Pattern DEATH_PATTERN = Pattern.compile(
            "(?i)(?:at least\\s+)?(\\d{1,6})\\s*(?:people\\s+)?(?:dead|killed|fatalities|deaths)"
    );

    private static final Pattern INJURED_PATTERN = Pattern.compile(
            "(?i)(\\d{1,6})\\s*(?:people\\s+)?(?:injured|wounded|hospitalized)"
    );

    private static final Pattern FINANCIAL_PATTERN = Pattern.compile(
            "(?i)(?:\\$|usd\\s*|€|inr\\s*|rs\\.?\\s*)(\\d+(?:\\.\\d+)?)\\s*(billion|million|crore|lakh|k|bn|m)?"
    );

    private static final Pattern OFFICIAL_PATTERN = Pattern.compile(
            "(?i)(?:officials?|authorities|ministry|police|governor|mayor|usgs|noaa|nws|imd|ndrf)\\s+(?:said|confirmed|stated|reported|announced)"
    );

    private static final Pattern UNOFFICIAL_PATTERN = Pattern.compile(
            "(?i)(?:eyewitnesses?|residents?|locals?|witnesses?|social media|unverified reports?)\\s+(?:said|claimed|reported|stated)"
    );

    private static final Pattern CONTAINED_PATTERN = Pattern.compile(
            "(?i)(?:contained|under control|quelled|extinguished)"
    );

    private static final Pattern SPREADING_PATTERN = Pattern.compile(
            "(?i)(?:spreading|out of control|intensifying|growing rapidly)"
    );

    /**
     * Analyzes articles in a cluster to discover potential factual discrepancies.
     */
    public List<ReportConflictDto> detectConflicts(String clusterId, List<NewsArticleDto> articles) {
        if (articles == null || articles.size() < 2) {
            return Collections.emptyList();
        }

        List<ReportConflictDto> conflicts = new ArrayList<>();

        // 1. Detect casualty discrepancies (fatalities)
        List<ClaimDto> deathClaims = extractClaims(articles, DEATH_PATTERN, "Deaths");
        if (deathClaims.size() >= 2) {
            ReportConflictDto casualtyDiff = compareNumericClaims(
                    clusterId + "-casualty",
                    ConflictCategory.CASUALTIES,
                    "Reported Fatalities Discrepancy",
                    deathClaims
            );
            if (casualtyDiff != null) {
                conflicts.add(casualtyDiff);
            }
        }

        // 2. Detect financial damage discrepancies
        List<ClaimDto> financialClaims = extractFinancialClaims(articles);
        if (financialClaims.size() >= 2) {
            ReportConflictDto financialDiff = compareNumericClaims(
                    clusterId + "-financial",
                    ConflictCategory.FINANCIAL_DAMAGE,
                    "Economic Damage Estimates Difference",
                    financialClaims
            );
            if (financialDiff != null) {
                conflicts.add(financialDiff);
            }
        }

        // 3. Detect official vs unofficial statements
        ReportConflictDto officialDiff = detectOfficialVsUnofficial(clusterId, articles);
        if (officialDiff != null) {
            conflicts.add(officialDiff);
        }

        // 4. Detect status discrepancy (contained vs spreading)
        ReportConflictDto statusDiff = detectStatusDiscrepancy(clusterId, articles);
        if (statusDiff != null) {
            conflicts.add(statusDiff);
        }

        // 5. Detect geographic location divergence
        ReportConflictDto geoDiff = detectGeographicDivergence(clusterId, articles);
        if (geoDiff != null) {
            conflicts.add(geoDiff);
        }

        return conflicts;
    }

    private List<ClaimDto> extractClaims(List<NewsArticleDto> articles, Pattern pattern, String valueType) {
        List<ClaimDto> claims = new ArrayList<>();
        int idx = 0;

        for (NewsArticleDto art : articles) {
            String text = (art.title() != null ? art.title() : "");
            Matcher m = pattern.matcher(text);
            if (m.find()) {
                String raw = m.group(0);
                String numStr = m.group(1);
                double val = parseDoubleSafe(numStr);

                String domain = art.domain() != null ? art.domain() : "unknown";
                Instant pubAt = art.publishedAt() != null ? art.publishedAt() : Instant.now();

                boolean isOfficial = OFFICIAL_PATTERN.matcher(text).find();

                claims.add(new ClaimDto(
                        "claim-" + (++idx),
                        domain,
                        domain,
                        art.title(),
                        art.url(),
                        pubAt,
                        raw,
                        val + " " + valueType,
                        val,
                        isOfficial
                ));
            }
        }
        return claims;
    }

    private List<ClaimDto> extractFinancialClaims(List<NewsArticleDto> articles) {
        List<ClaimDto> claims = new ArrayList<>();
        int idx = 0;

        for (NewsArticleDto art : articles) {
            String text = (art.title() != null ? art.title() : "");
            Matcher m = FINANCIAL_PATTERN.matcher(text);
            if (m.find()) {
                String raw = m.group(0);
                String numStr = m.group(1);
                String unit = m.group(2);

                double multiplier = 1.0;
                if (unit != null) {
                    String u = unit.toLowerCase(Locale.ROOT);
                    if (u.startsWith("b")) multiplier = 1_000_000_000.0;
                    else if (u.startsWith("m")) multiplier = 1_000_000.0;
                    else if (u.contains("crore")) multiplier = 10_000_000.0;
                    else if (u.contains("lakh")) multiplier = 100_000.0;
                    else if (u.startsWith("k")) multiplier = 1_000.0;
                }

                double val = parseDoubleSafe(numStr) * multiplier;
                String domain = art.domain() != null ? art.domain() : "unknown";
                Instant pubAt = art.publishedAt() != null ? art.publishedAt() : Instant.now();

                claims.add(new ClaimDto(
                        "fin-claim-" + (++idx),
                        domain,
                        domain,
                        art.title(),
                        art.url(),
                        pubAt,
                        raw,
                        raw,
                        val,
                        OFFICIAL_PATTERN.matcher(text).find()
                ));
            }
        }
        return claims;
    }

    private ReportConflictDto compareNumericClaims(
            String conflictId,
            ConflictCategory category,
            String topic,
            List<ClaimDto> claims
    ) {
        if (claims.size() < 2) return null;

        ClaimDto first = claims.get(0);
        boolean hasDiscrepancy = false;
        double minVal = first.numericValue();
        double maxVal = first.numericValue();

        for (ClaimDto c : claims) {
            if (Double.compare(c.numericValue(), first.numericValue()) != 0) {
                hasDiscrepancy = true;
            }
            if (c.numericValue() < minVal) minVal = c.numericValue();
            if (c.numericValue() > maxVal) maxVal = c.numericValue();
        }

        if (!hasDiscrepancy) {
            return null; // All sources agree on numbers
        }

        // Sort chronologically
        List<ClaimDto> sorted = new ArrayList<>(claims);
        sorted.sort(Comparator.comparing(ClaimDto::publishedAt));

        ClaimDto earliest = sorted.get(0);
        ClaimDto latest = sorted.get(sorted.size() - 1);
        long hourDiff = Math.abs(Duration.between(earliest.publishedAt(), latest.publishedAt()).toHours());

        ConflictStatus status;
        String reasoning;

        if (hourDiff >= 2 && latest.numericValue() > earliest.numericValue()) {
            status = ConflictStatus.TEMPORAL_UPDATE;
            reasoning = String.format(
                    Locale.ROOT,
                    "Later reporting (%s by %s: %s) indicates an updated figure compared to earlier reports (%s by %s: %s). Progression over %d hours.",
                    latest.publishedAt(), latest.publisherDomain(), latest.extractedValue(),
                    earliest.publishedAt(), earliest.publisherDomain(), earliest.extractedValue(),
                    hourDiff
            );
        } else if (hourDiff < 2 && (maxVal >= 2 * minVal)) {
            status = ConflictStatus.POTENTIAL_DIFFERENCE;
            reasoning = String.format(
                    Locale.ROOT,
                    "Contemporaneous reports give divergent figures (%s vs %s) within a %d-hour window without authoritative consensus.",
                    earliest.extractedValue(), latest.extractedValue(), hourDiff
            );
        } else {
            status = ConflictStatus.UNRESOLVED;
            reasoning = String.format(
                    Locale.ROOT,
                    "Discrepancy between reported values (min: %.1f, max: %.1f). Awaiting verified official authority statement.",
                    minVal, maxVal
            );
        }

        return new ReportConflictDto(
                conflictId,
                category,
                status,
                topic,
                String.format(Locale.ROOT, "Divergence between %d reported figures across %s.", claims.size(), topic),
                claims,
                earliest.publishedAt(),
                reasoning
        );
    }

    private ReportConflictDto detectOfficialVsUnofficial(String clusterId, List<NewsArticleDto> articles) {
        List<ClaimDto> claims = new ArrayList<>();
        boolean foundOfficial = false;
        boolean foundUnofficial = false;

        for (NewsArticleDto art : articles) {
            String text = art.title() != null ? art.title() : "";
            boolean isOff = OFFICIAL_PATTERN.matcher(text).find();
            boolean isUnoff = UNOFFICIAL_PATTERN.matcher(text).find();

            if (isOff) {
                foundOfficial = true;
                claims.add(new ClaimDto(
                        "off-claim-" + claims.size(),
                        art.domain() != null ? art.domain() : "unknown",
                        art.domain() != null ? art.domain() : "unknown",
                        art.title(),
                        art.url(),
                        art.publishedAt() != null ? art.publishedAt() : Instant.now(),
                        text,
                        "Official authority statement",
                        1.0,
                        true
                ));
            } else if (isUnoff) {
                foundUnofficial = true;
                claims.add(new ClaimDto(
                        "unoff-claim-" + claims.size(),
                        art.domain() != null ? art.domain() : "unknown",
                        art.domain() != null ? art.domain() : "unknown",
                        art.title(),
                        art.url(),
                        art.publishedAt() != null ? art.publishedAt() : Instant.now(),
                        text,
                        "Witness / unofficial statement",
                        0.0,
                        false
                ));
            }
        }

        if (foundOfficial && foundUnofficial) {
            return new ReportConflictDto(
                    clusterId + "-official-vs-unofficial",
                    ConflictCategory.OFFICIAL_VS_UNOFFICIAL,
                    ConflictStatus.POTENTIAL_DIFFERENCE,
                    "Official vs Unofficial Statements",
                    "Incident includes both official authority statements and unverified witness or social media accounts.",
                    claims,
                    claims.get(0).publishedAt(),
                    "Discrepancy in source provenance: Official agency releases differ in tone or detail from local witness accounts."
            );
        }
        return null;
    }

    private ReportConflictDto detectStatusDiscrepancy(String clusterId, List<NewsArticleDto> articles) {
        List<ClaimDto> claims = new ArrayList<>();
        boolean foundContained = false;
        boolean foundSpreading = false;

        for (NewsArticleDto art : articles) {
            String text = art.title() != null ? art.title() : "";
            boolean isCont = CONTAINED_PATTERN.matcher(text).find();
            boolean isSpread = SPREADING_PATTERN.matcher(text).find();

            if (isCont) {
                foundContained = true;
                claims.add(new ClaimDto(
                        "status-claim-" + claims.size(),
                        art.domain() != null ? art.domain() : "unknown",
                        art.domain() != null ? art.domain() : "unknown",
                        art.title(),
                        art.url(),
                        art.publishedAt() != null ? art.publishedAt() : Instant.now(),
                        text,
                        "Reported Contained / Controlled",
                        0.0,
                        OFFICIAL_PATTERN.matcher(text).find()
                ));
            }
            if (isSpread) {
                foundSpreading = true;
                claims.add(new ClaimDto(
                        "status-claim-" + claims.size(),
                        art.domain() != null ? art.domain() : "unknown",
                        art.domain() != null ? art.domain() : "unknown",
                        art.title(),
                        art.url(),
                        art.publishedAt() != null ? art.publishedAt() : Instant.now(),
                        text,
                        "Reported Spreading / Out of Control",
                        1.0,
                        OFFICIAL_PATTERN.matcher(text).find()
                ));
            }
        }

        if (foundContained && foundSpreading) {
            return new ReportConflictDto(
                    clusterId + "-status-discrepancy",
                    ConflictCategory.STATUS_DISCREPANCY,
                    ConflictStatus.POTENTIAL_DIFFERENCE,
                    "Incident Evolution Status Divergence",
                    "Contemporaneous reporting offers contrasting containment assessments (contained vs spreading).",
                    claims,
                    claims.get(0).publishedAt(),
                    "Contradictory situation reports: One publisher reports hazard contained while another reports active spread."
            );
        }
        return null;
    }

    private ReportConflictDto detectGeographicDivergence(String clusterId, List<NewsArticleDto> articles) {
        List<NewsArticleDto> withCoords = articles.stream()
                .filter(a -> a.latitude() != null && a.longitude() != null && (a.latitude() != 0 || a.longitude() != 0))
                .toList();

        if (withCoords.size() < 2) return null;

        NewsArticleDto first = withCoords.get(0);
        for (int i = 1; i < withCoords.size(); i++) {
            NewsArticleDto other = withCoords.get(i);
            double distKm = haversineKm(first.latitude(), first.longitude(), other.latitude(), other.longitude());
            if (distKm > 200.0) {
                List<ClaimDto> claims = List.of(
                        new ClaimDto(
                                "geo-1",
                                first.domain() != null ? first.domain() : "unknown",
                                first.domain() != null ? first.domain() : "unknown",
                                first.title(),
                                first.url(),
                                first.publishedAt() != null ? first.publishedAt() : Instant.now(),
                                String.format(Locale.ROOT, "Reported at (%.4f, %.4f)", first.latitude(), first.longitude()),
                                first.locationName() != null ? first.locationName() : "Location A",
                                distKm,
                                false
                        ),
                        new ClaimDto(
                                "geo-2",
                                other.domain() != null ? other.domain() : "unknown",
                                other.domain() != null ? other.domain() : "unknown",
                                other.title(),
                                other.url(),
                                other.publishedAt() != null ? other.publishedAt() : Instant.now(),
                                String.format(Locale.ROOT, "Reported at (%.4f, %.4f)", other.latitude(), other.longitude()),
                                other.locationName() != null ? other.locationName() : "Location B",
                                distKm,
                                false
                        )
                );

                return new ReportConflictDto(
                        clusterId + "-geo-divergence",
                        ConflictCategory.GEOGRAPHIC_LOCATION,
                        ConflictStatus.POTENTIAL_DIFFERENCE,
                        "Geographic Locus Discrepancy",
                        String.format(Locale.ROOT, "Reported incident coordinates diverge by %.1f km.", distKm),
                        claims,
                        first.publishedAt() != null ? first.publishedAt() : Instant.now(),
                        String.format(Locale.ROOT, "Reports locate the incident in disparate geographic zones (%.1f km apart). Routed to UNRESOLVED pending official coordinates.", distKm)
                );
            }
        }
        return null;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        final int R = 6371;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    private double parseDoubleSafe(String s) {
        if (s == null) return 0.0;
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0.0;
        }
    }
}
