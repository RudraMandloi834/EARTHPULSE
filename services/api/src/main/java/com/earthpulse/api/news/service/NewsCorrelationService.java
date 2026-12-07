package com.earthpulse.api.news.service;

import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Deterministic and explainable event correlation engine.
 * Connects news articles to verified geographic events using multi-signal evaluation:
 * - Hazard / Category alignment
 * - Named geographic entity & place token matching
 * - Temporal proximity & event window analysis
 * - Geographic coordinate distance (when verified coordinates exist)
 *
 * Enforces strict anti-false-positive guardrails to prevent spuriously linking
 * disparate events sharing broad generic terminology.
 */
@Service
public class NewsCorrelationService {

    private static final Logger log = LoggerFactory.getLogger(NewsCorrelationService.class);
    private static final DateTimeFormatter GDELT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private static final double MIN_CORRELATION_THRESHOLD = 0.55;
    private static final double STRONG_MATCH_THRESHOLD = 0.75;
    private static final int MAX_CANDIDATE_EVENTS = 100;

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "and", "or", "in", "on", "at", "to", "for", "of", "with", "by", "from",
            "m", "km", "sw", "nw", "se", "ne", "nne", "ene", "ese", "sse", "ssw", "wsw", "wnw", "nnw",
            "north", "south", "east", "west",
            "warning", "watch", "alert", "active", "severe", "major", "recent", "breaking",
            "magnitude", "county", "district", "region", "area", "coast", "near", "reported",
            "city", "town", "state", "province", "news", "report", "update"
    );

    private static final Set<String> BROAD_TERRITORIES = Set.of(
            "india", "united states", "usa", "us", "china", "russia", "world", "global", "asia", "europe"
    );

    private final EventRepository eventRepository;

    public NewsCorrelationService(EventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    /**
     * Correlates a collection of news articles against a candidate set of geographic events.
     * Reuses candidate set across articles for high-performance bounded evaluation.
     */
    public List<NewsArticleDto> correlateArticles(List<NewsArticleDto> articles, List<EventEntity> candidateEvents) {
        if (articles == null || articles.isEmpty() || candidateEvents == null || candidateEvents.isEmpty()) {
            return articles != null ? articles : Collections.emptyList();
        }

        List<NewsArticleDto> correlated = new ArrayList<>(articles.size());
        for (NewsArticleDto article : articles) {
            Optional<EventCorrelationDto> bestMatch = findBestCorrelation(article, candidateEvents);
            correlated.add(article.withCorrelatedEvent(bestMatch.orElse(null)));
        }
        return correlated;
    }

    /**
     * Finds the single highest-confidence event correlation for a news article.
     * Returns Optional.empty() if no candidate satisfies the minimum confidence threshold
     * or if anti-false-positive guardrails reject the match.
     */
    public Optional<EventCorrelationDto> findBestCorrelation(NewsArticleDto article, List<EventEntity> candidateEvents) {
        if (article == null || candidateEvents == null || candidateEvents.isEmpty()) {
            return Optional.empty();
        }

        EventCorrelationDto bestCorrelation = null;
        double highestScore = -1.0;

        for (EventEntity event : candidateEvents) {
            Optional<EventCorrelationDto> candidateCorrelation = evaluateMatch(article, event);
            if (candidateCorrelation.isPresent()) {
                EventCorrelationDto correlation = candidateCorrelation.get();
                if (correlation.score() > highestScore) {
                    highestScore = correlation.score();
                    bestCorrelation = correlation;
                }
            }
        }

        return Optional.ofNullable(bestCorrelation);
    }

    /**
     * Queries recent candidate events bounded to the temporal window of interest.
     */
    public List<EventEntity> findCandidateEvents() {
        if (eventRepository == null) {
            return Collections.emptyList();
        }
        try {
            return eventRepository.findAll(
                    PageRequest.of(0, MAX_CANDIDATE_EVENTS, Sort.by(Sort.Direction.DESC, "eventTime"))
            ).getContent();
        } catch (Exception e) {
            log.warn("Failed to retrieve candidate events for correlation: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Evaluates the multi-signal match between an article and a specific event.
     */
    public Optional<EventCorrelationDto> evaluateMatch(NewsArticleDto article, EventEntity event) {
        if (article == null || event == null || event.getId() == null || event.getTitle() == null) {
            return Optional.empty();
        }

        List<String> signals = new ArrayList<>();

        // 1. Hazard Keyword & Topic Match
        HazardClassification eventHazard = classifyHazard(event.getTitle(), event.getEventType(), event.getCategory() != null ? event.getCategory().getKey() : null);
        HazardClassification articleHazard = classifyHazard(article.title(), article.topic(), null);

        double hazardScore = 0.0;
        if (eventHazard != HazardClassification.UNKNOWN && eventHazard == articleHazard) {
            hazardScore = 0.30;
            signals.add("HAZARD_MATCH (" + eventHazard.displayName + ")");
        } else if (eventHazard != HazardClassification.UNKNOWN && articleHazard != HazardClassification.UNKNOWN && eventHazard != articleHazard) {
            // Conflicting disaster types (e.g. earthquake vs flood)
            hazardScore = -0.40;
        }

        // Guardrail 1: Must align on disaster/hazard type
        if (hazardScore <= 0.0) {
            return Optional.empty();
        }

        // 2. Specific Geographic Entity & Place Match
        Set<String> placeTokens = extractPlaceTokens(event.getTitle());
        double placeScore = 0.0;
        String matchedPlace = null;
        boolean matchedSpecificEntity = false;

        String articleTitleLower = article.title().toLowerCase(Locale.ROOT);
        String locationNameLower = article.locationName() != null ? article.locationName().toLowerCase(Locale.ROOT) : "";

        for (String token : placeTokens) {
            if (containsWord(articleTitleLower, token) || containsWord(locationNameLower, token)) {
                if (BROAD_TERRITORIES.contains(token)) {
                    // Broad country match alone (e.g. "India") gets minimal credit
                    if (placeScore < 0.10) {
                        placeScore = 0.10;
                        matchedPlace = token;
                    }
                } else {
                    // Specific city, province, mountain, or named storm (e.g. "Hualien", "Remal", "Galveston")
                    placeScore = 0.25;
                    matchedPlace = token;
                    matchedSpecificEntity = true;
                    signals.add("NAMED_ENTITY (" + capitalize(token) + ")");
                    break;
                }
            }
        }

        // 3. Geographic Distance (only when BOTH article and event have trustworthy coordinates)
        Double distanceKm = null;
        double distanceScore = 0.0;

        if (article.latitude() != null && article.longitude() != null
                && event.getLatitude() != null && event.getLongitude() != null
                && isValidCoordinate(article.latitude(), article.longitude())
                && isValidCoordinate(event.getLatitude(), event.getLongitude())) {

            distanceKm = calculateHaversineDistanceKm(
                    article.latitude(), article.longitude(),
                    event.getLatitude(), event.getLongitude()
            );

            if (distanceKm <= 75.0) {
                distanceScore = 0.35;
                signals.add("GEOGRAPHIC_PROXIMITY (" + Math.round(distanceKm) + " km)");
            } else if (distanceKm <= 250.0) {
                distanceScore = 0.20;
                signals.add("REGIONAL_PROXIMITY (" + Math.round(distanceKm) + " km)");
            } else if (distanceKm <= 750.0) {
                distanceScore = 0.10;
                signals.add("SUB_CONTINENTAL_PROXIMITY (" + Math.round(distanceKm) + " km)");
            } else if (distanceKm > 1500.0) {
                // Verified coordinates are on different continents / distant regions
                distanceScore = -0.50;
                signals.add("GEOGRAPHIC_MISMATCH (" + Math.round(distanceKm) + " km)");
            }
        }

        // Guardrail 2: Must have a geographic anchor!
        // Either coordinate proximity (>0) OR specific sub-regional / entity match (>=0.20).
        // Broad country names alone without coordinates are rejected (e.g. two earthquakes in different places).
        boolean hasGeographicAnchor = (distanceScore > 0.0) || matchedSpecificEntity;
        if (!hasGeographicAnchor) {
            return Optional.empty();
        }

        // Guardrail 3: Incompatible geographic distance penalty
        if (distanceScore < 0.0) {
            return Optional.empty();
        }

        // 4. Temporal Proximity
        Instant articleTime = article.publishedAt() != null ? article.publishedAt() : parsePublishedDate(article.seendate());
        Instant eventTime = event.getEventTime();
        double temporalScore = 0.0;
        String deltaDesc = null;

        if (articleTime != null && eventTime != null) {
            long diffMinutes = Duration.between(eventTime, articleTime).toMinutes();

            if (diffMinutes < -1440) {
                // Article published more than 24 hours BEFORE event occurrence
                temporalScore = -0.40;
                signals.add("TEMPORAL_PRE_EVENT (" + Math.abs(diffMinutes / 60) + "h before)");
            } else if (diffMinutes >= -1440 && diffMinutes <= 720) {
                // Within 12h of occurrence
                temporalScore = 0.20;
                long hours = Math.max(0, Math.abs(diffMinutes / 60));
                deltaDesc = hours + "h delta";
                signals.add("TEMPORAL_PROXIMITY (" + deltaDesc + ")");
            } else if (diffMinutes > 720 && diffMinutes <= 2880) {
                // Between 12h and 48h after event
                temporalScore = 0.15;
                deltaDesc = (diffMinutes / 60) + "h delta";
                signals.add("TEMPORAL_WINDOW (" + deltaDesc + ")");
            } else if (diffMinutes > 2880 && diffMinutes <= 10080) {
                // 2 to 7 days
                temporalScore = 0.05;
                deltaDesc = (diffMinutes / 1440) + "d delta";
                signals.add("TEMPORAL_LAG (" + deltaDesc + ")");
            } else if (diffMinutes > 10080) {
                // Greater than 7 days: Historical event penalty
                temporalScore = -0.30;
                signals.add("HISTORICAL_DISCONNECT (>7d)");
            }
        }

        // Guardrail 4: Temporal disconnect (article before event or >7d old)
        if (temporalScore < 0.0) {
            return Optional.empty();
        }

        // 5. Total Score Computation
        double totalScore = hazardScore + placeScore + temporalScore + distanceScore;
        totalScore = Math.max(0.0, Math.min(1.0, totalScore));

        // Guardrail 5: Minimum correlation threshold
        if (totalScore < MIN_CORRELATION_THRESHOLD) {
            return Optional.empty();
        }

        String confidence = (totalScore >= STRONG_MATCH_THRESHOLD && distanceKm != null && distanceScore > 0.0)
                ? EventCorrelationDto.CONFIDENCE_STRONG
                : EventCorrelationDto.CONFIDENCE_POSSIBLE;

        String explanation = buildExplanation(confidence, eventHazard, matchedPlace, deltaDesc, distanceKm);

        return Optional.of(new EventCorrelationDto(
                event.getId(),
                event.getTitle(),
                event.getCategory() != null ? event.getCategory().getKey() : "disaster",
                event.getEventTime(),
                event.getLatitude() != null ? event.getLatitude() : 0.0,
                event.getLongitude() != null ? event.getLongitude() : 0.0,
                confidence,
                Math.round(totalScore * 100.0) / 100.0,
                signals,
                explanation,
                distanceKm != null ? Math.round(distanceKm * 10.0) / 10.0 : null
        ));
    }

    private String buildExplanation(
            String confidence,
            HazardClassification hazard,
            String place,
            String deltaDesc,
            Double distanceKm
    ) {
        StringBuilder sb = new StringBuilder();
        if (EventCorrelationDto.CONFIDENCE_STRONG.equals(confidence)) {
            sb.append("Strong potential match: Correlated ");
        } else {
            sb.append("Possible related coverage: Correlated ");
        }

        sb.append(hazard.displayName.toLowerCase(Locale.ROOT));
        if (place != null) {
            sb.append(" in ").append(capitalize(place));
        }

        if (distanceKm != null) {
            sb.append(" (").append(Math.round(distanceKm)).append(" km away");
            if (deltaDesc != null) {
                sb.append(", ").append(deltaDesc);
            }
            sb.append(")");
        } else if (deltaDesc != null) {
            sb.append(" (within ").append(deltaDesc).append(")");
        } else {
            sb.append(" during active event window");
        }
        sb.append(".");

        return sb.toString();
    }

    /**
     * Extracts distinctive place names and named entities from an event title.
     */
    public Set<String> extractPlaceTokens(String title) {
        if (title == null || title.isBlank()) {
            return Collections.emptySet();
        }

        Set<String> tokens = new HashSet<>();
        // Split by non-alphanumeric characters while keeping words
        String[] words = title.split("[^a-zA-Z0-9]+");

        for (String word : words) {
            String lower = word.toLowerCase(Locale.ROOT).trim();
            if (lower.length() >= 3 && !STOP_WORDS.contains(lower) && !isNumeric(lower)) {
                tokens.add(lower);
            }
        }
        return tokens;
    }

    /**
     * Classifies a title/topic string into canonical natural hazard types.
     */
    public HazardClassification classifyHazard(String text1, String text2, String text3) {
        String combined = ((text1 != null ? text1 : "") + " "
                + (text2 != null ? text2 : "") + " "
                + (text3 != null ? text3 : "")).toLowerCase(Locale.ROOT);

        if (matchesAny(combined, "earthquake", "quake", "tremor", "magnitude", "richter", "seismic", "aftershock", "tsunami")
                || Pattern.compile("\\bm\\s*\\d+(\\.\\d+)?\\b", Pattern.CASE_INSENSITIVE).matcher(combined).find()) {
            return HazardClassification.SEISMIC;
        }
        if (matchesAny(combined, "cyclone", "hurricane", "typhoon", "tropical storm", "storm surge", "remal", "biparjoy", "dana", "helene", "milton")) {
            return HazardClassification.TROPICAL_CYCLONE;
        }
        if (matchesAny(combined, "flood", "flash flood", "deluge", "inundation", "heavy rainfall", "monsoon flood")) {
            return HazardClassification.FLOOD;
        }
        if (matchesAny(combined, "wildfire", "bushfire", "forest fire", "firestorm")) {
            return HazardClassification.WILDFIRE;
        }
        if (matchesAny(combined, "volcano", "volcanic", "eruption", "lava", "ash plume", "kilauea")) {
            return HazardClassification.VOLCANO;
        }
        if (matchesAny(combined, "geomagnetic", "solar flare", "solar storm", "coronal mass ejection", "aurora")) {
            return HazardClassification.SPACE_WEATHER;
        }
        if (matchesAny(combined, "tornado", "blizzard", "hailstorm", "severe thunderstorm", "heatwave")) {
            return HazardClassification.SEVERE_WEATHER;
        }

        return HazardClassification.UNKNOWN;
    }

    public static double calculateHaversineDistanceKm(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return R * c;
    }

    private boolean isValidCoordinate(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isInfinite(lat) && lat >= -90.0 && lat <= 90.0
                && !Double.isNaN(lon) && !Double.isInfinite(lon) && lon >= -180.0 && lon <= 180.0;
    }

    private boolean matchesAny(String text, String... patterns) {
        for (String p : patterns) {
            if (containsWord(text, p)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsWord(String source, String word) {
        if (source == null || word == null || word.isEmpty()) return false;
        // Escape regex special chars in word
        String escaped = Pattern.quote(word);
        return Pattern.compile("\\b" + escaped + "\\b", Pattern.CASE_INSENSITIVE).matcher(source).find();
    }

    private boolean isNumeric(String str) {
        return str.matches("-?\\d+(\\.\\d+)?");
    }

    private String capitalize(String str) {
        if (str == null || str.isEmpty()) return "";
        return Character.toUpperCase(str.charAt(0)) + str.substring(1);
    }

    private Instant parsePublishedDate(String seendate) {
        if (seendate == null || seendate.isBlank()) return null;
        try {
            return Instant.from(GDELT_DATE_FORMAT.parse(seendate.trim()));
        } catch (Exception e) {
            return null;
        }
    }

    public enum HazardClassification {
        SEISMIC("Seismic Event"),
        TROPICAL_CYCLONE("Tropical Cyclone"),
        FLOOD("Flood Hazard"),
        WILDFIRE("Wildfire"),
        VOLCANO("Volcanic Activity"),
        SPACE_WEATHER("Space Weather"),
        SEVERE_WEATHER("Severe Weather"),
        UNKNOWN("General Event");

        public final String displayName;

        HazardClassification(String displayName) {
            this.displayName = displayName;
        }
    }
}
