package com.earthpulse.api.news.service;

import java.util.*;

/**
 * Enumeration of supported Global News topic intelligence categories.
 * Provides deterministic, pre-compiled GDELT query clauses and headline keyword matching.
 */
public enum NewsTopicCategory {

    ALL(
            "ALL",
            "All Intelligence",
            null,
            Collections.emptyList()
    ),

    POLITICS(
            "POLITICS",
            "Politics & Government",
            "(politics OR government OR parliament OR election OR legislation OR minister OR \"prime minister\" OR presidency OR \"supreme court\")",
            List.of("politics", "government", "parliament", "election", "legislation", "minister", "prime minister", "presidency", "supreme court", "senate", "congress")
    ),

    FINANCE(
            "FINANCE",
            "Finance & Banking",
            "(finance OR banking OR \"central bank\" OR \"interest rates\" OR \"federal reserve\" OR inflation OR stocks OR bonds OR fintech OR currency)",
            List.of("finance", "banking", "central bank", "interest rates", "federal reserve", "inflation", "stocks", "bonds", "fintech", "currency", "treasury", "yields")
    ),

    ECONOMY(
            "ECONOMY",
            "Business & Economy",
            "(economy OR inflation OR trade OR business OR market OR GDP OR exports OR imports OR tariff OR manufacturing OR commerce OR employment)",
            List.of("economy", "inflation", "trade", "business", "gdp", "exports", "imports", "tariff", "manufacturing", "commerce", "employment", "jobs", "labor")
    ),

    TECH(
            "TECH",
            "Technology & AI",
            "(\"artificial intelligence\" OR AI OR technology OR semiconductor OR cyber OR software OR robotics OR computing OR microchip)",
            List.of("artificial intelligence", "ai", "technology", "semiconductor", "cyber", "software", "robotics", "computing", "microchip", "llm", "neural")
    ),

    GEOPOLITICS(
            "GEOPOLITICS",
            "Geopolitics",
            "(geopolitics OR diplomacy OR treaty OR summit OR sanctions OR conflict OR military OR defense OR NATO OR \"United Nations\")",
            List.of("geopolitics", "diplomacy", "treaty", "summit", "sanctions", "conflict", "military", "defense", "nato", "united nations", "warfare", "peace")
    ),

    DISASTER(
            "DISASTER",
            "Disasters & Emergencies",
            "(earthquake OR tsunami OR cyclone OR hurricane OR disaster OR landslide OR flood OR wildfire OR \"emergency response\" OR volcanic)",
            List.of("earthquake", "tsunami", "cyclone", "hurricane", "disaster", "landslide", "flood", "wildfire", "emergency response", "volcanic", "typhoon")
    ),

    ENVIRONMENT(
            "ENVIRONMENT",
            "Environment & Climate",
            "(climate OR environment OR emissions OR pollution OR \"renewable energy\" OR drought OR biodiversity OR conservation OR \"air quality\")",
            List.of("climate", "environment", "emissions", "pollution", "renewable energy", "drought", "biodiversity", "conservation", "air quality", "warming", "carbon")
    ),

    SCIENCE(
            "SCIENCE",
            "Science & Space",
            "(science OR space OR NASA OR ESA OR satellite OR physics OR astronomy OR telescope OR genomics OR quantum OR aerospace)",
            List.of("science", "space", "nasa", "esa", "satellite", "physics", "astronomy", "telescope", "genomics", "quantum", "aerospace", "orbit", "mars")
    ),

    HEALTH(
            "HEALTH",
            "Public Health",
            "(health OR pandemic OR epidemic OR vaccine OR disease OR WHO OR medical OR hospital OR \"public health\" OR outbreak)",
            List.of("health", "pandemic", "epidemic", "vaccine", "disease", "who", "medical", "hospital", "public health", "outbreak", "virus", "infection")
    );

    private final String id;
    private final String label;
    private final String gdeltClause;
    private final List<String> keywords;

    NewsTopicCategory(String id, String label, String gdeltClause, List<String> keywords) {
        this.id = id;
        this.label = label;
        this.gdeltClause = gdeltClause;
        this.keywords = keywords;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return label;
    }

    public String getGdeltClause() {
        return gdeltClause;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    /**
     * Resolves a topic category safely from an input string, defaulting to ALL on unknown or empty.
     */
    public static NewsTopicCategory fromString(String input) {
        if (input == null || input.isBlank()) {
            return ALL;
        }
        String clean = input.trim().toUpperCase(Locale.ROOT);
        for (NewsTopicCategory cat : values()) {
            if (cat.name().equals(clean) || cat.id.equalsIgnoreCase(clean)) {
                return cat;
            }
        }
        return ALL;
    }

    /**
     * Checks if an article title matches any keywords of this category.
     */
    public boolean matchesHeadline(String headline) {
        if (headline == null || keywords.isEmpty()) return false;
        String lowerTitle = " " + headline.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ") + " ";
        for (String kw : keywords) {
            String target = " " + kw.toLowerCase(Locale.ROOT) + " ";
            if (lowerTitle.contains(target)) {
                return true;
            }
        }
        return false;
    }
}
