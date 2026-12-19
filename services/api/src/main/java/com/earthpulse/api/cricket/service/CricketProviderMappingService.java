package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Maps provider match identifiers to Earthpulse internal match identifiers.
 *
 * <p>Phase 3 reconciliation uses bounded scheduled-time window queries (never
 * scanning the full match table), supports cross-midnight UTC/IST boundaries,
 * matches canonical home/away team identities to prevent men's/women's/youth/
 * franchise collisions, allows unknown format to join a verified format only
 * when strong evidence agrees, and records ambiguous conflicts rather than
 * guessing.</p>
 */
@Service
public class CricketProviderMappingService {

    private static final Duration NORMAL_SCHEDULE_TOLERANCE = Duration.ofHours(2);
    private static final Duration STRONG_SCHEDULE_TOLERANCE = Duration.ofHours(4);
    private static final Duration SAME_PROVIDER_STRONG_TOLERANCE = Duration.ofMinutes(60);
    private static final Duration SAME_PROVIDER_GENERIC_TOLERANCE = Duration.ofMinutes(15);
    private static final Duration DOUBLEHEADER_MIN_SEPARATION = Duration.ofHours(3);
    private static final Duration WINDOW_QUERY_RADIUS = Duration.ofHours(12);

    private static final Set<String> GENERIC_SERIES_TOKENS = Set.of(
            "cricket", "series", "tour", "of", "in", "the", "and", "vs", "odi", "odm", "t20", "t20i", "test"
    );
    private static final Set<String> VENUE_NOISE_TOKENS = Set.of(
            "stadium", "cricket", "ground", "oval", "park", "international", "sports", "complex", "club", "the"
    );

    private final CricketMatchRepository matchRepository;
    private final CricketProviderMappingRepository mappingRepository;
    private final CricketConflictService conflictService;
    private final ObjectMapper objectMapper;
    private final CricketTeamIdentityService teamIdentityService;

    public CricketProviderMappingService(CricketMatchRepository matchRepository,
                                         CricketProviderMappingRepository mappingRepository,
                                         CricketConflictService conflictService,
                                         ObjectMapper objectMapper) {
        this(matchRepository, mappingRepository, conflictService, objectMapper,
                CricketTeamIdentityService.inMemoryFallback());
    }

    @Autowired
    public CricketProviderMappingService(CricketMatchRepository matchRepository,
                                         CricketProviderMappingRepository mappingRepository,
                                         CricketConflictService conflictService,
                                         ObjectMapper objectMapper,
                                         CricketTeamIdentityService teamIdentityService) {
        this.matchRepository = matchRepository;
        this.mappingRepository = mappingRepository;
        this.conflictService = conflictService;
        this.objectMapper = objectMapper;
        this.teamIdentityService = teamIdentityService == null
                ? CricketTeamIdentityService.inMemoryFallback() : teamIdentityService;
    }

    @Transactional
    public String resolveInternalId(CricketProvider provider, String providerId, MatchIdentity identity) {
        ResolutionPlan plan = planResolution(provider, providerId, identity);
        if (!plan.needsMappingSave()) {
            return plan.internalId();
        }
        return recordMapping(provider, providerId, plan.internalId(), identity, plan.confidence(), plan.evidence());
    }

    /**
     * Evaluates provider ID, existing match rows, and bounded cross-provider
     * and same-provider candidates WITHOUT writing {@code cricket_provider_mappings}
     * yet, so callers can flush parent {@code cricket_matches} before satisfying the
     * V17 {@code fk_cricket_provider_mappings_internal_id} constraint.
     */
    @Transactional
    public ResolutionPlan planResolution(CricketProvider provider, String providerId, MatchIdentity identity) {
        String providerName = provider.name();

        Optional<CricketProviderMappingEntity> existingMapping =
                mappingRepository.findByProviderAndProviderId(providerName, providerId);
        if (existingMapping.isPresent() && hasText(existingMapping.get().getInternalId())) {
            return new ResolutionPlan(existingMapping.get().getInternalId(), false, 1.0, Map.of());
        }

        Optional<CricketMatchEntity> existingMatch =
                matchRepository.findByProviderAndProviderId(providerName, providerId);
        if (existingMatch.isPresent()) {
            CricketMatchEntity matched = existingMatch.get();
            String canonicalId = resolveCanonicalMatchId(matched).orElse(matched.getId());
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("reason", canonicalId.equals(matched.getId())
                    ? "existing_provider_match_row" : "existing_superseded_provider_match_row");
            evidence.put("providerMatchId", providerId);
            if (!canonicalId.equals(matched.getId())) {
                evidence.put("supersededMatchId", matched.getId());
            }
            return new ResolutionPlan(canonicalId, true, 1.0, evidence);
        }

        CandidateSearchResult search = searchCandidates(provider, identity);
        List<CandidateMatch> candidates = search.strongMatches();
        List<String> ambiguousIds = search.ambiguousMatchIds();
        if (candidates.size() == 1 && ambiguousIds.isEmpty()) {
            CandidateMatch match = candidates.get(0);
            return new ResolutionPlan(match.entity().getId(), true, match.confidence(), match.evidence());
        }
        if (candidates.size() > 1 || !ambiguousIds.isEmpty()) {
            LinkedHashSet<String> allAmbiguousIds = new LinkedHashSet<>();
            for (CandidateMatch candidate : candidates) {
                allAmbiguousIds.add(candidate.entity().getId());
            }
            allAmbiguousIds.addAll(ambiguousIds);
            conflictService.recordMappingAmbiguity(provider, providerId, identity, List.copyOf(allAmbiguousIds));
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("reason", "ambiguous_candidates_not_merged");
            evidence.put("candidateCount", allAmbiguousIds.size());
            return new ResolutionPlan(UUID.randomUUID().toString(), true, 0.4, evidence);
        }

        String newInternalId = UUID.randomUUID().toString();
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("reason", "no_matching_candidate");
        evidence.put("candidateCount", 0);
        return new ResolutionPlan(newInternalId, true, 1.0, evidence);
    }

    public record ResolutionPlan(String internalId, boolean needsMappingSave,
                                 double confidence, Map<String, Object> evidence) {
    }

