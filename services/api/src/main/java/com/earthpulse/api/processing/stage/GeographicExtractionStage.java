package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.dto.GeographicExtractionDto;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Stage D: Deterministic Geographic Extraction & Disambiguation Engine.
 * Extracts sovereign countries, states/provinces, and cities from article headlines and bodies,
 * disambiguates multi-meaning place names, distinguishes primary event loci from publisher origin,
 * and assigns only verified coordinates without AI/ML.
 */
@Component
public class GeographicExtractionStage {

    private final GeographicKnowledgeRegistry registry;

    public GeographicExtractionStage(GeographicKnowledgeRegistry registry) {
        this.registry = registry;
    }

    /**
     * Extracts geographic intelligence from an article.
     */
    public GeographicExtractionDto extract(String title, String description, String publisherCountry, String publisherCountryCode) {
        String safeTitle = (title != null) ? title : "";
        String safeDesc = (description != null) ? description : "";
        String titleLower = " " + safeTitle.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ") + " ";
        String descLower = " " + safeDesc.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ") + " ";
        String fullTextLower = titleLower + " " + descLower;

        List<String> matchedSignals = new ArrayList<>();

        // 1. Check for specific ambiguous names first
        GeographicExtractionDto disambiguated = handleAmbiguities(titleLower, descLower, fullTextLower, matchedSignals);
        if (disambiguated != null) {
            return disambiguated;
        }

        // 2. Scan for City matches in Title (primary subject locus)
        GeographicKnowledgeRegistry.GeoPlace cityMatch = findBestMatchInText(titleLower, "CITY", matchedSignals, "title:city");
        if (cityMatch == null) {
            // Scan for City matches in Description
            cityMatch = findBestMatchInText(descLower, "CITY", matchedSignals, "desc:city");
        }

        if (cityMatch != null) {
            // City found: Corroborate city with country/state context
            boolean corroborated = corroborateCity(cityMatch, fullTextLower, publisherCountryCode, matchedSignals);
            double confidence = corroborated ? 0.90 : 0.65;
            GeographicScope scope = GeographicScope.LOCAL;

            return new GeographicExtractionDto(
                    cityMatch.country(),
                    cityMatch.countryCode(),
                    cityMatch.stateProvince(),
                    cityMatch.name(),
                    null,
                    null,
                    cityMatch.latitude(),
                    cityMatch.longitude(),
                    confidence,
                    scope,
                    matchedSignals
            );
        }

        // 3. Scan for State / Province matches in Title & Description
        GeographicKnowledgeRegistry.GeoPlace stateMatch = findBestMatchInText(titleLower, "STATE", matchedSignals, "title:state");
        if (stateMatch == null) {
            stateMatch = findBestMatchInText(descLower, "STATE", matchedSignals, "desc:state");
        }

        if (stateMatch != null) {
            matchedSignals.add("matched_state:" + stateMatch.name());
            return new GeographicExtractionDto(
                    stateMatch.country(),
                    stateMatch.countryCode(),
                    stateMatch.name(),
                    null,
                    null,
                    null,
                    stateMatch.latitude(),
                    stateMatch.longitude(),
                    0.85,
                    GeographicScope.REGIONAL,
                    matchedSignals
            );
        }

        // 4. Scan for Country matches in Title (highest weight for foreign event subjects)
        GeographicKnowledgeRegistry.GeoPlace countryMatch = findBestMatchInText(titleLower, "COUNTRY", matchedSignals, "title:country");
        if (countryMatch == null) {
            countryMatch = findBestMatchInText(descLower, "COUNTRY", matchedSignals, "desc:country");
        }

        if (countryMatch != null) {
            matchedSignals.add("subject_country:" + countryMatch.name());
            return new GeographicExtractionDto(
                    countryMatch.name(),
                    countryMatch.countryCode(),
                    null,
                    null,
                    null,
                    null,
                    countryMatch.latitude(),
                    countryMatch.longitude(),
                    0.80,
                    GeographicScope.NATIONAL,
                    matchedSignals
            );
        }

        // 5. Publisher origin is provenance, NOT an article/event location.
        // A publisher headquartered in India can report on a lab result or an event
        // anywhere on Earth. Assigning the publisher country centroid here previously
        // placed every locationless article at (20.5937, 78.9629) and made the globe
        // look India-only. Keep the origin only as an audit signal and leave the
        // article geography explicitly unknown.
        if (publisherCountry != null && !publisherCountry.isBlank()) {
            matchedSignals.add("publisher_origin_only:" + publisherCountry);
            matchedSignals.add("no_article_geographic_entities_found");
            return new GeographicExtractionDto(
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    0.0,
                    GeographicScope.UNCERTAIN,
                    matchedSignals
            );
        }

        // 6. Completely Uncertain
        matchedSignals.add("no_geographic_entities_found");
        return new GeographicExtractionDto(
                null, null, null, null, null, null, null, null,
                0.0,
                GeographicScope.UNCERTAIN,
                matchedSignals
        );
    }

