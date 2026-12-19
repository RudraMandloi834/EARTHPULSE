package com.earthpulse.api.cricket.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Name normalisation used for provider-to-provider player matching.
 *
 * <p>Normalisation only makes two spellings comparable; it never decides that
 * two records are the same person. A match still has to be corroborated by a
 * second verified identifier (date of birth or team) before two provider
 * records are merged onto one canonical player.</p>
 */
public final class CricketPlayerNameNormalizer {

    private CricketPlayerNameNormalizer() {
    }

    /**
     * Case-, punctuation- and diacritic-insensitive form of a player name.
     * {@code "Rohit Sharma"} and {@code "rohit  sharma"} normalise to the same
     * value; {@code "Sharma, Rohit"} is reordered to {@code "rohit sharma"}.
     */
    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^\\p{L}\\p{N}\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
        if (cleaned.isEmpty()) {
            return "";
        }
        if (cleaned.contains(",")) {
            String[] parts = cleaned.split(",", 2);
            String last = parts[0].trim();
            String first = parts[1].trim();
            if (!last.isEmpty() && !first.isEmpty()) {
                cleaned = first + " " + last;
            }
        }
        return cleaned.replaceAll("\\s+", " ").trim();
    }

    /** True when both names normalise to the same non-empty value. */
    public static boolean sameName(String left, String right) {
        String a = normalize(left);
        String b = normalize(right);
        return !a.isEmpty() && a.equals(b);
    }

    /**
     * Surname plus first initial, used only to shortlist candidates. It is
     * deliberately ambiguous and therefore never used on its own to merge two
     * records.
     */
    public static String surnameWithInitial(String value) {
        String normalized = normalize(value);
        if (normalized.isEmpty()) {
            return "";
        }
        String[] tokens = normalized.split(" ");
        if (tokens.length < 2) {
            return normalized;
        }
        List<String> parts = new ArrayList<>();
        parts.add(tokens[0]);
        parts.add(tokens[tokens.length - 1]);
        return String.join(" ", parts);
    }
}
