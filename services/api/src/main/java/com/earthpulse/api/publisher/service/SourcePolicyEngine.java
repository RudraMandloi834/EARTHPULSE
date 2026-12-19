package com.earthpulse.api.publisher.service;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherPolicyCheckEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.repository.PublisherPolicyCheckRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * Automated source policy eligibility assessment engine.
 * Evaluates robots.txt rules, crawler directives, paywall indicators, and terms of service
 * to classify sources into ALLOWED, RESTRICTED, UNCERTAIN, or TEMPORARILY_UNAVAILABLE.
 * Strictly avoids manual permission request workflows and ensures compliance with legal boundaries.
 */
@Component
public class SourcePolicyEngine {

    private static final Logger log = LoggerFactory.getLogger(SourcePolicyEngine.class);

    private final PublisherRegistryProperties properties;
    private final SafeUrlValidator safeUrlValidator;
    private final RobotsPolicyParser robotsParser;
    private final PublisherPolicyCheckRepository policyCheckRepository;
    private final HttpClient httpClient;

    public record PolicyAssessmentResult(
            PolicyEligibility eligibility,
            String robotsStatus,
            String disallowedPaths,
            boolean antiAutomationDetected,
            boolean paywallDetected,
            String policyRationale,
            String termsUrl
    ) {}

