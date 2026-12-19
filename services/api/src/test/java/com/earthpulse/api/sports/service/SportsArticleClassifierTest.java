package com.earthpulse.api.sports.service;

import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.sports.model.SportsClassification;
import com.earthpulse.api.sports.model.SportsTopic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sports classification accuracy and non-sports exclusion.
 */
class SportsArticleClassifierTest {

    private final SportsArticleClassifier classifier = new SportsArticleClassifier();

    @Test
    @DisplayName("Recognises the major sports from a SPORTS-classified headline")
    void recognisesMajorSports() {
        assertThat(topic("Cricket board announces new squad for the Test match",
                "The national cricket board named the squad.")).isEqualTo(SportsTopic.CRICKET);
        assertThat(topic("Premier League clubs agree new broadcast deal",
                "Football clubs voted on the deal.")).isEqualTo(SportsTopic.FOOTBALL);
        assertThat(topic("Wimbledon final set after five-set thriller",
                "The tennis final will be played on Sunday.")).isEqualTo(SportsTopic.TENNIS);
        assertThat(topic("NBA playoffs headline with record three-pointer",
                "The basketball series continues.")).isEqualTo(SportsTopic.BASKETBALL);
        assertThat(topic("Formula 1 Grand Prix pole position decided in qualifying",
                "Motorsport teams confirmed the race strategy.")).isEqualTo(SportsTopic.MOTORSPORT);
        assertThat(topic("BWF world championships badminton draw announced",
                "The badminton tournament begins next week.")).isEqualTo(SportsTopic.BADMINTON);
        assertThat(topic("Stanley Cup final hockey series goes to seven games",
                "The ice hockey playoffs continue.")).isEqualTo(SportsTopic.HOCKEY);
        assertThat(topic("World Athletics marathon record falls in Berlin",
                "The athletics championships delivered a new time.")).isEqualTo(SportsTopic.ATHLETICS);
        assertThat(topic("Ryder Cup golf leaders take club charge",
                "The golf tournament showed a strong finish.")).isEqualTo(SportsTopic.OTHER_SPORTS);
    }

    @Test
    @DisplayName("Excludes political, entertainment and disaster coverage")
    void excludesNonSports() {
        assertThat(classifier.classify("Parliament passes new sports funding bill",
                "The parliament discussed the budget.", "POLITICS_GOVERNMENT", List.of())).isEmpty();
        assertThat(classifier.classify("Prime minister opens new cricket stadium",
                "The prime minister addressed the crowd.", "POLITICS_GOVERNMENT", List.of())).isEmpty();
        assertThat(classifier.classify("Bollywood actor releases his second film",
                "The film premiered in Mumbai.", "ENTERTAINMENT", List.of())).isEmpty();
        assertThat(classifier.classify("Earthquake hits stadium region",
                "Rescue teams searched the area.", "DISASTERS_ACCIDENTS", List.of())).isEmpty();
        assertThat(classifier.classify("General market update for the quarter",
                "Stocks closed higher on Tuesday.", "BUSINESS_ECONOMY", List.of())).isEmpty();
    }

