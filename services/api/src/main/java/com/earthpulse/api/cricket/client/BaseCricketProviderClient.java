package com.earthpulse.api.cricket.client;

import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Shared transport for cricket providers. Owns bounded timeouts (configured on
 * the RestClient), bounded outbound concurrency, provider error translation and
 * defensive JSON parsing. Auth headers are supplied per request and are never
 * logged or included in exception messages.
 */
public abstract class BaseCricketProviderClient {

    protected static final long CONCURRENCY_WAIT_SECONDS = 5L;

    protected final String providerName;
    protected final RestClient restClient;
    protected final ObjectMapper objectMapper;
    protected final String baseUrl;
    private final Semaphore concurrency;

    protected BaseCricketProviderClient(String providerName, RestClient restClient,
                                        ObjectMapper objectMapper, String baseUrl,
                                        int maxConcurrentRequests) {
        this.providerName = providerName;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.concurrency = new Semaphore(Math.max(1, maxConcurrentRequests), true);
    }

    protected JsonNode get(String path, Map<String, String> query, Map<String, String> headers) {
        String url = buildUrl(path, query);
        boolean acquired = false;
        try {
            acquired = concurrency.tryAcquire(CONCURRENCY_WAIT_SECONDS, TimeUnit.SECONDS);
            if (!acquired) {
                throw new CricketProviderException(
                        providerName + " outbound concurrency limit reached",
                        providerName, safeEndpoint(url), 503);
            }

            String body = restClient.get()
                    .uri(URI.create(url))
                    .headers(httpHeaders -> headers.forEach(httpHeaders::set))
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        byte[] bytes = response.getBody().readAllBytes();
                        String text = new String(bytes, StandardCharsets.UTF_8);
                        if (status < 200 || status >= 300) {
                            throw new CricketProviderException(
                                    providerName + " provider returned HTTP " + status,
                                    providerName, safeEndpoint(url), status);
                        }
                        return text;
                    });

            if (body == null || body.isBlank()) {
                throw new CricketProviderException(
                        providerName + " returned an empty response",
                        providerName, safeEndpoint(url), 502);
            }
            return objectMapper.readTree(body);
        } catch (CricketProviderException e) {
            throw e;
        } catch (JsonProcessingException e) {
            throw new CricketProviderException(
                    providerName + " returned a malformed JSON response",
                    providerName, safeEndpoint(url), 502, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CricketProviderException(
                    providerName + " request was interrupted",
                    providerName, safeEndpoint(url), 503, e);
        } catch (Exception e) {
            boolean timedOut = isTimeout(e);
            throw new CricketProviderException(
                    providerName + (timedOut ? " request failed (timeout)" : " request failed (" + e.getClass().getSimpleName() + ")"),
                    providerName, safeEndpoint(url), timedOut ? 504 : 502, e);
        } finally {
            if (acquired) {
                concurrency.release();
            }
        }
    }

    private static boolean isTimeout(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof java.net.http.HttpTimeoutException
                    || cursor instanceof java.net.SocketTimeoutException
                    || cursor instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    protected JsonNode unwrap(JsonNode root) {
        if (root != null && root.has("data") && !root.get("data").isNull()) {
            return root.get("data");
        }
        return root;
    }

    protected <T> T parse(JsonNode node, Class<T> type) {
        try {
            return objectMapper.treeToValue(node, type);
        } catch (JsonProcessingException e) {
            throw new CricketProviderException(
                    providerName + " returned a malformed provider payload", providerName, null, 502, e);
        }
    }

    protected <T> List<T> parseList(JsonNode array, Class<T> type) {
        if (array == null || array.isNull()) {
            return List.of();
        }
        if (!array.isArray()) {
            throw new CricketProviderException(
                    providerName + " returned an unexpected non-array payload", providerName, null, 502);
        }
        java.util.ArrayList<T> values = new java.util.ArrayList<>(array.size());
        for (JsonNode node : array) {
            values.add(parse(node, type));
        }
        return List.copyOf(values);
    }

    protected JsonNode firstArray(JsonNode data, String... keys) {
        if (data == null || data.isNull()) {
            return null;
        }
        if (data.isArray()) {
            return data;
        }
        for (String key : keys) {
            JsonNode candidate = data.get(key);
            if (candidate != null && candidate.isArray()) {
                return candidate;
            }
        }
        return null;
    }

    protected JsonNode firstObject(JsonNode data, String... keys) {
        if (data == null || data.isNull()) {
            return null;
        }
        if (data.isObject()) {
            for (String key : keys) {
                JsonNode candidate = data.get(key);
                if (candidate != null && candidate.isObject()) {
                    return candidate;
                }
            }
            return data;
        }
        return null;
    }

    protected String buildUrl(String path, Map<String, String> query) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl).path(path);
        if (query != null) {
            query.forEach(builder::queryParam);
        }
        return builder.build().encode().toUriString();
    }

    protected String safeEndpoint(String url) {
        try {
            return URI.create(url).getPath();
        } catch (Exception e) {
            return providerName + " endpoint";
        }
    }
}
