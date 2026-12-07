package com.earthpulse.api.geo_category;

import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.geo_category.dto.*;
import com.earthpulse.api.geo_category.repository.GeographicIntelligenceRepository;
import com.earthpulse.api.geo_category.service.GeographicIntelligenceEngine;
import com.earthpulse.api.intelligence.entity.EventCorroborationSnapshotEntity;
import com.earthpulse.api.intelligence.repository.EventCorroborationSnapshotRepository;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

class GeographicIntelligenceEngineTest {

    private GeographicIntelligenceRepository geoRepository;
    private CollectedArticleRepository collectedRepository;
    private EventCorroborationSnapshotRepository snapshotRepository;
    private EventRepository eventRepository;
    private GeographicKnowledgeRegistry knowledgeRegistry;
    private CountryRegistry countryRegistry;
    private GeographicIntelligenceEngine engine;

    @BeforeEach
    void setUp() {
        geoRepository = Mockito.mock(GeographicIntelligenceRepository.class);
        collectedRepository = Mockito.mock(CollectedArticleRepository.class);
        snapshotRepository = Mockito.mock(EventCorroborationSnapshotRepository.class);
        eventRepository = Mockito.mock(EventRepository.class);
        knowledgeRegistry = new GeographicKnowledgeRegistry();
        countryRegistry = new CountryRegistry();

        engine = new GeographicIntelligenceEngine(
                geoRepository,
                collectedRepository,
                snapshotRepository,
                eventRepository,
                knowledgeRegistry,
                countryRegistry
        );
    }

    @Test
    void testComputeGlobalCoverage() {
        when(collectedRepository.count()).thenReturn(180L);
        when(geoRepository.countTotalProcessed()).thenReturn(180L);
        when(geoRepository.countDistinctPublishers()).thenReturn(3L);
        when(geoRepository.countLocalizedArticles()).thenReturn(170L);
        when(geoRepository.findLatestPublishedAt()).thenReturn(Optional.of(Instant.now().minusSeconds(1800)));
        when(geoRepository.countCategoryDistribution()).thenReturn(List.<Object[]>of(
                new Object[]{"POLITICS_GOVERNMENT", 80L},
                new Object[]{"BUSINESS_ECONOMY", 40L}
        ));
        when(snapshotRepository.countByCorroborationStrengthIn(anyList())).thenReturn(12L);
        when(snapshotRepository.countByIsBreakingTrue()).thenReturn(3L);

        GeographicCoverageDto global = engine.computeGlobalCoverage();

        assertNotNull(global);
        assertEquals("GLOBAL", global.level());
        assertEquals(180L, global.totalCollectedArticles());
        assertEquals(180L, global.totalProcessedArticles());
        assertEquals(3L, global.distinctIndependentPublishers());
        assertEquals(12L, global.corroboratedEventCount());
        assertEquals(3L, global.breakingEventCount());
        assertTrue(global.categoryDistribution().containsKey("POLITICS_GOVERNMENT"));
        assertEquals(80L, global.categoryDistribution().get("POLITICS_GOVERNMENT"));
        assertEquals("FRESH", global.dataFreshness());
        assertTrue(global.coverageNote().contains("reflects reporting density"));
    }

    @Test
    void testCountryCoverageList() {
        when(geoRepository.getCountryCoverageAggregates()).thenReturn(List.<Object[]>of(
                new Object[]{"IN", "India", 150L, 2L, java.sql.Timestamp.from(Instant.now()), 20.59, 78.96},
                new Object[]{"US", "United States", 30L, 1L, java.sql.Timestamp.from(Instant.now()), 37.09, -95.71}
        ));
        when(geoRepository.getRegionalCategoryDistribution(eq("IN"), isNull(), isNull())).thenReturn(List.<Object[]>of(
                new Object[]{"POLITICS_GOVERNMENT", 90L}
        ));
        when(geoRepository.getRegionalCategoryDistribution(eq("US"), isNull(), isNull())).thenReturn(List.<Object[]>of(
                new Object[]{"TECHNOLOGY_AI", 20L}
        ));

        List<CountryCoverageDto> countries = engine.getCountryCoverageList();

        assertEquals(2, countries.size());
        assertEquals("IN", countries.get(0).countryCode());
        assertEquals("India", countries.get(0).countryName());
        assertEquals(150L, countries.get(0).totalArticles());
        assertEquals(2L, countries.get(0).independentPublishers());
        assertEquals("US", countries.get(1).countryCode());
    }