    private GeographicExtractionDto handleAmbiguities(
            String titleLower, String descLower, String fullTextLower, List<String> matchedSignals
    ) {
        // "Washington"
        if (fullTextLower.contains(" washington ")) {
            if (fullTextLower.contains(" white house ") || fullTextLower.contains(" congress ")
                    || fullTextLower.contains(" biden ") || fullTextLower.contains(" trump ")
                    || fullTextLower.contains(" administration ") || fullTextLower.contains(" d c ") || fullTextLower.contains(" dc ")) {
                matchedSignals.add("disambiguated:Washington_DC_via_political_context");
                return new GeographicExtractionDto(
                        "United States", "US", "District of Columbia", "Washington", "North America", "White House",
                        38.9072, -77.0369, 0.95, GeographicScope.LOCAL, matchedSignals
                );
            }
            if (fullTextLower.contains(" seattle ") || fullTextLower.contains(" spokane ") || fullTextLower.contains(" tacoma ")) {
                matchedSignals.add("disambiguated:Washington_State_via_seattle_context");
                return new GeographicExtractionDto(
                        "United States", "US", "Washington", null, "North America", null,
                        47.7511, -120.7401, 0.90, GeographicScope.REGIONAL, matchedSignals
                );
            }
        }

        // "Georgia"
        if (fullTextLower.contains(" georgia ")) {
            if (fullTextLower.contains(" tbilisi ") || fullTextLower.contains(" caucasus ") || fullTextLower.contains(" black sea ")) {
                matchedSignals.add("disambiguated:Georgia_Nation_via_caucasus_context");
                return new GeographicExtractionDto(
                        "Georgia", "GE", null, "Tbilisi", "Eastern Europe / Caucasus", null,
                        42.3154, 43.3569, 0.90, GeographicScope.NATIONAL, matchedSignals
                );
            }
            if (fullTextLower.contains(" atlanta ") || fullTextLower.contains(" savannah ") || fullTextLower.contains(" us ") || fullTextLower.contains(" u s ")) {
                matchedSignals.add("disambiguated:Georgia_State_via_us_context");
                return new GeographicExtractionDto(
                        "United States", "US", "Georgia", "Atlanta", "North America", null,
                        32.1656, -82.9001, 0.90, GeographicScope.REGIONAL, matchedSignals
                );
            }
        }

        // "Jordan"
        if (fullTextLower.contains(" jordan ")) {
            if (fullTextLower.contains(" amman ") || fullTextLower.contains(" king abdullah ") || fullTextLower.contains(" middle east ") || fullTextLower.contains(" arab ")) {
                matchedSignals.add("disambiguated:Jordan_Nation_via_amman_context");
                return new GeographicExtractionDto(
                        "Jordan", "JO", null, "Amman", "Middle East", null,
                        30.5852, 36.2384, 0.85, GeographicScope.NATIONAL, matchedSignals
                );
            }
            // If just "Jordan" without country markers, treat as potential person name (e.g. Michael Jordan)
            matchedSignals.add("ambiguous:Jordan_skipped_as_possible_name");
        }

        // "Paris"
        if (fullTextLower.contains(" paris ")) {
            if (fullTextLower.contains(" texas ")) {
                matchedSignals.add("disambiguated:Paris_Texas");
                return new GeographicExtractionDto(
                        "United States", "US", "Texas", "Paris", "North America", null,
                        33.6609, -95.5555, 0.90, GeographicScope.LOCAL, matchedSignals
                );
            }
            matchedSignals.add("disambiguated:Paris_France");
            return new GeographicExtractionDto(
                    "France", "FR", "Île-de-France", "Paris", "Western Europe", null,
                    48.8566, 2.3522, 0.90, GeographicScope.LOCAL, matchedSignals
            );
        }

        return null;
    }

    private GeographicKnowledgeRegistry.GeoPlace findBestMatchInText(
            String text, String placeType, List<String> matchedSignals, String signalPrefix
    ) {
        // Multi-word matches first (e.g. "Saudi Arabia", "New Delhi", "Andhra Pradesh")
        for (String candidate : List.of(
                "saudi arabia", "united states", "united kingdom", "united arab emirates", "south africa", "south korea",
                "new delhi", "andhra pradesh", "tamil nadu", "madhya pradesh", "uttar pradesh", "west bengal", "himachal pradesh"
        )) {
            if (text.contains(" " + candidate + " ")) {
                Optional<GeographicKnowledgeRegistry.GeoPlace> opt = registry.lookup(candidate);
                if (opt.isPresent() && (placeType == null || opt.get().type().equals(placeType))) {
                    matchedSignals.add(signalPrefix + ":" + opt.get().name());
                    return opt.get();
                }
            }
        }

        // Single-word lookup for tokens
        String[] words = text.split("\\s+");
        for (String word : words) {
            if (word.length() <= 2) continue;
            if (registry.isAmbiguous(word)) continue; // Handled separately

            Optional<GeographicKnowledgeRegistry.GeoPlace> opt = registry.lookup(word);
            if (opt.isPresent()) {
                GeographicKnowledgeRegistry.GeoPlace place = opt.get();
                if (placeType == null || place.type().equals(placeType)) {
                    matchedSignals.add(signalPrefix + ":" + place.name());
                    return place;
                }
            }
        }

        return null;
    }

    private boolean corroborateCity(
            GeographicKnowledgeRegistry.GeoPlace city, String fullText, String publisherCountryCode, List<String> signals
    ) {
        // 1. Publisher country matches city's country
        if (publisherCountryCode != null && publisherCountryCode.equalsIgnoreCase(city.countryCode())) {
            signals.add("city_corroborated_by_publisher_country:" + publisherCountryCode);
            return true;
        }
        // 2. City's country or state explicitly mentioned in text
        if (city.country() != null && fullText.contains(" " + city.country().toLowerCase(Locale.ROOT) + " ")) {
            signals.add("city_corroborated_by_mentioned_country:" + city.country());
            return true;
        }
        if (city.stateProvince() != null && fullText.contains(" " + city.stateProvince().toLowerCase(Locale.ROOT) + " ")) {
            signals.add("city_corroborated_by_mentioned_state:" + city.stateProvince());
            return true;
        }
        return false;
    }
}
