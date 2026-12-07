package com.earthpulse.api.geo_category;

import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.geo_category.dto.CategoryCoverageDto;
import com.earthpulse.api.geo_category.dto.CategoryInfoDetailDto;
import com.earthpulse.api.geo_category.repository.GeographicIntelligenceRepository;
import com.earthpulse.api.geo_category.service.CategoryIntelligenceEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

class CategoryIntelligenceEngineTest {

    private GeographicIntelligenceRepository geoRepository;
    private EventRepository eventRepository;
    private CategoryIntelligenceEngine engine;

    @BeforeEach
    void setUp() {
        geoRepository = Mockito.mock(GeographicIntelligenceRepository.class);
        eventRepository = Mockito.mock(EventRepository.class);
        engine = new CategoryIntelligenceEngine(geoRepository, eventRepository);
    }

    @Test
    void testListAllCategories() {
        when(geoRepository.countCategoryDistribution()).thenReturn(List.<Object[]>of(
                new Object[]{"POLITICS_GOVERNMENT", 85L},
                new Object[]{"BUSINESS_ECONOMY", 40L}
        ));

        List<CategoryInfoDetailDto> categories = engine.listAllCategories();

        // 14 canonical categories
        assertEquals(14, categories.size());
        Optional<CategoryInfoDetailDto> politics = categories.stream()
                .filter(c -> "POLITICS_GOVERNMENT".equals(c.categoryId()))
                .findFirst();

        assertTrue(politics.isPresent());
        assertEquals("Politics & Government", politics.get().displayName());
        assertEquals(85L, politics.get().articleCount());
        assertFalse(politics.get().primaryKeywords().isEmpty());
    }

    @Test
    void testGetCategoryCoverageValid() {
        when(geoRepository.countCategoryDistribution()).thenReturn(List.<Object[]>of(
                new Object[]{"TECHNOLOGY_AI", 30L}
        ));
        when(geoRepository.countSecondaryCategoryOccurrences("TECHNOLOGY_AI")).thenReturn(12L);
        when(geoRepository.getCategoryCountryDistribution("TECHNOLOGY_AI")).thenReturn(List.<Object[]>of(
                new Object[]{"US", 25L},
                new Object[]{"IN", 15L}
        ));
        when(geoRepository.getCategoryRegionalDistribution("TECHNOLOGY_AI")).thenReturn(List.<Object[]>of(
                new Object[]{"California", 20L},
                new Object[]{"Karnataka", 10L}
        ));
        when(geoRepository.findLatestPublishedAt()).thenReturn(Optional.of(Instant.parse("2026-11-10T15:00:00Z")));
        when(eventRepository.count()).thenReturn(6L);

        Optional<CategoryCoverageDto> coverageOpt = engine.getCategoryCoverage("TECHNOLOGY_AI");

        assertTrue(coverageOpt.isPresent());
        CategoryCoverageDto coverage = coverageOpt.get();
        assertEquals("TECHNOLOGY_AI", coverage.categoryId());
        assertEquals("Technology & AI", coverage.displayName());
        assertEquals(30L, coverage.primaryArticlesCount());
        assertEquals(12L, coverage.secondaryArticlesCount());
        assertEquals(42L, coverage.totalArticles());
        assertEquals(25L, coverage.countryDistribution().get("US"));
        assertEquals(20L, coverage.regionalDistribution().get("California"));
        assertFalse(coverage.topKeywords().isEmpty());
    }

    @Test
    void testGetCategoryCoverageInvalid() {
        Optional<CategoryCoverageDto> invalid = engine.getCategoryCoverage("FAKE_CATEGORY_XYZ");
        assertTrue(invalid.isEmpty());
    }
}
