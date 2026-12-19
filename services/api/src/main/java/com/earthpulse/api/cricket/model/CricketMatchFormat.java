package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalized cricket match formats.
 *
 * <p>Format parsing separates T20 from T20I and never infers international
 * status from format alone unless the provider explicitly marks it (e.g.
 * {@code T20I}, {@code One Day International}). Unknown non-empty formats
 * can be diagnosed with {@link #normalize(String, String)} while keeping the
 * original raw string for logging/audit.</p>
 */
public enum CricketMatchFormat {
    TEST("Test"),
    ODI("ODI"),
    T20("T20"),
    T20I("T20I"),
    FIRST_CLASS("First-Class"),
    LIST_A("List A"),
    T10("T10"),
    THE_HUNDRED("The Hundred"),
    DOMESTIC_T20("Domestic T20"),
    UNKNOWN("Unknown");

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern WORD_T20I = Pattern.compile(".*\\b(t20i|it20|wt20i)\\b.*");
    private static final Pattern WORD_T20 = Pattern.compile(".*\\b(t20|twenty\\s*20|twenty20)\\b.*");
    private static final Pattern WORD_T10 = Pattern.compile(".*\\b(t10|10 over|10 overs)\\b.*");
    private static final Pattern WORD_ODI = Pattern.compile(".*\\b(odi|odm)\\b.*");
    private static final Pattern WORD_LIST_A = Pattern.compile(".*\\b(list a|50 over|50 overs|one day cup)\\b.*");
    private static final Pattern WORD_FIRST_CLASS = Pattern.compile(".*\\b(first class|fc|4 day|four day)\\b.*");
    private static final Pattern WORD_TEST = Pattern.compile(".*\\b(test|test cricket|test match|tests)\\b.*");
    private static final Pattern WORD_HUNDRED = Pattern.compile(".*\\b(the hundred|100 ball|hundred)\\b.*");

    private final String value;

    CricketMatchFormat(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    /**
     * Parses a known format or alias into a normalized {@link CricketMatchFormat}.
     * Returns {@code null} for null, blank, or unrecognized input (use
     * {@link #normalize(String, String)} when an explicit non-blank provider
     * format should fall back to {@link #UNKNOWN}).
     */
    @JsonCreator
    public static CricketMatchFormat from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String compact = normalizeTokens(value);
        if (compact.isEmpty()) {
            return null;
        }

        // Exact canonical enum names or JSON labels first
        for (CricketMatchFormat candidate : values()) {
            if (compact.equals(normalizeTokens(candidate.name()))
                    || compact.equals(normalizeTokens(candidate.value))) {
                return candidate;
            }
        }

        if (compact.equals("unknown") || compact.equals("unclassified")
                || compact.equals("other") || compact.equals("n a") || compact.equals("na")) {
            return UNKNOWN;
        }

        // T20I must be evaluated strictly before generic T20 so they are never confused.
        if (WORD_T20I.matcher(compact).matches()
                || compact.equals("t20 international")
                || compact.equals("t20i cricket")
                || compact.equals("twenty20 international")
                || compact.equals("twenty 20 international")
                || compact.contains("t20 international")
                || compact.contains("twenty20 international")
                || compact.contains("twenty 20 international")) {
            return T20I;
        }

        if (compact.equals("domestic t20") || compact.equals("dom t20")
                || compact.contains("domestic t20")) {
            return DOMESTIC_T20;
        }

        if (WORD_HUNDRED.matcher(compact).matches()) {
            return THE_HUNDRED;
        }

        if (WORD_T10.matcher(compact).matches()) {
            return T10;
        }

        if (WORD_T20.matcher(compact).matches() || compact.equals("t20 cricket")) {
            return T20;
        }

        if (compact.contains("one day international") || compact.contains("one day intl")
                || compact.equals("odi cricket") || WORD_ODI.matcher(compact).matches()) {
            return ODI;
        }

        if (WORD_LIST_A.matcher(compact).matches()) {
            return LIST_A;
        }

        if (compact.contains("one day")) {
            return ODI;
        }

        if (WORD_FIRST_CLASS.matcher(compact).matches()) {
            return FIRST_CLASS;
        }

        if (WORD_TEST.matcher(compact).matches()) {
            return TEST;
        }

        return null;
    }

    /**
     * Resolves an explicit provider format first, falling back to secondary
     * context (such as series/league name) if needed. Returns {@link #UNKNOWN}
     * when a non-blank explicit format string was supplied but unrecognized,
     * preserving the original raw string for diagnostics.
     */
    public static NormalizedFormat normalize(String explicitFormat, String context) {
        String raw = explicitFormat == null ? null : explicitFormat.trim();
        CricketMatchFormat parsed = from(explicitFormat);
        if (parsed != null && parsed != UNKNOWN) {
            return new NormalizedFormat(parsed, raw);
        }
        CricketMatchFormat contextParsed = from(context);
        if (contextParsed != null && contextParsed != UNKNOWN) {
            return new NormalizedFormat(contextParsed, raw != null && !raw.isEmpty() ? raw : context);
        }
        if (parsed == UNKNOWN || (raw != null && !raw.isEmpty())) {
            return new NormalizedFormat(UNKNOWN, raw);
        }
        return new NormalizedFormat(null, null);
    }

    private static String normalizeTokens(String value) {
        return NON_ALNUM.matcher(value.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    public record NormalizedFormat(CricketMatchFormat format, String rawProviderFormat) {
    }
}
