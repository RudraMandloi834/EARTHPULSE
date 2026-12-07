package com.earthpulse.api.discovery.service;

import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class FirstPartyFeedIntegrationTest {

    @Autowired
    private FirstPartyFeedService firstPartyFeedService;

    @Test
    @DisplayName("Specification pushdown filters PostgreSQL articles cleanly by country, category, timeRange, and search query")
    void shouldFilterPostgreSqlFeedAcrossDimensionsWithoutSqlTypeErrors() {
        FirstPartyFeedResponse gbPolitics = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "GB", null, null, "POLITICS_GOVERNMENT", null, "30d", null, null, null,
                "ranked", "topics", false, true, null, null, 0, 20
        ));
        assertThat(gbPolitics.status()).isEqualTo("OK");
        assertThat(gbPolitics.items()).isNotEmpty();
        assertThat(gbPolitics.items()).allSatisfy(item -> {
            assertThat(item.countryCode()).isEqualTo("GB");
            assertThat(item.primaryCategory()).isEqualTo("POLITICS_GOVERNMENT");
        });

        FirstPartyFeedResponse techFeed = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                null, null, null, "TECHNOLOGY_AI", null, "30d", null, null, null,
                "ranked", "topics", false, true, null, null, 0, 20
        ));
        assertThat(techFeed.status()).isEqualTo("OK");
        assertThat(techFeed.items()).isNotEmpty();
        assertThat(techFeed.items())
                .extracting(PersonalizedArticleDto::primaryCategory)
                .containsOnly("TECHNOLOGY_AI");

        FirstPartyFeedResponse searchFeed = firstPartyFeedService.getFeed(new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                "IN", null, null, null, "cabinet", "30d", null, null, null,
                "latest", "latest", false, true, null, null, 0, 20
        ));
        assertThat(searchFeed.status()).isIn("OK", "NO_MATCHES");
        if ("OK".equals(searchFeed.status())) {
            assertThat(searchFeed.items()).allSatisfy(item -> assertThat(item.countryCode()).isEqualTo("IN"));
        }
    }
}
