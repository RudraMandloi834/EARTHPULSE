package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketDiagnostics;
import com.earthpulse.api.cricket.model.CricketDiagnostics.DowngradeReasonCount;
import com.earthpulse.api.cricket.model.CricketDiagnostics.LiveVerificationSummary;
import com.earthpulse.api.cricket.model.CricketDiagnostics.ProviderDiagnostic;
import com.earthpulse.api.cricket.model.CricketDiagnostics.QuotaState;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.quota.CricketQuotaProperties;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Database-first operational diagnostics for cricket live discovery, provider
 * health, quota usage, and status verification downgrades.
 */
@Service
public class CricketDiagnosticsService {

    private static final List<String> ACTIVE_DB_STATUSES = List.of(
            CricketMatchStatus.LIVE.name(),
            CricketMatchStatus.INNINGS_BREAK.name(),
            CricketMatchStatus.DELAYED.name(),
            CricketMatchStatus.INTERRUPTED.name(),
            CricketMatchStatus.STUMPS.name());

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(bearer\\s+[a-z0-9._-]+|x-rapidapi-key\\s*[:=]\\s*\\S+|api[_-]?key\\s*[:=]\\s*\\S+)");

    private final CricketMatchRepository matchRepository;
    private final CricketProviderHealthService healthService;
    private final CricketDiscoveryCheckpointService checkpointService;
    private final CricketUsageRepository usageRepository;
    private final CricketQuotaProperties quotaProperties;
    private final CricketProviderRegistry providerRegistry;
    private final ObjectMapper objectMapper;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Autowired
    public CricketDiagnosticsService(CricketMatchRepository matchRepository,
                                     CricketProviderHealthService healthService,
                                     CricketDiscoveryCheckpointService checkpointService,
                                     CricketUsageRepository usageRepository,
                                     CricketQuotaProperties quotaProperties,
                                     CricketProviderRegistry providerRegistry,
                                     ObjectMapper objectMapper,
                                     @Autowired(required = false) NamedParameterJdbcTemplate jdbcTemplate) {
        this(matchRepository, healthService, checkpointService, usageRepository, quotaProperties,
                providerRegistry, objectMapper, jdbcTemplate, Clock.systemUTC());
    }

