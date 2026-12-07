package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.CollectionProperties;
import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.dto.RawFeedItem;
import com.earthpulse.api.collection.service.fetcher.AtomFetcher;
import com.earthpulse.api.collection.service.fetcher.AuthorizedHtmlFetcher;
import com.earthpulse.api.collection.service.fetcher.FeedFetcher;
import com.earthpulse.api.collection.service.fetcher.OfficialApiFetcher;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.service.SafeUrlValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;

/**
 * Executes defensive, SSRF-validated, bounded HTTP retrieval for publisher sources.
 * Validates all redirect targets, applies conditional caching headers, and routes
 * responses to specialized format fetchers.
 */
@Service
public class PublisherSourceFetcher {

    private static final Logger log = LoggerFactory.getLogger(PublisherSourceFetcher.class);

    private final CollectionProperties properties;
    private final SafeUrlValidator safeUrlValidator;
    private final CollectionCheckpointService checkpointService;
    private final FeedFetcher feedFetcher;
    private final AtomFetcher atomFetcher;
    private final OfficialApiFetcher officialApiFetcher;
    private final AuthorizedHtmlFetcher authorizedHtmlFetcher;
    private final HttpClient httpClient;

    public PublisherSourceFetcher(
            CollectionProperties properties,
            SafeUrlValidator safeUrlValidator,
            CollectionCheckpointService checkpointService,
            FeedFetcher feedFetcher,
            AtomFetcher atomFetcher,
            OfficialApiFetcher officialApiFetcher,
            AuthorizedHtmlFetcher authorizedHtmlFetcher
    ) {
        this.properties = properties;
        this.safeUrlValidator = safeUrlValidator;
        this.checkpointService = checkpointService;
        this.feedFetcher = feedFetcher;
        this.atomFetcher = atomFetcher;
        this.officialApiFetcher = officialApiFetcher;
        this.authorizedHtmlFetcher = authorizedHtmlFetcher;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER) // Manual redirect validation for SSRF safety
                .build();
    }

    /**
     * Fetches and parses content for a single publisher source with full security guardrails.
     */
    public FetchResult fetchSource(PublisherSourceEntity source) {
        String currentUrl = source.getSourceUrl();
        long startTime = System.currentTimeMillis();

        int redirectsFollowed = 0;
        int maxRedirects = properties.getMaxRedirects();

        while (redirectsFollowed <= maxRedirects) {
            SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(currentUrl);
            if (!safeUrl.valid()) {
                long duration = System.currentTimeMillis() - startTime;
                if (safeUrl.transientDnsFailure()) {
                    log.warn("Transient DNS failure resolving [{}]: {}", currentUrl, safeUrl.failureReason());
                    return FetchResult.failure(
                            FetchResult.FetchStatus.NETWORK_ERROR,
                            null,
                            duration,
                            "Transient DNS resolution error: " + safeUrl.failureReason()
                    );
                }
                log.warn("Blocked fetch targeting invalid/unsafe URL [{}]: {}", currentUrl, safeUrl.failureReason());
                return FetchResult.failure(FetchResult.FetchStatus.POLICY_RESTRICTED, 400, duration, "SSRF Security rejection: " + safeUrl.failureReason());
            }

            try {
                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(safeUrl.normalizedUrl()))
                        .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                        .header("User-Agent", properties.getUserAgent())
                        .header("Accept", "application/rss+xml, application/atom+xml, text/xml, application/json, text/html, */*")
                        .GET();

                // Apply conditional headers only on initial request, not subsequent redirects
                if (redirectsFollowed == 0) {
                    checkpointService.applyConditionalHeaders(reqBuilder, source);
                }

                HttpResponse<InputStream> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
                int statusCode = response.statusCode();
                long duration = System.currentTimeMillis() - startTime;

                // 1. Handle HTTP 304 Not Modified
                if (statusCode == 304) {
                    closeQuietly(response.body());
                    String etag = response.headers().firstValue("ETag").orElse(source.getCurrentEtag());
                    String lastMod = response.headers().firstValue("Last-Modified").orElse(source.getCurrentLastModified());
                    return FetchResult.notModified(etag, lastMod, duration);
                }

                // 2. Handle HTTP 3xx Redirects
                if (statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308) {
                    closeQuietly(response.body());
                    String location = response.headers().firstValue("Location").orElse(null);
                    if (location == null || location.isBlank()) {
                        return FetchResult.failure(FetchResult.FetchStatus.NETWORK_ERROR, statusCode, duration, "Redirect returned empty Location header");
                    }

                    URI baseUri = URI.create(safeUrl.normalizedUrl());
                    URI resolvedUri = baseUri.resolve(location.trim());
                    currentUrl = resolvedUri.toString();
                    redirectsFollowed++;
                    continue;
                }

                // 3. Handle HTTP 429 Rate Limited (supports integer seconds and RFC 1123 dates)
                if (statusCode == 429) {
                    closeQuietly(response.body());
                    Long retryAfter = response.headers().firstValue("Retry-After")
                            .map(CollectionRetryPolicy::parseRetryAfterStatic)
                            .orElse(null);
                    return FetchResult.rateLimited(statusCode, retryAfter, duration, "Upstream publisher returned HTTP 429");
                }

                // 4. Handle HTTP 401/403 Forbidden
                if (statusCode == 401 || statusCode == 403) {
                    closeQuietly(response.body());
                    return FetchResult.failure(FetchResult.FetchStatus.FORBIDDEN, statusCode, duration, "Publisher denied access with HTTP " + statusCode);
                }

                // 5. Handle HTTP 5xx Server Errors (preserve Retry-After if present, e.g. 503 Service Unavailable)
                if (statusCode >= 500 && statusCode < 600) {
                    closeQuietly(response.body());
                    Long retryAfter = response.headers().firstValue("Retry-After")
                            .map(CollectionRetryPolicy::parseRetryAfterStatic)
                            .orElse(null);
                    return new FetchResult(
                            FetchResult.FetchStatus.SERVER_ERROR,
                            statusCode,
                            null,
                            null,
                            Collections.emptyList(),
                            duration,
                            "Upstream server returned HTTP " + statusCode,
                            retryAfter
                    );
                }

                // 6. Handle HTTP 200 OK
                if (statusCode >= 200 && statusCode < 300) {
                    String body = readBoundedStream(response.body(), properties.getMaxResponseSizeBytes());
                    String etag = response.headers().firstValue("ETag").orElse(null);
                    String lastMod = response.headers().firstValue("Last-Modified").orElse(null);

                    List<RawFeedItem> items = parseBody(source.getSourceType(), body, safeUrl.normalizedUrl());
                    return FetchResult.success(statusCode, etag, lastMod, items, duration);
                }

                // Other status codes (e.g. 404, 410)
                closeQuietly(response.body());
                return FetchResult.failure(FetchResult.FetchStatus.NETWORK_ERROR, statusCode, duration, "Unexpected HTTP status: " + statusCode);

            } catch (Exception e) {
                long duration = System.currentTimeMillis() - startTime;
                log.warn("Network error fetching {}: {}", currentUrl, e.getMessage());
                return FetchResult.failure(FetchResult.FetchStatus.NETWORK_ERROR, null, duration, "Connection error: " + e.getMessage());
            }
        }

        long duration = System.currentTimeMillis() - startTime;
        return FetchResult.failure(FetchResult.FetchStatus.NETWORK_ERROR, 310, duration, "Exceeded maximum redirect limit of " + maxRedirects);
    }

    private List<RawFeedItem> parseBody(AccessMethod method, String body, String baseUrl) {
        if (body == null || body.isBlank()) return Collections.emptyList();
        if (method == AccessMethod.ATOM) {
            return atomFetcher.parseAtom(body);
        } else if (method == AccessMethod.OFFICIAL_API) {
            return officialApiFetcher.parseApiResponse(body);
        } else if (method == AccessMethod.PERMITTED_HTML) {
            return authorizedHtmlFetcher.parsePermittedHtml(body, baseUrl);
        } else {
            // Default to RSS 2.0
            List<RawFeedItem> rssItems = feedFetcher.parseRss(body);
            if (rssItems.isEmpty() && body.contains("<feed") && body.contains("xmlns=\"http://www.w3.org/2005/Atom\"")) {
                // Autodetect Atom delivered over generic RSS endpoint
                return atomFetcher.parseAtom(body);
            }
            return rssItems;
        }
    }

    private String readBoundedStream(InputStream in, int maxBytes) throws Exception {
        try (in) {
            byte[] buffer = new byte[8192];
            int totalRead = 0;
            StringBuilder sb = new StringBuilder();

            int read;
            while ((read = in.read(buffer)) != -1) {
                totalRead += read;
                if (totalRead > maxBytes) {
                    throw new IllegalArgumentException("Response exceeded maximum permissible size limit of " + maxBytes + " bytes");
                }
                sb.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
            }
            return sb.toString();
        }
    }

    private void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
                // ignore close errors on drained/aborted non-2xx streams
            }
        }
    }
}
