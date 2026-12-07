package com.earthpulse.api.discovery.service;

import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.NewsTopicCategory;
import com.earthpulse.api.processing.model.ProcessingCategory;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Validates and sanitizes client-side personalized discovery preferences against
 * authoritative Phase 13E topics, Phase 13M categories, and Phase 13C/13I geographic registries.
 * Never persists sensitive user data or fails on malformed preference entries.
 */
@Component
public class PersonalizedPreferenceValidator {

    private static final int MAX_LIST_ITEMS = 25;
    private static final int MAX_TOKEN_LENGTH = 80;

    private static final Map<NewsTopicCategory, ProcessingCategory> TOPIC_TO_PROCESSING = Map.ofEntries(
            Map.entry(NewsTopicCategory.POLITICS, ProcessingCategory.POLITICS_GOVERNMENT),
            Map.entry(NewsTopicCategory.FINANCE, ProcessingCategory.BANKING_FINANCE),
            Map.entry(NewsTopicCategory.ECONOMY, ProcessingCategory.BUSINESS_ECONOMY),
            Map.entry(NewsTopicCategory.TECH, ProcessingCategory.TECHNOLOGY_AI),
            Map.entry(NewsTopicCategory.GEOPOLITICS, ProcessingCategory.GEOPOLITICS_DEFENSE),
            Map.entry(NewsTopicCategory.DISASTER, ProcessingCategory.DISASTERS_ACCIDENTS),
            Map.entry(NewsTopicCategory.ENVIRONMENT, ProcessingCategory.ENVIRONMENT_CLIMATE),
            Map.entry(NewsTopicCategory.SCIENCE, ProcessingCategory.SCIENCE_SPACE),
            Map.entry(NewsTopicCategory.HEALTH, ProcessingCategory.HEALTH)
    );

    private final CountryRegistry countryRegistry;

    public PersonalizedPreferenceValidator(CountryRegistry countryRegistry) {
        this.countryRegistry = (countryRegistry != null) ? countryRegistry : new CountryRegistry();
    }

    public record ValidatedPreferences(
            Set<NewsTopicCategory> interests,
            Set<ProcessingCategory> categories,
            Set<String> countryCodes,
            Set<String> regions,
            Set<String> cities,
            List<String> warnings
    ) {
        public boolean hasAnyPreferences() {
            return !interests.isEmpty()
                    || !categories.isEmpty()
                    || !countryCodes.isEmpty()
                    || !regions.isEmpty()
                    || !cities.isEmpty();
        }
    }

