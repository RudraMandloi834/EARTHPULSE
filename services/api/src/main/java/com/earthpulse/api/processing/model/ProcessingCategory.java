package com.earthpulse.api.processing.model;

import com.earthpulse.api.news.service.NewsTopicCategory;

import java.util.*;

/**
 * 14 canonical news intelligence categories supported in Phase 13I.
 * Features deterministic keyword lexicons, weighted matching rules, and
 * seamless backward-compatibility mapping to Phase 13D/13E NewsTopicCategory.
 */
public enum ProcessingCategory {

    POLITICS_GOVERNMENT(
            "POLITICS_GOVERNMENT",
            "Politics & Government",
            List.of("prime minister", "parliament", "legislation", "presidency", "supreme court", "election commission", "opposition leader", "cabinet minister", "ruling party", "chief minister", "rajya sabha", "lok sabha", "white house", "capitol hill"),
            List.of("politics", "government", "minister", "parliamentary", "election", "elections", "senate", "congress", "governance", "ballot", "voting", "legislation", "statute", "assembly", "political"),
            List.of("politics", "national", "government", "governance")
    ),

    BUSINESS_ECONOMY(
            "BUSINESS_ECONOMY",
            "Business & Economy",
            List.of("gross domestic product", "gdp growth", "trade deficit", "supply chain", "consumer price index", "merger and acquisition", "quarterly profit", "private equity", "venture capital", "stake acquisition", "corporate earnings"),
            List.of("economy", "business", "market", "markets", "exports", "imports", "tariff", "tariffs", "manufacturing", "commerce", "industry", "revenue", "retail", "wholesale", "conglomerate", "stake", "acquisition", "investments", "enterprise"),
            List.of("business", "economy", "industry", "companies", "corporate")
    ),

    BANKING_FINANCE(
            "BANKING_FINANCE",
            "Banking & Finance",
            List.of("central bank", "reserve bank of india", "federal reserve", "interest rate", "repo rate", "monetary policy", "stock exchange", "mutual fund", "credit rating", "cryptocurrency", "commercial bank", "investment bank"),
            List.of("banking", "finance", "bank", "banks", "bonds", "yields", "stocks", "equities", "fintech", "liquidity", "inflation", "deflation", "debt", "lending", "loans", "borrowing", "currency", "forex", "rupee", "dollar", "securities"),
            List.of("finance", "banking", "markets", "stocks")
    ),

    TECHNOLOGY_AI(
            "TECHNOLOGY_AI",
            "Technology & AI",
            List.of("artificial intelligence", "machine learning", "large language model", "semiconductor chip", "cyber attack", "data privacy", "quantum computing", "cloud computing", "autonomous vehicle", "generative ai"),
            List.of("tech", "technology", "ai", "software", "hardware", "semiconductor", "microchip", "robotics", "cybersecurity", "computing", "algorithm", "digital", "startup", "gadgets", "telecom", "5g", "internet"),
            List.of("technology", "tech", "gadgets", "ai")
    ),

    SCIENCE_SPACE(
            "SCIENCE_SPACE",
            "Science & Space",
            List.of("space exploration", "space agency", "lunar mission", "space telescope", "particle physics", "quantum mechanics", "deep space", "mars rover", "isro", "nasa", "esa", "cern", "gravitational wave"),
            List.of("science", "space", "satellite", "astronomy", "astrophysics", "telescope", "orbit", "rocket", "cosmic", "galaxy", "physics", "genomics", "archaeology", "paleontology", "scientific", "laboratory"),
            List.of("science", "space", "astronomy")
    ),

    HEALTH(
            "HEALTH",
            "Health",
            List.of("public health", "world health organization", "clinical trial", "infectious disease", "medical research", "drug administration", "health ministry", "hospitalization", "cardiovascular"),
            List.of("health", "medical", "hospital", "hospitals", "medicine", "doctor", "doctors", "patient", "patients", "disease", "vaccine", "vaccines", "treatment", "virus", "infection", "epidemic", "pandemic", "cancer", "pharma", "pharmaceutical"),
            List.of("health", "medicine", "life")
    ),

    ENVIRONMENT_CLIMATE(
            "ENVIRONMENT_CLIMATE",
            "Environment & Climate",
            List.of("climate change", "global warming", "carbon emissions", "renewable energy", "greenhouse gas", "cop summit", "biodiversity loss", "air quality index", "deforestation", "clean energy"),
            List.of("climate", "environment", "emissions", "pollution", "solar", "wind", "drought", "conservation", "wildlife", "ecology", "carbon", "glacier", "recycle", "ecosystem", "sustainable", "sustainability"),
            List.of("environment", "climate", "earth")
    ),

