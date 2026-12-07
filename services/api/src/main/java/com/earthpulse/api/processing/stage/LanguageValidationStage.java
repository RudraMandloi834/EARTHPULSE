package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.LanguageValidationDto;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Stage B: Deterministic Language Validation Engine.
 * Evaluates text scripts, English stopword distributions, and foreign stopword markers
 * to validate English language veracity with explainable confidence metrics without AI/ML.
 */
@Component
public class LanguageValidationStage {

    private final ProcessingProperties properties;

    private static final Set<String> ENGLISH_STOPWORDS = Set.copyOf(new HashSet<>(Arrays.asList(
            "the", "be", "to", "of", "and", "a", "in", "that", "have", "i", "it", "for", "not", "on",
            "with", "he", "as", "you", "do", "at", "this", "but", "his", "by", "from", "they", "we",
            "say", "says", "said", "her", "she", "or", "an", "will", "my", "one", "all", "would",
            "there", "their", "what", "so", "up", "out", "if", "about", "who", "get", "which", "go",
            "me", "when", "make", "can", "like", "time", "no", "just", "him", "know", "take",
            "into", "year", "your", "good", "some", "could", "them", "see", "other", "than", "then",
            "now", "look", "only", "come", "its", "over", "think", "also", "back", "after", "use",
            "two", "how", "our", "work", "first", "well", "even", "new", "want", "because", "any",
            "these", "give", "day", "most", "us", "is", "was", "are", "were", "has", "had", "been"
    )));

    private static final Set<String> FOREIGN_STOPWORDS = Set.copyOf(new HashSet<>(Arrays.asList(
            // Spanish / Portuguese
            "el", "la", "los", "las", "del", "por", "para", "con", "que", "una", "uno", "da", "do", "dos", "das", "em",
            // French
            "le", "les", "des", "du", "dans", "avec", "sur",
            // German
            "der", "die", "das", "dem", "den", "des", "und", "im", "von", "mit", "auf", "für", "eine", "einer",
            // Hindi transliterated
            "hai", "hain", "ki", "ke", "mein", "aur", "ko", "ka", "par", "nahi"
    )));

    public LanguageValidationStage(ProcessingProperties properties) {
        this.properties = properties;
    }

    /**
     * Validates whether an article title and summary are deterministic English.
     */
    public LanguageValidationDto validate(String title, String description) {
        String combined = (title != null ? title : "") + " " + (description != null ? description : "");
        if (combined.trim().isBlank()) {
            return new LanguageValidationDto("unknown", 0.0, false, "Empty text provided");
        }

        // 1. Script & Character Analysis
        int nonAsciiCount = 0;
        int alphaCount = 0;
        for (char c : combined.toCharArray()) {
            if (Character.isLetter(c)) {
                alphaCount++;
                if (c > 127) {
                    nonAsciiCount++;
                }
            }
        }

        if (alphaCount > 0 && ((double) nonAsciiCount / alphaCount) > 0.20) {
            return new LanguageValidationDto("non-en", 0.95, false, "High proportion of non-Latin script characters detected");
        }

        // 2. Tokenization
        String[] rawTokens = combined.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        List<String> tokens = new ArrayList<>();
        for (String t : rawTokens) {
            if (!t.isBlank() && t.length() > 1) {
                tokens.add(t);
            }
        }

        if (tokens.isEmpty()) {
            return new LanguageValidationDto("unknown", 0.0, false, "No valid word tokens found");
        }

        // Short text handling (e.g. 1-3 words)
        if (tokens.size() <= 3) {
            boolean hasEnglish = tokens.stream().anyMatch(ENGLISH_STOPWORDS::contains);
            return new LanguageValidationDto("en", hasEnglish ? 0.70 : 0.50, hasEnglish, "Short text evaluation");
        }

        // 3. Stopword Frequency Counting
        int englishStopwordMatches = 0;
        int foreignStopwordMatches = 0;

        for (String token : tokens) {
            if (ENGLISH_STOPWORDS.contains(token)) {
                englishStopwordMatches++;
            }
            if (FOREIGN_STOPWORDS.contains(token)) {
                foreignStopwordMatches++;
            }
        }

        // 4. Foreign Dominance Detection
        if (foreignStopwordMatches > englishStopwordMatches && foreignStopwordMatches >= 3) {
            return new LanguageValidationDto("foreign", 0.85, false, "Dominant foreign stopwords detected: count=" + foreignStopwordMatches);
        }

        // 5. English Confidence Ratio
        double stopwordRatio = (double) englishStopwordMatches / tokens.size();
        double confidence;
        boolean isEnglish;
        String explanation;

        if (stopwordRatio >= 0.15) {
            confidence = Math.min(1.0, 0.75 + (stopwordRatio * 0.5));
            isEnglish = true;
            explanation = String.format(Locale.ROOT, "High English stopword density (%.1f%%)", stopwordRatio * 100);
        } else if (stopwordRatio >= 0.08) {
            confidence = 0.65;
            isEnglish = true;
            explanation = String.format(Locale.ROOT, "Moderate English stopword density (%.1f%%)", stopwordRatio * 100);
        } else if (englishStopwordMatches >= 2) {
            confidence = 0.55;
            isEnglish = confidence >= properties.getMinEnglishConfidence();
            explanation = String.format(Locale.ROOT, "Low stopword density (%.1f%%) with %d English stopwords", stopwordRatio * 100, englishStopwordMatches);
        } else {
            confidence = 0.25;
            isEnglish = false;
            explanation = "Insufficient English functional vocabulary markers";
        }

        return new LanguageValidationDto(isEnglish ? "en" : "uncertain", confidence, isEnglish, explanation);
    }
}
