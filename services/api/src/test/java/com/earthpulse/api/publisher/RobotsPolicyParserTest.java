package com.earthpulse.api.publisher;

import com.earthpulse.api.publisher.service.RobotsPolicyParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RobotsPolicyParserTest {

    private final RobotsPolicyParser parser = new RobotsPolicyParser();

    @Test
    @DisplayName("Empty or null robots.txt allows everything")
    void shouldAllowWhenRobotsEmpty() {
        List<RobotsPolicyParser.RobotsGroup> groups = parser.parse("");
        RobotsPolicyParser.RobotsEvaluationResult eval = parser.evaluate(groups, "/news/rss.xml", "EarthPulseBot/1.0");

        assertThat(eval.pathAllowed()).isTrue();
        assertThat(eval.broadAntiAutomationDetected()).isFalse();
        assertThat(eval.crawlDelaySeconds()).isNull();
    }

    @Test
    @DisplayName("Disallow: / blocks entire domain and flags broad anti-automation")
    void shouldDetectBroadDisallowAll() {
        String robots = """
                User-agent: *
                Disallow: /
                """;
        List<RobotsPolicyParser.RobotsGroup> groups = parser.parse(robots);
        RobotsPolicyParser.RobotsEvaluationResult eval = parser.evaluate(groups, "/news/feed", "EarthPulseBot/1.0");

        assertThat(eval.broadAntiAutomationDetected()).isTrue();
        assertThat(eval.pathAllowed()).isFalse();
        assertThat(eval.allDisallowedPaths()).contains("/");
    }

    @Test
    @DisplayName("Specific user-agent rules take precedence over wildcard *")
    void shouldPreferSpecificUserAgentSection() {
        String robots = """
                User-agent: *
                Disallow: /feeds/

                User-agent: EarthPulseBot
                Allow: /feeds/
                Disallow: /admin/
                """;
        List<RobotsPolicyParser.RobotsGroup> groups = parser.parse(robots);

        RobotsPolicyParser.RobotsEvaluationResult evalFeed = parser.evaluate(groups, "/feeds/world.rss", "EarthPulseBot/1.0");
        assertThat(evalFeed.pathAllowed()).isTrue();

        RobotsPolicyParser.RobotsEvaluationResult evalAdmin = parser.evaluate(groups, "/admin/panel", "EarthPulseBot/1.0");
        assertThat(evalAdmin.pathAllowed()).isFalse();
    }

    @Test
    @DisplayName("Longest rule wins between Allow and Disallow")
    void shouldResolveLongestMatchingRule() {
        String robots = """
                User-agent: *
                Disallow: /news/
                Allow: /news/rss/
                """;
        List<RobotsPolicyParser.RobotsGroup> groups = parser.parse(robots);

        // /news/rss/feed.xml matches both, but Allow: /news/rss/ is 15 chars vs Disallow: /news/ (6 chars)
        RobotsPolicyParser.RobotsEvaluationResult evalRss = parser.evaluate(groups, "/news/rss/feed.xml", "EarthPulseBot/1.0");
        assertThat(evalRss.pathAllowed()).isTrue();

        RobotsPolicyParser.RobotsEvaluationResult evalArticle = parser.evaluate(groups, "/news/article-123.html", "EarthPulseBot/1.0");
        assertThat(evalArticle.pathAllowed()).isFalse();
    }

    @Test
    @DisplayName("Parses Crawl-delay directive properly")
    void shouldParseCrawlDelay() {
        String robots = """
                User-agent: *
                Crawl-delay: 10
                Disallow: /private/
                """;
        List<RobotsPolicyParser.RobotsGroup> groups = parser.parse(robots);
        RobotsPolicyParser.RobotsEvaluationResult eval = parser.evaluate(groups, "/rss.xml", "EarthPulseBot/1.0");

        assertThat(eval.crawlDelaySeconds()).isEqualTo(10);
        assertThat(eval.pathAllowed()).isTrue();
    }
}
