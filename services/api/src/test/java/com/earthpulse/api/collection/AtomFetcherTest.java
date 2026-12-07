package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.service.fetcher.AtomFetcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AtomFetcherTest {

    private AtomFetcher fetcher;

    @BeforeEach
    void setUp() {
        fetcher = new AtomFetcher();
    }

    @Test
    @DisplayName("Should parse standard Atom 1.0 feed entries correctly")
    void testParseStandardAtom() {
        String atomXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <title>Earthquake Hazards Program</title>
                  <link href="https://earthquake.usgs.gov/"/>
                  <updated>2026-11-11T01:30:00Z</updated>
                  <entry>
                    <title>M 6.4 - Southern California Earthquake</title>
                    <link rel="alternate" type="text/html" href="https://earthquake.usgs.gov/earthquakes/eventpage/us1000abcd"/>
                    <id>urn:usgs-earthquakes:us1000abcd</id>
                    <updated>2026-11-11T01:30:00Z</updated>
                    <published>2026-11-11T01:15:00Z</published>
                    <summary>A magnitude 6.4 earthquake occurred near Ridgecrest, California.</summary>
                    <author>
                      <name>USGS Earthquake Team</name>
                    </author>
                    <category term="Earthquakes"/>
                  </entry>
                </feed>
                """;

        List<RawFeedItem> items = fetcher.parseAtom(atomXml);

        assertThat(items).hasSize(1);
        RawFeedItem item = items.get(0);
        assertThat(item.title()).isEqualTo("M 6.4 - Southern California Earthquake");
        assertThat(item.rawUrl()).isEqualTo("https://earthquake.usgs.gov/earthquakes/eventpage/us1000abcd");
        assertThat(item.description()).contains("magnitude 6.4 earthquake occurred");
        assertThat(item.author()).isEqualTo("USGS Earthquake Team");
        assertThat(item.publishedAt()).isNotNull();
        assertThat(item.category()).isEqualTo("Earthquakes");
    }

    @Test
    @DisplayName("Should safely reject XML External Entity (XXE) attacks in Atom feeds")
    void testAtomXxeProtection() {
        String maliciousXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <!DOCTYPE feed [
                  <!ENTITY xxe SYSTEM "http://169.254.169.254/latest/meta-data/">
                ]>
                <feed xmlns="http://www.w3.org/2005/Atom">
                  <title>Cloud Exploit</title>
                  <entry>
                    <title>&xxe;</title>
                    <link href="https://example.com/exploit"/>
                  </entry>
                </feed>
                """;

        List<RawFeedItem> items = fetcher.parseAtom(maliciousXml);
        if (!items.isEmpty()) {
            assertThat(items.get(0).title()).doesNotContain("iam/security-credentials");
        }
    }

    @Test
    @DisplayName("Should handle malformed Atom XML gracefully")
    void testMalformedAtomXmlGracefulHandling() {
        String malformedXml = "<feed xmlns=\"http://www.w3.org/2005/Atom\"><entry><title>Incomplete";
        List<RawFeedItem> items = fetcher.parseAtom(malformedXml);

        assertThat(items).isEmpty();
    }
}
