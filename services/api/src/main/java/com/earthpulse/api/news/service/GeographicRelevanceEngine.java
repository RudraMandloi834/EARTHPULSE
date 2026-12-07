package com.earthpulse.api.news.service;

import com.earthpulse.api.news.dto.NewsArticleDto;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Deterministic, explainable geographic relevance engine.
 * Classifies news articles relative to a selected city or locality into:
 * - LOCAL: strong evidence that the article specifically concerns the city or its civic locus.
 * - REGIONAL: relevant to the surrounding state or administrative division.
 * - NATIONAL: relevant to the country as a whole, but not specifically local to the city.
 * - UNCERTAIN: ambiguous place name, conflicting geographic context, or insufficient evidence.
 *
 * Enforces strict anti-false-positive guardrails to prevent treating all national or regional
 * news as local news for a selected city.
 */
@Component
public class GeographicRelevanceEngine {

    public enum RelevanceTier {
        LOCAL("Local Coverage"),
        REGIONAL("Regional Context"),
        NATIONAL("National News"),
        UNCERTAIN("Uncertain Locality");

        public final String displayName;

        RelevanceTier(String displayName) {
            this.displayName = displayName;
        }
    }

    public record RelevanceResult(
            RelevanceTier tier,
            double score,
            String explanation,
            List<String> matchedSignals
    ) {}

    // Known aliases and spelling variations for major Indian and international cities
    private static final Map<String, List<String>> CITY_ALIASES = new HashMap<>();

    static {
        // India
        registerAliases("bengaluru", "bangalore");
        registerAliases("delhi", "new delhi", "ncr");
        registerAliases("mumbai", "bombay");
        registerAliases("kolkata", "calcutta");
        registerAliases("chennai", "madras");
        registerAliases("hyderabad", "cyberabad");
        registerAliases("gurugram", "gurgaon");
        registerAliases("prayagraj", "allahabad");
        registerAliases("varanasi", "benares", "banaras", "kashi");
        registerAliases("thiruvananthapuram", "trivandrum");
        registerAliases("kochi", "cochin");
        registerAliases("kozhikode", "calicut");
        registerAliases("puducherry", "pondicherry");
        registerAliases("mysuru", "mysore");
        registerAliases("mangaluru", "mangalore");
        registerAliases("belagavi", "belgaum");
        registerAliases("hubballi", "hubli");
        registerAliases("kalaburagi", "gulbarga");
        registerAliases("vijayapura", "bijapur");
        registerAliases("shivamogga", "shimoga");
        registerAliases("chhatrapati sambhajinagar", "aurangabad");

        // Global
        registerAliases("kyiv", "kiev");
        registerAliases("rome", "roma");
        registerAliases("florence", "firenze");
        registerAliases("munich", "munchen");
        registerAliases("vienna", "wien");
        registerAliases("prague", "praha");
        registerAliases("warsaw", "warszawa");
        registerAliases("lisbon", "lisboa");
        registerAliases("moscow", "moskva");
        registerAliases("tokyo", "tokio");
        registerAliases("beijing", "peking");
        registerAliases("guangzhou", "canton");
        registerAliases("ho chi minh city", "saigon", "hcmc");
        registerAliases("yangon", "rangoon");
    }

    private static void registerAliases(String primary, String... aliases) {
        List<String> all = new ArrayList<>();
        all.add(primary.toLowerCase(Locale.ROOT));
        for (String a : aliases) {
            all.add(a.toLowerCase(Locale.ROOT));
        }
        for (String name : all) {
            CITY_ALIASES.put(name, Collections.unmodifiableList(all));
        }
    }

    // Ambiguous city names that frequently exist across multiple states/countries
    private static final Set<String> AMBIGUOUS_CITIES = Set.of(
            "springfield", "paris", "london", "richmond", "cambridge", "manchester",
            "portland", "alexandria", "san jose", "hamilton", "aurora", "lebanon",
            "columbia", "bristol", "san juan", "georgetown"
    );

    // Civic and municipal indicator terms that strongly corroborate local community focus
    private static final List<String> LOCAL_CIVIC_INDICATORS = List.of(
            "civic", "metro", "municipal", "ward", "corporation", "police", "traffic",
            "waterlogging", "water crisis", "pothole", "potholes", "mayor", "airport",
            "suburb", "suburban", "resident", "residents", "commuter", "commuters",
            "flyover", "lake", "lakes", "bbmp", "bda", "bwssb", "dtc", "mcd", "best",
            "school", "hospital", "bus", "demolition", "encroachment", "local",
            "city council", "downtown", "fire department", "power cut", "load shedding"
    );

    // National scope and multi-city indicators
    private static final List<String> NATIONAL_INDICATORS = List.of(
            "prime minister", "union minister", "union government", "parliament", "supreme court",
            "nationwide", "countrywide", "national", "central government", "across india",
            "across the country", "gdp", "rbi", "reserve bank", "federal reserve", "white house",
            "congress", "presidential", "defense ministry", "foreign ministry"
    );

