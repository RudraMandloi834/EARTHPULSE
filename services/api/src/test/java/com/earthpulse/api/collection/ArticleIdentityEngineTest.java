package com.earthpulse.api.collection;

import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleIdentityEngineTest {

    private ArticleIdentityEngine engine;

    @BeforeEach
    void setUp() {
        engine = new ArticleIdentityEngine();
    }

    @Test
    @DisplayName("Should strip UTM and marketing parameters and normalize canonical URL")
    void testNormalizeUrlStripsMarketingParams() {
        String input = "https://WWW.TheHindu.com/news/national/article123.ece?utm_source=twitter&utm_medium=social&utm_campaign=breaking#comments";
        String normalized = engine.normalizeUrl(input);

        assertThat(normalized).isEqualTo("https://thehindu.com/news/national/article123.ece");
    }

    @Test
    @DisplayName("Should sort query parameters alphabetically and remove fragment")
    void testNormalizeUrlSortsParamsAndRemovesFragment() {
        String input = "https://example.com/item?z=last&a=first&fbclid=12345&b=middle#section1";
        String normalized = engine.normalizeUrl(input);

        assertThat(normalized).isEqualTo("https://example.com/item?a=first&b=middle&z=last");
    }

    @Test
    @DisplayName("Should compute 64-character SHA-256 hash deterministically")
    void testComputeIdentityGeneratesConsistentSha256() {
        String url1 = "https://thehindu.com/news/national/article123.ece?utm_source=rss";
        String url2 = "https://THEHINDU.COM/news/national/article123.ece?utm_medium=feed";

        ArticleIdentityEngine.ArticleIdentity id1 = engine.computeIdentity(url1, "Cyclone Alert Issued for Coastal Areas", "thehindu.com");
        ArticleIdentityEngine.ArticleIdentity id2 = engine.computeIdentity(url2, "Cyclone Alert Issued for Coastal Areas", "thehindu.com");

        assertThat(id1.normalizedUrlHash()).hasSize(64);
        assertThat(id1.normalizedUrlHash()).isEqualTo(id2.normalizedUrlHash());
        assertThat(id1.canonicalUrl()).isEqualTo(id2.canonicalUrl());
        assertThat(id1.contentFingerprint()).isEqualTo(id2.contentFingerprint());
    }

    @Test
    @DisplayName("Should generate consistent content fingerprint normalizing casing and whitespace")
    void testComputeContentFingerprint() {
        String fp1 = engine.computeContentFingerprint("Cyclone Alert Issued for Coastal Areas", "thehindu.com");
        String fp2 = engine.computeContentFingerprint("   CYCLONE   ALERT ISSUED   FOR COASTAL AREAS   ", "THEHINDU.COM");

        assertThat(fp1).isNotNull();
        assertThat(fp1).isEqualTo(fp2);
    }
}