    @Test
    @DisplayName("Requires a sport identity term even when the crawler says SPORTS")
    void requiresSportIdentityTerm() {
        assertThat(classifier.classify("City council approves new public library budget",
                "The council voted on spending.", ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
    }

    @Test
    @DisplayName("Accepts an uncategorised article only with headline evidence reinforced by the summary")
    void acceptsStrongUncategorisedEvidence() {
        Optional<SportsClassification> accepted = classifier.classify(
                "India seal series win in the cricket World Cup final",
                "The cricket side won by five wickets in the World Cup final.",
                "GENERAL_NEWS", List.of());
        assertThat(accepted).isPresent();
        assertThat(accepted.get().topic()).isEqualTo(SportsTopic.CRICKET);

        assertThat(classifier.classify(
                "He visited the stadium last week",
                "The report mentions a stadium.",
                "GENERAL_NEWS", List.of())).isEmpty();
    }

    @Test
    @DisplayName("Marks only headline-level sport evidence as breaking-eligible")
    void marksBreakingEligibility() {
        SportsClassification classified = classifier.classify(
                "Tournament final postponed after heavy rain in cricket World Cup",
                "The cricket tournament final was delayed.",
                ProcessingCategory.SPORTS.getId(), List.of()).orElseThrow();
        assertThat(classified.breakingEligible()).isTrue();
        assertThat(classified.confidence()).isGreaterThan(0.5);
        assertThat(classified.matchedSignals()).isNotEmpty();
    }

    @Test
    @DisplayName("Never lets a contaminating context qualify an uncategorised article")
    void contaminatingContextBlocksUncategorisedArticle() {
        assertThat(classifier.classify(
                "Election rally draws cricket crowd in Kolkata",
                "The politician addressed the crowd.",
                "GENERAL_NEWS", List.of())).isEmpty();
    }

    @Test
    @DisplayName("Excludes a politics or celebrity story even when it is mis-tagged as SPORTS")
    void contaminatingContextBlocksMisTaggedSportsArticle() {
        assertThat(classifier.classify(
                "Prime minister opens new cricket stadium",
                "The prime minister addressed the crowd.",
                ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify(
                "Bollywood actor releases his second film",
                "The film premiered in Mumbai.",
                ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify(
                "Cricket betting odds and casino promo code inside the app",
                "Sign-up bonus inside the fantasy app.",
                ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
    }

    @Test
    @DisplayName("Keeps a sports story whose headline is unambiguously about the sport")
    void strongSportsHeadlineSurvivesAMentionedContext() {
        Optional<SportsClassification> accepted = classifier.classify(
                "Prime minister hails India cricket team after T20 World Cup final win",
                "The cricket side won the T20 World Cup final.",
                ProcessingCategory.SPORTS.getId(), List.of());
        assertThat(accepted).isPresent();
        assertThat(accepted.get().topic()).isEqualTo(SportsTopic.CRICKET);
    }

    @Test
    @DisplayName("Uses the publisher URL taxonomy as a metadata signal")
    void usesPublisherUrlTaxonomy() {
        Optional<SportsClassification> accepted = classifier.classify(
                "Is Carolina Marin's former coach in line to work with PV Sindhu?",
                "",
                ProcessingCategory.SPORTS.getId(),
                List.of(),
                "https://www.indiatoday.in/sports/badminton/story/pv-sindhu-coach-search-3063567");
        assertThat(accepted).isPresent();
        assertThat(accepted.get().topic()).isEqualTo(SportsTopic.BADMINTON);
        assertThat(accepted.get().matchedSignals()).anyMatch(signal -> signal.contains("/badminton/"));
    }

    @Test
    @DisplayName("Keeps the more specific term when two sports share a word")
    void prefersTheMoreSpecificTerm() {
        assertThat(topic("European Championship qualifier ends in a goalkeeper save",
                "The football qualifier ended in a draw.")).isEqualTo(SportsTopic.FOOTBALL);
        assertThat(topic("Siraj in World Cup plans for the ODI tournament",
                "The cricket squad was announced.")).isEqualTo(SportsTopic.CRICKET);
    }

    @Test
    @DisplayName("Classifies non-Latin cricket coverage instead of dropping it")
    void classifiesHindiCoverage() {
        Optional<SportsClassification> accepted = classifier.classify(
                "ना श्रेयस बाहर, ना जडेजा, टीम इंडिया का वर्ल्ड कप 20",
                "",
                ProcessingCategory.SPORTS.getId(),
                List.of());
        assertThat(accepted).isPresent();
        assertThat(accepted.get().topic()).isEqualTo(SportsTopic.CRICKET);
    }

    @Test
    @DisplayName("Keeps multi-sport and Olympic coverage in the conservative bucket")
    void classifiesOlympicCoverage() {
        assertThat(topic("Olympics could cut 9 sports ahead of Brisbane 2032",
                "Nine Olympic sports could be cut by the IOC.")).isEqualTo(SportsTopic.OTHER_SPORTS);
    }

    @Test
    @DisplayName("Classifies international sports coverage with specific tournament vocabulary")
    void classifiesInternationalSportsCoverage() {
        assertThat(topic("Max Verstappen seals Formula 1 title with fastest lap",
                "The motorsport team celebrated the constructors championship.")).isEqualTo(SportsTopic.MOTORSPORT);
        assertThat(topic("Lakers rally in NBA playoffs behind late three-pointer",
                "The basketball series heads to a deciding game.")).isEqualTo(SportsTopic.BASKETBALL);
        assertThat(topic("Carlos Alcaraz advances at Wimbledon after tie-break",
                "The tennis draw was updated on Saturday.")).isEqualTo(SportsTopic.TENNIS);
        assertThat(topic("India women's hockey team wins FIH Pro League clash",
                "The field hockey side converted a penalty corner.")).isEqualTo(SportsTopic.HOCKEY);
        assertThat(topic("Neeraj Chopra wins javelin gold at World Athletics Championships",
                "The athletics meet concluded with a meet record.")).isEqualTo(SportsTopic.ATHLETICS);
        assertThat(topic("Lionel Messi scores in FIFA World Cup qualifier",
                "The football match ended in a draw.")).isEqualTo(SportsTopic.FOOTBALL);
        assertThat(topic("Indian shuttler wins All England Open badminton title",
                "The BWF tournament concluded on Sunday.")).isEqualTo(SportsTopic.BADMINTON);
    }

    @Test
    @DisplayName("Does not admit generic non-sport headlines even when crawler-tagged SPORTS")
    void rejectsFalsePositives() {
        assertThat(classifier.classify("Government approves new stadium funding in state budget",
                "The finance minister announced the allocation.", ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify("Mumbai film actor to play cricket coach in biopic",
                "The film releases next month.", ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify("Election commission reviews cricket board funding plea",
                "Opposition parties filed a petition.", ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify("Cricket betting odds and casino promo code inside the app",
                "Sign-up bonus inside the fantasy app.", ProcessingCategory.SPORTS.getId(), List.of())).isEmpty();
        assertThat(classifier.classify("Stock market rally lifts sports retail shares",
                "Investors bought shares in the listed company.", ProcessingCategory.BUSINESS_ECONOMY.getId(), List.of())).isEmpty();
    }

    @Test
    @DisplayName("Uses a publisher sports URL taxonomy only for SPORTS-classified articles as a last resort")
    void usesSportsUrlTaxonomyAsLastResort() {
        Optional<SportsClassification> accepted = classifier.classify(
                "Pune sports meet draws record participation",
                "The event was held at the city ground.",
                ProcessingCategory.SPORTS.getId(),
                List.of(),
                "https://www.example.com/sports/general/story/pune-sports-meet");
        assertThat(accepted).isPresent();
        assertThat(accepted.get().topic()).isEqualTo(SportsTopic.OTHER_SPORTS);
        assertThat(accepted.get().breakingEligible()).isFalse();

        assertThat(classifier.classify(
                "Pune sports meet draws record participation",
                "The event was held at the city ground.",
                ProcessingCategory.GENERAL_NEWS.getId(),
                List.of(),
                "https://www.example.com/sports/general/story/pune-sports-meet")).isEmpty();
    }

    private SportsTopic topic(String title, String summary) {
        return classifier.classify(title, summary, ProcessingCategory.SPORTS.getId(), List.of())
                .orElseThrow()
                .topic();
    }
}
