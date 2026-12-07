package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.service.CollectionCheckpointService;
import com.earthpulse.api.collection.service.PublisherSourceFetcher;
import com.earthpulse.api.collection.service.fetcher.AtomFetcher;
import com.earthpulse.api.collection.service.fetcher.AuthorizedHtmlFetcher;
import com.earthpulse.api.collection.service.fetcher.FeedFetcher;
import com.earthpulse.api.collection.service.fetcher.OfficialApiFetcher;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.service.SafeUrlValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublisherSourceFetcherTest {

    private PublisherSourceFetcher fetcher;
    private CollectionProperties properties;
    private SafeUrlValidator safeUrlValidator;
    private CollectionCheckpointService checkpointService;
    private FeedFetcher feedFetcher;
    private AtomFetcher atomFetcher;
    private OfficialApiFetcher officialApiFetcher;
    private AuthorizedHtmlFetcher authorizedHtmlFetcher;

    @BeforeEach
    void setUp() {
        properties = new CollectionProperties();
        safeUrlValidator = new SafeUrlValidator();
        checkpointService = new CollectionCheckpointService();
        feedFetcher = new FeedFetcher();
        atomFetcher = new AtomFetcher();
        officialApiFetcher = new OfficialApiFetcher(new ObjectMapper());
        authorizedHtmlFetcher = new AuthorizedHtmlFetcher();

        fetcher = new PublisherSourceFetcher(
                properties,
                safeUrlValidator,
                checkpointService,
                feedFetcher,
                atomFetcher,
                officialApiFetcher,
                authorizedHtmlFetcher
        );
    }

    @Test
    @DisplayName("Should immediately reject SSRF attempts targeting localhost or private IPs without making HTTP calls")
    void testSsrfTargetRejection() {
        PublisherSourceEntity localSource = new PublisherSourceEntity(
                UUID.randomUUID(),
                "http://127.0.0.1:8080/admin/secrets",
                AccessMethod.RSS
        );

        FetchResult result = fetcher.fetchSource(localSource);

        assertThat(result.status()).isEqualTo(FetchResult.FetchStatus.POLICY_RESTRICTED);
        assertThat(result.httpStatus()).isEqualTo(400);
        assertThat(result.errorMessage()).contains("SSRF Security rejection");
    }

    @Test
    @DisplayName("Should immediately reject SSRF attempts targeting AWS/GCP cloud metadata IP")
    void testSsrfMetadataRejection() {
        PublisherSourceEntity metadataSource = new PublisherSourceEntity(
                UUID.randomUUID(),
                "http://169.254.169.254/computeMetadata/v1/",
                AccessMethod.RSS
        );

        FetchResult result = fetcher.fetchSource(metadataSource);

        assertThat(result.status()).isEqualTo(FetchResult.FetchStatus.POLICY_RESTRICTED);
        assertThat(result.httpStatus()).isEqualTo(400);
        assertThat(result.errorMessage()).contains("SSRF Security rejection");
    }

    @Test
    @DisplayName("Should immediately reject non-HTTP schemes like file:// or gopher://")
    void testNonHttpSchemeRejection() {
        PublisherSourceEntity fileSource = new PublisherSourceEntity(
                UUID.randomUUID(),
                "file:///etc/passwd",
                AccessMethod.RSS
        );

        FetchResult result = fetcher.fetchSource(fileSource);

        assertThat(result.status()).isEqualTo(FetchResult.FetchStatus.POLICY_RESTRICTED);
    }

    @Test
    @DisplayName("Should classify unresolvable DNS hostnames as transient NETWORK_ERROR instead of permanent POLICY_RESTRICTED")
    void testUnresolvableHostMapsToNetworkError() {
        PublisherSourceEntity dnsSource = new PublisherSourceEntity(
                UUID.randomUUID(),
                "https://nonexistent.invalid/rss.xml",
                AccessMethod.RSS
        );

        FetchResult result = fetcher.fetchSource(dnsSource);

        assertThat(result.status()).isEqualTo(FetchResult.FetchStatus.NETWORK_ERROR);
        assertThat(result.errorMessage()).contains("Transient DNS resolution error");
    }
}
