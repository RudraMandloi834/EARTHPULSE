package com.earthpulse.api.ingestion;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class IngestionFeedClientTest {

    @Test
    @DisplayName("Retries once on transient 503 response and succeeds with telemetry")
    void retriesTransientServerErrorOnce() {
        IngestionProperties props = new IngestionProperties();
        props.setMaxRetries(1);
        props.setRetryBackoffMs(50L);

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(once(), requestTo("https://feeds.example.org/events.json"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(once(), requestTo("https://feeds.example.org/events.json"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"features\":[]}", MediaType.APPLICATION_JSON));

        IngestionFeedClient.FetchResponse res = IngestionFeedClient.fetchWithRetry(
                "mock-feed",
                "https://feeds.example.org/events.json",
                builder.build(),
                props
        );

        assertThat(res.body()).isEqualTo("{\"features\":[]}");
        assertThat(res.retryCount()).isEqualTo(1);
        assertThat(res.timeoutCount()).isEqualTo(0);
        server.verify();
    }

    @Test
    @DisplayName("Retries transient socket timeout and records timeout count on exhaustion")
    void retriesTimeoutAndTracksCount() {
        IngestionProperties props = new IngestionProperties();
        props.setMaxRetries(1);
        props.setRetryBackoffMs(50L);

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(times(2), requestTo("https://feeds.example.org/slow.json"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> IngestionFeedClient.fetchWithRetry(
                "slow-feed",
                "https://feeds.example.org/slow.json",
                builder.build(),
                props
        ))
                .isInstanceOf(IngestionException.class)
                .satisfies(ex -> {
                    IngestionException ie = (IngestionException) ex;
                    assertThat(ie.getRetryCount()).isEqualTo(1);
                    assertThat(ie.getTimeoutCount()).isEqualTo(2);
                });

        server.verify();
    }

    @Test
    @DisplayName("Does not retry permanent 404 client error")
    void doesNotRetryPermanent404() {
        IngestionProperties props = new IngestionProperties();
        props.setMaxRetries(2);
        props.setRetryBackoffMs(50L);

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(once(), requestTo("https://feeds.example.org/missing.json"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> IngestionFeedClient.fetchWithRetry(
                "missing-feed",
                "https://feeds.example.org/missing.json",
                builder.build(),
                props
        ))
                .isInstanceOf(IngestionException.class)
                .satisfies(ex -> assertThat(((IngestionException) ex).getRetryCount()).isZero());

        server.verify();
    }
}
