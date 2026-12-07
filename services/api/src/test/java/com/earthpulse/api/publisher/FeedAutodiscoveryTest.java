package com.earthpulse.api.publisher;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.service.FeedAutodiscoveryService;
import com.earthpulse.api.publisher.service.SafeUrlValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FeedAutodiscoveryTest {

    private FeedAutodiscoveryService autodiscoveryService;

    @BeforeEach
    void setUp() {
        PublisherRegistryProperties props = new PublisherRegistryProperties();
        SafeUrlValidator validator = new SafeUrlValidator();
        autodiscoveryService = new FeedAutodiscoveryService(props, validator);
    }

    @Test
    @DisplayName("Extracts RSS and Atom link tags and resolves relative URLs")
    void shouldExtractFeedsFromHtml() {
        String html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <title>Sample News</title>
                    <link rel="alternate" type="application/rss+xml" title="Top Stories RSS" href="/rss/news.xml" />
                    <link rel="alternate" type="application/atom+xml" title="Breaking Atom" href="https://sample.com/atom.xml" />
                    <link rel="stylesheet" href="/style.css" />
                </head>
                <body><h1>Welcome</h1></body>
                </html>
                """;

        List<FeedAutodiscoveryService.DiscoveredFeedCandidate> candidates =
                autodiscoveryService.extractFeedsFromHtmlContent("https://sample.com", html);

        assertThat(candidates).hasSize(2);
        assertThat(candidates.get(0).title()).isEqualTo("Top Stories RSS");
        assertThat(candidates.get(0).url()).isEqualTo("https://sample.com/rss/news.xml");
        assertThat(candidates.get(0).method()).isEqualTo(AccessMethod.RSS);

        assertThat(candidates.get(1).title()).isEqualTo("Breaking Atom");
        assertThat(candidates.get(1).url()).isEqualTo("https://sample.com/atom.xml");
        assertThat(candidates.get(1).method()).isEqualTo(AccessMethod.ATOM);
    }

    @Test
    @DisplayName("Parses valid RSS 2.0 XML and extracts metadata")
    void shouldParseValidRssFeed() {
        String rssXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rss version="2.0">
                  <channel>
                    <title>The Hindu - National</title>
                    <link>https://www.thehindu.com</link>
                    <description>National news updates from India</description>
                    <item>
                      <title>Supreme Court delivers key verdict on environmental norms</title>
                      <link>https://www.thehindu.com/news/national/article123.ece</link>
                      <pubDate>Sat, 07 Nov 2026 09:30:00 GMT</pubDate>
                      <description>The apex court emphasized sustainable development.</description>
                    </item>
                    <item>
                      <title>ISRO prepares for next lunar mission phase</title>
                      <link>https://www.thehindu.com/news/national/article124.ece</link>
                      <pubDate>Sat, 07 Nov 2026 08:00:00 GMT</pubDate>
                      <description>Space agency outlines timeline for upcoming tests.</description>
                    </item>
                  </channel>
                </rss>
                """;

        FeedAutodiscoveryService.FeedVerificationResult result = autodiscoveryService.parseAndVerifyXml(rssXml);

        assertThat(result.valid()).isTrue();
        assertThat(result.method()).isEqualTo(AccessMethod.RSS);
        assertThat(result.feedTitle()).isEqualTo("The Hindu - National");
        assertThat(result.feedDescription()).isEqualTo("National news updates from India");
        assertThat(result.itemCount()).isEqualTo(2);
        assertThat(result.latestArticleTimestamp()).isNotNull();
    }

    @Test
    @DisplayName("Parses valid Atom 1.0 XML and extracts metadata")
    void shouldParseValidAtomFeed() {
        String atomXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <title>BBC News - World</title>
                  <subtitle>World news and analysis</subtitle>
                  <link href="https://www.bbc.com"/>
                  <updated>2026-11-07T10:15:30Z</updated>
                  <entry>
                    <title>Global climate summit convenes in Geneva</title>
                    <link href="https://www.bbc.com/news/world-1234"/>
                    <id>urn:uuid:1225c695-cfb8-4ebb-aaaa-80da344efa6a</id>
                    <updated>2026-11-07T10:15:30Z</updated>
                    <summary>Delegates from 190 nations gather to discuss emissions targets.</summary>
                  </entry>
                </feed>
                """;

        FeedAutodiscoveryService.FeedVerificationResult result = autodiscoveryService.parseAndVerifyXml(atomXml);

        assertThat(result.valid()).isTrue();
        assertThat(result.method()).isEqualTo(AccessMethod.ATOM);
        assertThat(result.feedTitle()).isEqualTo("BBC News - World");
        assertThat(result.itemCount()).isEqualTo(1);
        assertThat(result.latestArticleTimestamp()).isNotNull();
    }

    @Test
    @DisplayName("Strict XXE protection: blocks DOCTYPE declaration payloads")
    void shouldBlockXxePayloads() {
        String maliciousXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE foo [
                  <!ELEMENT foo ANY >
                  <!ENTITY xxe SYSTEM "file:///etc/passwd" >]>
                <rss version="2.0">
                  <channel>
                    <title>&xxe;</title>
                  </channel>
                </rss>
                """;

        FeedAutodiscoveryService.FeedVerificationResult result = autodiscoveryService.parseAndVerifyXml(maliciousXml);

        assertThat(result.valid()).isFalse();
        assertThat(result.errorMessage()).contains("disallow-doctype-decl");
    }

    @Test
    @DisplayName("Rejects non-feed XML documents")
    void shouldRejectNonFeedXml() {
        String htmlOrSvgXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <svg width="100" height="100">
                  <circle cx="50" cy="50" r="40" stroke="green" stroke-width="4" fill="yellow" />
                </svg>
                """;

        FeedAutodiscoveryService.FeedVerificationResult result = autodiscoveryService.parseAndVerifyXml(htmlOrSvgXml);

        assertThat(result.valid()).isFalse();
        assertThat(result.errorMessage()).contains("Unrecognized XML root element: svg");
    }
}