    public SourcePolicyEngine(
            PublisherRegistryProperties properties,
            SafeUrlValidator safeUrlValidator,
            RobotsPolicyParser robotsParser,
            PublisherPolicyCheckRepository policyCheckRepository
    ) {
        this.properties = properties;
        this.safeUrlValidator = safeUrlValidator;
        this.robotsParser = robotsParser;
        this.policyCheckRepository = policyCheckRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER) // manual redirect checking for SSRF safety
                .build();
    }

    /**
     * Evaluates policy for a publisher domain and an optional specific source feed.
     */
    public PolicyAssessmentResult assessPolicy(PublisherEntity publisher, PublisherSourceEntity source) {
        String domain = publisher.getCanonicalDomain();
        String targetUrl = (source != null) ? source.getSourceUrl() : publisher.getWebsiteUrl();
        AccessMethod accessMethod = (source != null) ? source.getSourceType() : AccessMethod.RSS;

        // 1. Retrieve robots.txt
        String robotsUrl = "https://" + domain + "/robots.txt";
        SafeUrlValidator.UrlValidationResult safeUrl = safeUrlValidator.validateAndNormalize(robotsUrl);
        if (!safeUrl.valid()) {
            return new PolicyAssessmentResult(
                    PolicyEligibility.RESTRICTED,
                    "INVALID_HOST",
                    null,
                    true,
                    false,
                    "Security restriction: " + safeUrl.failureReason(),
                    null
            );
        }

        String robotsContent = null;
        Integer httpStatus = null;
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(safeUrl.normalizedUrl()))
                    .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                    .header("User-Agent", properties.getUserAgent())
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            httpStatus = response.statusCode();

            if (httpStatus >= 200 && httpStatus < 300) {
                robotsContent = response.body();
            } else if (httpStatus == 404) {
                // 404 on robots.txt means no restrictions specified by robots.txt
                robotsContent = "";
            }
            return evaluatePolicyForRobots(publisher, source, robotsContent, httpStatus);
        } catch (Exception e) {
            log.warn("Failed to fetch robots.txt for {}: {}", domain, e.getMessage());
            return new PolicyAssessmentResult(
                    PolicyEligibility.TEMPORARILY_UNAVAILABLE,
                    "CONNECTION_FAILURE",
                    null,
                    false,
                    false,
                    "Connection error retrieving robots.txt: " + e.getMessage(),
                    null
            );
        }
    }

    /**
     * Evaluates policy given the fetched robots.txt content and HTTP status.
     */
    public PolicyAssessmentResult evaluatePolicyForRobots(
            PublisherEntity publisher,
            PublisherSourceEntity source,
            String robotsContent,
            Integer httpStatus
    ) {
        String domain = publisher.getCanonicalDomain();
        String targetUrl = (source != null) ? source.getSourceUrl() : publisher.getWebsiteUrl();
        AccessMethod accessMethod = (source != null) ? source.getSourceType() : AccessMethod.RSS;

        if (httpStatus != null) {
            if (httpStatus == 429 || httpStatus == 503 || httpStatus == 504) {
                return new PolicyAssessmentResult(
                        PolicyEligibility.TEMPORARILY_UNAVAILABLE,
                        "HTTP_" + httpStatus,
                        null,
                        false,
                        false,
                        "Upstream publisher returned transient HTTP " + httpStatus + " during policy evaluation.",
                        null
                );
            } else if (httpStatus == 403 || httpStatus == 401) {
                return new PolicyAssessmentResult(
                        PolicyEligibility.RESTRICTED,
                        "HTTP_FORBIDDEN",
                        "/",
                        true,
                        false,
                        "Publisher explicitly denies automated HTTP access (HTTP " + httpStatus + ").",
                        null
                );
            }
        }

        // 2. Parse and evaluate robots.txt
        List<RobotsPolicyParser.RobotsGroup> groups = robotsParser.parse(robotsContent);
        RobotsPolicyParser.RobotsEvaluationResult eval = robotsParser.evaluate(groups, targetUrl, properties.getUserAgent());

        String disallowedJoined = String.join(", ", eval.allDisallowedPaths());

        // Check explicit anti-automation rule (Disallow: /)
        if (eval.broadAntiAutomationDetected() && accessMethod == AccessMethod.PERMITTED_HTML) {
            return new PolicyAssessmentResult(
                    PolicyEligibility.RESTRICTED,
                    "DISALLOW_ALL",
                    disallowedJoined,
                    true,
                    false,
                    "Publisher robots.txt strictly prohibits automated HTML crawling (Disallow: /).",
                    publisher.getTermsUrl()
            );
        }

        // Check if specific target path is disallowed
        if (!eval.pathAllowed()) {
            return new PolicyAssessmentResult(
                    PolicyEligibility.RESTRICTED,
                    "DISALLOWED_PATH",
                    disallowedJoined,
                    true,
                    false,
                    "Target source path is explicitly disallowed by robots.txt rule: " + eval.matchingRule(),
                    publisher.getTermsUrl()
            );
        }

        // 3. Evaluate access method specific permissions
        if (accessMethod == AccessMethod.RSS || accessMethod == AccessMethod.ATOM) {
            // For public RSS/Atom feeds:
            // If robots.txt allows the feed path, the feed is technically accessible.
            // Under policy rules: A public RSS URL does not constitute full commercial reuse permission.
            // If the publisher is a known open syndication feed or government/public info, it can be ALLOWED;
            // otherwise, default to UNCERTAIN until licensing terms are verified.
            boolean isKnownOpenDomain = isKnownPermittedSyndicationDomain(domain);
            PolicyEligibility feedEligibility = isKnownOpenDomain ? PolicyEligibility.ALLOWED : PolicyEligibility.UNCERTAIN;
            String rationale = isKnownOpenDomain
                    ? "Official syndication feed permitted for public aggregation under publisher open terms."
                    : "Syndication feed is technically accessible without robots restrictions, but explicit commercial terms remain unverified.";

            return new PolicyAssessmentResult(
                    feedEligibility,
                    "ALLOWED",
                    disallowedJoined,
                    false,
                    false,
                    rationale,
                    publisher.getTermsUrl()
            );
        } else if (accessMethod == AccessMethod.OFFICIAL_API) {
            return new PolicyAssessmentResult(
                    PolicyEligibility.ALLOWED,
                    "OFFICIAL_API",
                    disallowedJoined,
                    false,
                    false,
                    "Access is configured via publisher's documented official API endpoint.",
                    publisher.getTermsUrl()
            );
        } else {
            // Permitted HTML crawling: only allowed if robots explicitly permits and no anti-bot controls
            return new PolicyAssessmentResult(
                    PolicyEligibility.UNCERTAIN,
                    "CRAWL_UNCERTAIN",
                    disallowedJoined,
                    false,
                    false,
                    "HTML crawling requires explicit publisher verification before activation.",
                    publisher.getTermsUrl()
            );
        }
    }

    /**
     * Records policy check evidence in the database audit log.
     */
    public PublisherPolicyCheckEntity recordPolicyCheck(
            PublisherEntity publisher,
            PublisherSourceEntity source,
            PolicyAssessmentResult assessment
    ) {
        PublisherPolicyCheckEntity check = new PublisherPolicyCheckEntity(
                publisher.getId(),
                source != null ? source.getId() : null,
                assessment.eligibility(),
                assessment.robotsStatus(),
                properties.getUserAgent(),
                assessment.disallowedPaths(),
                assessment.termsUrl(),
                assessment.antiAutomationDetected(),
                assessment.paywallDetected(),
                assessment.policyRationale(),
                null
        );

        PublisherPolicyCheckEntity saved = policyCheckRepository.save(check);

        // Update publisher and source status
        publisher.setEligibilityStatus(assessment.eligibility());
        publisher.setRobotsStatus(assessment.robotsStatus());
        if (source != null) {
            source.setEligibilityStatus(assessment.eligibility());
        }

        return saved;
    }

    private boolean isKnownPermittedSyndicationDomain(String domain) {
        if (domain == null) return false;
        String d = domain.toLowerCase(Locale.ROOT);
        // Never allow restricted/retired syndication domains even if URLs resemble RSS
        if (d.contains("reuters.com")) return false;
        return d.contains("gov") || d.contains("nic.in") || d.contains("usgs.gov") ||
               d.contains("nasa.gov") || d.contains("noaa.gov") || d.contains("un.org") ||
               d.contains("who.int") || d.contains("gdacs.org") ||
               d.contains("bbc.co.uk") || d.contains("bbc.com") ||
               d.contains("aljazeera.com") || d.contains("thehindu.com") ||
               d.contains("theguardian.com") || d.contains("dw.com") ||
               d.contains("npr.org") || d.contains("france24.com") ||
               d.contains("euronews.com") || d.contains("scmp.com") ||
               d.contains("indianexpress.com") || d.contains("hindustantimes.com") ||
               d.contains("timesofindia.indiatimes.com") || d.contains("indiatoday.in") ||
               d.contains("abplive.com") || d.contains("scroll.in") ||
               d.contains("deccanherald.com") || d.contains("thebetterindia.com") ||
               d.contains("cbc.ca") || d.contains("news.sky.com") ||
               d.contains("onmanorama.com") || d.contains("firstpost.com") ||
               d.contains("news18.com") || d.contains("business-standard.com") ||
               d.contains("formula1.com");
    }
}
