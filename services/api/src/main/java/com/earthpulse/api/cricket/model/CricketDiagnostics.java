package com.earthpulse.api.cricket.model;

import java.time.Instant;
import java.util.List;

/**
 * Safe operational diagnostics for cricket ingestion, provider health, quota,
 * and active-status verification. Never exposes API keys or raw provider
 * response payloads.
 */
public record CricketDiagnostics(
        Instant generatedAt,
        Instant lastBigBallsDiscoveryAt,
        Instant lastBigBallsStateUpdateAt,
        Instant lastHighlightlyUpdateAt,
        Instant lastIngestionAt,
        Instant lastProviderObservationAt,
        Instant lastLiveStateRecordedAt,
        List<ProviderDiagnostic> providers,
        LiveVerificationSummary liveVerification
) {

    public record ProviderDiagnostic(
            String provider,
            boolean configured,
            String healthStatus,
            Instant lastSuccessAt,
            Instant lastFailureAt,
            int consecutiveFailures,
            String lastError,
            QuotaState quota
    ) {
    }

    public record QuotaState(
            String utcDay,
            int requestCount,
            int dailyLimit,
            int normalLimit,
            int remaining,
            int successCount,
            int failureCount,
            int rateLimitedCount,
            int skippedCount
    ) {
    }

    public record LiveVerificationSummary(
            int rawLiveCandidates,
            int verifiedLiveMatches,
            int downgradedToStale,
            int downgradedToUnverified,
            List<DowngradeReasonCount> downgradeReasons
    ) {
    }

    public record DowngradeReasonCount(
            String category,
            String reason,
            int count
    ) {
    }
}