    public CricketDiagnosticsService(CricketMatchRepository matchRepository,
                                     CricketProviderHealthService healthService,
                                     CricketDiscoveryCheckpointService checkpointService,
                                     CricketUsageRepository usageRepository,
                                     CricketQuotaProperties quotaProperties,
                                     CricketProviderRegistry providerRegistry,
                                     ObjectMapper objectMapper,
                                     NamedParameterJdbcTemplate jdbcTemplate,
                                     Clock clock) {
        this.matchRepository = matchRepository;
        this.healthService = healthService;
        this.checkpointService = checkpointService;
        this.usageRepository = usageRepository;
        this.quotaProperties = quotaProperties;
        this.providerRegistry = providerRegistry;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public CricketDiagnostics getDiagnostics() {
        Instant now = clock.instant();
        LocalDate utcDay = LocalDate.now(clock);

        Instant lastBbLive = checkpointOkTime("sched:live");
        Instant lastBbUpcoming = checkpointOkTime("sched:upcoming");
        Instant lastBbCompleted = checkpointOkTime("sched:completed");
        Instant lastBbHealth = healthSuccessTime(CricketProvider.BIGBALLS);
        Instant lastBigBallsDiscoveryAt = maxInstant(lastBbLive, lastBbUpcoming, lastBbCompleted, lastBbHealth);

        Instant lastBbStateCheckpoint = checkpointOkTime("sched:live_state");
        Instant lastBbStateDb = queryMaxTimestamp(
                "SELECT MAX(fetched_at) FROM cricket_live_state WHERE provider = 'BIGBALLS'");
        Instant lastBigBallsStateUpdateAt = maxInstant(lastBbStateCheckpoint, lastBbStateDb);

        Instant lastHlCheckpoint = checkpointOkTime("sched:hl_discovery");
        Instant lastHlHealth = healthSuccessTime(CricketProvider.HIGHLIGHTLY);
        Instant lastHighlightlyUpdateAt = maxInstant(lastHlCheckpoint, lastHlHealth);

        Instant lastMatchUpdatedAt = queryMaxTimestamp("SELECT MAX(updated_at) FROM cricket_matches");
        Instant lastIngestionAt = maxInstant(lastMatchUpdatedAt, lastBigBallsDiscoveryAt, lastHighlightlyUpdateAt);
        Instant lastProviderObservationAt = queryMaxTimestamp(
                "SELECT MAX(status_observed_at) FROM cricket_matches");
        Instant lastLiveStateRecordedAt = queryMaxTimestamp(
                "SELECT MAX(provider_recorded_at) FROM cricket_live_state");

        List<ProviderDiagnostic> providers = buildProviderDiagnostics(utcDay);
        LiveVerificationSummary liveVerification = buildLiveVerificationSummary(now);

        return new CricketDiagnostics(
                now,
                lastBigBallsDiscoveryAt,
                lastBigBallsStateUpdateAt,
                lastHighlightlyUpdateAt,
                lastIngestionAt,
                lastProviderObservationAt,
                lastLiveStateRecordedAt,
                providers,
                liveVerification);
    }

    private List<ProviderDiagnostic> buildProviderDiagnostics(LocalDate utcDay) {
        Map<String, CricketUsageRepository.UsageRow> usageByProvider = new LinkedHashMap<>();
        if (usageRepository != null) {
            try {
                for (CricketUsageRepository.UsageRow row : usageRepository.findByDay(utcDay)) {
                    if (row != null && row.provider() != null) {
                        usageByProvider.put(row.provider().toUpperCase(Locale.ROOT), row);
                    }
                }
            } catch (DataAccessException ignored) {
                // Diagnostics must remain available even if usage table read fails.
            }
        }

        List<ProviderDiagnostic> diagnostics = new ArrayList<>();
        for (CricketProvider provider : List.of(CricketProvider.BIGBALLS, CricketProvider.HIGHLIGHTLY)) {
            boolean configured = providerRegistry != null && providerRegistry.isConfigured(provider);
            Optional<CricketProviderHealthEntity> healthOpt = healthService == null
                    ? Optional.empty()
                    : healthService.findHealth(provider);
            String healthStatus = healthOpt.map(CricketProviderHealthEntity::getStatus).orElse("UNKNOWN");
            Instant lastSuccessAt = healthOpt.map(CricketProviderHealthEntity::getLastSuccessAt).orElse(null);
            Instant lastFailureAt = healthOpt.map(CricketProviderHealthEntity::getLastFailureAt).orElse(null);
            int consecutiveFailures = healthOpt.map(CricketProviderHealthEntity::getConsecutiveFailures).orElse(0);
            String lastError = sanitizeError(healthOpt.map(CricketProviderHealthEntity::getLastError).orElse(null));

            CricketUsageRepository.UsageRow usage = usageByProvider.get(provider.name());
            int dailyLimit = quotaProperties == null ? 0 : quotaProperties.getDailyBudget(provider);
            int normalLimit = quotaProperties == null ? 0 : quotaProperties.getNormalLimit(provider);
            int requestCount = usage == null ? 0 : usage.requestCount();
            int remaining = Math.max(0, dailyLimit - requestCount);
            QuotaState quota = new QuotaState(
                    utcDay.toString(),
                    requestCount,
                    dailyLimit,
                    normalLimit,
                    remaining,
                    usage == null ? 0 : usage.successCount(),
                    usage == null ? 0 : usage.failureCount(),
                    usage == null ? 0 : usage.rateLimitedCount(),
                    usage == null ? 0 : usage.skippedCount());

            diagnostics.add(new ProviderDiagnostic(
                    provider.name(),
                    configured,
                    healthStatus,
                    lastSuccessAt,
                    lastFailureAt,
                    consecutiveFailures,
                    lastError,
                    quota));
        }
        return List.copyOf(diagnostics);
    }

    private LiveVerificationSummary buildLiveVerificationSummary(Instant now) {
        List<CricketMatchEntity> candidates = matchRepository == null
                ? List.of()
                : matchRepository.findByStatusInOrderByScheduledAtAsc(ACTIVE_DB_STATUSES);
        if (candidates == null) {
            candidates = List.of();
        }

        int rawCandidates = 0;
        int verifiedLive = 0;
        int downgradedStale = 0;
        int downgradedUnverified = 0;
        Map<String, Integer> reasonCounts = new LinkedHashMap<>();

        for (CricketMatchEntity entity : candidates) {
            if (entity == null || "COMPLETED".equalsIgnoreCase(entity.getMatchPhase())) {
                continue;
            }
            rawCandidates++;
            CricketMatch model = CricketModelMapper.toModel(entity, objectMapper);
            CricketMatch verified = CricketStatusAuthority.verify(model, now);
            if (verified.statusVerification() == CricketStatusVerification.CONFIRMED
                    && verified.status() != null && verified.status().isActivePlay()) {
                verifiedLive++;
            } else if (verified.statusVerification() == CricketStatusVerification.STALE) {
                downgradedStale++;
                reasonCounts.merge("STALE::Observation timestamp older than active freshness window", 1, Integer::sum);
            } else {
                downgradedUnverified++;
                String reason = classifyUnverifiedReason(model, now);
                reasonCounts.merge("UNVERIFIED::" + reason, 1, Integer::sum);
            }
        }

        List<DowngradeReasonCount> reasons = reasonCounts.entrySet().stream()
                .map(entry -> {
                    String[] parts = entry.getKey().split("::", 2);
                    return new DowngradeReasonCount(parts[0], parts.length > 1 ? parts[1] : "", entry.getValue());
                })
                .toList();

        return new LiveVerificationSummary(
                rawCandidates,
                verifiedLive,
                downgradedStale,
                downgradedUnverified,
                reasons);
    }

    private static String classifyUnverifiedReason(CricketMatch match, Instant now) {
        if (match.statusObservedAt() == null) {
            return "Missing provider observation timestamp (status_observed_at is null)";
        }
        if (match.statusProvider() == null) {
            return "Missing authoritative status provider (status_provider is null)";
        }
        if (match.statusObservedAt().isAfter(CricketStatusAuthority.activeObservedBefore(now))) {
            return "Provider observation timestamp is beyond future tolerance";
        }
        return "Active status could not be verified";
    }

    private Instant checkpointOkTime(String key) {
        if (checkpointService == null) {
            return null;
        }
        Optional<CricketDiscoveryCheckpointEntity> checkpoint = checkpointService.find(key);
        if (checkpoint.isEmpty()) {
            return null;
        }
        CricketDiscoveryCheckpointEntity entity = checkpoint.get();
        if (!CricketDiscoveryCheckpointService.STATUS_OK.equals(entity.getLastStatus())) {
            return null;
        }
        return entity.getLastRunAt();
    }

    private Instant healthSuccessTime(CricketProvider provider) {
        if (healthService == null) {
            return null;
        }
        return healthService.findHealth(provider)
                .map(CricketProviderHealthEntity::getLastSuccessAt)
                .orElse(null);
    }

    private Instant queryMaxTimestamp(String sql) {
        if (jdbcTemplate == null) {
            return null;
        }
        try {
            Timestamp ts = jdbcTemplate.queryForObject(sql, new MapSqlParameterSource(), Timestamp.class);
            return ts == null ? null : ts.toInstant();
        } catch (DataAccessException e) {
            return null;
        }
    }

    private static Instant maxInstant(Instant... instants) {
        if (instants == null) {
            return null;
        }
        return Arrays.stream(instants)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String scrubbed = SECRET_PATTERN.matcher(raw.trim()).replaceAll("[REDACTED]");
        return scrubbed.length() <= 240 ? scrubbed : scrubbed.substring(0, 240);
    }
}