    /**
     * Validates raw preference collections and records non-fatal warnings for unrecognized tokens.
     */
    public ValidatedPreferences validate(
            Collection<String> rawInterests,
            Collection<String> rawCategories,
            Collection<String> rawCountries,
            Collection<String> rawRegions,
            Collection<String> rawCities
    ) {
        Set<NewsTopicCategory> validInterests = new LinkedHashSet<>();
        Set<ProcessingCategory> validCategories = new LinkedHashSet<>();
        Set<String> validCountries = new LinkedHashSet<>();
        Set<String> validRegions = new LinkedHashSet<>();
        Set<String> validCities = new LinkedHashSet<>();
        List<String> warnings = new ArrayList<>();

        if (rawInterests != null) {
            int count = 0;
            for (String token : rawInterests) {
                if (count >= MAX_LIST_ITEMS) {
                    warnings.add("Interest list truncated to max " + MAX_LIST_ITEMS + " items.");
                    break;
                }
                String clean = sanitizeToken(token);
                if (clean == null) continue;
                NewsTopicCategory topic = NewsTopicCategory.fromString(clean);
                if (topic == NewsTopicCategory.ALL && !"ALL".equalsIgnoreCase(clean)) {
                    // Check if user passed a ProcessingCategory id inside interests
                    ProcessingCategory fallbackProc = ProcessingCategory.fromString(clean);
                    if (fallbackProc != ProcessingCategory.GENERAL_NEWS) {
                        validCategories.add(fallbackProc);
                        count++;
                    } else {
                        warnings.add("Ignored unrecognized interest token: " + clean);
                    }
                } else if (topic != NewsTopicCategory.ALL) {
                    validInterests.add(topic);
                    count++;
                }
            }
        }

        if (rawCategories != null) {
            int count = 0;
            for (String token : rawCategories) {
                if (count >= MAX_LIST_ITEMS) {
                    warnings.add("Category list truncated to max " + MAX_LIST_ITEMS + " items.");
                    break;
                }
                String clean = sanitizeToken(token);
                if (clean == null) continue;
                ProcessingCategory proc = ProcessingCategory.fromString(clean);
                if (proc == ProcessingCategory.GENERAL_NEWS && !"GENERAL_NEWS".equalsIgnoreCase(clean)) {
                    // Bridge Phase 13E topic token if supplied as category
                    NewsTopicCategory topic = NewsTopicCategory.fromString(clean);
                    if (topic != NewsTopicCategory.ALL && TOPIC_TO_PROCESSING.containsKey(topic)) {
                        validCategories.add(TOPIC_TO_PROCESSING.get(topic));
                        count++;
                    } else {
                        warnings.add("Ignored unrecognized category token: " + clean);
                    }
                } else if (proc != ProcessingCategory.GENERAL_NEWS) {
                    validCategories.add(proc);
                    count++;
                }
            }
        }

        if (rawCountries != null) {
            int count = 0;
            for (String token : rawCountries) {
                if (count >= MAX_LIST_ITEMS) {
                    warnings.add("Country preference list truncated to max " + MAX_LIST_ITEMS + " items.");
                    break;
                }
                String clean = sanitizeToken(token);
                if (clean == null) continue;
                Optional<CountryRegistry.CountryDefinition> resolved = countryRegistry.resolve(clean);
                if (resolved.isPresent()) {
                    validCountries.add(resolved.get().code());
                    count++;
                } else if (clean.length() == 2 && clean.chars().allMatch(Character::isLetter)) {
                    validCountries.add(clean.toUpperCase(Locale.ROOT));
                    count++;
                } else {
                    warnings.add("Ignored unrecognized country preference: " + clean);
                }
            }
        }

        sanitizeGeoList(rawRegions, validRegions, warnings, "region");
        sanitizeGeoList(rawCities, validCities, warnings, "city");

        return new ValidatedPreferences(
                Collections.unmodifiableSet(validInterests),
                Collections.unmodifiableSet(validCategories),
                Collections.unmodifiableSet(validCountries),
                Collections.unmodifiableSet(validRegions),
                Collections.unmodifiableSet(validCities),
                Collections.unmodifiableList(warnings)
        );
    }

    public ProcessingCategory mapInterestToProcessingCategory(NewsTopicCategory topic) {
        return TOPIC_TO_PROCESSING.getOrDefault(topic, ProcessingCategory.GENERAL_NEWS);
    }

    public List<String> splitCommaParam(String param) {
        if (param == null || param.isBlank()) return Collections.emptyList();
        List<String> list = new ArrayList<>();
        for (String part : param.split("[,;]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) list.add(trimmed);
        }
        return list;
    }

    private void sanitizeGeoList(
            Collection<String> raw,
            Set<String> target,
            List<String> warnings,
            String fieldName
    ) {
        if (raw == null) return;
        int count = 0;
        for (String token : raw) {
            if (count >= MAX_LIST_ITEMS) {
                warnings.add("Preferred " + fieldName + " list truncated to max " + MAX_LIST_ITEMS + " items.");
                break;
            }
            String clean = sanitizeGeoToken(token);
            if (clean == null) {
                if (token != null && !token.isBlank()) {
                    warnings.add("Ignored invalid " + fieldName + " preference.");
                }
                continue;
            }
            target.add(clean);
            count++;
        }
    }

    private String sanitizeToken(String input) {
        if (input == null) return null;
        String clean = input.trim();
        if (clean.isEmpty() || clean.length() > MAX_TOKEN_LENGTH) return null;
        return clean.replaceAll("[<>\"'`;{}]", "");
    }

    private String sanitizeGeoToken(String input) {
        if (input == null) return null;
        String clean = input.trim();
        if (clean.isEmpty() || clean.length() > MAX_TOKEN_LENGTH) return null;
        // Allow letters, spaces, hyphens, periods, ampersand
        if (!clean.matches("[\\p{L}0-9 .,'&-]+")) return null;
        return clean;
    }
}