    /**
     * Resolves all known aliases for a city name (including the city name itself).
     */
    public List<String> getAliases(String cityName) {
        if (cityName == null || cityName.isBlank()) {
            return Collections.emptyList();
        }
        String clean = cityName.trim().toLowerCase(Locale.ROOT);
        List<String> known = CITY_ALIASES.get(clean);
        if (known != null) {
            return known;
        }
        return List.of(clean);
    }

    /**
     * Evaluates the geographic relevance tier of an article relative to a target location.
     */
    public RelevanceResult evaluateRelevance(
            NewsArticleDto article,
            String cityName,
            String regionName,
            String countryName,
            String countryCode
    ) {
        if (article == null || cityName == null || cityName.isBlank()) {
            return new RelevanceResult(RelevanceTier.UNCERTAIN, 0.0, "Insufficient location information", Collections.emptyList());
        }

        String title = article.title() != null ? article.title() : "";
        String titleLower = title.toLowerCase(Locale.ROOT);
        List<String> signals = new ArrayList<>();

        List<String> cityAliases = getAliases(cityName);
        String cleanCity = cityName.trim().toLowerCase(Locale.ROOT);
        String cleanRegion = (regionName != null) ? regionName.trim().toLowerCase(Locale.ROOT) : "";
        String cleanCountry = (countryName != null) ? countryName.trim().toLowerCase(Locale.ROOT) : "";

        // 1. Check for conflicting geographic context (e.g. Paris, Texas vs Paris, France)
        if (hasConflictingGeographicContext(titleLower, cleanCity, cleanRegion, cleanCountry)) {
            signals.add("CONFLICTING_GEOGRAPHY");
            return new RelevanceResult(
                    RelevanceTier.UNCERTAIN,
                    0.10,
                    String.format("Uncertain Locality: Article references conflicting region/country for '%s'.", cityName),
                    signals
            );
        }

        // 2. Check if this is an ambiguous city name without regional corroboration
        if (AMBIGUOUS_CITIES.contains(cleanCity)) {
            boolean hasRegionMatch = !cleanRegion.isEmpty() && containsWord(titleLower, cleanRegion);
            boolean hasCountryMatch = !cleanCountry.isEmpty() && containsWord(titleLower, cleanCountry);

            if (!hasRegionMatch && !hasCountryMatch) {
                signals.add("AMBIGUOUS_CITY_NAME");
                return new RelevanceResult(
                        RelevanceTier.UNCERTAIN,
                        0.30,
                        String.format("Uncertain Locality: '%s' is an ambiguous location name without regional corroboration.", cityName),
                        signals
                );
            }
        }

        // 3. Check for multi-city national roundup (e.g., "Heatwave sweeps Delhi, Mumbai, Bengaluru, Chennai")
        int majorCitiesCount = countMajorCitiesMentioned(titleLower);
        if (majorCitiesCount >= 3) {
            signals.add("MULTI_CITY_ROUNDUP (" + majorCitiesCount + " cities)");
            return new RelevanceResult(
                    RelevanceTier.NATIONAL,
                    0.50,
                    String.format("National News: Article covers multi-city national roundup mentioning '%s'.", cityName),
                    signals
            );
        }

        // 4. Check for dateline pattern where city is merely reporting origin of national news
        if (isDatelineNationalNews(titleLower, cityAliases)) {
            signals.add("DATELINE_NATIONAL_OVERRIDE");
            return new RelevanceResult(
                    RelevanceTier.NATIONAL,
                    0.55,
                    String.format("National News: '%s' serves as the reporting dateline for national policy news.", cityName),
                    signals
            );
        }

        // 5. Evaluate Direct City Mention & Civic Evidence
        boolean matchedCityAlias = false;
        String matchedCityToken = null;
        for (String alias : cityAliases) {
            if (containsWord(titleLower, alias)) {
                matchedCityAlias = true;
                matchedCityToken = alias;
                break;
            }
        }

        if (matchedCityAlias) {
            signals.add("CITY_MENTION (" + matchedCityToken + ")");

            // Check for civic / municipal indicators in title
            boolean hasCivicIndicator = false;
            String matchedCivic = null;
            for (String civic : LOCAL_CIVIC_INDICATORS) {
                if (containsWord(titleLower, civic)) {
                    hasCivicIndicator = true;
                    matchedCivic = civic;
                    break;
                }
            }

            if (hasCivicIndicator) {
                signals.add("LOCAL_CIVIC_LOCUS (" + matchedCivic + ")");
                return new RelevanceResult(
                        RelevanceTier.LOCAL,
                        0.95,
                        String.format("Local Coverage: Headline directly centers on civic affairs and local infrastructure in %s.", capitalize(matchedCityToken)),
                        signals
                );
            }

            // Headline prominently features city without conflicting or national indicators
            return new RelevanceResult(
                    RelevanceTier.LOCAL,
                    0.85,
                    String.format("Local Coverage: Headline directly focuses on %s.", capitalize(matchedCityToken)),
                    signals
            );
        }

        // 6. Regional Context (state / province match when city is not directly in title)
        if (!cleanRegion.isEmpty() && containsWord(titleLower, cleanRegion)) {
            signals.add("REGIONAL_MENTION (" + cleanRegion + ")");
            return new RelevanceResult(
                    RelevanceTier.REGIONAL,
                    0.65,
                    String.format("Regional Context: Article focuses on %s state/regional developments surrounding %s.", capitalize(cleanRegion), cityName),
                    signals
            );
        }

        // 7. National News (national indicators or country mentioned without local locus)
        boolean hasNationalIndicator = false;
        String matchedNational = null;
        for (String nat : NATIONAL_INDICATORS) {
            if (containsWord(titleLower, nat)) {
                hasNationalIndicator = true;
                matchedNational = nat;
                break;
            }
        }
        if (hasNationalIndicator || (!cleanCountry.isEmpty() && containsWord(titleLower, cleanCountry))) {
            signals.add("NATIONAL_INDICATOR (" + (hasNationalIndicator ? matchedNational : cleanCountry) + ")");
            return new RelevanceResult(
                    RelevanceTier.NATIONAL,
                    0.50,
                    String.format("National News: Article covers nationwide developments (%s).", hasNationalIndicator ? matchedNational : capitalize(cleanCountry)),
                    signals
            );
        }

        // 8. Fallback to UNCERTAIN when neither city, region, nor country is corroborated
        signals.add("INSUFFICIENT_EVIDENCE");
        return new RelevanceResult(
                RelevanceTier.UNCERTAIN,
                0.20,
                String.format("Uncertain Locality: Insufficient geographic evidence connecting article to %s.", cityName),
                signals
        );
    }

