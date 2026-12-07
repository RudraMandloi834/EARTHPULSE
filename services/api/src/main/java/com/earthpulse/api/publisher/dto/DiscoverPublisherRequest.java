package com.earthpulse.api.publisher.dto;

import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.UUID;

public record DiscoverPublisherRequest(
        @NotBlank(message = "Domain or URL is required for publisher discovery")
        String domainOrUrl,
        String name,
        String country,
        String countryCode,
        String region,
        PublisherType publisherType,
        CoverageScope coverageScope,
        String topicCategories,
        boolean autoRegister
) {
    public record DiscoveredSourceItem(
            String sourceName,
            AccessMethod sourceType,
            String sourceUrl,
            String category,
            PolicyEligibility eligibility,
            String eligibilityRationale
    ) {}

    public record DiscoveryResult(
            UUID publisherId,
            String canonicalDomain,
            String websiteUrl,
            String publisherName,
            PolicyEligibility overallEligibility,
            String policyRationale,
            List<DiscoveredSourceItem> discoveredSources,
            boolean isRegistered
    ) {}
}
