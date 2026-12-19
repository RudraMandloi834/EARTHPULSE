package com.earthpulse.api.sports.model;

import java.util.List;
import java.util.Locale;

/**
 * The sports topics the Sports Spotlight understands.
 *
 * <p>This is a read-time refinement of the existing first-party {@code SPORTS}
 * article category: the crawler already classifies articles as SPORTS, and this
 * enum answers the narrower question "which sport is this about?". Keywords are
 * conservative identity terms — a generic word such as "match", "player" or
 * "coach" is deliberately absent, because those words also occur in political
 * and entertainment coverage.</p>
 *
 * <p>Three evidence surfaces are recognised, in descending trust order:</p>
 * <ol>
 *   <li>the headline (weight 1.0),</li>
 *   <li>the publisher's own URL taxonomy, e.g. {@code /sports/cricket/}
 *       (weight 0.8) — publisher metadata, not an inference,</li>
 *   <li>the summary (weight 0.4).</li>
 * </ol>
 *
 * <p>Non-Latin scripts are supported: the normalisation keeps Unicode letters,
 * so Hindi cricket coverage ("वर्ल्ड कप", "क्रिकेट") is classified instead of
 * being silently dropped.</p>
 */
public enum SportsTopic {

    CRICKET(
            "Cricket",
            List.of("cricket", "cricketer", "icc", "bcci", "test match", "test series", "one-day international",
                    "one day international", "odi", "odi series", "t20", "t20i", "t20 series", "ipl",
                    "indian premier league", "big bash", "bbl", "psl", "the hundred", "sa20",
                    "county championship", "ranji trophy", "duleep trophy", "smat", "vijay hazare",
                    "women's premier league", "wpl", "lanka premier league", "il t20",
                    "ashes", "wicket", "wicketkeeper", "batsman", "batsmen", "batter", "batting",
                    "bowler", "bowling", "all-rounder", "spin bowler", "run out", "stumping",
                    "innings", "century", "half-century", "maiden over", "world cup",
                    "world test championship", "wtc", "champions trophy", "asia cup",
                    "क्रिकेट", "वर्ल्ड कप", "विश्व कप", "आईपीएल", "टीम इंडिया", "वनडे", "टेस्ट"),
            List.of("/cricket/", "/ipl/", "/t20/", "/odi/", "/world-cup/")
    ),

    FOOTBALL(
            "Football",
            List.of("football", "footballer", "soccer", "fifa", "uefa", "premier league", "la liga", "serie a",
                    "bundesliga", "ligue 1", "champions league", "europa league", "world cup qualifier",
                    "fifa world cup", "uefa euro", "copa america", "afcon", "afc asian cup", "mls",
                    "club world cup", "fa cup", "copa del rey", "concacaf",
                    "midfielder", "goalkeeper", "penalty shootout", "free kick", "corner kick",
                    "hat trick", "own goal", "offside", "transfer window", "loan deal",
                    "फुटबॉल", "फुटबाल"),
            List.of("/football/", "/soccer/", "/premier-league/", "/epl/")
    ),

    TENNIS(
            "Tennis",
            List.of("tennis", "atp", "atp tour", "wta", "wta tour", "grand slam", "wimbledon",
                    "us open tennis", "french open", "roland garros", "australian open",
                    "davis cup", "billie jean king cup", "masters 1000", "indian wells",
                    "miami open", "madrid open", "italian open", "queens club",
                    "tiebreak", "tie-break", "aces", "double fault", "doubles title",
                    "singles title", "seeded player", "टेनिस"),
            List.of("/tennis/", "/wimbledon/", "/atp/", "/wta/")
    ),

    BASKETBALL(
            "Basketball",
            List.of("basketball", "nba", "wnba", "fiba", "euroleague", "nba finals",
                    "three-pointer", "three pointer", "slam dunk", "free throw", "basket",
                    "playoff seed", "playoffs", "बास्केटबॉल"),
            List.of("/basketball/", "/nba/")
    ),

    MOTORSPORT(
            "Formula 1 / Motorsport",
            List.of("formula 1", "formula one", "f1", "motorsport", "motor racing", "grand prix",
                    "pole position", "pit stop", "dnf", "fastest lap", "world rally",
                    "world rally championship", "wrc", "moto gp", "motogp", "nascar", "indycar",
                    "indy 500", "le mans", "supercars", "formula e",
                    "constructors championship", "drivers championship",
                    "फॉर्मूला वन", "मोटरस्पोर्ट"),
            List.of("/motorsport/", "/formula-1/", "/formula1/", "/grand-prix/", "/f1/")
    ),