    @Transactional
    public String recordMapping(CricketProvider provider, String providerId, String internalId,
                                MatchIdentity identity, double confidence, Map<String, Object> evidence) {
        String providerName = provider.name();
        Optional<CricketProviderMappingEntity> existing =
                mappingRepository.findByProviderAndProviderId(providerName, providerId);
        if (existing.isPresent()) {
            CricketProviderMappingEntity entity = existing.get();
            if (hasText(entity.getInternalId()) && !entity.getInternalId().equals(internalId)) {
                List<String> conflicting = new ArrayList<>();
                conflicting.add(entity.getInternalId());
                conflicting.add(internalId);
                conflictService.recordMappingAmbiguity(provider, providerId, identity, conflicting);
                return entity.getInternalId();
            }
            entity.setInternalId(internalId);
            entity.setMatchKey(identity == null ? entity.getMatchKey() : identity.key());
            entity.setConfidence(confidence);
            entity.setEvidence(toJson(evidence));
            entity.setUpdatedAt(Instant.now());
            return mappingRepository.save(entity).getInternalId();
        }

        CricketProviderMappingEntity entity = new CricketProviderMappingEntity();
        entity.setProvider(providerName);
        entity.setProviderId(providerId);
        entity.setInternalId(internalId);
        entity.setMatchKey(identity == null ? null : identity.key());
        entity.setConfidence(confidence);
        entity.setEvidence(toJson(evidence));
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        return mappingRepository.save(entity).getInternalId();
    }

    public Optional<String> findInternalId(CricketProvider provider, String providerId) {
        return mappingRepository.findByProviderAndProviderId(provider.name(), providerId)
                .map(CricketProviderMappingEntity::getInternalId)
                .filter(CricketProviderMappingService::hasText);
    }

