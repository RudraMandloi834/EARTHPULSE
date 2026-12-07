package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.service.fetcher.FeedFetcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FeedFetcherTest {

    private FeedFetcher fetcher;

    @BeforeEach
    void setUp() {
        fetcher = new FeedFetcher();
    }

    @Test
    @DisplayName("Should parse standard RSS 2.0 feed items correctly")
    void testParseStandardRss() {
        String rssXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0">
                  <channel>
                    <title>The Hindu - National</title>
                    <link>https://thehindu.com</link>
                    <description>National news updates</description>
                    <item>
                      <title>Severe Cyclonic Storm Approaches Coastal Odisha</title>
                      <link>https://www.thehindu.com/news/national/severe-cyclonic-storm-approaches-coastal-odisha/article12345.ece</link>
                      <description>The meteorological department has warned of wind speeds exceeding 120 kmph.</description>
                      <author>Special Correspondent</author>
                      <pubDate>Wed, 11 Nov 2026 01:30:00 +0530</pubDate>
                      <guid isPermaLink="true">https://www.thehindu.com/news/national/article12345.ece</guid>
                      <category>National</category>
                      <enclosure url="https://thehindu.com/images/cyclone.jpg" length="12345" type="image/jpeg" />
                    </item>
                  </channel>
                </rss>
                """;

        List<RawFeedItem> items = fetcher.parseRss(rssXml);

        assertThat(items).hasSize(1);
        RawFeedItem item = items.get(0);
        assertThat(item.title()).isEqualTo("Severe Cyclonic Storm Approaches Coastal Odisha");
        assertThat(item.rawUrl()).isEqualTo("https://www.thehindu.com/news/national/severe-cyclonic-storm-approaches-coastal-odisha/article12345.ece");
        assertThat(item.description()).contains("meteorological department has warned");
        assertThat(item.author()).isEqualTo("Special Correspondent");
        assertThat(item.publishedAt()).isNotNull();
        assertThat(item.category()).isEqualTo("National");
        assertThat(item.enclosureUrl()).isEqualTo("https://thehindu.com/images/cyclone.jpg");
    }

    @Test
    @DisplayName("Should safely reject and neutralize XML External Entity (XXE) attacks")
    void testXxeProtection() {
        String maliciousXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE rss [
                  <!ENTITY xxe SYSTEM "file:///etc/passwd">
                ]>
                <rss version="2.0">
                  <channel>
                    <title>XXE Test</title>
                    <item>
                      <title>&xxe;</title>
                      <link>https://example.com/exploit</link>
                    </item>
                  </channel>
                </rss>
                """;

        // Parser must either reject DOCTYPE or produce empty list without evaluating entity
        List<RawFeedItem> items = fetcher.parseRss(maliciousXml);
        // Either empty (parsing rejected by disallow-doctype-decl) or title is not expanded passwd
        if (!items.isEmpty()) {
            assertThat(items.get(0).title()).doesNotContain("root:x:");
        }
    }

    @Test
    @DisplayName("Should handle malformed or truncated XML gracefully without throwing exception")
    void testMalformedXmlGracefulHandling() {
        String malformedXml = "<rss><channel><title>Incomplete";
        List<RawFeedItem> items = fetcher.parseRss(malformedXml);

        assertThat(items).isEmpty();
    }
}