    @Test
    void testRegionAndCityCoverage() {
        when(geoRepository.getRegionCoverageAggregates("IN")).thenReturn(List.<Object[]>of(
                new Object[]{"Odisha", "IN", "India", 45L, 1L, java.sql.Timestamp.from(Instant.now())}
        ));
        when(geoRepository.getRegionalCategoryDistribution("IN", "Odisha", null)).thenReturn(List.<Object[]>of(
                new Object[]{"DISASTERS_ACCIDENTS", 25L}
        ));

        List<RegionCoverageDto> regions = engine.getRegionCoverageList("IN");
        assertEquals(1, regions.size());
        assertEquals("Odisha", regions.get(0).regionName());
        assertEquals(45L, regions.get(0).totalArticles());

        when(geoRepository.getCityCoverageAggregates("IN", "Odisha")).thenReturn(List.<Object[]>of(
                new Object[]{"Bhubaneswar", "Odisha", "IN", 20L, 1L, java.sql.Timestamp.from(Instant.now()), 20.29, 85.82}
        ));

        List<CityCoverageDto> cities = engine.getCityCoverageList("IN", "Odisha");
        assertEquals(1, cities.size());
        assertEquals("Bhubaneswar", cities.get(0).cityName());
        assertEquals(20.29, cities.get(0).latitude(), 0.01);
    }

    @Test
    void testRegionalIntelligenceKnownAndUncertain() {
        when(geoRepository.getRegionalCategoryDistribution(eq("IN"), isNull(), isNull())).thenReturn(List.<Object[]>of(
                new Object[]{"POLITICS_GOVERNMENT", 50L}
        ));
        when(geoRepository.getTopPublishersForRegion(eq("IN"), isNull(), isNull(), anyInt())).thenReturn(List.of("thehindu.com"));
        when(eventRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(Collections.emptyList()));

        Optional<RegionalIntelligenceDto> india = engine.getRegionalIntelligence("IN");
        assertTrue(india.isPresent());
        assertEquals("COUNTRY", india.get().regionType());
        assertEquals("India", india.get().name());
        assertEquals(50L, india.get().totalArticles());

        Optional<RegionalIntelligenceDto> unknown = engine.getRegionalIntelligence("NonExistentAtlantisZone");
        assertTrue(unknown.isPresent());
        assertEquals("UNCERTAIN", unknown.get().regionType());
        assertEquals(0L, unknown.get().totalArticles());
        assertEquals("UNOBSERVED", unknown.get().dataFreshness());
    }

    @Test
    void testDiscoverNearbyEvents() {
        ProcessedArticleEntity art = new ProcessedArticleEntity();
        art.setTitle("Cyclone Approaching Coastal Region");
        art.setPrimaryCategory("DISASTERS_ACCIDENTS");
        art.setLatitude(20.29);
        art.setLongitude(85.82);
        art.setCountryCode("IN");
        art.setStateProvince("Odisha");
        art.setCity("Bhubaneswar");
        art.setNormalizedPublishedAt(Instant.now());

        when(geoRepository.findArticlesInRadius(eq(20.29), eq(85.82), anyDouble(), anyInt()))
                .thenReturn(List.of(art));

        List<RegionalEventDto> nearby = engine.discoverNearbyEvents(20.29, 85.82, 50, 10);
        assertNotNull(nearby);
        assertEquals(1, nearby.size());
        assertEquals("Cyclone Approaching Coastal Region", nearby.get(0).title());
        assertEquals("DISASTERS_ACCIDENTS", nearby.get(0).category());
        assertEquals("Bhubaneswar", nearby.get(0).city());
    }

    @Test
    void testDiscoverCrossBorderEvents() {
        EventCorroborationSnapshotEntity snap = new EventCorroborationSnapshotEntity();
        snap.setClusterId("cluster-cross-border-001");
        snap.setDistinctCountriesCount(3);
        snap.setCorroborationStrength("STRONG");
        snap.setBreaking(true);
        snap.setCalculatedAt(Instant.now());

        when(snapshotRepository.findByDistinctCountriesCountGreaterThan(1))
                .thenReturn(List.of(snap));

        List<RegionalEventDto> crossBorder = engine.discoverCrossBorderEvents(10);
        assertEquals(1, crossBorder.size());
        assertTrue(crossBorder.get(0).isCrossBorder());
        assertEquals("STRONG", crossBorder.get(0).corroborationStrength());
        assertTrue(crossBorder.get(0).isBreaking());
    }
}
