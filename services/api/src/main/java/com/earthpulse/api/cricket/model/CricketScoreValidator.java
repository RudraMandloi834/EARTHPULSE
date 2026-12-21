package com.earthpulse.api.cricket.model;

import java.util.regex.Pattern;

/**
 * Defence-in-depth validation/sanitization for provider-supplied cricket
 * scores and result strings. Invalid values are dropped (set to null) rather
 * than surfaced or silently coerced; nothing is ever invented.
 */
public final class CricketScoreValidator {

    private static final Pattern OVERS_PATTERN = Pattern.compile("^\\d+(?:\\.[0-5])?$");
    private static final int MAX_RESULT_LENGTH = 500;
    private static final int MAX_WICKETS = 10;

    private CricketScoreValidator() {
    }

    /** True when a score has at least one usable field after validation. */
    public static boolean hasUsableData(CricketScore score) {
        if (score == null) {
            return false;
        }
        return validRuns(score.total()) != null
                || validRuns(score.homeScore()) != null
                || validRuns(score.awayScore()) != null
                || validResult(score.result()) != null;
    }

    /**
     * Returns a validated copy with only trustworthy fields retained. If no
     * usable score field remains, returns null instead of a blank placeholder.
     */
    public static CricketScore sanitize(CricketScore score) {
        if (score == null) {
            return null;
        }
        CricketScore cleaned = new CricketScore(
                validOvers(score.overs()),
                validRuns(score.total()),
                validWickets(score.wickets()),
                validResult(score.result()),
                validRuns(score.homeScore()),
                validRuns(score.awayScore()));
        return hasUsableData(cleaned) ? cleaned : null;
    }

    public static Integer validRuns(Integer runs) {
        return runs != null && runs >= 0 ? runs : null;
    }

    public static Integer validWickets(Integer wickets) {
        return wickets != null && wickets >= 0 && wickets <= MAX_WICKETS ? wickets : null;
    }

    public static String validOvers(String overs) {
        if (overs == null) {
            return null;
        }
        String trimmed = overs.trim();
        if (trimmed.isEmpty() || !OVERS_PATTERN.matcher(trimmed).matches()) {
            return null;
        }
        return trimmed;
    }

    public static String validResult(String result) {
        if (result == null) {
            return null;
        }
        String cleaned = result.replaceAll("[\\p{Cntrl}\\u0000-\\u001F\\u007F]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > MAX_RESULT_LENGTH
                ? cleaned.substring(0, MAX_RESULT_LENGTH).trim()
                : cleaned;
    }
}
