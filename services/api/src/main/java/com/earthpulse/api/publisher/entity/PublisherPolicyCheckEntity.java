package com.earthpulse.api.publisher.entity;

import com.earthpulse.api.publisher.model.PolicyEligibility;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "publisher_policy_checks")
public class PublisherPolicyCheckEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "publisher_id", nullable = false)
    private UUID publisherId;

    @Column(name = "source_id")
    private UUID sourceId;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt = Instant.now();

    @Enumerated(EnumType.STRING)
    @Column(name = "eligibility_status", nullable = false, length = 32)
    private PolicyEligibility eligibilityStatus;

    @Column(name = "robots_status", length = 32)
    private String robotsStatus;

    @Column(name = "crawler_user_agent", length = 64)
    private String crawlerUserAgent;

    @Column(name = "disallowed_paths", columnDefinition = "text")
    private String disallowedPaths;

    @Column(name = "terms_reference_url", length = 1024)
    private String termsReferenceUrl;

    @Column(name = "anti_automation_detected", nullable = false)
    private boolean antiAutomationDetected = false;

    @Column(name = "paywall_detected", nullable = false)
    private boolean paywallDetected = false;

    @Column(name = "policy_rationale", nullable = false, columnDefinition = "text")
    private String policyRationale;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_evidence", columnDefinition = "jsonb")
    private String rawEvidence;

    public PublisherPolicyCheckEntity() {
    }

    public PublisherPolicyCheckEntity(
            UUID publisherId,
            UUID sourceId,
            PolicyEligibility eligibilityStatus,
            String robotsStatus,
            String crawlerUserAgent,
            String disallowedPaths,
            String termsReferenceUrl,
            boolean antiAutomationDetected,
            boolean paywallDetected,
            String policyRationale,
            String rawEvidence
    ) {
        this.publisherId = publisherId;
        this.sourceId = sourceId;
        this.checkedAt = Instant.now();
        this.eligibilityStatus = eligibilityStatus;
        this.robotsStatus = robotsStatus;
        this.crawlerUserAgent = crawlerUserAgent;
        this.disallowedPaths = disallowedPaths;
        this.termsReferenceUrl = termsReferenceUrl;
        this.antiAutomationDetected = antiAutomationDetected;
        this.paywallDetected = paywallDetected;
        this.policyRationale = policyRationale;
        this.rawEvidence = rawEvidence;
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getPublisherId() {
        return publisherId;
    }

    public void setPublisherId(UUID publisherId) {
        this.publisherId = publisherId;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }

    public void setCheckedAt(Instant checkedAt) {
        this.checkedAt = checkedAt;
    }

    public PolicyEligibility getEligibilityStatus() {
        return eligibilityStatus;
    }

    public void setEligibilityStatus(PolicyEligibility eligibilityStatus) {
        this.eligibilityStatus = eligibilityStatus;
    }

    public String getRobotsStatus() {
        return robotsStatus;
    }

    public void setRobotsStatus(String robotsStatus) {
        this.robotsStatus = robotsStatus;
    }

    public String getCrawlerUserAgent() {
        return crawlerUserAgent;
    }

    public void setCrawlerUserAgent(String crawlerUserAgent) {
        this.crawlerUserAgent = crawlerUserAgent;
    }

    public String getDisallowedPaths() {
        return disallowedPaths;
    }

    public void setDisallowedPaths(String disallowedPaths) {
        this.disallowedPaths = disallowedPaths;
    }

    public String getTermsReferenceUrl() {
        return termsReferenceUrl;
    }

    public void setTermsReferenceUrl(String termsReferenceUrl) {
        this.termsReferenceUrl = termsReferenceUrl;
    }

    public boolean isAntiAutomationDetected() {
        return antiAutomationDetected;
    }

    public void setAntiAutomationDetected(boolean antiAutomationDetected) {
        this.antiAutomationDetected = antiAutomationDetected;
    }

    public boolean isPaywallDetected() {
        return paywallDetected;
    }

    public void setPaywallDetected(boolean paywallDetected) {
        this.paywallDetected = paywallDetected;
    }

    public String getPolicyRationale() {
        return policyRationale;
    }

    public void setPolicyRationale(String policyRationale) {
        this.policyRationale = policyRationale;
    }

    public String getRawEvidence() {
        return rawEvidence;
    }

    public void setRawEvidence(String rawEvidence) {
        this.rawEvidence = rawEvidence;
    }
}