    public Optional<String> findProviderId(CricketProvider provider, String internalId) {
        List<CricketProviderMappingEntity> mappings = mappingRepository.findByInternalId(internalId);
        if (mappings == null) {
            return Optional.empty();
        }
        return mappings.stream()
                .filter(mapping -> provider.name().equals(mapping.getProvider()))
                .filter(mapping -> hasText(mapping.getProviderId()))
                .sorted(java.util.Comparator
                        .comparing((CricketProviderMappingEntity m) -> m.getConfidence() == null ? 0.0 : m.getConfidence(),
                                java.util.Comparator.reverseOrder())
                        .thenComparing(CricketProviderMappingEntity::getCreatedAt,
                                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                        .thenComparing(CricketProviderMappingEntity::getProviderId))
                .map(CricketProviderMappingEntity::getProviderId)
                .findFirst();
    }

    /**
     * Resolves whether an existing {@link CricketMatchEntity} has already been
     * superseded by another canonical match via {@code cricket_provider_mappings}.
     */
    public Optional<String> resolveCanonicalMatchId(CricketMatchEntity candidate) {
        if (candidate == null || !hasText(candidate.getProvider()) || !hasText(candidate.getProviderId())) {
            return Optional.empty();
        }
        return mappingRepository.findByProviderAndProviderId(candidate.getProvider(), candidate.getProviderId())
                .map(CricketProviderMappingEntity::getInternalId)
                .filter(CricketProviderMappingService::hasText)
                .filter(internalId -> !internalId.equals(candidate.getId()));
    }

    /**
     * Bounded candidate lookup over a narrow scheduled-time window, crossing UTC
     * and IST midnight seamlessly without ever scanning the full table.
     */
    List<CandidateMatch> findStrongCandidates(CricketProvider provider, MatchIdentity identity) {
        return searchCandidates(provider, identity).strongMatches();
    }

    private CandidateSearchResult searchCandidates(CricketProvider provider, MatchIdentity identity) {
        if (identity == null || identity.scheduledAt() == null) {
            return CandidateSearchResult.empty();
        }

        List<String> incomingCanonicalIds = resolveIncomingCanonicalIds(identity);
        List<String> incomingTeamNames = identity.normalizedTeams();
        if (incomingCanonicalIds.size() != 2 && incomingTeamNames.size() != 2) {
            return CandidateSearchResult.empty();
        }

        OffsetDateTime windowStart = identity.scheduledAt().minus(WINDOW_QUERY_RADIUS);
        OffsetDateTime windowEnd = identity.scheduledAt().plus(WINDOW_QUERY_RADIUS);
        List<CricketMatchEntity> windowRows = matchRepository.findCandidatesInTimeWindow(windowStart, windowEnd);
        if (windowRows == null || windowRows.isEmpty()) {
            return CandidateSearchResult.empty();
        }

        List<CandidateMatch> strongMatches = new ArrayList<>();
        LinkedHashSet<String> ambiguousIds = new LinkedHashSet<>();
        for (CricketMatchEntity candidate : windowRows) {
            CandidateOutcome outcome = evaluateCandidateOutcome(
                    provider, identity, incomingCanonicalIds, incomingTeamNames, candidate);
            if (outcome.strongMatch() != null) {
                strongMatches.add(outcome.strongMatch());
            } else if (outcome.ambiguousCandidateId() != null) {
                ambiguousIds.add(outcome.ambiguousCandidateId());
            }
        }
        return new CandidateSearchResult(List.copyOf(strongMatches), List.copyOf(ambiguousIds));
    }

    private CandidateOutcome evaluateCandidateOutcome(CricketProvider provider,
                                                      MatchIdentity identity,
                                                      List<String> incomingCanonicalIds,
                                                      List<String> incomingTeamNames,
                                                      CricketMatchEntity candidate) {
        if (candidate == null || candidate.getScheduledAt() == null || isSupersededCandidate(candidate)) {
            return CandidateOutcome.none();
        }

        boolean sameProvider = isSameProviderCandidate(provider, candidate);

        // 1. Canonical team identity check (including reversed home/away ordering)
        List<String> candidateCanonicalIds = resolveCandidateCanonicalIds(candidate);
        boolean canonicalTeamsMatched = incomingCanonicalIds.size() == 2
                && candidateCanonicalIds.size() == 2
                && candidateCanonicalIds.equals(incomingCanonicalIds);

        List<String> candidateNames = parseTeamNames(candidate.getTeams());
        boolean normalizedNamesMatched = candidateNames.size() == 2 && candidateNames.equals(incomingTeamNames);

        if (incomingCanonicalIds.size() == 2 && candidateCanonicalIds.size() == 2 && !canonicalTeamsMatched) {
            return CandidateOutcome.none();
        }
        if (sameProvider && !canonicalTeamsMatched
                && (incomingCanonicalIds.size() == 2 || candidateCanonicalIds.size() == 2)) {
            return CandidateOutcome.none();
        }
        if (!canonicalTeamsMatched && !normalizedNamesMatched) {
            return CandidateOutcome.none();
        }

        // 2. Hierarchy / gender / age / scope collision guard (never merge Men's with Women's or U19 with Senior)
        if (!compatibleClassification(identity, candidate)
                || (sameProvider && hasConflictingTeamHintQualifiers(incomingTeamNames, candidateNames))) {
            return CandidateOutcome.none();
        }

        // 3. Time proximity across UTC/IST midnight (no calendar-date equality cutoff)
        long diffSeconds = Math.abs(Duration.between(candidate.getScheduledAt(), identity.scheduledAt()).getSeconds());

        // 4. Format compatibility
        CricketMatchFormat candidateFormat = parseFormat(candidate.getFormat());
        CricketMatchFormat incomingFormat = identity.format();
        boolean candidateFormatKnown = candidateFormat != null && candidateFormat != CricketMatchFormat.UNKNOWN;
        boolean incomingFormatKnown = incomingFormat != null && incomingFormat != CricketMatchFormat.UNKNOWN;

        // 5. Series & venue comparison
        SeriesComparison seriesComparison = compareSeries(candidate.getSeries(), identity.series());
        if (seriesComparison == SeriesComparison.CONFLICT) {
            return CandidateOutcome.none();
        }
        VenueComparison venueComparison = compareVenue(candidate.getVenue(), identity.venue());

        if (!candidateFormatKnown && !incomingFormatKnown) {
            if (sameProvider && seriesComparison == SeriesComparison.STRONG_MATCH
                    && diffSeconds <= SAME_PROVIDER_STRONG_TOLERANCE.getSeconds()) {
                return CandidateOutcome.ambiguous(candidate.getId());
            }
            return CandidateOutcome.none();
        }

        boolean exactFormat = candidateFormatKnown && incomingFormatKnown && candidateFormat == incomingFormat;
        boolean compatibleT20 = candidateFormatKnown && incomingFormatKnown && isCompatibleT20WithPlaceholder(
                candidateFormat, incomingFormat, candidate, identity);
        boolean unknownFormatJoin = candidateFormatKnown != incomingFormatKnown;

        if (sameProvider) {
            return evaluateSameProviderCandidate(
                    provider, identity, candidate, canonicalTeamsMatched, diffSeconds,
                    seriesComparison, venueComparison, exactFormat, compatibleT20, unknownFormatJoin);
        }

        if (venueComparison == VenueComparison.CONFLICT) {
            return CandidateOutcome.none();
        }

        double confidence;
        if (exactFormat) {
            Duration tolerance = (canonicalTeamsMatched && seriesComparison == SeriesComparison.STRONG_MATCH)
                    ? STRONG_SCHEDULE_TOLERANCE : NORMAL_SCHEDULE_TOLERANCE;
            if (diffSeconds > tolerance.getSeconds()) {
                return CandidateOutcome.none();
            }
            confidence = canonicalTeamsMatched ? 0.95 : 0.90;
        } else if (compatibleT20) {
            if (diffSeconds > NORMAL_SCHEDULE_TOLERANCE.getSeconds() || !canonicalTeamsMatched) {
                return CandidateOutcome.none();
            }
            confidence = 0.88;
        } else if (unknownFormatJoin) {
            // Strict rule: an unknown format may join a verified format ONLY if canonical teams match,
            // kickoff is within tight 2h tolerance, and competition names strongly corroborate.
            if (!canonicalTeamsMatched
                    || diffSeconds > NORMAL_SCHEDULE_TOLERANCE.getSeconds()
                    || seriesComparison != SeriesComparison.STRONG_MATCH) {
                return CandidateOutcome.none();
            }
            confidence = 0.82;
        } else {
            return CandidateOutcome.none();
        }

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("reason", "single_cross_provider_candidate");
        evidence.put("candidateInternalId", candidate.getId());
        evidence.put("canonicalTeamsMatched", canonicalTeamsMatched);
        evidence.put("formatPolicy", exactFormat ? "exact" : compatibleT20 ? "intl_t20_alias" : "unknown_with_strong_evidence");
        evidence.put("seriesAgreement", seriesComparison.name());
        evidence.put("timeDeltaSeconds", diffSeconds);
        return CandidateOutcome.strong(new CandidateMatch(candidate, confidence, evidence));
    }

    private CandidateOutcome evaluateSameProviderCandidate(CricketProvider provider,
                                                         MatchIdentity identity,
                                                         CricketMatchEntity candidate,
                                                         boolean canonicalTeamsMatched,
                                                         long diffSeconds,
                                                         SeriesComparison seriesComparison,
                                                         VenueComparison venueComparison,
                                                         boolean exactFormat,
                                                         boolean compatibleT20,
                                                         boolean unknownFormatJoin) {
        if (!exactFormat && !compatibleT20 && !unknownFormatJoin) {
            return CandidateOutcome.none();
        }
        // Genuine doubleheaders (>= 3h apart) or different-day matches remain distinct fixtures.
        if (diffSeconds >= DOUBLEHEADER_MIN_SEPARATION.getSeconds()) {
            return CandidateOutcome.none();
        }

        // Terminal match vs new fixture shifted past tight tolerance must not merge.
        if (isTerminalStatus(candidate.getStatus()) && diffSeconds > SAME_PROVIDER_STRONG_TOLERANCE.getSeconds()) {
            return CandidateOutcome.ambiguous(candidate.getId());
        }

        // Explicit venue disagreement within same-match kickoff window -> hold as ambiguous, never merge.
        if (venueComparison == VenueComparison.CONFLICT) {
            if (diffSeconds <= SAME_PROVIDER_STRONG_TOLERANCE.getSeconds()) {
                return CandidateOutcome.ambiguous(candidate.getId());
            }
            return CandidateOutcome.none();
        }

        double confidence;
        String formatPolicy;
        if (exactFormat && seriesComparison == SeriesComparison.STRONG_MATCH) {
            if (diffSeconds <= SAME_PROVIDER_STRONG_TOLERANCE.getSeconds()) {
                confidence = canonicalTeamsMatched ? 0.93 : 0.89;
                formatPolicy = "same_provider_exact_strong_series";
            } else {
                // Between 60m and 3h in the same series/format: ambiguous (reschedule vs tight doubleheader).
                return CandidateOutcome.ambiguous(candidate.getId());
            }
        } else if ((exactFormat || compatibleT20) && seriesComparison == SeriesComparison.NEUTRAL) {
            // Generic/neutral series requires near-identical kickoff timestamp (<= 15m).
            if (diffSeconds <= SAME_PROVIDER_GENERIC_TOLERANCE.getSeconds()) {
                confidence = canonicalTeamsMatched ? 0.88 : 0.84;
                formatPolicy = compatibleT20 ? "same_provider_compatible_t20_tight_window" : "same_provider_exact_tight_window";
            } else {
                return CandidateOutcome.none();
            }
        } else if (compatibleT20 && seriesComparison == SeriesComparison.STRONG_MATCH) {
            if (diffSeconds <= SAME_PROVIDER_STRONG_TOLERANCE.getSeconds() && canonicalTeamsMatched) {
                confidence = 0.88;
                formatPolicy = "same_provider_compatible_t20_strong_series";
            } else {
                return CandidateOutcome.ambiguous(candidate.getId());
            }
        } else if (unknownFormatJoin && seriesComparison == SeriesComparison.STRONG_MATCH && canonicalTeamsMatched) {
            if (diffSeconds <= SAME_PROVIDER_STRONG_TOLERANCE.getSeconds()) {
                confidence = 0.84;
                formatPolicy = "same_provider_unknown_with_strong_evidence";
            } else {
                return CandidateOutcome.ambiguous(candidate.getId());
            }
        } else {
            return CandidateOutcome.none();
        }

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("reason", "same_provider_duplicate_candidate");
        evidence.put("provider", provider.name());
        evidence.put("candidateInternalId", candidate.getId());
        evidence.put("canonicalTeamsMatched", canonicalTeamsMatched);
        evidence.put("formatPolicy", formatPolicy);
        evidence.put("seriesAgreement", seriesComparison.name());
        evidence.put("venueAgreement", venueComparison.name());
        evidence.put("timeDeltaSeconds", diffSeconds);
        return CandidateOutcome.strong(new CandidateMatch(candidate, confidence, evidence));
    }

    /**
     * Non-destructive post-discovery reconciliation audit: backfills canonical
     * team metadata on un-classified matches and identifies unambiguous duplicate
     * cross-provider pairs (recording conflicts for manual merge without
     * auto-deleting any match rows).
     */
    @Transactional
    public ReconciliationReport reconcileStoredMatches(OffsetDateTime windowStart, OffsetDateTime windowEnd) {
        List<CricketMatchEntity> windowMatches = (windowStart != null && windowEnd != null)
                ? matchRepository.findCandidatesInTimeWindow(windowStart, windowEnd)
                : List.of();
        int canonicalUpdated = 0;
        int pairsDetected = 0;

        for (CricketMatchEntity match : windowMatches) {
            List<TeamRef> refs = parseTeamRefs(match.getTeams());
            if (refs.size() >= 2) {
                CricketTeamIdentityService.ResolvedTeam home =
                        teamIdentityService.resolveFromName(refs.get(0).name(), refs.get(0).shortName(), match.getSeries());
                CricketTeamIdentityService.ResolvedTeam away =
                        teamIdentityService.resolveFromName(refs.get(1).name(), refs.get(1).shortName(), match.getSeries());
                if (home != null && away != null) {
                    boolean changed = false;
                    boolean healHome = match.getHomeTeamId() == null
                            || (!home.teamId().equals(match.getHomeTeamId())
                                && ("EXACT_ALIAS".equals(home.matchMethod())
                                    || (!CricketIdentityUtils.normalize(refs.get(0).name()).endsWith(" a")
                                        && "team-f85e5f2239edc4b0".equals(match.getHomeTeamId()))));
                    boolean healAway = match.getAwayTeamId() == null
                            || (!away.teamId().equals(match.getAwayTeamId())
                                && ("EXACT_ALIAS".equals(away.matchMethod())
                                    || (!CricketIdentityUtils.normalize(refs.get(1).name()).endsWith(" a")
                                        && "team-f85e5f2239edc4b0".equals(match.getAwayTeamId()))));
                    CricketTeamIdentityService.MatchClassification cls =
                            teamIdentityService.classifyMatch(home, away, match.getSeries(),
                                    match.getFormat() == null ? null : CricketMatchFormat.from(match.getFormat()));
                    if (healHome) {
                        match.setHomeTeamId(home.teamId());
                        changed = true;
                    }
                    if (healAway) {
                        match.setAwayTeamId(away.teamId());
                        changed = true;
                    }
                    if ((match.getCategory() == null || "UNKNOWN".equals(match.getCategory()))
                            && cls.category() != null && !"UNKNOWN".equals(cls.category())) {
                        match.setCategory(cls.category());
                        changed = true;
                    } else if (match.getCategory() == null) {
                        match.setCategory(cls.category());
                        changed = true;
                    }
                    boolean healIntlLeak = "INTERNATIONAL".equals(match.getScope())
                            && ("DOMESTIC".equals(cls.scope()) || "FRANCHISE".equals(cls.scope()) || "TOURNAMENT_SLOT".equals(cls.scope()));
                    if (match.getScope() == null
                            || ("UNKNOWN".equals(match.getScope()) && cls.scope() != null && !"UNKNOWN".equals(cls.scope()))
                            || healIntlLeak) {
                        match.setScope(cls.scope());
                        changed = true;
                    }
                    boolean nextIndia = match.isIndiaMatch() || cls.isIndiaMatch();
                    if (nextIndia != match.isIndiaMatch()) {
                        match.setIndiaMatch(nextIndia);
                        changed = true;
                    }
                    if ((match.getIndiaCategory() == null || healIntlLeak) && cls.indiaCategory() != null) {
                        match.setIndiaCategory(cls.indiaCategory());
                        changed = true;
                    }
                    if (changed) {
                        matchRepository.save(match);
                        canonicalUpdated++;
                    }
                }
            }
        }

        // Pre-compute same-provider sibling groups so 1-to-many upstream duplicates remain LIKELY_DUPLICATE (unmerged)
        Map<String, Integer> sameProviderWindowCounts = new LinkedHashMap<>();
        for (int i = 0; i < windowMatches.size(); i++) {
            CricketMatchEntity a = windowMatches.get(i);
            CricketProvider provA = parseProvider(a.getProvider());
            if (provA == null || a.getScheduledAt() == null) {
                continue;
            }
            List<String> canonA = resolveCandidateCanonicalIds(a);
            List<String> namesA = parseTeamNames(a.getTeams());
            MatchIdentity idA = toIdentity(a, canonA);
            for (int j = i + 1; j < windowMatches.size(); j++) {
                CricketMatchEntity b = windowMatches.get(j);
                CricketProvider provB = parseProvider(b.getProvider());
                if (provA == provB && b.getScheduledAt() != null
                        && isSameProviderDuplicate(canonA, namesA, idA, a, b)) {
                    sameProviderWindowCounts.merge(a.getId(), 1, Integer::sum);
                    sameProviderWindowCounts.merge(b.getId(), 1, Integer::sum);
                }
            }
        }

        // Detect cross-provider AND same-provider duplicate candidates, classify them, and safely merge/enrich
        // only unambiguous 1-to-1 CONFIRMED_DUPLICATE pairs without deleting stored rows.
        for (int i = 0; i < windowMatches.size(); i++) {
            CricketMatchEntity a = windowMatches.get(i);
            if (isSupersededCandidate(a)) {
                continue;
            }
            CricketProvider providerA = parseProvider(a.getProvider());
            if (providerA == null || a.getScheduledAt() == null) {
                continue;
            }
            List<String> incomingCanonical = resolveCandidateCanonicalIds(a);
            MatchIdentity identityA = toIdentity(a, incomingCanonical);
            List<String> incomingNames = identityA.normalizedTeams();
            for (int j = i + 1; j < windowMatches.size(); j++) {
                CricketMatchEntity b = windowMatches.get(j);
                if (isSupersededCandidate(b)) {
                    continue;
                }
                CricketProvider providerB = parseProvider(b.getProvider());
                if (providerB == null || b.getScheduledAt() == null) {
                    continue;
                }
                if (providerA == providerB) {
                    if (isSameProviderDuplicate(incomingCanonical, incomingNames, identityA, a, b)) {
                        pairsDetected++;
                        conflictService.recordMappingAmbiguity(providerA,
                                a.getProviderId() == null ? a.getId() : a.getProviderId(),
                                identityA,
                                List.of(a.getId(), b.getId()));
                    }
                    continue;
                }
                boolean hasSibling = sameProviderWindowCounts.getOrDefault(a.getId(), 0) > 0
                        || sameProviderWindowCounts.getOrDefault(b.getId(), 0) > 0;
                PairEvaluation evaluation = classifyCrossProviderPair(a, b, hasSibling);
                if (evaluation.classification() == PairClassification.CONFIRMED_DUPLICATE) {
                    pairsDetected++;
                    applyConfirmedCrossProviderMergeAndEnrich(a, b, evaluation);
                } else if (evaluation.classification() == PairClassification.LIKELY_DUPLICATE) {
                    pairsDetected++;
                    conflictService.recordMappingAmbiguity(providerA,
                            a.getProviderId() == null ? a.getId() : a.getProviderId(),
                            identityA,
                            List.of(a.getId(), b.getId()));
                }
                if (hasConflictingProviderStatus(incomingCanonical, incomingNames, a, b)) {
                    conflictService.recordFieldDiscrepancy(a.getId(), "status",
                            providerA, a.getStatus(), providerB, b.getStatus());
                }
            }
        }
        return new ReconciliationReport(windowMatches.size(), canonicalUpdated, pairsDetected);
    }

    /**
     * Classifies a cross-provider fixture pair cleanly without modifying state.
     * Never infers format from team or series names alone.
     */
    public PairEvaluation classifyCrossProviderPair(CricketMatchEntity a,
                                                    CricketMatchEntity b,
                                                    boolean hasSiblingOnEitherProvider) {
        if (a == null || b == null || a.getScheduledAt() == null || b.getScheduledAt() == null) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "missing_entity_or_schedule", 0.0);
        }
        CricketProvider providerA = parseProvider(a.getProvider());
        CricketProvider providerB = parseProvider(b.getProvider());
        if (providerA == null || providerB == null || providerA == providerB) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "same_or_missing_provider", 0.0);
        }

        List<String> canonA = resolveCandidateCanonicalIds(a);
        List<String> canonB = resolveCandidateCanonicalIds(b);
        List<String> namesA = parseTeamNames(a.getTeams());
        List<String> namesB = parseTeamNames(b.getTeams());

        boolean canonicalMatch = canonA.size() == 2 && canonA.equals(canonB);
        boolean nameMatch = namesA.size() == 2 && namesA.equals(namesB);
        if (canonA.size() == 2 && canonB.size() == 2 && !canonicalMatch) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "canonical_team_mismatch", 0.0);
        }
        if (!canonicalMatch && !nameMatch) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "team_mismatch", 0.0);
        }

        MatchIdentity idA = toIdentity(a, canonA);
        if (!compatibleClassification(idA, b)) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "classification_mismatch", 0.0);
        }

        SeriesComparison seriesComparison = compareSeries(a.getSeries(), b.getSeries());
        if (seriesComparison == SeriesComparison.CONFLICT) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "series_conflict", 0.0);
        }

        long diffSeconds = Math.abs(Duration.between(a.getScheduledAt(), b.getScheduledAt()).getSeconds());
        if (diffSeconds > Duration.ofHours(24).getSeconds()) {
            return new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "schedule_apart_over_24h", 0.0);
        }

        CricketMatchFormat fmtA = parseFormat(a.getFormat());
        CricketMatchFormat fmtB = parseFormat(b.getFormat());
        boolean knownA = fmtA != null && fmtA != CricketMatchFormat.UNKNOWN;
        boolean knownB = fmtB != null && fmtB != CricketMatchFormat.UNKNOWN;
        boolean exactFormat = knownA && knownB && fmtA == fmtB;
        boolean compatibleT20 = knownA && knownB && isCompatibleT20WithPlaceholder(fmtA, fmtB, b, idA);
        boolean oneUnknownFormat = knownA != knownB;
        boolean formatConflict = knownA && knownB && !exactFormat && !compatibleT20;

        if (diffSeconds > Duration.ofHours(6).getSeconds()) {
            boolean multiDayLiveSameSeries = seriesComparison == SeriesComparison.STRONG_MATCH
                    && "LIVE".equalsIgnoreCase(a.getStatus())
                    && "LIVE".equalsIgnoreCase(b.getStatus())
                    && (fmtA == CricketMatchFormat.TEST || fmtB == CricketMatchFormat.TEST
                        || fmtA == CricketMatchFormat.FIRST_CLASS || fmtB == CricketMatchFormat.FIRST_CLASS);
            return multiDayLiveSameSeries
                    ? new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "multiday_live_day_offset", 0.72)
                    : new PairEvaluation(PairClassification.DISTINCT_FIXTURE, "separate_match_day", 0.0);
        }

        if (formatConflict) {
            return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "format_contradiction", 0.55);
        }
        if (hasSiblingOnEitherProvider) {
            return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "ambiguous_provider_siblings", 0.75);
        }
        if (diffSeconds > NORMAL_SCHEDULE_TOLERANCE.getSeconds()) {
            return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "schedule_offset_2h_to_6h", 0.70);
        }
        if (!knownA && !knownB) {
            return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "both_formats_unknown", 0.65);
        }
        if (oneUnknownFormat && (seriesComparison != SeriesComparison.STRONG_MATCH || !canonicalMatch)) {
            return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "unknown_format_insufficient_series_corroboration", 0.68);
        }
        if (exactFormat && canonicalMatch) {
            return new PairEvaluation(PairClassification.CONFIRMED_DUPLICATE, "exact_format_and_teams", 0.95);
        }
        if (compatibleT20 && canonicalMatch) {
            return new PairEvaluation(PairClassification.CONFIRMED_DUPLICATE, "compatible_t20_with_placeholder_series", 0.88);
        }
        if (oneUnknownFormat && canonicalMatch && seriesComparison == SeriesComparison.STRONG_MATCH) {
            return new PairEvaluation(PairClassification.CONFIRMED_DUPLICATE, "verified_cross_provider_format_match", 0.84);
        }
        return new PairEvaluation(PairClassification.LIKELY_DUPLICATE, "partial_corroboration", 0.65);
    }

    private void applyConfirmedCrossProviderMergeAndEnrich(CricketMatchEntity a,
                                                           CricketMatchEntity b,
                                                           PairEvaluation evaluation) {
        CricketMatchEntity primary = selectPrimaryEntity(a, b);
        CricketMatchEntity secondary = primary == a ? b : a;

        boolean primaryChanged = false;
        boolean secondaryChanged = false;

        // 1. Enrich missing/UNKNOWN format strictly from confirmed provider evidence; retain raw_format & provider_id
        CricketMatchFormat primaryFmt = parseFormat(primary.getFormat());
        CricketMatchFormat secondaryFmt = parseFormat(secondary.getFormat());
        if ((primaryFmt == null || primaryFmt == CricketMatchFormat.UNKNOWN)
                && secondaryFmt != null && secondaryFmt != CricketMatchFormat.UNKNOWN) {
            primary.setFormat(secondaryFmt.name());
            primaryChanged = true;
        } else if ((secondaryFmt == null || secondaryFmt == CricketMatchFormat.UNKNOWN)
                && primaryFmt != null && primaryFmt != CricketMatchFormat.UNKNOWN) {
            secondary.setFormat(primaryFmt.name());
            secondaryChanged = true;
        }

        // 2. Non-destructive metadata enrichment on canonical primary
        if (!hasText(primary.getVenue()) && hasText(secondary.getVenue())) {
            primary.setVenue(secondary.getVenue());
            primaryChanged = true;
        }
        if (isGenericFormatBucket(CricketIdentityUtils.normalize(primary.getSeries()))
                && hasText(secondary.getSeries())
                && !isGenericFormatBucket(CricketIdentityUtils.normalize(secondary.getSeries()))) {
            primary.setSeries(secondary.getSeries());
            if (hasText(secondary.getSeriesId())) {
                primary.setSeriesId(secondary.getSeriesId());
            }
            if (primaryFmt == CricketMatchFormat.T20I
                    && secondaryFmt == CricketMatchFormat.T20
                    && !"INTERNATIONAL".equalsIgnoreCase(primary.getScope())) {
                primary.setFormat(CricketMatchFormat.T20.name());
            }
            primaryChanged = true;
        }
        // Preserve terminal result status if primary is still SCHEDULED while confirmed secondary is COMPLETED/POSTPONED/ABANDONED
        if ("SCHEDULED".equalsIgnoreCase(primary.getStatus())
                && isTerminalStatus(secondary.getStatus())) {
            primary.setStatus(secondary.getStatus());
            primary.setMatchPhase(secondary.getMatchPhase());
            if (hasText(secondary.getScore()) && !hasText(primary.getScore())) {
                primary.setScore(secondary.getScore());
            }
            primaryChanged = true;
        }

        if (primaryChanged) {
            matchRepository.save(primary);
        }
        if (secondaryChanged) {
            matchRepository.save(secondary);
        }

        // 3. Link secondary's provider mapping cleanly to primary.id without deleting any match rows
        linkProviderMappingToCanonical(secondary, primary.getId(), evaluation);
    }

    private void linkProviderMappingToCanonical(CricketMatchEntity secondary,
                                                String primaryId,
                                                PairEvaluation evaluation) {
        if (secondary == null || !hasText(primaryId) || Objects.equals(secondary.getId(), primaryId)) {
            return;
        }
        Instant now = Instant.now();
        boolean linkedAny = false;

        // Re-point any existing mappings currently anchored to secondary.id so no orphan mapping remains.
        List<CricketProviderMappingEntity> existingSecondaryMappings =
                mappingRepository.findByInternalId(secondary.getId());
        if (existingSecondaryMappings != null) {
            for (CricketProviderMappingEntity existingMapping : existingSecondaryMappings) {
                existingMapping.setInternalId(primaryId);
                existingMapping.setConfidence(evaluation.confidence());
                existingMapping.setEvidence(toJson(canonicalLinkEvidence(
                        secondary.getId(), primaryId, evaluation, "repointed_existing_mapping")));
                if (existingMapping.getCreatedAt() == null) {
                    existingMapping.setCreatedAt(now);
                }
                existingMapping.setUpdatedAt(now);
                mappingRepository.save(existingMapping);
                linkedAny = true;
            }
        }

        if (hasText(secondary.getProvider()) && hasText(secondary.getProviderId())) {
            Optional<CricketProviderMappingEntity> existing =
                    mappingRepository.findByProviderAndProviderId(secondary.getProvider(), secondary.getProviderId());
            CricketProviderMappingEntity mapping = existing.orElseGet(CricketProviderMappingEntity::new);
            mapping.setProvider(secondary.getProvider());
            mapping.setProviderId(secondary.getProviderId());
            mapping.setInternalId(primaryId);
            mapping.setConfidence(evaluation.confidence());
            mapping.setEvidence(toJson(canonicalLinkEvidence(
                    secondary.getId(), primaryId, evaluation, "canonical_secondary_link")));
            if (mapping.getCreatedAt() == null) {
                mapping.setCreatedAt(now);
            }
            mapping.setUpdatedAt(now);
            mappingRepository.save(mapping);
            linkedAny = true;
        }

        if (!linkedAny) {
            CricketProvider fallbackProv = parseProvider(secondary.getProvider());
            if (fallbackProv != null) {
                conflictService.recordMappingAmbiguity(
                        fallbackProv,
                        secondary.getId(),
                        toIdentity(secondary, resolveCandidateCanonicalIds(secondary)),
                        List.of(primaryId, secondary.getId()));
            }
            return;
        }

        secondary.setUpdatedAt(now);
        matchRepository.save(secondary);
    }

    private Map<String, Object> canonicalLinkEvidence(String secondaryId,
                                                      String primaryId,
                                                      PairEvaluation evaluation,
                                                      String linkMode) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("classification", evaluation.classification().name());
        evidence.put("reason", evaluation.reason());
        evidence.put("lifecyclePolicy", "SUPERSEDED_CANONICAL_LINK");
        evidence.put("linkMode", linkMode);
        evidence.put("linkedFromMatchId", secondaryId);
        evidence.put("canonicalId", primaryId);
        return evidence;
    }

    private CricketMatchEntity selectPrimaryEntity(CricketMatchEntity a, CricketMatchEntity b) {
        if (Boolean.TRUE.equals(a.getScorecardAvailable()) != Boolean.TRUE.equals(b.getScorecardAvailable())) {
            return Boolean.TRUE.equals(a.getScorecardAvailable()) ? a : b;
        }
        boolean aTerm = isTerminalStatus(a.getStatus());
        boolean bTerm = isTerminalStatus(b.getStatus());
        if (aTerm != bTerm) {
            return aTerm ? a : b;
        }
        if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(a.getProvider())
                && !CricketProvider.BIGBALLS.name().equalsIgnoreCase(b.getProvider())) {
            return a;
        }
        if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(b.getProvider())
                && !CricketProvider.BIGBALLS.name().equalsIgnoreCase(a.getProvider())) {
            return b;
        }
        return a.getId().compareTo(b.getId()) <= 0 ? a : b;
    }

    private MatchIdentity toIdentity(CricketMatchEntity entity, List<String> canonicalIds) {
        return new MatchIdentity(
                parseTeamRefs(entity.getTeams()).stream().map(TeamRef::name).toList(),
                parseFormat(entity.getFormat()),
                entity.getScheduledAt(),
                entity.getSeries(),
                canonicalIds,
                entity.getCategory(),
                entity.getScope(),
                entity.getVenue());
    }

    private static CricketMatchFormat parseFormat(String raw) {
        return raw == null || raw.isBlank() ? null : CricketMatchFormat.from(raw);
    }

    private static boolean isTerminalStatus(String status) {
        if (status == null) {
            return false;
        }
        String up = status.trim().toUpperCase(Locale.ROOT);
        return "COMPLETED".equals(up) || "ABANDONED".equals(up)
                || "CANCELLED".equals(up) || "POSTPONED".equals(up) || "NO_RESULT".equals(up);
    }

    private boolean isSameProviderDuplicate(List<String> canonicalA,
                                            List<String> namesA,
                                            MatchIdentity identityA,
                                            CricketMatchEntity a,
                                            CricketMatchEntity b) {
        if (Objects.equals(a.getProviderId(), b.getProviderId())) {
            return false;
        }
        long diffSeconds = Math.abs(Duration.between(a.getScheduledAt(), b.getScheduledAt()).getSeconds());
        if (diffSeconds > NORMAL_SCHEDULE_TOLERANCE.getSeconds()) {
            return false;
        }
        List<String> canonicalB = resolveCandidateCanonicalIds(b);
        List<String> namesB = parseTeamNames(b.getTeams());
        boolean canonicalMatch = canonicalA.size() == 2 && canonicalA.equals(canonicalB);
        boolean namesMatch = namesA.size() == 2 && namesA.equals(namesB);
        if (!canonicalMatch && !namesMatch) {
            return false;
        }
        return compatibleClassification(identityA, b);
    }

    private boolean hasConflictingProviderStatus(List<String> canonicalA,
                                                 List<String> namesA,
                                                 CricketMatchEntity a,
                                                 CricketMatchEntity b) {
        long diffSeconds = Math.abs(Duration.between(a.getScheduledAt(), b.getScheduledAt()).getSeconds());
        if (diffSeconds > STRONG_SCHEDULE_TOLERANCE.getSeconds()) {
            return false;
        }
        List<String> canonicalB = resolveCandidateCanonicalIds(b);
        List<String> namesB = parseTeamNames(b.getTeams());
        boolean teamsMatch = (canonicalA.size() == 2 && canonicalA.equals(canonicalB))
                || (namesA.size() == 2 && namesA.equals(namesB));
        if (!teamsMatch) {
            return false;
        }
        String statusA = a.getStatus() == null ? "" : a.getStatus().trim().toUpperCase(Locale.ROOT);
        String statusB = b.getStatus() == null ? "" : b.getStatus().trim().toUpperCase(Locale.ROOT);
        return !statusA.isBlank() && !statusB.isBlank() && !statusA.equals(statusB);
    }

    private List<String> resolveIncomingCanonicalIds(MatchIdentity identity) {
        List<String> explicit = identity.normalizedCanonicalIds();
        if (explicit.size() == 2) {
            return explicit;
        }
        if (identity.teamNames() == null || identity.teamNames().size() < 2) {
            return List.of();
        }
        CricketTeamIdentityService.ResolvedTeam home =
                teamIdentityService.resolveFromName(identity.teamNames().get(0), null, identity.series());
        CricketTeamIdentityService.ResolvedTeam away =
                teamIdentityService.resolveFromName(identity.teamNames().get(1), null, identity.series());
        if (home == null || away == null) {
            return List.of();
        }
        return java.util.stream.Stream.of(home.teamId(), away.teamId()).sorted().toList();
    }

    private List<String> resolveCandidateCanonicalIds(CricketMatchEntity candidate) {
        if (hasText(candidate.getHomeTeamId()) && hasText(candidate.getAwayTeamId())) {
            return java.util.stream.Stream.of(candidate.getHomeTeamId(), candidate.getAwayTeamId())
                    .sorted().toList();
        }
        List<TeamRef> refs = parseTeamRefs(candidate.getTeams());
        if (refs.size() < 2) {
            return List.of();
        }
        CricketTeamIdentityService.ResolvedTeam home =
                teamIdentityService.resolveFromName(refs.get(0).name(), refs.get(0).shortName(), candidate.getSeries());
        CricketTeamIdentityService.ResolvedTeam away =
                teamIdentityService.resolveFromName(refs.get(1).name(), refs.get(1).shortName(), candidate.getSeries());
        if (home == null || away == null) {
            return List.of();
        }
        return java.util.stream.Stream.of(home.teamId(), away.teamId()).sorted().toList();
    }

    private boolean compatibleClassification(MatchIdentity incoming, CricketMatchEntity candidate) {
        String inCat = incoming.category();
        String candCat = candidate.getCategory();
        if (hasText(inCat) && hasText(candCat) && !"UNKNOWN".equals(inCat) && !"UNKNOWN".equals(candCat)) {
            if (!inCat.equalsIgnoreCase(candCat)) {
                return false;
            }
        }
        String inScope = incoming.scope();
        String candScope = candidate.getScope();
        if (hasText(inScope) && hasText(candScope) && !"UNKNOWN".equals(inScope) && !"UNKNOWN".equals(candScope)) {
            if (!inScope.equalsIgnoreCase(candScope)) {
                boolean hasGenericPlaceholderSeries =
                        isGenericFormatBucket(CricketIdentityUtils.normalize(incoming.series()))
                                || isGenericFormatBucket(CricketIdentityUtils.normalize(candidate.getSeries()));
                if (!hasGenericPlaceholderSeries) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isCompatibleT20WithPlaceholder(CricketMatchFormat candidateFormat,
                                                 CricketMatchFormat incomingFormat,
                                                 CricketMatchEntity candidate,
                                                 MatchIdentity identity) {
        boolean pairIsT20 = (candidateFormat == CricketMatchFormat.T20 && incomingFormat == CricketMatchFormat.T20I)
                || (candidateFormat == CricketMatchFormat.T20I && incomingFormat == CricketMatchFormat.T20);
        if (!pairIsT20) {
            return false;
        }
        String scope = hasText(identity.scope()) ? identity.scope() : candidate.getScope();
        if ("INTERNATIONAL".equalsIgnoreCase(scope)) {
            return true;
        }
        return isGenericFormatBucket(CricketIdentityUtils.normalize(identity.series()))
                || isGenericFormatBucket(CricketIdentityUtils.normalize(candidate.getSeries()));
    }

    private SeriesComparison compareSeries(String candidateSeriesRaw, String incomingSeriesRaw) {
        String candNorm = CricketIdentityUtils.normalize(candidateSeriesRaw);
        String inNorm = CricketIdentityUtils.normalize(incomingSeriesRaw);
        if (candNorm.isBlank() || inNorm.isBlank()) {
            return SeriesComparison.NEUTRAL;
        }
        // Generic bucket series names (e.g. BigBalls "ODI Cricket" / "T20I Cricket") are not a conflict,
        // nor are they strong standalone competition proof when format is unknown or checking same-provider pairs.
        if (isGenericFormatBucket(candNorm) || isGenericFormatBucket(inNorm)) {
            return SeriesComparison.NEUTRAL;
        }
        if (candNorm.equals(inNorm)) {
            return SeriesComparison.STRONG_MATCH;
        }
        Set<String> candTokens = significantSeriesTokens(candNorm);
        Set<String> inTokens = significantSeriesTokens(inNorm);
        if (candTokens.isEmpty() || inTokens.isEmpty()) {
            return SeriesComparison.CONFLICT;
        }
        int overlap = 0;
        for (String token : candTokens) {
            if (inTokens.contains(token)) {
                overlap++;
            }
        }
        if (overlap == 0) {
            return SeriesComparison.CONFLICT;
        }
        int union = candTokens.size() + inTokens.size() - overlap;
        double jaccard = (double) overlap / union;
        if (jaccard >= 0.5 || candNorm.contains(inNorm) || inNorm.contains(candNorm)) {
            return SeriesComparison.STRONG_MATCH;
        }
        return SeriesComparison.CONFLICT;
    }

    static boolean isGenericFormatBucket(String normSeries) {
        return "odi cricket".equals(normSeries)
                || "t20i cricket".equals(normSeries)
                || "t20 cricket".equals(normSeries)
                || "test cricket".equals(normSeries);
    }

    private static Set<String> significantSeriesTokens(String normSeries) {
        Set<String> out = new LinkedHashSet<>();
        for (String token : Arrays.asList(normSeries.split("\\s+"))) {
            if (token.isBlank() || token.matches("\\d{2,4}") || GENERIC_SERIES_TOKENS.contains(token)) {
                continue;
            }
            out.add(token);
        }
        return out;
    }

    private VenueComparison compareVenue(String candidateVenueRaw, String incomingVenueRaw) {
        String candNorm = CricketIdentityUtils.normalize(candidateVenueRaw);
        String inNorm = CricketIdentityUtils.normalize(incomingVenueRaw);
        if (candNorm.isBlank() || inNorm.isBlank()) {
            return VenueComparison.NEUTRAL;
        }
        if (candNorm.equals(inNorm) || candNorm.contains(inNorm) || inNorm.contains(candNorm)) {
            return VenueComparison.MATCH;
        }
        Set<String> candTokens = significantVenueTokens(candNorm);
        Set<String> inTokens = significantVenueTokens(inNorm);
        for (String token : candTokens) {
            if (inTokens.contains(token)) {
                return VenueComparison.MATCH;
            }
        }
        return VenueComparison.CONFLICT;
    }

    private static Set<String> significantVenueTokens(String normVenue) {
        Set<String> out = new LinkedHashSet<>();
        for (String token : normVenue.split("\\s+")) {
            if (token.isBlank() || token.length() < 3 || VENUE_NOISE_TOKENS.contains(token)) {
                continue;
            }
            out.add(token);
        }
        return out;
    }

    private boolean isSupersededCandidate(CricketMatchEntity candidate) {
        return resolveCanonicalMatchId(candidate).isPresent();
    }

    private boolean isSameProviderCandidate(CricketProvider provider, CricketMatchEntity candidate) {
        if (provider == null || candidate == null) {
            return false;
        }
        if (candidate.getProvider() != null && candidate.getProvider().equalsIgnoreCase(provider.name())) {
            return hasText(candidate.getProviderId());
        }
        return hasProviderMappingFor(candidate.getId(), provider);
    }

    private static boolean hasConflictingTeamHintQualifiers(List<String> incomingNames, List<String> candidateNames) {
        return hasTokenMismatch(incomingNames, candidateNames, "\\b(women|womens|woman)\\b")
                || hasTokenMismatch(incomingNames, candidateNames, "\\b(u19|under 19|under 19s|u 19)\\b");
    }

    private static boolean hasTokenMismatch(List<String> a, List<String> b, String regex) {
        boolean inA = a.stream().anyMatch(name -> name.matches(".*" + regex + ".*"));
        boolean inB = b.stream().anyMatch(name -> name.matches(".*" + regex + ".*"));
        return inA != inB;
    }

    private boolean hasProviderMappingFor(String internalId, CricketProvider provider) {
        List<CricketProviderMappingEntity> mappings = mappingRepository.findByInternalId(internalId);
        if (mappings == null) {
            return false;
        }
        return mappings.stream().anyMatch(m -> provider.name().equalsIgnoreCase(m.getProvider()));
    }

    private List<String> parseTeamNames(String teamsJson) {
        return parseTeamRefs(teamsJson).stream()
                .map(TeamRef::name)
                .map(CricketIdentityUtils::normalize)
                .filter(value -> !value.isBlank())
                .sorted()
                .toList();
    }

    private List<TeamRef> parseTeamRefs(String teamsJson) {
        if (teamsJson == null || teamsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(teamsJson, new TypeReference<List<TeamRef>>() { });
        } catch (Exception e) {
            return List.of();
        }
    }

    private static CricketProvider parseProvider(String value) {
        if (value == null) {
            return null;
        }
        try {
            return CricketProvider.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String toJson(Map<String, Object> evidence) {
        try {
            return objectMapper.writeValueAsString(evidence);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private enum SeriesComparison {
        STRONG_MATCH,
        NEUTRAL,
        CONFLICT
    }

    private enum VenueComparison {
        MATCH,
        NEUTRAL,
        CONFLICT
    }

    private record CandidateOutcome(CandidateMatch strongMatch, String ambiguousCandidateId) {
        static CandidateOutcome none() {
            return new CandidateOutcome(null, null);
        }

        static CandidateOutcome strong(CandidateMatch match) {
            return new CandidateOutcome(match, null);
        }

        static CandidateOutcome ambiguous(String candidateId) {
            return new CandidateOutcome(null, candidateId);
        }
    }

    private record CandidateSearchResult(List<CandidateMatch> strongMatches, List<String> ambiguousMatchIds) {
        static CandidateSearchResult empty() {
            return new CandidateSearchResult(List.of(), List.of());
        }
    }

    record CandidateMatch(CricketMatchEntity entity, double confidence, Map<String, Object> evidence) {
    }

    public enum PairClassification {
        CONFIRMED_DUPLICATE,
        LIKELY_DUPLICATE,
        DISTINCT_FIXTURE
    }

    public record PairEvaluation(PairClassification classification, String reason, double confidence) {
    }

    public record ReconciliationReport(int scanned, int canonicalBackfilled, int potentialDuplicatesRecorded) {
    }
}