    DISASTERS_ACCIDENTS(
            "DISASTERS_ACCIDENTS",
            "Disasters & Accidents",
            List.of("cyclonic storm", "severe earthquake", "landslide", "flash flood", "train collision", "plane crash", "emergency evacuation", "rescue operation", "death toll", "disaster management"),
            List.of("earthquake", "cyclone", "hurricane", "typhoon", "tsunami", "flood", "floods", "flooding", "wildfire", "disaster", "accident", "crash", "derailment", "avalanche", "evacuation", "casualties", "injured", "rescue", "tremor"),
            List.of("disaster", "emergency", "accidents")
    ),

    GEOPOLITICS_DEFENSE(
            "GEOPOLITICS_DEFENSE",
            "Geopolitics & Defense",
            List.of("united nations", "security council", "defense ministry", "armed forces", "bilateral talks", "peace treaty", "economic sanctions", "military exercise", "border dispute", "ballistic missile", "nato summit"),
            List.of("geopolitics", "defense", "military", "diplomacy", "diplomatic", "sanctions", "treaty", "sovereignty", "missile", "warfare", "army", "navy", "airforce", "troops", "conflict", "frontline", "alliance", "ambassador"),
            List.of("international", "world", "defense", "geopolitics")
    ),

    ENERGY_INFRASTRUCTURE(
            "ENERGY_INFRASTRUCTURE",
            "Energy & Infrastructure",
            List.of("crude oil", "natural gas", "power grid", "nuclear reactor", "high-speed rail", "expressway project", "port development", "coal gasification", "renewable power", "thermal plant", "green hydrogen", "clean energy", "solar park"),
            List.of("energy", "infrastructure", "electricity", "petroleum", "oil", "gas", "pipeline", "railway", "railways", "highway", "highways", "bridge", "tunnel", "freight", "transit", "refinery", "power", "grid", "logistics"),
            List.of("energy", "infrastructure", "transport")
    ),

    EDUCATION(
            "EDUCATION",
            "Education",
            List.of("higher education", "university campus", "examination board", "academic year", "scholarship scheme", "literacy rate", "curriculum reform", "educational institution"),
            List.of("education", "university", "universities", "college", "colleges", "school", "schools", "student", "students", "teacher", "teachers", "faculty", "exam", "exams", "academic", "degree", "literacy", "tuition"),
            List.of("education", "campus", "learning")
    ),

    SPORTS(
            "SPORTS",
            "Sports",
            List.of("cricket board", "world cup", "premier league", "indian premier league", "ipl",
                    "champions league", "europa league", "olympic games", "grand slam", "test match",
                    "championship final", "world test championship", "t20 world cup", "champions trophy",
                    "asia cup", "ashes", "icc", "bcci",
                    "formula one", "formula 1", "grand prix", "motorsport", "motor racing",
                    "moto gp", "motogp", "world rally championship", "formula e",
                    "fifa", "uefa", "fifa world cup", "copa america", "afcon", "afc asian cup", "super bowl",
                    "wimbledon", "atp tour", "wta tour", "us open tennis", "french open", "australian open",
                    "davis cup", "billie jean king cup", "masters 1000",
                    "nba", "wnba", "fiba", "euroleague", "nba finals", "stanley cup", "nhl",
                    "bwf", "fih", "sudirman cup", "thomas cup", "uber cup", "all england open",
                    "world athletics", "diamond league", "commonwealth games", "asian games", "paralympics",
                    "pro kabaddi", "pga tour", "ryder cup", "six nations", "world series", "tour de france",
                    "विश्व कप", "वर्ल्ड कप", "आईपीएल", "टीम इंडिया"),
            List.of("sports", "sport", "cricket", "football", "soccer", "tennis", "hockey", "badminton",
                    "basketball", "athlete", "athletics", "stadium", "tournament", "medal", "olympics",
                    "match", "championship", "coach",
                    "footballer", "midfielder", "goalkeeper", "wicket", "wicketkeeper", "batsman",
                    "batsmen", "batter", "bowler", "bowling", "innings",
                    "t20", "t20i", "odi", "one day international", "big bash", "psl", "the hundred",
                    "sa20", "county championship", "ranji trophy", "duleep trophy",
                    "la liga", "serie a", "bundesliga", "ligue 1", "fa cup", "copa del rey", "concacaf",
                    "club world cup", "tiebreak", "three pointer", "slam dunk", "free throw",
                    "playoff", "playoffs", "f1", "pole position", "pit stop", "fastest lap", "dnf",
                    "nascar", "indycar", "indy 500", "le mans", "supercars", "drivers championship",
                    "constructors championship", "shuttle", "shuttlecock", "india open", "malaysia open",
                    "indonesia open", "denmark open", "penalty corner", "power play", "ice hockey",
                    "field hockey", "azlan shah cup", "track and field", "marathon", "half marathon",
                    "sprint", "relay", "heptathlon", "decathlon", "long jump", "high jump", "triple jump",
                    "pole vault", "shot put", "discus", "javelin", "steeplechase", "cross country",
                    "nfl", "mlb", "rugby", "boxing", "wbo", "wba", "ibf", "ufc", "mma", "wrestling",
                    "swimming", "table tennis", "squash", "olympic shooting", "archery", "chess",
                    "weightlifting", "judo", "karate", "taekwondo", "sailing", "cycling", "vuelta",
                    "volleyball", "handball", "baseball", "softball", "esports", "olympic", "paralympic",
                    "winter olympics", "skiing", "snowboarding", "figure skating", "speed skating",
                    "curling", "bobsleigh", "luge", "biathlon",
                    "क्रिकेट", "फुटबॉल", "फुटबाल", "टेनिस", "हॉकी", "बैडमिंटन", "बास्केटबॉल",
                    "ओलंपिक", "खेल", "खिलाड़ी", "कोच", "मेडल", "टूर्नामेंट", "कबड्डी", "शतरंज",
                    "मुक्केबाजी", "कुश्ती", "तैराकी", "फॉर्मूला वन"),
            List.of("sports", "cricket", "football")
    ),