    BADMINTON(
            "Badminton",
            List.of("badminton", "bwf", "shuttle", "shuttlecock", "men's singles badminton",
                    "sudirman cup", "thomas cup", "uber cup", "all england open", "all england",
                    "india open", "malaysia open", "indonesia open", "denmark open", "बैडमिंटन"),
            List.of("/badminton/", "/bwf/")
    ),

    HOCKEY(
            "Hockey",
            List.of("hockey", "nhl", "fih", "fih pro league", "pro league", "penalty corner",
                    "power play goal", "stanley cup", "ice hockey", "field hockey",
                    "azlan shah cup", "hockey india league", "hil", "हॉकी"),
            List.of("/hockey/", "/nhl/", "/fih/")
    ),

    ATHLETICS(
            "Athletics",
            List.of("athletics", "athlete", "track and field", "marathon", "half marathon", "sprint",
                    "relay", "heptathlon", "decathlon", "long jump", "high jump", "triple jump",
                    "pole vault", "shot put", "discus", "javelin", "hammer throw", "steeplechase",
                    "cross country", "world athletics", "diamond league", "race walking",
                    "एथलेटिक्स"),
            List.of("/athletics/", "/marathon/", "/track-and-field/")
    ),

    OTHER_SPORTS(
            "Other Sports",
            List.of("golf", "pga tour", "ryder cup", "the masters", "open championship", "golf major",
                    "rugby", "six nations", "boxing", "wbo", "wba", "ibf", "ufc", "mma", "wrestling",
                    "swimming", "table tennis", "squash", "olympic shooting", "shooting championship",
                    "archery", "chess", "weightlifting", "judo", "karate", "taekwondo", "sailing",
                    "cycling", "tour de france", "giro d'italia", "vuelta", "volleyball", "handball",
                    "baseball", "mlb", "world series", "softball", "nfl", "super bowl", "kabaddi",
                    "pro kabaddi", "esports", "olympics", "olympic games", "paralympics",
                    "commonwealth games", "asian games", "winter olympics", "skiing", "snowboarding",
                    "figure skating", "speed skating", "curling", "bobsleigh", "luge", "biathlon",
                    "ओलंपिक", "कबड्डी", "शतरंज", "मुक्केबाजी", "कुश्ती", "तैराकी", "गोल्फ"),
            List.of("/olympics/", "/swimming/", "/golf/", "/boxing/", "/kabaddi/", "/chess/")
    );

    private final String label;
    private final List<String> keywords;
    private final List<String> urlTokens;

    SportsTopic(String label, List<String> keywords, List<String> urlTokens) {
        this.label = label;
        this.keywords = keywords;
        this.urlTokens = urlTokens;
    }

    public String getLabel() {
        return label;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    public List<String> getUrlTokens() {
        return urlTokens;
    }

    /**
     * Normalises text for keyword matching: lower-cased, punctuation flattened
     * to spaces. Unicode letters, digits and combining marks are preserved so
     * non-Latin scripts (for example Hindi cricket coverage) remain matchable.
     */
    public static String normalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return " " + text.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}\\p{M}\\s'-]", " ")
                .replaceAll("\\s+", " ")
                + " ";
    }

    /** True when a keyword occurs as a bounded term in the normalised text. */
    public boolean matches(String normalizedText) {
        return !matchedKeywords(normalizedText, 1).isEmpty();
    }

    /** Collects the keyword signals actually present in the normalised text (bounded). */
    public List<String> matchedKeywords(String normalizedText, int maxSignals) {
        List<String> matched = new java.util.ArrayList<>();
        if (normalizedText == null || normalizedText.isBlank()) {
            return matched;
        }
        for (String keyword : keywords) {
            String target = " " + keyword.toLowerCase(Locale.ROOT).trim() + " ";
            if (normalizedText.contains(target)) {
                matched.add(keyword);
                if (matched.size() >= maxSignals) {
                    break;
                }
            }
        }
        return matched;
    }

    /**
     * Publisher URL taxonomy signals, e.g. {@code /sports/cricket/}. Only
     * explicit path segments count, so a query string cannot fake a topic.
     */
    public List<String> matchedUrlTokens(String url, int maxSignals) {
        List<String> matched = new java.util.ArrayList<>();
        if (url == null || url.isBlank()) {
            return matched;
        }
        String path = url.toLowerCase(Locale.ROOT);
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            path = path.substring(0, queryIndex);
        }
        for (String token : urlTokens) {
            if (path.contains(token)) {
                matched.add(token);
                if (matched.size() >= maxSignals) {
                    break;
                }
            }
        }
        return matched;
    }
}
