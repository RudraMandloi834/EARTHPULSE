package com.earthpulse.api.publisher.service;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.model.AccessMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service for autodiscovering and verifying RSS 2.0 and Atom XML syndication feeds.
 * Implements strict XML parsing with XXE (XML External Entity) attack protection,
 * HTML link extraction, and feed metadata verification.
 */
@Component
public class FeedAutodiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(FeedAutodiscoveryService.class);

    private static final Pattern LINK_TAG_PATTERN = Pattern.compile(
            "<link\\s+[^>]*rel=[\"']alternate[\"'][^>]*>",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern HREF_PATTERN = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TYPE_PATTERN = Pattern.compile("type=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE_PATTERN = Pattern.compile("title=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private final PublisherRegistryProperties properties;
    private final SafeUrlValidator safeUrlValidator;
    private final HttpClient httpClient;

    public record DiscoveredFeedCandidate(
            String title,
            String url,
            AccessMethod method,
            String category
    ) {}

    public record FeedVerificationResult(
            boolean valid,
            AccessMethod method,
            String feedTitle,
            String feedDescription,
            int itemCount,
            Instant latestArticleTimestamp,
            String errorMessage
    ) {}

    public FeedAutodiscoveryService(
            PublisherRegistryProperties properties,
            SafeUrlValidator safeUrlValidator
    ) {
        this.properties = properties;
        this.safeUrlValidator = safeUrlValidator;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Autodiscovers candidate RSS/Atom feeds from publisher HTML homepage.
     */
    public List<DiscoveredFeedCandidate> discoverFeedsFromHtml(String websiteUrl) {
        SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(websiteUrl);
        if (!safeUrl.valid()) {
            return Collections.emptyList();
        }

        String htmlContent = fetchSafeContent(safeUrl.normalizedUrl());
        List<DiscoveredFeedCandidate> candidates = extractFeedsFromHtmlContent(safeUrl.normalizedUrl(), htmlContent);

        // Common fallback feed paths if no link tag found
        if (candidates.isEmpty()) {
            String baseUrl = safeUrl.normalizedUrl().replaceAll("/+$", "");
            List<String> commonPaths = List.of("/rss", "/feed", "/rss.xml", "/feeds/posts/default");
            for (String path : commonPaths) {
                String candidateUrl = baseUrl + path;
                FeedVerificationResult ver = verifyFeed(candidateUrl);
                if (ver.valid()) {
                    candidates.add(new DiscoveredFeedCandidate(
                            ver.feedTitle() != null ? ver.feedTitle() : "Syndication Feed",
                            candidateUrl,
                            ver.method(),
                            "General"
                    ));
                    break;
                }
            }
        }

        return candidates;
    }

    /**
     * Extracts feed candidate links from raw HTML content.
     */
    public List<DiscoveredFeedCandidate> extractFeedsFromHtmlContent(String baseUrl, String htmlContent) {
        if (htmlContent == null || htmlContent.isBlank()) {
            return Collections.emptyList();
        }

        List<DiscoveredFeedCandidate> candidates = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();

        Matcher linkMatcher = LINK_TAG_PATTERN.matcher(htmlContent);
        while (linkMatcher.find()) {
            String linkTag = linkMatcher.group();

            Matcher typeMatcher = TYPE_PATTERN.matcher(linkTag);
            String type = typeMatcher.find() ? typeMatcher.group(1).toLowerCase(Locale.ROOT) : "";

            AccessMethod method = null;
            if (type.contains("application/rss+xml")) {
                method = AccessMethod.RSS;
            } else if (type.contains("application/atom+xml")) {
                method = AccessMethod.ATOM;
            }

            if (method != null) {
                Matcher hrefMatcher = HREF_PATTERN.matcher(linkTag);
                if (hrefMatcher.find()) {
                    String rawHref = hrefMatcher.group(1);
                    String resolvedUrl = resolveRelativeUrl(baseUrl, rawHref);

                    if (resolvedUrl != null && !seenUrls.contains(resolvedUrl)) {
                        Matcher titleMatcher = TITLE_PATTERN.matcher(linkTag);
                        String feedTitle = titleMatcher.find() ? titleMatcher.group(1) : "Main Feed";

                        candidates.add(new DiscoveredFeedCandidate(feedTitle, resolvedUrl, method, "General"));
                        seenUrls.add(resolvedUrl);
                    }
                }
            }
        }
        return candidates;
    }

    /**
     * Verifies that a target URL serves a valid, well-formed RSS 2.0 or Atom XML feed.
     */
    public FeedVerificationResult verifyFeed(String feedUrl) {
        SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(feedUrl);
        if (!safeUrl.valid()) {
            return new FeedVerificationResult(false, null, null, null, 0, null, "URL security validation failed: " + safeUrl.failureReason());
        }

        String xmlContent = fetchSafeContent(safeUrl.normalizedUrl());
        return parseAndVerifyXml(xmlContent);
    }

    /**
     * Parses and verifies XML feed content with strict XXE protection.
     */
    public FeedVerificationResult parseAndVerifyXml(String xmlContent) {
        if (xmlContent == null || xmlContent.isBlank()) {
            return new FeedVerificationResult(false, null, null, null, 0, null, "Empty or unreachable feed response");
        }

        try {
            // XXE Protection configured builder
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);

            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(new ByteArrayInputStream(xmlContent.getBytes(StandardCharsets.UTF_8)));
            Element root = doc.getDocumentElement();

            if (root == null) {
                return new FeedVerificationResult(false, null, null, null, 0, null, "XML document missing root element");
            }

            String rootTag = root.getTagName().toLowerCase(Locale.ROOT);

            if ("rss".equals(rootTag) || "rdf:rdf".equals(rootTag)) {
                // RSS 2.0 / RDF Feed
                NodeList items = doc.getElementsByTagName("item");
                String title = extractChildText(doc, "title");
                String desc = extractChildText(doc, "description");
                Instant latestDate = extractLatestRssDate(doc);

                return new FeedVerificationResult(true, AccessMethod.RSS, title, desc, items.getLength(), latestDate, null);
            } else if ("feed".equals(rootTag)) {
                // Atom 1.0 Feed
                NodeList entries = doc.getElementsByTagName("entry");
                String title = extractChildText(doc, "title");
                String desc = extractChildText(doc, "subtitle");
                Instant latestDate = extractLatestAtomDate(doc);

                return new FeedVerificationResult(true, AccessMethod.ATOM, title, desc, entries.getLength(), latestDate, null);
            } else {
                return new FeedVerificationResult(false, null, null, null, 0, null, "Unrecognized XML root element: " + rootTag);
            }
        } catch (Exception e) {
            return new FeedVerificationResult(false, null, null, null, 0, null, "XML parsing failed: " + e.getMessage());
        }
    }

    private String fetchSafeContent(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                    .header("User-Agent", properties.getUserAgent())
                    .header("Accept", "application/rss+xml, application/atom+xml, text/xml, text/html, */*")
                    .GET()
                    .build();

            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                byte[] body = response.body();
                if (body != null && body.length <= properties.getMaxResponseSizeBytes()) {
                    return new String(body, StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            log.debug("HTTP fetch error for {}: {}", url, e.getMessage());
        }
        return null;
    }

    private String resolveRelativeUrl(String baseUrl, String relativeOrAbsolute) {
        if (relativeOrAbsolute == null || relativeOrAbsolute.isBlank()) return null;
        try {
            URI base = URI.create(baseUrl);
            URI resolved = base.resolve(relativeOrAbsolute.trim());
            return resolved.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String extractChildText(Document doc, String tagName) {
        NodeList list = doc.getElementsByTagName(tagName);
        if (list.getLength() > 0 && list.item(0).getTextContent() != null) {
            return list.item(0).getTextContent().trim();
        }
        return null;
    }

    private Instant extractLatestRssDate(Document doc) {
        NodeList dates = doc.getElementsByTagName("pubDate");
        if (dates.getLength() == 0) {
            dates = doc.getElementsByTagName("dc:date");
        }
        for (int i = 0; i < dates.getLength(); i++) {
            String raw = dates.item(i).getTextContent();
            if (raw != null && !raw.isBlank()) {
                Instant parsed = parseDateLenient(raw.trim());
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return null;
    }

    private Instant parseDateLenient(String raw) {
        try {
            return DateTimeFormatter.RFC_1123_DATE_TIME.parse(raw, Instant::from);
        } catch (Exception ignored) {}
        try {
            return Instant.parse(raw);
        } catch (Exception ignored) {}
        try {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(raw, Instant::from);
        } catch (Exception ignored) {}
        return null;
    }

    private Instant extractLatestAtomDate(Document doc) {
        NodeList dates = doc.getElementsByTagName("updated");
        for (int i = 0; i < dates.getLength(); i++) {
            String raw = dates.item(i).getTextContent();
            if (raw != null && !raw.isBlank()) {
                try {
                    return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(raw.trim(), Instant::from);
                } catch (Exception ignored) {}
            }
        }
        return null;
    }
}