    ENTERTAINMENT(
            "ENTERTAINMENT",
            "Entertainment",
            List.of("box office", "film festival", "academy awards", "streaming platform", "film director", "music album", "celebrity couple"),
            List.of("entertainment", "cinema", "movie", "movies", "film", "films", "actor", "actress", "hollywood", "bollywood", "music", "theatre", "concert", "series", "album", "drama", "television", "ott"),
            List.of("entertainment", "cinema", "lifestyle")
    ),

    CRIME_PUBLIC_SAFETY(
            "CRIME_PUBLIC_SAFETY",
            "Crime & Public Safety",
            List.of("law enforcement", "investigation agency", "police commissioner", "penal code", "custodial interrogation", "narcotics bureau", "money laundering", "cyber crime", "anti-corruption"),
            List.of("crime", "police", "arrest", "arrested", "custody", "murder", "fraud", "scam", "smuggling", "theft", "court", "trial", "suspect", "bail", "convicted", "investigation", "probe", "contraband"),
            List.of("crime", "legal", "safety")
    ),

    GENERAL_NEWS(
            "GENERAL_NEWS",
            "General News",
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList()
    );

    private final String id;
    private final String displayName;
    private final List<String> primaryKeywords;
    private final List<String> secondaryKeywords;
    private final List<String> feedCategoryHints;

    ProcessingCategory(
            String id,
            String displayName,
            List<String> primaryKeywords,
            List<String> secondaryKeywords,
            List<String> feedCategoryHints
    ) {
        this.id = id;
        this.displayName = displayName;
        this.primaryKeywords = primaryKeywords;
        this.secondaryKeywords = secondaryKeywords;
        this.feedCategoryHints = feedCategoryHints;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public List<String> getPrimaryKeywords() {
        return primaryKeywords;
    }

    public List<String> getSecondaryKeywords() {
        return secondaryKeywords;
    }

    public List<String> getFeedCategoryHints() {
        return feedCategoryHints;
    }

    /**
     * Resolves an enum value safely from string, defaulting to GENERAL_NEWS.
     */
    public static ProcessingCategory fromString(String input) {
        if (input == null || input.isBlank()) return GENERAL_NEWS;
        String clean = input.trim().toUpperCase(Locale.ROOT);
        for (ProcessingCategory cat : values()) {
            if (cat.name().equals(clean) || cat.id.equalsIgnoreCase(clean) || cat.displayName.equalsIgnoreCase(input.trim())) {
                return cat;
            }
        }
        return GENERAL_NEWS;
    }

    /**
     * Bridges Phase 13I category to Phase 13D/13E NewsTopicCategory.
     */
    public NewsTopicCategory toNewsTopicCategory() {
        return switch (this) {
            case POLITICS_GOVERNMENT -> NewsTopicCategory.POLITICS;
            case BUSINESS_ECONOMY -> NewsTopicCategory.ECONOMY;
            case BANKING_FINANCE -> NewsTopicCategory.FINANCE;
            case TECHNOLOGY_AI -> NewsTopicCategory.TECH;
            case SCIENCE_SPACE -> NewsTopicCategory.SCIENCE;
            case HEALTH -> NewsTopicCategory.HEALTH;
            case ENVIRONMENT_CLIMATE -> NewsTopicCategory.ENVIRONMENT;
            case DISASTERS_ACCIDENTS -> NewsTopicCategory.DISASTER;
            case GEOPOLITICS_DEFENSE -> NewsTopicCategory.GEOPOLITICS;
            case ENERGY_INFRASTRUCTURE -> NewsTopicCategory.ECONOMY;
            case CRIME_PUBLIC_SAFETY -> NewsTopicCategory.POLITICS;
            default -> NewsTopicCategory.ALL;
        };
    }
}
