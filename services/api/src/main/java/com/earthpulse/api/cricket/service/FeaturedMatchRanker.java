package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.model.CricketFreshnessPolicy;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.FeaturedLifecycle;
import com.earthpulse.api.cricket.model.FeaturedRanking;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure, deterministic featured-match ranking engine.
 *
 * <p>Implements the approved specification in
 * {@code docs/featured-countdown/PHASE1_AUDIT_AND_RANKING_SPEC.md}:</p>
 *
 * <ul>
 *   <li>{@code rankScore = importanceWeight(tier) + lifecycleTimingBonus}</li>
 *   <li>Tiers are derived exclusively from CHECK-constrained classification
 *       columns, canonical team identity, and the persisted series text.</li>
 *   <li>No popularity, demand, click, view, or follower signal exists in this
 *       class — none exists in the platform, and none may be invented.</li>
 *   <li>Verified tournament knockouts and finals/semi-finals are scored only
 *       when a caller supplies {@link FeaturedCandidate#verifiedStage()}; the
 *       service never fabricates stage metadata, so these tiers stay reserved
 *       until verified round data is persisted.</li>
 *   <li>Conservative identity-based duplicate suppression runs before scoring:
 *       records are only collapsed when provider, canonical team pair, exact
 *       scheduled instant, and every non-missing classification dimension agree.
 *       Ambiguous records are never silently merged.</li>
 * </ul>
 *
 * <p>This class never touches the database, providers, or the clock; every
 * method takes {@code now} explicitly, which keeps ranking directly testable.</p>
 */
public final class FeaturedMatchRanker {

    // ------------------------------------------------------------------
    // Approved policy constants
    // ------------------------------------------------------------------

    /**
     * Explicit gender words that reliably identify a women's fixture. Word
     * boundaries prevent false positives such as "women's" being detected inside
     * an unrelated token, and no format keyword is ever included.
     */
    private static final Pattern WOMENS_EVIDENCE_PATTERN =
            Pattern.compile("\\b(women|womens|woman|wmns)\\b", Pattern.CASE_INSENSITIVE);

    /** Selection horizon: no fixture further out than this is ever featured. */
    public static final Duration SELECTION_HORIZON = Duration.ofDays(30);
    /** Aligns with the platform-wide overdue grace ({@code CricketMatchFilter.OVERDUE_GRACE}). */
    public static final Duration OVERDUE_GRACE = Duration.ofHours(2);
    /** Reuses the adaptive scheduler's starting-soon window semantics. */
    public static final Duration STARTING_SOON_WINDOW = Duration.ofMinutes(60);
    /** A "live" match scheduled further than this in the future is an invalid/stale provider state. */
    public static final Duration LIVE_FUTURE_TOLERANCE = Duration.ofMinutes(15);
    /** Active statuses older than this were not refreshed recently enough to trust as live. */
    public static final Duration LIVE_MAX_AGE = Duration.ofMinutes(15);

    /** Tier weights (editorial policy constants; see the Phase 1 specification). */
    public static final int WEIGHT_INDIA_SENIOR_INTERNATIONAL = 100;
    public static final int WEIGHT_MAJOR_INTERNATIONAL_TOURNAMENT = 96;
    public static final int WEIGHT_VERIFIED_FINAL_OR_SEMI_FINAL = 94;
    public static final int WEIGHT_VERIFIED_TOURNAMENT_KNOCKOUT = 92;
    public static final int WEIGHT_WOMENS_INTERNATIONAL = 82;
    public static final int WEIGHT_U19_OR_A_TEAM_INTERNATIONAL = 78;
    public static final int WEIGHT_OTHER_INTERNATIONAL = 68;
    public static final int WEIGHT_VERIFIED_DOMESTIC_FRANCHISE = 40;

    /** Lifecycle timing bonuses. */
    public static final int BONUS_LIVE_NOW = 20;
    public static final int BONUS_AWAITING_CONFIRMATION = 18;
    public static final int BONUS_STARTING_SOON = 15;
    public static final int BONUS_WITHIN_6H = 12;
    public static final int BONUS_WITHIN_24H = 9;
    public static final int BONUS_WITHIN_72H = 6;
    public static final int BONUS_WITHIN_7D = 3;
    public static final int BONUS_WITHIN_14D = 1;
    public static final int BONUS_FAR = 0;

    /** Stable machine-readable tier codes. */
    public static final String TIER_INDIA_SENIOR_INTERNATIONAL = "INDIA_SENIOR_INTERNATIONAL";
    public static final String TIER_MAJOR_INTERNATIONAL_TOURNAMENT = "MAJOR_INTERNATIONAL_TOURNAMENT";
    public static final String TIER_VERIFIED_FINAL_OR_SEMI_FINAL = "VERIFIED_FINAL_OR_SEMI_FINAL";
    public static final String TIER_VERIFIED_TOURNAMENT_KNOCKOUT = "VERIFIED_TOURNAMENT_KNOCKOUT";
    public static final String TIER_WOMENS_INTERNATIONAL = "WOMENS_INTERNATIONAL";
    public static final String TIER_U19_OR_A_TEAM_INTERNATIONAL = "U19_OR_A_TEAM_INTERNATIONAL";
    public static final String TIER_OTHER_INTERNATIONAL = "OTHER_INTERNATIONAL";
    public static final String TIER_VERIFIED_DOMESTIC_FRANCHISE = "VERIFIED_DOMESTIC_FRANCHISE";

    /** Verified stage values a caller may supply when (and only when) stage metadata is real. */
    public static final String STAGE_FINAL = "FINAL";
    public static final String STAGE_SEMI_FINAL = "SEMI_FINAL";
    public static final String STAGE_KNOCKOUT = "KNOCKOUT";

    private static final Pattern MAJOR_TOURNAMENT_SERIES =
            Pattern.compile(".*(world cup|champions trophy|asia cup).*");
    private static final Pattern QUALIFIER_SERIES =
            Pattern.compile(".*(qualifier|play-\\s*off|playoff).*");
    private static final Pattern PLACEHOLDER_TEAM =
            Pattern.compile(".*(\\btbc\\b|\\btba\\b|to be (confirmed|announced|decided)).*");

    private static final List<String> ACTIVE_STATUSES = List.of(
            CricketMatchStatus.LIVE.name(),
            CricketMatchStatus.INNINGS_BREAK.name(),
            CricketMatchStatus.DELAYED.name(),
            CricketMatchStatus.INTERRUPTED.name(),
            CricketMatchStatus.STUMPS.name());

    private FeaturedMatchRanker() {
    }

    // ------------------------------------------------------------------
    // Candidate model (pure data; no framework types)
    // ------------------------------------------------------------------

    /**
     * One deduplication/scoring input flattened from a persisted match row plus
     * canonical team identity. {@code verifiedStage} is always {@code null} in
     * the service today (no stage metadata is persisted anywhere); it exists so
     * the knockout/final tiers are exercised only by genuinely verified data.
     */
    public record FeaturedCandidate(
            String matchId,
            String provider,
            String primaryProvider,
            CricketMatchStatus effectiveStatus,
            OffsetDateTime scheduledAt,
            Instant updatedAt,
            Instant createdAt,
            CricketMatchFormat format,
            String series,
            String seriesId,
            String venue,
            String headline,
            String category,
            String scope,
            boolean indiaMatch,
            String indiaCategory,
            String homeTeamId,
            String awayTeamId,
            String homeTeamName,
            String awayTeamName,
            String homeTeamAgeGroup,
            String awayTeamAgeGroup,
            String verifiedStage) {
    }

    /** A scored, eligible candidate ready for selection. */
    public record RankedFeaturedCandidate(
            FeaturedCandidate candidate,
            FeaturedRanking ranking,
            FeaturedLifecycle lifecycle) {
    }

    // ------------------------------------------------------------------
    // Eligibility
    // ------------------------------------------------------------------

    /**
     * True when the candidate may enter the featured pool. Excludes terminal
     * statuses (completed/abandoned/cancelled/postponed/no-result), unknown
     * statuses, missing schedules, overdue scheduled fixtures beyond the
     * platform grace, placeholders, unresolved teams, and unverified active
     * statuses (future-scheduled "live" or long-unrefreshed "live").
     */
    public static boolean isEligible(FeaturedCandidate candidate, Instant now) {
        return exclusionReason(candidate, now) == null;
    }

    /** Human-readable exclusion reason, or {@code null} when eligible. */
    public static String exclusionReason(FeaturedCandidate candidate, Instant now) {
        if (candidate == null) {
            return "missing_candidate";
        }
        if (candidate.effectiveStatus() == null) {
            return "missing_status";
        }
        if (candidate.effectiveStatus().isTerminal()) {
            return "terminal_status_" + candidate.effectiveStatus().name();
        }
        if (candidate.effectiveStatus() == CricketMatchStatus.UNKNOWN) {
            return "unknown_status";
        }
        if (candidate.scheduledAt() == null) {
            return "missing_schedule";
        }
        if (hasBlankTeamId(candidate.homeTeamId()) || hasBlankTeamId(candidate.awayTeamId())) {
            return "unresolved_teams";
        }
        if ("TOURNAMENT_SLOT".equalsIgnoreCase(safe(candidate.scope()))
                || isPlaceholderTeamName(candidate.homeTeamName())
                || isPlaceholderTeamName(candidate.awayTeamName())) {
            return "tournament_placeholder";
        }
        // Scope drives every importance tier; unclassified rows can never be
        // ranked without inventing importance, so they stay out of the pool.
        String scope = safe(candidate.scope());
        if (!"INTERNATIONAL".equalsIgnoreCase(scope)
                && !"DOMESTIC".equalsIgnoreCase(scope)
                && !"FRANCHISE".equalsIgnoreCase(scope)) {
            return "unclassified_scope";
        }
        Instant start = candidate.scheduledAt().toInstant();
        if (candidate.effectiveStatus() == CricketMatchStatus.SCHEDULED) {
            if (start.isBefore(now.minus(OVERDUE_GRACE))) {
                return "overdue_schedule";
            }
            if (start.isAfter(now.plus(SELECTION_HORIZON))) {
                return "beyond_horizon";
            }
            return null;
        }
        if (isActiveStatus(candidate.effectiveStatus())) {
            if (start.isAfter(now.plus(LIVE_FUTURE_TOLERANCE))) {
                return "unverified_live_future_schedule";
            }
            Duration maxAge = CricketFreshnessPolicy.maxAge(candidate.effectiveStatus());
            if (candidate.updatedAt() == null
                    || candidate.updatedAt().isBefore(now.minus(maxAge))) {
                return "unverified_live_stale";
            }
            if (start.isAfter(now.plus(SELECTION_HORIZON))) {
                return "beyond_horizon";
            }
            return null;
        }
        return "unsupported_status_" + candidate.effectiveStatus().name();
    }

    private static boolean isActiveStatus(CricketMatchStatus status) {
        return status != null && ACTIVE_STATUSES.contains(status.name());
    }

    private static boolean hasBlankTeamId(String teamId) {
        return teamId == null || teamId.isBlank();
    }

    private static boolean isPlaceholderTeamName(String name) {
        return name != null && PLACEHOLDER_TEAM.matcher(name.toLowerCase(Locale.ROOT)).matches();
    }

    // ------------------------------------------------------------------
    // Duplicate suppression (conservative, identity-based)
    // ------------------------------------------------------------------

    /**
     * Collapses only unambiguous same-provider duplicates of one real fixture.
     *
     * <p>Records are grouped by the hard identity key {@code (provider, sorted
     * canonical team pair, exact scheduled instant)} and a group is collapsed
     * only when every member additionally agrees with the group's
     * representative on series text, format, gender/category and India
     * category — where a missing value on either side counts as agreement, but
     * two different non-missing values never do. Cross-provider records,
     * different competitions, different formats (e.g. Test vs ODI), women's vs
     * men's fixtures, and genuine double-headers at different start times are
     * therefore always preserved as distinct candidates.</p>
     */
    public static List<FeaturedCandidate> suppressDuplicates(List<FeaturedCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Map<String, List<FeaturedCandidate>> hardGroups = new LinkedHashMap<>();
        for (FeaturedCandidate candidate : candidates) {
            hardGroups.computeIfAbsent(hardIdentityKey(candidate), key -> new ArrayList<>()).add(candidate);
        }

        List<FeaturedCandidate> representatives = new ArrayList<>();
        for (List<FeaturedCandidate> group : hardGroups.values()) {
            List<FeaturedCandidate> ordered = new ArrayList<>(group);
            ordered.sort(REPRESENTATIVE_PREFERENCE);
            List<FeaturedCandidate> remaining = new ArrayList<>(ordered);
            while (!remaining.isEmpty()) {
                FeaturedCandidate seed = remaining.remove(0);
                representatives.add(seed);
                remaining.removeIf(member -> isSameFixtureVariant(seed, member));
            }
        }
        return representatives;
    }

    private static String hardIdentityKey(FeaturedCandidate candidate) {
        List<String> teamIds = new ArrayList<>(2);
        if (candidate.homeTeamId() != null && !candidate.homeTeamId().isBlank()) {
            teamIds.add(candidate.homeTeamId().trim());
        }
        if (candidate.awayTeamId() != null && !candidate.awayTeamId().isBlank()) {
            teamIds.add(candidate.awayTeamId().trim());
        }
        teamIds.sort(String::compareTo);
        String start = candidate.scheduledAt() == null
                ? "null"
                : candidate.scheduledAt().toInstant().toString();
        return safe(candidate.provider()) + "|" + teamIds + "|" + start;
    }

    private static boolean isSameFixtureVariant(FeaturedCandidate seed, FeaturedCandidate other) {
        return compatibleDimension(seed.series(), other.series())
                && compatibleFormat(seed.format(), other.format())
                && compatibleDimension(seed.category(), other.category())
                && compatibleDimension(seed.indiaCategory(), other.indiaCategory());
    }

    private static boolean compatibleDimension(String a, String b) {
        String left = normalizeDimension(a);
        String right = normalizeDimension(b);
        return left == null || right == null || left.equals(right);
    }

    private static boolean compatibleFormat(CricketMatchFormat a, CricketMatchFormat b) {
        return a == null || b == null || a == b;
    }

    /** {@code null} when the classification value is missing/unknown rather than a distinct value. */
    private static String normalizeDimension(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "UNKNOWN".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Deterministic representative preference inside one duplicate group. */
    private static final Comparator<FeaturedCandidate> REPRESENTATIVE_PREFERENCE = Comparator
            .comparing((FeaturedCandidate c) -> c.format() == null)                 // non-null format first
            .thenComparing(c -> c.seriesId() == null || c.seriesId().isBlank())     // linked series first
            .thenComparing(c -> c.venue() == null || c.venue().isBlank())           // venue first
            .thenComparing(c -> !"BIGBALLS".equalsIgnoreCase(safe(c.primaryProvider())))
            .thenComparing(c -> c.createdAt() == null ? Instant.MAX : c.createdAt())
            .thenComparing(FeaturedCandidate::matchId);

    // ------------------------------------------------------------------
    // Tier assignment
    // ------------------------------------------------------------------

    private static boolean isIndiaSeniorInternational(FeaturedCandidate c) {
        return c.indiaMatch()
                && ("MENS_INTERNATIONAL".equalsIgnoreCase(safe(c.indiaCategory()))
                || "WOMENS_INTERNATIONAL".equalsIgnoreCase(safe(c.indiaCategory())));
    }

    static boolean isMajorInternationalTournamentSeries(String series, String scope) {
        if (!"INTERNATIONAL".equalsIgnoreCase(safe(scope)) || series == null || series.isBlank()) {
            return false;
        }
        String lower = series.toLowerCase(Locale.ROOT);
        return MAJOR_TOURNAMENT_SERIES.matcher(lower).matches()
                && !QUALIFIER_SERIES.matcher(lower).matches();
    }

    /**
     * Reliable evidence that a fixture is a women's match. Only explicit gender
     * words count; a bare format keyword (T20/ODI/etc.) is never evidence, so an
     * uncertain {@code UNKNOWN} row is not re-classified without support.
     */
    public static boolean hasWomensEvidence(String text) {
        return text != null && WOMENS_EVIDENCE_PATTERN.matcher(text).find();
    }

    private static boolean isWomensInternational(FeaturedCandidate c) {
        if (!"INTERNATIONAL".equalsIgnoreCase(safe(c.scope()))) {
            return false;
        }
        if ("WOMENS".equalsIgnoreCase(safe(c.category()))) {
            return true;
        }
        // Evidence-based fallback: allow an INTERNATIONAL fixture whose team
        // names explicitly carry a women's marker, even when the stored category
        // was never resolved. Uncertain rows without such evidence stay put.
        return hasWomensEvidence(c.homeTeamName()) || hasWomensEvidence(c.awayTeamName());
    }

    private static boolean isYouthOrATeamInternational(FeaturedCandidate c) {
        if ("YOUTH_U19".equalsIgnoreCase(safe(c.indiaCategory()))
                || "INDIA_A".equalsIgnoreCase(safe(c.indiaCategory()))) {
            return true;
        }
        if (!"INTERNATIONAL".equalsIgnoreCase(safe(c.scope()))) {
            return false;
        }
        return isYouthOrATeamAgeGroup(c.homeTeamAgeGroup()) || isYouthOrATeamAgeGroup(c.awayTeamAgeGroup());
    }

    private static boolean isYouthOrATeamAgeGroup(String ageGroup) {
        return "U19".equalsIgnoreCase(safe(ageGroup)) || "A_TEAM".equalsIgnoreCase(safe(ageGroup));
    }

    private static boolean isVerifiedFinalOrSemi(FeaturedCandidate c) {
        return STAGE_FINAL.equalsIgnoreCase(safe(c.verifiedStage()))
                || STAGE_SEMI_FINAL.equalsIgnoreCase(safe(c.verifiedStage()));
    }

    private static boolean isVerifiedKnockout(FeaturedCandidate c) {
        return STAGE_KNOCKOUT.equalsIgnoreCase(safe(c.verifiedStage()));
    }

    // ------------------------------------------------------------------
    // Timing bonus
    // ------------------------------------------------------------------

    private static int timingBonus(CricketMatchStatus effectiveStatus,
                                   OffsetDateTime scheduledAt,
                                   Instant now) {
        if (isActiveStatus(effectiveStatus)) {
            return BONUS_LIVE_NOW;
        }
        if (scheduledAt == null) {
            return BONUS_FAR;
        }
        Duration until = Duration.between(now, scheduledAt.toInstant());
        if (!until.isNegative()) {
            if (until.compareTo(STARTING_SOON_WINDOW) <= 0) {
                return BONUS_STARTING_SOON;
            }
            if (until.compareTo(Duration.ofHours(6)) <= 0) {
                return BONUS_WITHIN_6H;
            }
            if (until.compareTo(Duration.ofHours(24)) <= 0) {
                return BONUS_WITHIN_24H;
            }
            if (until.compareTo(Duration.ofHours(72)) <= 0) {
                return BONUS_WITHIN_72H;
            }
            if (until.compareTo(Duration.ofDays(7)) <= 0) {
                return BONUS_WITHIN_7D;
            }
            if (until.compareTo(Duration.ofDays(14)) <= 0) {
                return BONUS_WITHIN_14D;
            }
            return BONUS_FAR;
        }
        // Start passed but still SCHEDULED within the overdue grace.
        return BONUS_AWAITING_CONFIRMATION;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /**
     * Verified lifecycle for an eligible candidate. The start timestamp alone
     * never produces {@link FeaturedLifecycle#LIVE_NOW}; only a verified active
     * backend status does.
     */
    public static FeaturedLifecycle resolveLifecycle(CricketMatchStatus effectiveStatus,
                                                     OffsetDateTime scheduledAt,
                                                     Instant now) {
        if (effectiveStatus == null || scheduledAt == null) {
            return null;
        }
        if (isActiveStatus(effectiveStatus)) {
            return FeaturedLifecycle.LIVE_NOW;
        }
        if (effectiveStatus == CricketMatchStatus.SCHEDULED) {
            if (!scheduledAt.toInstant().isAfter(now)) {
                return FeaturedLifecycle.AWAITING_CONFIRMATION;
            }
            if (Duration.between(now, scheduledAt.toInstant()).compareTo(STARTING_SOON_WINDOW) <= 0) {
                return FeaturedLifecycle.STARTING_SOON;
            }
            return FeaturedLifecycle.UPCOMING;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Scoring + ordering
    // ------------------------------------------------------------------

    /**
     * Filters eligible candidates, suppresses conservative duplicates, scores
     * every survivor, and returns them ordered by the approved tie-breaking
     * chain (score desc → importance desc → earliest start → match id asc).
     */
    public static List<RankedFeaturedCandidate> rankCandidates(List<FeaturedCandidate> candidates,
                                                               Instant now) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<RankedFeaturedCandidate> ranked = new ArrayList<>();
        for (FeaturedCandidate candidate : suppressDuplicates(candidates)) {
            if (!isEligible(candidate, now)) {
                continue;
            }
            RankedFeaturedCandidate scored = score(candidate, now);
            if (scored != null) {
                // Defensive: eligibility already gates unclassified scopes, so a
                // null score here would indicate a ranker/eligibility mismatch.
                ranked.add(scored);
            }
        }
        ranked.sort(RANKED_ORDER);
        return List.copyOf(ranked);
    }

    /**
     * Re-scores one already-selected candidate at response time so the returned
     * timing bonus and lifecycle state always agree with the current clock,
     * even when the selection itself was served from the short-lived featured
     * cache. Returns {@code null} when the candidate is no longer eligible.
     */
    public static RankedFeaturedCandidate rescore(FeaturedCandidate candidate, Instant now) {
        if (candidate == null || !isEligible(candidate, now)) {
            return null;
        }
        return score(candidate, now);
    }

    private static RankedFeaturedCandidate score(FeaturedCandidate candidate, Instant now) {
        int timingBonus = timingBonus(candidate.effectiveStatus(), candidate.scheduledAt(), now);
        int tierWeight;
        String tierCode;
        if (isIndiaSeniorInternational(candidate)) {
            tierWeight = WEIGHT_INDIA_SENIOR_INTERNATIONAL;
            tierCode = TIER_INDIA_SENIOR_INTERNATIONAL;
        } else if (isVerifiedFinalOrSemi(candidate)) {
            tierWeight = WEIGHT_VERIFIED_FINAL_OR_SEMI_FINAL;
            tierCode = TIER_VERIFIED_FINAL_OR_SEMI_FINAL;
        } else if (isVerifiedKnockout(candidate)) {
            tierWeight = WEIGHT_VERIFIED_TOURNAMENT_KNOCKOUT;
            tierCode = TIER_VERIFIED_TOURNAMENT_KNOCKOUT;
        } else if (isMajorInternationalTournamentSeries(candidate.series(), candidate.scope())) {
            tierWeight = WEIGHT_MAJOR_INTERNATIONAL_TOURNAMENT;
            tierCode = TIER_MAJOR_INTERNATIONAL_TOURNAMENT;
        } else if (isWomensInternational(candidate)) {
            tierWeight = WEIGHT_WOMENS_INTERNATIONAL;
            tierCode = TIER_WOMENS_INTERNATIONAL;
        } else if (isYouthOrATeamInternational(candidate)) {
            tierWeight = WEIGHT_U19_OR_A_TEAM_INTERNATIONAL;
            tierCode = TIER_U19_OR_A_TEAM_INTERNATIONAL;
        } else if ("INTERNATIONAL".equalsIgnoreCase(safe(candidate.scope()))) {
            tierWeight = WEIGHT_OTHER_INTERNATIONAL;
            tierCode = TIER_OTHER_INTERNATIONAL;
        } else if ("DOMESTIC".equalsIgnoreCase(safe(candidate.scope()))
                || "FRANCHISE".equalsIgnoreCase(safe(candidate.scope()))) {
            tierWeight = WEIGHT_VERIFIED_DOMESTIC_FRANCHISE;
            tierCode = TIER_VERIFIED_DOMESTIC_FRANCHISE;
        } else {
            // Guard: eligibility already rejects these; never score an unclassified row.
            return null;
        }

        int score = tierWeight + timingBonus;
        FeaturedLifecycle lifecycle = resolveLifecycle(
                candidate.effectiveStatus(), candidate.scheduledAt(), now);
        return new RankedFeaturedCandidate(
                candidate,
                new FeaturedRanking(tierCode, tierWeight, timingBonus, score, explanation(candidate, tierCode, now)),
                lifecycle);
    }

    /** Strict approved tie-breaking chain: score desc → importance desc → earliest start → id asc. */
    private static final Comparator<RankedFeaturedCandidate> RANKED_ORDER = (a, b) -> {
        int byScore = Integer.compare(b.ranking().score(), a.ranking().score());
        if (byScore != 0) {
            return byScore;
        }
        int byTier = Integer.compare(b.ranking().tierWeight(), a.ranking().tierWeight());
        if (byTier != 0) {
            return byTier;
        }
        int byStart = a.candidate().scheduledAt().toInstant()
                .compareTo(b.candidate().scheduledAt().toInstant());
        if (byStart != 0) {
            return byStart;
        }
        return safe(a.candidate().matchId()).compareTo(safe(b.candidate().matchId()));
    };

    // ------------------------------------------------------------------
    // Explanation (verified facts only)
    // ------------------------------------------------------------------

    private static String explanation(FeaturedCandidate candidate, String tierCode, Instant now) {
        String tierLabel = switch (tierCode) {
            case TIER_INDIA_SENIOR_INTERNATIONAL -> "India senior international";
            case TIER_MAJOR_INTERNATIONAL_TOURNAMENT -> "Major international tournament";
            case TIER_VERIFIED_FINAL_OR_SEMI_FINAL -> "Verified tournament final/semi-final";
            case TIER_VERIFIED_TOURNAMENT_KNOCKOUT -> "Verified tournament knockout";
            case TIER_WOMENS_INTERNATIONAL -> "Women's international";
            case TIER_U19_OR_A_TEAM_INTERNATIONAL -> "U19/A-team international";
            case TIER_OTHER_INTERNATIONAL -> "International fixture";
            case TIER_VERIFIED_DOMESTIC_FRANCHISE -> "Verified domestic/franchise fixture";
            default -> "Featured fixture";
        };
        String fixture = candidate.headline() == null || candidate.headline().isBlank()
                ? "Match " + candidate.matchId()
                : candidate.headline().trim();
        return tierLabel + " — " + fixture + "; " + timingPhrase(candidate, now)
                + "; verified " + candidate.effectiveStatus().name();
    }

    private static String timingPhrase(FeaturedCandidate candidate, Instant now) {
        if (isActiveStatus(candidate.effectiveStatus())) {
            return "in progress now";
        }
        Duration until = Duration.between(now, candidate.scheduledAt().toInstant());
        if (!until.isNegative()) {
            return "starts in " + humanDuration(until);
        }
        return "start time passed, awaiting live confirmation";
    }

    private static String humanDuration(Duration duration) {
        long days = duration.toDays();
        long hours = duration.toHours() % 24;
        long minutes = duration.toMinutes() % 60;
        StringBuilder builder = new StringBuilder();
        if (days > 0) {
            builder.append(days).append("d ");
        }
        if (hours > 0 || days > 0) {
            builder.append(hours).append("h ");
        }
        builder.append(minutes).append("m");
        return builder.toString().trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
