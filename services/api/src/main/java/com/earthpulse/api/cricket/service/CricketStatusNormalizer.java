package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.scheduler.CricketLivePhase;
import com.earthpulse.api.cricket.scheduler.CricketPhaseDetector;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Single authoritative normalizer for provider match status, phase, and result
 * precedence. Separates raw provider labels from normalized application state.
 */
public final class CricketStatusNormalizer {

    private static final Pattern ABANDON_PATTERN = Pattern.compile(".*\\b(abandoned|abandon|washed\\s+out)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CANCEL_PATTERN = Pattern.compile(".*\\b(cancelled|canceled|cancel)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern POSTPONE_PATTERN = Pattern.compile(".*\\b(postponed|postpone)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern NO_RESULT_PATTERN = Pattern.compile(".*\\bno[_\\s]+result\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern COMPLETED_STATUS_PATTERN = Pattern.compile(
            ".*\\b(completed|complete|finished|finish|ended|result|match\\s+over|closed)\\b.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern COMPLETED_PROSE_PATTERN = Pattern.compile(
            ".*\\b(completed|complete|finished|finish|ended|match\\s+over)\\b.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern INNINGS_BREAK_PATTERN = Pattern.compile(".*\\b(innings\\s*break|between\\s+innings)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern INTERRUPTED_PATTERN = Pattern.compile(".*\\b(interrupted|play\\s+suspended|suspended)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern DELAYED_PATTERN = Pattern.compile(".*\\b(delayed|delay|rain\\s+delay|weather\\s+delay|wet\\s+outfield|bad\\s+light)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern STUMPS_PATTERN = Pattern.compile(".*\\b(stumps|end\\s+of\\s+day|close\\s+of\\s+play)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SCHEDULED_PATTERN = Pattern.compile(".*\\b(scheduled|upcoming|not\\s+started|fixture|pre\\s*match|tbp)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LIVE_PATTERN = Pattern.compile(".*\\b(live|in\\s*play|inprogress|in\\s+progress|ongoing|tea|lunch)\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private CricketStatusNormalizer() {
    }

    public record NormalizedStatus(
            CricketMatchStatus status,
            CricketLivePhase phase,
            String rawProviderStatus,
            String reason) {
    }

    /**
     * Resolves an incoming provider status update while protecting any verified
     * terminal status from reverting to LIVE/SCHEDULED. Missing or unrecognized
     * inputs never default to {@link CricketMatchStatus#LIVE}.
     */
    public static NormalizedStatus resolveIncoming(String rawStatus,
                                                   String descriptionText,
                                                   String scoreResultText,
                                                   OffsetDateTime scheduledAt,
                                                   CricketMatchStatus existingStatus) {
        String rawTrimmed = rawStatus == null ? null : rawStatus.trim();
        CricketMatchStatus parsed = parseRaw(rawStatus, descriptionText, scoreResultText);

        // Terminal states cannot revert via stale non-terminal incoming status.
        if (existingStatus != null && existingStatus.isTerminal()) {
            if (parsed != null && parsed.isTerminal()) {
                return new NormalizedStatus(parsed, CricketLivePhase.COMPLETED, rawTrimmed, "terminal_update");
            }
            return new NormalizedStatus(existingStatus, CricketLivePhase.COMPLETED, rawTrimmed,
                    "terminal_protected_against_" + (parsed == null ? "missing" : parsed.name().toLowerCase(Locale.ROOT)));
        }

        if (parsed != null) {
            CricketLivePhase phase = resolvePhase(parsed, rawStatus, combinedText(descriptionText, scoreResultText));
            return new NormalizedStatus(parsed, phase, rawTrimmed, "provider_normalized");
        }

        // Unrecognized or missing status: NEVER default to LIVE.
        if (existingStatus != null && existingStatus != CricketMatchStatus.UNKNOWN) {
            return new NormalizedStatus(existingStatus,
                    CricketPhaseDetector.fromStatus(existingStatus.name()),
                    rawTrimmed,
                    "preserved_existing_valid_status");
        }

        // If scheduled start is strictly in the future and no active evidence exists, keep UNKNOWN vs SCHEDULED?
        // Only infer SCHEDULED if explicitly future start time with no score; otherwise honest UNKNOWN.
        if (scheduledAt != null && scheduledAt.isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            return new NormalizedStatus(CricketMatchStatus.UNKNOWN, CricketLivePhase.NOT_STARTED,
                    rawTrimmed, "missing_status_never_live");
        }
        return new NormalizedStatus(CricketMatchStatus.UNKNOWN, CricketLivePhase.NOT_STARTED,
                rawTrimmed, "missing_status_never_live");
    }

    /**
     * Parses raw provider status and report/result text without inventing LIVE
     * when inputs are missing or unrecognized.
     */
    public static CricketMatchStatus parseRaw(String rawStatus, String descriptionText, String scoreResultText) {
        String combinedResult = combinedText(descriptionText, scoreResultText);
        String all = combinedText(rawStatus, combinedResult);
        if (all.isBlank()) {
            return null;
        }

        // Priority 1: Explicit terminal closures always win over stale LIVE indicators.
        if (ABANDON_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.ABANDONED;
        }
        if (CANCEL_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.CANCELLED;
        }
        if (POSTPONE_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.POSTPONED;
        }
        if (NO_RESULT_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.NO_RESULT;
        }
        if (CricketPhaseDetector.isCompletedResultText(all)
                || (rawStatus != null && COMPLETED_STATUS_PATTERN.matcher(rawStatus).matches())
                || COMPLETED_PROSE_PATTERN.matcher(combinedResult).matches()) {
            return CricketMatchStatus.COMPLETED;
        }

        // Priority 2: Not started / scheduled in status or description (beats generic fallback)
        if ((rawStatus != null && SCHEDULED_PATTERN.matcher(rawStatus).matches())
                || (descriptionText != null && SCHEDULED_PATTERN.matcher(descriptionText).matches()
                && !LIVE_PATTERN.matcher(descriptionText).matches())) {
            return CricketMatchStatus.SCHEDULED;
        }

        // Priority 3: Specific active-play pause/interruption sub-states
        if (INNINGS_BREAK_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.INNINGS_BREAK;
        }
        if (INTERRUPTED_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.INTERRUPTED;
        }
        if (DELAYED_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.DELAYED;
        }
        if (STUMPS_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.STUMPS;
        }

        // Priority 4: Live play indicators
        if (LIVE_PATTERN.matcher(all).matches()) {
            return CricketMatchStatus.LIVE;
        }

        return null;
    }

    /**
     * Computes effective status + phase from already-persisted DB columns and
     * score result text using the same precedence rules.
     */
    public static NormalizedStatus normalizeStored(String storedStatus,
                                                   String storedPhase,
                                                   CricketScore score) {
        String resultText = score == null ? null : score.result();
        CricketMatchStatus fromCol = CricketMatchStatus.fromStored(storedStatus, storedPhase);

        if (fromCol.isTerminal()) {
            return new NormalizedStatus(fromCol, CricketLivePhase.COMPLETED, storedStatus, "stored_terminal");
        }

        // Inspect stored result/phase for un-repaired terminal closures or sub-states
        CricketMatchStatus fromResult = parseRaw(null, storedPhase, resultText);
        if (fromResult != null && fromResult.isTerminal()) {
            return new NormalizedStatus(fromResult, CricketLivePhase.COMPLETED, storedStatus, "result_overrides_stale_status");
        }
        if (storedPhase != null && "COMPLETED".equalsIgnoreCase(storedPhase.trim())) {
            return new NormalizedStatus(CricketMatchStatus.COMPLETED, CricketLivePhase.COMPLETED, storedStatus, "completed_phase");
        }
        if (fromCol == CricketMatchStatus.LIVE && storedPhase != null) {
            String upperPhase = storedPhase.trim().toUpperCase(Locale.ROOT);
            switch (upperPhase) {
                case "STUMPS" -> {
                    return new NormalizedStatus(CricketMatchStatus.STUMPS, CricketLivePhase.STUMPS, storedStatus, "stored_stumps");
                }
                case "INNINGS_BREAK" -> {
                    return new NormalizedStatus(CricketMatchStatus.INNINGS_BREAK, CricketLivePhase.INNINGS_BREAK, storedStatus, "stored_innings_break");
                }
                case "RAIN_DELAY" -> {
                    return new NormalizedStatus(CricketMatchStatus.DELAYED, CricketLivePhase.RAIN_DELAY, storedStatus, "stored_rain_delay");
                }
                default -> {
                }
            }
        }
        CricketLivePhase phase = storedPhase != null && !storedPhase.isBlank()
                ? parsePhaseOrDefault(storedPhase, CricketPhaseDetector.fromStatus(fromCol.name()))
                : CricketPhaseDetector.fromStatus(fromCol.name());
        return new NormalizedStatus(fromCol, phase, storedStatus, "stored");
    }

    private static CricketLivePhase resolvePhase(CricketMatchStatus status, String rawStatus, String text) {
        if (status == null || status == CricketMatchStatus.UNKNOWN || status == CricketMatchStatus.SCHEDULED) {
            return CricketLivePhase.NOT_STARTED;
        }
        if (status.isTerminal()) {
            return CricketLivePhase.COMPLETED;
        }
        CricketLivePhase fallback = switch (status) {
            case INNINGS_BREAK -> CricketLivePhase.INNINGS_BREAK;
            case DELAYED, INTERRUPTED -> CricketLivePhase.RAIN_DELAY;
            case STUMPS -> CricketLivePhase.STUMPS;
            case LIVE -> CricketLivePhase.LIVE;
            default -> CricketLivePhase.NOT_STARTED;
        };
        return CricketPhaseDetector.detect(rawStatus, text, fallback);
    }

    private static CricketLivePhase parsePhaseOrDefault(String storedPhase, CricketLivePhase fallback) {
        try {
            return CricketLivePhase.valueOf(storedPhase.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static String combinedText(String a, String b) {
        String sa = a == null ? "" : a.trim();
        String sb = b == null ? "" : b.trim();
        if (sa.isEmpty()) {
            return sb;
        }
        if (sb.isEmpty()) {
            return sa;
        }
        return sa + " " + sb;
    }
}
