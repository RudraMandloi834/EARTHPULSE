package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.model.ProcessingCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryClassificationStageTest {

    private CategoryClassificationStage stage;

    @BeforeEach
    void setUp() {
        ProcessingProperties properties = new ProcessingProperties();
        properties.setMinCategoryConfidence(0.30);
        stage = new CategoryClassificationStage(properties);
    }

    @Test
    @DisplayName("Should classify Politics & Government")
    void testPoliticsCategory() {
        var result = stage.classify(
                "Supreme Court issues notice on constitutional amendment bill passed by Parliament",
                "Opposition leaders protested the legislation claiming violation of federal principles.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.POLITICS_GOVERNMENT);
    }

    @Test
    @DisplayName("Should classify Business & Economy")
    void testBusinessCategory() {
        var result = stage.classify(
                "Gross domestic product GDP growth accelerates as manufacturing exports surge",
                "Corporate commerce revenues and retail industry investments increase for the upcoming quarter.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.BUSINESS_ECONOMY);
    }

    @Test
    @DisplayName("Should classify Banking & Finance")
    void testBankingCategory() {
        var result = stage.classify(
                "Reserve Bank issues new compliance guidelines for commercial banks and NBFC lenders",
                "Deposit rates and lending margins expected to adjust following the monetary policy announcement.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.BANKING_FINANCE);
    }

    @Test
    @DisplayName("Should classify Technology & AI")
    void testTechnologyCategory() {
        var result = stage.classify(
                "Tech company releases next-generation generative AI neural model and quantum chips",
                "Developers can now deploy specialized algorithms with lower cloud compute costs.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.TECHNOLOGY_AI);
    }

    @Test
    @DisplayName("Should classify Science & Space")
    void testScienceSpaceCategory() {
        var result = stage.classify(
                "ISRO launches solar observatory satellite aboard PSLV rocket to Earth orbit",
                "Astronomers and scientists aim to study coronal mass ejections and deep cosmic phenomena.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.SCIENCE_SPACE);
    }

    @Test
    @DisplayName("Should classify Health")
    void testHealthCategory() {
        var result = stage.classify(
                "Health Ministry expands vaccination campaign to prevent seasonal flu and viral infections",
                "Hospitals and medical centers receive additional vaccine dosages and healthcare supplies.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.HEALTH);
    }

    @Test
    @DisplayName("Should classify Environment & Climate")
    void testEnvironmentCategory() {
        var result = stage.classify(
                "Global climate conference negotiators agree on greenhouse gas carbon emissions targets",
                "Renewable energy investments and wildlife conservation funds will expand substantially.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.ENVIRONMENT_CLIMATE);
    }

    @Test
    @DisplayName("Should classify Disasters & Accidents")
    void testDisastersCategory() {
        var result = stage.classify(
                "Magnitude 6.4 earthquake strikes coastal region triggering severe landslide and flood warnings",
                "Disaster management teams deploy rescue teams to evacuate affected villages.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.DISASTERS_ACCIDENTS);
    }

    @Test
    @DisplayName("Should classify Geopolitics & Defense")
    void testGeopoliticsCategory() {
        var result = stage.classify(
                "Defense ministry approves procurement of naval stealth frigates and border surveillance missiles",
                "Bilateral diplomatic defense summit strengthens strategic alliance in the Indo-Pacific.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.GEOPOLITICS_DEFENSE);
    }

    @Test
    @DisplayName("Should classify Energy & Infrastructure")
    void testEnergyInfrastructureCategory() {
        var result = stage.classify(
                "Government approves 500MW solar park and new high-speed railway freight corridor",
                "The mega grid infrastructure project will enhance transmission capacity and highway logistics.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.ENERGY_INFRASTRUCTURE);
    }

    @Test
    @DisplayName("Should classify Education")
    void testEducationCategory() {
        var result = stage.classify(
                "University grants commission unveils revised syllabus and student fellowship scholarships",
                "Higher educational institutions and colleges will adopt experiential learning methods.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.EDUCATION);
    }

    @Test
    @DisplayName("Should classify Sports")
    void testSportsCategory() {
        var result = stage.classify(
                "India wins thrilling cricket test match against Australia in final session",
                "The fast bowler took five wickets to secure a memorable tournament victory.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
    }

    @Test
    @DisplayName("Should classify Entertainment")
    void testEntertainmentCategory() {
        var result = stage.classify(
                "International Film Festival premieres acclaimed director's new cinematic masterpiece",
                "Actors and Hollywood music celebrities attend the red carpet awards ceremony.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.ENTERTAINMENT);
    }

    @Test
    @DisplayName("Should classify Crime & Public Safety")
    void testCrimeCategory() {
        var result = stage.classify(
                "Police arrest suspects in multi-state financial fraud and cyber extortion syndicate",
                "Investigation revealed organized crime ring exploiting illicit bank accounts.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.CRIME_PUBLIC_SAFETY);
    }

    @Test
    @DisplayName("Should boost category matching from source topic hints")
    void testSourceFeedHintBoosting() {
        var result = stage.classify(
                "Annual tournament draws thousands of spectators to national stadium",
                "Organizers announce schedule for weekend championship rounds.",
                "sports"
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
    }

    @Test
    @DisplayName("Should classify sports beyond cricket (Formula 1, NBA, badminton, football)")
    void testInternationalSportsCategories() {
        assertThat(stage.classify(
                "Max Verstappen seals Formula 1 world title with fastest lap in Abu Dhabi Grand Prix",
                "The motorsport season ended under floodlights.",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
        assertThat(stage.classify(
                "Lakers rally in NBA playoffs behind late three-pointer",
                "The basketball series heads to a deciding game.",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
        assertThat(stage.classify(
                "Indian shuttler wins BWF World Championships badminton gold",
                "The shuttlecock tournament concluded in Copenhagen.",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
        assertThat(stage.classify(
                "Premier League club signs striker on transfer deadline day",
                "Football fans celebrated the deal outside the stadium.",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
    }

    @Test
    @DisplayName("Should classify non-Latin sports headlines using Unicode-aware normalisation")
    void testHindiSportsCategory() {
        assertThat(stage.classify(
                "विश्व कप में टीम इंडिया की शानदार जीत, क्रिकेट प्रशंसकों में खुशी",
                "भारतीय टीम ने शानदार प्रदर्शन किया।",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
        assertThat(stage.classify(
                "बैडमिंटन खिलाड़ी ने ओलंपिक पदक जीता",
                "खेल प्रशंसकों ने जश्न मनाया।",
                "").primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
    }

    @Test
    @DisplayName("Should classify generic sports-section articles as SPORTS despite a multi-topic publisher hint")
    void testSportsUrlTaxonomyOverridesMisleadingFeedHint() {
        var result = stage.classify(
                "Calm through storm: Gukesh posts photos with Hungarian IM, thanks team",
                "The chess champion shared pictures after the tournament.",
                "India, Politics, World, Business",
                "https://indianexpress.com/article/sports/chess/calm-storm-gukesh-photos-11011137");
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.SPORTS);
        assertThat(result.matchedCategories())
                .anyMatch(match -> match.matchedKeywords().contains("url:sports-section"));
    }

    @Test
    @DisplayName("Should not treat unrelated URLs containing a substring like transport as sports")
    void testNonSportsUrlDoesNotTriggerSportsCategory() {
        var result = stage.classify(
                "State transport department adds 200 new city buses",
                "The fleet will serve commuter routes.",
                "",
                "https://example.com/news/transport/200-buses");
        assertThat(result.primaryCategory()).isNotEqualTo(ProcessingCategory.SPORTS);
    }

    @Test
    @DisplayName("Should fall back cleanly to GENERAL_NEWS when no specific category triggers")
    void testGeneralFallback() {
        var result = stage.classify(
                "Daily roundup of local neighborhood events and general notices",
                "Residents gathered for community meeting in the park.",
                ""
        );
        assertThat(result.primaryCategory()).isEqualTo(ProcessingCategory.GENERAL_NEWS);
    }
}