    private boolean hasConflictingGeographicContext(
            String textLower,
            String city,
            String region,
            String country
    ) {
        // Paris, Texas vs Paris, France
        if ("paris".equals(city) && ("texas".equals(region) || "united states".equals(country) || "usa".equals(country))) {
            if (containsAnyWord(textLower, "france", "french", "macron", "eiffel", "elysee", "seine", "olympics 2024", "louvre")) {
                return true;
            }
        }

        // Springfield, Illinois vs other states
        if ("springfield".equals(city) && "illinois".equals(region)) {
            if (containsAnyWord(textLower, "massachusetts", "missouri", "ohio", "oregon", "virginia")) {
                return true;
            }
        }

        // London, Ontario vs London, UK
        if ("london".equals(city) && ("ontario".equals(region) || "canada".equals(country))) {
            if (containsAnyWord(textLower, "uk", "britain", "british", "westminster", "parliament", "downing street", "thames", "buckingham")) {
                return true;
            }
        }

        return false;
    }

    private boolean isDatelineNationalNews(String titleLower, List<String> cityAliases) {
        // Check if title starts with a dateline like "bengaluru:" or "delhi -" or "new delhi (pti):"
        for (String alias : cityAliases) {
            String prefix1 = alias + ":";
            String prefix2 = alias + " —";
            String prefix3 = alias + " -";
            String prefix4 = alias + " (";

            if (titleLower.startsWith(prefix1) || titleLower.startsWith(prefix2)
                    || titleLower.startsWith(prefix3) || titleLower.startsWith(prefix4)) {
                // If it starts with dateline AND contains national policy keywords
                for (String nat : NATIONAL_INDICATORS) {
                    if (containsWord(titleLower, nat)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private int countMajorCitiesMentioned(String titleLower) {
        List<String> majorIndianCities = List.of(
                "delhi", "new delhi", "mumbai", "bengaluru", "bangalore",
                "kolkata", "chennai", "hyderabad", "ahmedabad", "pune"
        );
        int count = 0;
        for (String c : majorIndianCities) {
            if (containsWord(titleLower, c)) {
                count++;
            }
        }
        return count;
    }

    public static boolean containsWord(String source, String word) {
        if (source == null || word == null || word.isEmpty()) return false;
        String escaped = Pattern.quote(word);
        return Pattern.compile("\\b" + escaped + "\\b", Pattern.CASE_INSENSITIVE).matcher(source).find();
    }

    private static boolean containsAnyWord(String source, String... words) {
        for (String w : words) {
            if (containsWord(source, w)) return true;
        }
        return false;
    }

    private static String capitalize(String str) {
        if (str == null || str.isEmpty()) return "";
        return Character.toUpperCase(str.charAt(0)) + str.substring(1);
    }
}
