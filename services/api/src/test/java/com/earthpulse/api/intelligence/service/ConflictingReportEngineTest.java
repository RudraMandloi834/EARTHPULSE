package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.intelligence.dto.ReportConflictDto;
import com.earthpulse.api.intelligence.model.ConflictCategory;
import com.earthpulse.api.intelligence.model.ConflictStatus;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConflictingReportEngineTest {

    private ConflictingReportEngine engine;

    @BeforeEach
    void setUp() {
        engine = new ConflictingReportEngine();
    }

    private NewsArticleDto createArticle(String id, String title, String domain, Instant pubAt, Double lat, Double lon) {
        return new NewsArticleDto(
                id,
                title,
                "https://" + domain + "/article/" + id,
                null,
                domain,
                pubAt.toString(),
                pubAt,
                null,
                "en",
                "US",
                "DISASTER",
                lat,
                lon,
                "Region",
                null,
                "HIGH",
                "Summary",
                null,
                null,
                "gdelt"
        );
    }

    @Test
    @DisplayName("Later report with higher casualty count is recognized as a temporal update, not a contradiction")
    void testCasualtyTemporalUpdate() {
        Instant t1 = Instant.parse("2026-11-01T10:00:00Z");
        Instant t2 = Instant.parse("2026-11-01T15:00:00Z"); // 5 hours later

        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Earthquake strikes: 3 killed in morning tremors", "news1.com", t1, 35.0, 139.0),
                createArticle("2", "Death toll rises: 18 dead as rescue teams clear debris", "news2.com", t2, 35.0, 139.0)
        );

        List<ReportConflictDto> conflicts = engine.detectConflicts("cluster-eq", articles);

        assertThat(conflicts).hasSize(1);
        ReportConflictDto c = conflicts.get(0);
        assertThat(c.category()).isEqualTo(ConflictCategory.CASUALTIES);
        assertThat(c.status()).isEqualTo(ConflictStatus.TEMPORAL_UPDATE);
        assertThat(c.reasoning()).contains("Progression over 5 hours");
        assertThat(c.claims()).hasSize(2);
        assertThat(c.claims().get(0).numericValue()).isEqualTo(3.0);
        assertThat(c.claims().get(1).numericValue()).isEqualTo(18.0);
    }

    @Test
    @DisplayName("Contemporaneous divergent casualty reports are marked as potential differences")
    void testContemporaneousCasualtyDiscrepancy() {
        Instant t1 = Instant.parse("2026-11-01T10:00:00Z");
        Instant t2 = Instant.parse("2026-11-01T10:30:00Z"); // 30 mins apart

        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Factory fire: 2 dead in industrial district", "news1.com", t1, 19.0, 72.8),
                createArticle("2", "Massive explosion: 45 dead according to early reports", "news2.com", t2, 19.0, 72.8)
        );

        List<ReportConflictDto> conflicts = engine.detectConflicts("cluster-fire", articles);

        assertThat(conflicts).hasSize(1);
        ReportConflictDto c = conflicts.get(0);
        assertThat(c.category()).isEqualTo(ConflictCategory.CASUALTIES);
        assertThat(c.status()).isEqualTo(ConflictStatus.POTENTIAL_DIFFERENCE);
        assertThat(c.reasoning()).contains("Contemporaneous reports give divergent figures");
    }

    @Test
    @DisplayName("Financial damage differences across orders of magnitude are flagged")
    void testFinancialDamageDifference() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Storm causes $5 million in local infrastructure damage", "localnews.com", now, 25.0, 80.0),
                createArticle("2", "Hurricane recovery estimated at $2 billion by regional economists", "natnews.com", now, 25.0, 80.0)
        );

        List<ReportConflictDto> conflicts = engine.detectConflicts("cluster-storm", articles);

        assertThat(conflicts).hasSize(1);
        ReportConflictDto c = conflicts.get(0);
        assertThat(c.category()).isEqualTo(ConflictCategory.FINANCIAL_DAMAGE);
    }

    @Test
    @DisplayName("Contradictory containment status between publishers is captured as status discrepancy")
    void testStatusDiscrepancy() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Forest fire contained by firefighters after overnight battle", "paperA.com", now, 34.0, -118.0),
                createArticle("2", "Wildfire spreading out of control through dry canyon", "paperB.com", now, 34.0, -118.0)
        );

        List<ReportConflictDto> conflicts = engine.detectConflicts("cluster-wildfire", articles);

        assertThat(conflicts).hasSize(1);
        ReportConflictDto c = conflicts.get(0);
        assertThat(c.category()).isEqualTo(ConflictCategory.STATUS_DISCREPANCY);
        assertThat(c.status()).isEqualTo(ConflictStatus.POTENTIAL_DIFFERENCE);
    }

    @Test
    @DisplayName("Geographic coordinates differing by >200km trigger geographic discrepancy")
    void testGeographicDivergence() {
        Instant now = Instant.now();
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "Flash floods hit southern valley", "outletA.com", now, 12.9716, 77.5946), // Bangalore
                createArticle("2", "Flash floods reported near coastal port", "outletB.com", now, 17.6868, 83.2185) // Visakhapatnam (~800km away)
        );

        List<ReportConflictDto> conflicts = engine.detectConflicts("cluster-flood", articles);

        assertThat(conflicts).hasSize(1);
        ReportConflictDto c = conflicts.get(0);
        assertThat(c.category()).isEqualTo(ConflictCategory.GEOGRAPHIC_LOCATION);
        assertThat(c.reasoning()).contains("Routed to UNRESOLVED pending official coordinates");
    }
}
