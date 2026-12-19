package com.earthpulse.api.cricket.scheduler;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Maps provider status/report text to a compact observed phase. Unknown text is
 * deliberately not guessed beyond the supplied fallback.
 */
public final class CricketPhaseDetector {

    private static final Pattern TERMINAL_MARGIN_RESULT =
            Pattern.compile(".*\\b(won|lost|defeated)\\s+by\\b.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TERMINAL_CLOSURE_RESULT =
            Pattern.compile(
                    ".*\\b(match\\s+drawn|test\\s+drawn|series\\s+drawn|drawn|match\\s+tied|game\\s+tied|series\\s+tied|tied|match\\s+over|match\\s+ended|no\\s+result|abandoned|washed\\s+out|cancelled|canceled|postponed|walkover|forfeit|forfeited)\\b.*",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private CricketPhaseDetector() {
    }

    public static CricketLivePhase detect(String status, String text, CricketLivePhase fallback) {
        String statusText = status == null ? "" : status.toLowerCase(Locale.ROOT);
        String combined = ((status == null ? "" : status) + " " + (text == null ? "" : text))
                .toLowerCase(Locale.ROOT);
        if (combined.isBlank()) {
            return fallback;
        }
        if (containsAny(statusText, "completed", "complete", "finished", "finish", "result", "ended",
                "abandoned", "abandon", "cancelled", "canceled", "postponed", "no result")
                || isCompletedResultText(combined)) {
            return CricketLivePhase.COMPLETED;
        }
        if (containsAny(statusText, "not started", "scheduled", "upcoming")) {
            return CricketLivePhase.NOT_STARTED;
        }
        if (containsAny(combined, "rain", "weather delay", "delayed by weather", "rain delay",
                "delayed", "interrupted", "play suspended", "wet outfield", "bad light")) {
            return CricketLivePhase.RAIN_DELAY;
        }
        if (containsAny(combined, "tea break", "tea interval", "tea")) {
            return CricketLivePhase.TEA;
        }
        if (containsAny(combined, "lunch break", "lunch interval", "lunch")) {
            return CricketLivePhase.LUNCH;
        }
        if (containsAny(combined, "stumps", "end of day", "close of play")) {
            return CricketLivePhase.STUMPS;
        }
        if (containsAny(combined, "innings break", "between innings", "interval", "break")) {
            return CricketLivePhase.INNINGS_BREAK;
        }
        if (containsAny(combined, "completed", "complete", "finished", "finish", "result", "ended")
                || isCompletedResultText(combined)) {
            return CricketLivePhase.COMPLETED;
        }
        if (containsAny(combined, "not started", "scheduled", "upcoming")) {
            return CricketLivePhase.NOT_STARTED;
        }
        if (containsAny(combined, "live", "in play", "inprogress", "in progress")) {
            return CricketLivePhase.LIVE;
        }
        return fallback;
    }

    public static CricketLivePhase fromStatus(String status) {
        if (status == null) {
            return CricketLivePhase.NOT_STARTED;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "LIVE" -> CricketLivePhase.LIVE;
            case "INNINGS_BREAK" -> CricketLivePhase.INNINGS_BREAK;
            case "DELAYED", "INTERRUPTED" -> CricketLivePhase.RAIN_DELAY;
            case "STUMPS" -> CricketLivePhase.STUMPS;
            case "COMPLETED", "ABANDONED", "CANCELLED", "POSTPONED", "NO_RESULT" -> CricketLivePhase.COMPLETED;
            default -> CricketLivePhase.NOT_STARTED;
        };
    }

    /**
     * Terminal result prose such as "Sri Lanka U19 won by 89 runs",
     * "Match tied", "Match drawn", "Match Over", "No result", "Abandoned"
     * indicates a completed/closed match even when a stale provider status
     * still says LIVE. In-play chase prose ("need 10 runs to win") must not match.
     */
    public static boolean isCompletedResultText(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return TERMINAL_MARGIN_RESULT.matcher(text).matches()
                || TERMINAL_CLOSURE_RESULT.matcher(text).matches();
    }

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (Pattern.compile("\\b" + Pattern.quote(needle) + "\\b").matcher(value).find()) {
                return true;
            }
        }
        return false;
    }
}
