package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.dto.GeographicExtractionDto;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GeographicExtractionStageTest {

    private GeographicExtractionStage stage;

    @BeforeEach
    void setUp() {
        GeographicKnowledgeRegistry registry = new GeographicKnowledgeRegistry();
        stage = new GeographicExtractionStage(registry);
    }

    @Test
    @DisplayName("Should extract sovereign country and coordinates correctly")
    void testExtractSovereignCountry() {
        GeographicExtractionDto result = stage.extract(
                "Japan announces new renewable offshore wind turbine installations",
                "Government ministers in Tokyo outline clean energy targets for 2030.",
                "India", "IN"
        );

        assertThat(result.country()).isEqualTo("Japan");
        assertThat(result.countryCode()).isEqualTo("JP");
        assertThat(result.latitude()).isNotNull();
        assertThat(result.longitude()).isNotNull();
    }

    @Test
    @DisplayName("Should extract Indian city and state with verified coordinates")
    void testExtractIndianCityAndState() {
        GeographicExtractionDto result = stage.extract(
                "Heavy rains lash Chennai as civic teams pump water in Tamil Nadu",
                "Local municipal corporation deploys pumps across low-lying neighborhoods in Chennai.",
                "India", "IN"
        );

        assertThat(result.city()).isEqualTo("Chennai");
        assertThat(result.stateProvince()).isEqualTo("Tamil Nadu");
        assertThat(result.countryCode()).isEqualTo("IN");
        assertThat(result.latitude()).isEqualTo(13.0827);
        assertThat(result.longitude()).isEqualTo(80.2707);
        assertThat(result.scope()).isEqualTo(GeographicScope.LOCAL);
    }

    @Test
    @DisplayName("Should disambiguate Washington D.C. when White House or Capitol mentioned")
    void testDisambiguateWashingtonDC() {
        GeographicExtractionDto result = stage.extract(
                "White House hosts bilateral talks in Washington with international leaders",
                "Diplomats met on Capitol Hill to negotiate trade agreements.",
                "United States", "US"
        );

        assertThat(result.city()).isEqualTo("Washington");
        assertThat(result.stateProvince()).isEqualTo("District of Columbia");
        assertThat(result.countryCode()).isEqualTo("US");
        assertThat(result.latitude()).isEqualTo(38.9072);
        assertThat(result.longitude()).isEqualTo(-77.0369);
    }

    @Test
    @DisplayName("Should disambiguate Georgia country in Caucasus vs US state")
    void testDisambiguateGeorgiaCountry() {
        GeographicExtractionDto result = stage.extract(
                "Tbilisi parliament votes on electoral reform bill in Georgia",
                "Lawmakers in the Caucasus nation debated European accession criteria.",
                "International", "XX"
        );

        assertThat(result.country()).isEqualTo("Georgia");
        assertThat(result.countryCode()).isEqualTo("GE");
    }

    @Test
    @DisplayName("Should disambiguate Jordan nation from personal names")
    void testDisambiguateJordanNation() {
        GeographicExtractionDto result = stage.extract(
                "King of Jordan meets diplomatic envoy in Amman for regional summit",
                "Leaders discussed security stability in the Middle East.",
                "International", "XX"
        );

        assertThat(result.country()).isEqualTo("Jordan");
        assertThat(result.countryCode()).isEqualTo("JO");
    }

    @Test
    @DisplayName("Should distinguish subject locus from publisher country")
    void testSubjectLocusOverPublisherCountry() {
        // Publisher is Indian (The Hindu), but article is about an incident in Yemen
        GeographicExtractionDto result = stage.extract(
                "Yemen coast guard detains suspicious cargo vessel in Red Sea",
                "Maritime authorities intercepted the boat carrying unauthorized fuel shipments.",
                "India", "IN"
        );

        assertThat(result.country()).isEqualTo("Yemen");
        assertThat(result.countryCode()).isEqualTo("YE");
        assertThat(result.scope()).isEqualTo(GeographicScope.NATIONAL);
    }

    @Test
    @DisplayName("Should never convert publisher origin into an article location or coordinates")
    void testFallbackToPublisherCountry() {
        GeographicExtractionDto result = stage.extract(
                "Scientists develop novel ceramic alloy capable of withstanding extreme temperatures",
                "Laboratory researchers published their findings in a leading materials science journal.",
                "India", "IN"
        );

        assertThat(result.country()).isNull();
        assertThat(result.countryCode()).isNull();
        assertThat(result.latitude()).isNull();
        assertThat(result.longitude()).isNull();
        assertThat(result.scope()).isEqualTo(GeographicScope.UNCERTAIN);
        assertThat(result.confidence()).isZero();
        assertThat(result.matchedSignals()).contains("publisher_origin_only:India");
    }

    @Test
    @DisplayName("Should keep a headline city even when the publisher is in another country")
    void testHeadlineCityBeatsPublisherOrigin() {
        GeographicExtractionDto result = stage.extract(
                "Toronto transit agency approves overnight bus expansion",
                "The municipal plan adds late-night service across the city.",
                "India", "IN"
        );

        assertThat(result.city()).isEqualTo("Toronto");
        assertThat(result.countryCode()).isEqualTo("CA");
        assertThat(result.latitude()).isNotNull();
        assertThat(result.longitude()).isNotNull();
    }
}
