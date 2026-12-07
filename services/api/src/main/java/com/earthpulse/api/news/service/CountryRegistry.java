package com.earthpulse.api.news.service;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Registry of validated countries and GDELT DOC 2.0 query mappings.
 *
 * Distinguishes the publisher's country (sourcecountry:XX) from the geographic
 * subject of a story ("CountryName" / "Demonym"), allowing both signals to be queried
 * and evaluated independently without conflating local press with domestic events.
 */
@Component
public class CountryRegistry {

    public record CountryDefinition(
            String code,              // ISO 3166-1 alpha-2 (e.g., "IN", "US")
            String name,              // Standard English display name (e.g., "India", "United States")
            String gdeltCode,          // GDELT FIPS 10-4 / ISO 2-letter publisher code (e.g., "IN", "US", "UK", "JA")
            List<String> subjectTokens // Demonyms and country names for geographic subject matching
    ) {
        public String buildGdeltClause() {
            List<String> tokens = new ArrayList<>();
            tokens.add("sourcecountry:" + gdeltCode);
            for (String sub : subjectTokens) {
                if (sub.contains(" ")) {
                    tokens.add("\"" + sub + "\"");
                } else {
                    tokens.add(sub);
                }
            }
            return "(" + String.join(" OR ", tokens) + ")";
        }
    }

    private final Map<String, CountryDefinition> byCode = new LinkedHashMap<>();
    private final Map<String, CountryDefinition> byName = new HashMap<>();

    public CountryRegistry() {
        register(new CountryDefinition("IN", "India", "IN", List.of("India", "Indian", "New Delhi")));
        register(new CountryDefinition("US", "United States", "US", List.of("United States", "American", "Washington")));
        register(new CountryDefinition("GB", "United Kingdom", "UK", List.of("United Kingdom", "Britain", "British", "London")));
        register(new CountryDefinition("JP", "Japan", "JA", List.of("Japan", "Japanese", "Tokyo")));
        register(new CountryDefinition("DE", "Germany", "GM", List.of("Germany", "German", "Berlin")));
        register(new CountryDefinition("FR", "France", "FR", List.of("France", "French", "Paris")));
        register(new CountryDefinition("BR", "Brazil", "BR", List.of("Brazil", "Brazilian", "Brasilia")));
        register(new CountryDefinition("AU", "Australia", "AS", List.of("Australia", "Australian", "Canberra")));
        register(new CountryDefinition("CA", "Canada", "CA", List.of("Canada", "Canadian", "Ottawa")));
        register(new CountryDefinition("ZA", "South Africa", "SF", List.of("South Africa", "South African", "Pretoria")));
        register(new CountryDefinition("ID", "Indonesia", "ID", List.of("Indonesia", "Indonesian", "Jakarta")));
        register(new CountryDefinition("SA", "Saudi Arabia", "SA", List.of("Saudi Arabia", "Saudi", "Riyadh")));
        register(new CountryDefinition("KR", "South Korea", "KS", List.of("South Korea", "Korean", "Seoul")));
        register(new CountryDefinition("UA", "Ukraine", "UP", List.of("Ukraine", "Ukrainian", "Kyiv")));
        register(new CountryDefinition("IL", "Israel", "IS", List.of("Israel", "Israeli", "Jerusalem")));
        register(new CountryDefinition("SG", "Singapore", "SN", List.of("Singapore", "Singaporean")));
        register(new CountryDefinition("MX", "Mexico", "MX", List.of("Mexico", "Mexican", "Mexico City")));
        register(new CountryDefinition("EG", "Egypt", "EG", List.of("Egypt", "Egyptian", "Cairo")));
        register(new CountryDefinition("NG", "Nigeria", "NI", List.of("Nigeria", "Nigerian", "Abuja")));
        register(new CountryDefinition("KE", "Kenya", "KE", List.of("Kenya", "Kenyan", "Nairobi")));
        register(new CountryDefinition("IT", "Italy", "IT", List.of("Italy", "Italian", "Rome")));
        register(new CountryDefinition("ES", "Spain", "SP", List.of("Spain", "Spanish", "Madrid")));
        register(new CountryDefinition("CN", "China", "CH", List.of("China", "Chinese", "Beijing")));
        register(new CountryDefinition("RS", "Russia", "RS", List.of("Russia", "Russian", "Moscow")));
    }

    private void register(CountryDefinition def) {
        byCode.put(def.code().toUpperCase(Locale.ROOT), def);
        byName.put(def.name().toLowerCase(Locale.ROOT), def);
    }

    /**
     * Resolves a country definition from an ISO-2 code or full country name.
     */
    public Optional<CountryDefinition> resolve(String countryOrCode) {
        if (countryOrCode == null || countryOrCode.isBlank()) {
            return Optional.empty();
        }
        String clean = countryOrCode.trim();
        CountryDefinition def = byCode.get(clean.toUpperCase(Locale.ROOT));
        if (def != null) {
            return Optional.of(def);
        }
        def = byName.get(clean.toLowerCase(Locale.ROOT));
        if (def != null) {
            return Optional.of(def);
        }
        // Handle common aliases: e.g. "UK" -> GB, "USA" -> US
        if ("UK".equalsIgnoreCase(clean)) {
            return Optional.ofNullable(byCode.get("GB"));
        }
        if ("USA".equalsIgnoreCase(clean)) {
            return Optional.ofNullable(byCode.get("US"));
        }
        return Optional.empty();
    }

    /**
     * Checks if a code or name is a recognized country in the registry.
     */
    public boolean isValidCountry(String countryOrCode) {
        return resolve(countryOrCode).isPresent();
    }

    /**
     * Returns an unmodifiable list of all registered country definitions.
     */
    public List<CountryDefinition> getAllCountries() {
        return List.copyOf(byCode.values());
    }

    /**
     * Checks if an article's source publisher country matches the selected country.
     */
    public boolean isPublisherCountryMatch(String articleSourceCountry, CountryDefinition target) {
        if (articleSourceCountry == null || target == null) return false;
        String clean = articleSourceCountry.trim().toUpperCase(Locale.ROOT);
        return clean.equals(target.code()) || clean.equals(target.gdeltCode());
    }

    /**
     * Checks if an article's headline mentions the selected country's subject tokens.
     */
    public boolean isSubjectCountryMatch(String title, CountryDefinition target) {
        if (title == null || target == null) return false;
        String lowerTitle = " " + title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ") + " ";
        for (String token : target.subjectTokens()) {
            String lowerToken = " " + token.toLowerCase(Locale.ROOT) + " ";
            if (lowerTitle.contains(lowerToken)) {
                return true;
            }
        }
        return false;
    }
}
