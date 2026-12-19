package com.earthpulse.api.cricket.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Token- and alias-aware cricket search specification shared between native PostgreSQL queries
 * and in-memory {@link CricketMatchFilter} evaluation so reversed matchups, standard team/league
 * abbreviations, and canonical aliases behave consistently without substring false positives.
 */
public final class CricketSearchSpec {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern VS_SEPARATOR = Pattern.compile("\\s+(?:vs?|versus)\\s+");
    private static final Pattern TRAILING_VS = Pattern.compile("\\s+(?:vs?|versus)$");
    private static final Pattern REGEX_META = Pattern.compile("([\\\\.*+?\\[\\](){}|^$])");

    private static final Map<String, List<String>> ALIAS_GROUPS = buildAliasGroups();
    private static final Set<String> SHORT_CODES = buildShortCodeSet();

    private final boolean versusQuery;
    private final String normalizedQuery;
    private final List<SearchGroup> groups;
    private final SearchGroup wholePhraseGroup;

    private CricketSearchSpec(boolean versusQuery,
                              String normalizedQuery,
                              List<SearchGroup> groups,
                              SearchGroup wholePhraseGroup) {
        this.versusQuery = versusQuery;
        this.normalizedQuery = normalizedQuery;
        this.groups = groups;
        this.wholePhraseGroup = wholePhraseGroup;
    }

    public static CricketSearchSpec parse(String rawQuery) {
        String norm = normalizeText(rawQuery);
        if (norm.isBlank()) {
            return new CricketSearchSpec(false, "", List.of(), null);
        }

        Matcher vsMatcher = VS_SEPARATOR.matcher(norm);
        if (vsMatcher.find()) {
            String left = norm.substring(0, vsMatcher.start()).trim();
            String right = norm.substring(vsMatcher.end()).trim();
            // Handle multiple/incomplete "vs" gracefully: match all non-blank team sides symmetrically
            if (!left.isEmpty() && !right.isEmpty()) {
                List<SearchGroup> sides = List.of(buildGroup(left, true), buildGroup(right, true));
                return new CricketSearchSpec(true, norm, sides, null);
            }
        }

        String strippedTrailingVs = TRAILING_VS.matcher(norm).replaceAll("").trim();
        if (strippedTrailingVs.isEmpty()) {
            return new CricketSearchSpec(false, norm, List.of(), null);
        }

        SearchGroup wholePhrase = buildGroup(strippedTrailingVs, false);
        // Split on whitespace for multi-word free-text searches unless the whole phrase is itself a single alias
        List<SearchGroup> tokenGroups = new ArrayList<>();
        for (String token : strippedTrailingVs.split(" ")) {
            if (token.isBlank() || "vs".equals(token) || "v".equals(token) || "versus".equals(token)) {
                continue;
            }
            tokenGroups.add(buildGroup(token, false));
        }
        if (tokenGroups.isEmpty()) {
            tokenGroups.add(wholePhrase);
        }
        return new CricketSearchSpec(false, strippedTrailingVs, List.copyOf(tokenGroups), wholePhrase);
    }

    public boolean isEmpty() {
        return groups.isEmpty();
    }

    public boolean isVersusQuery() {
        return versusQuery;
    }

    public String normalizedQuery() {
        return normalizedQuery;
    }

    public List<SearchGroup> groups() {
        return groups;
    }

    public SearchGroup wholePhraseGroup() {
        return wholePhraseGroup;
    }

    /** In-memory evaluation consistent with SQL search semantics. */
    public boolean matches(CricketMatch match) {
        if (match == null || groups.isEmpty()) {
            return true;
        }
        String teamFieldsNormalized = normalizeTeamAndHeadlineText(match);
        String allFieldsNormalized = normalizeAllMatchText(match);
        String targetText = versusQuery ? teamFieldsNormalized : allFieldsNormalized;

        if (!versusQuery && wholePhraseGroup != null && wholePhraseGroup.javaPattern().matcher(allFieldsNormalized).find()) {
            return true;
        }
        for (SearchGroup group : groups) {
            if (!group.javaPattern().matcher(targetText).find()) {
                return false;
            }
        }
        return true;
    }

    public static String normalizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String lower = raw.toLowerCase(Locale.ROOT)
                .replace('\'', ' ')
                .replace('\u2019', ' ')
                .replace(".", "");
        String cleaned = NON_ALNUM.matcher(lower).replaceAll(" ");
        return MULTI_SPACE.matcher(cleaned).replaceAll(" ").trim();
    }

    private static String normalizeTeamAndHeadlineText(CricketMatch match) {
        StringBuilder sb = new StringBuilder();
        appendNorm(sb, match.headline());
        if (match.teams() != null) {
            for (TeamRef team : match.teams()) {
                if (team != null) {
                    appendNorm(sb, team.name());
                    appendNorm(sb, team.shortName());
                }
            }
        }
        return sb.toString().trim();
    }

    private static String normalizeAllMatchText(CricketMatch match) {
        StringBuilder sb = new StringBuilder(normalizeTeamAndHeadlineText(match));
        appendNorm(sb, match.series());
        appendNorm(sb, match.venue());
        return sb.toString().trim();
    }

    private static void appendNorm(StringBuilder sb, String raw) {
        String n = normalizeText(raw);
        if (!n.isEmpty()) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(n);
        }
    }

    private static SearchGroup buildGroup(String normalizedTerm, boolean strictPhrase) {
        LinkedHashSet<String> variants = new LinkedHashSet<>();
        variants.add(normalizedTerm);
        List<String> expanded = ALIAS_GROUPS.get(normalizedTerm);
        if (expanded != null) {
            variants.addAll(expanded);
        }
        // Handle bidirectional city spelling swaps inside longer team phrases
        if (normalizedTerm.contains("bangalore")) {
            variants.add(normalizedTerm.replace("bangalore", "bengaluru"));
        } else if (normalizedTerm.contains("bengaluru")) {
            variants.add(normalizedTerm.replace("bengaluru", "bangalore"));
        }

        List<String> exactCodes = new ArrayList<>();
        List<String> javaBranches = new ArrayList<>();
        List<String> pgBranches = new ArrayList<>();

        for (String variant : variants) {
            if (variant == null || variant.isBlank()) {
                continue;
            }
            exactCodes.add(variant);
            String escaped = REGEX_META.matcher(variant).replaceAll("\\\\$1");
            boolean allowPrefix = !strictPhrase
                    && variant.length() >= 4
                    && !variant.contains(" ")
                    && !SHORT_CODES.contains(variant)
                    && !"india".equals(variant)
                    && !"sri".equals(variant)
                    && !"women".equals(variant);
            if (allowPrefix) {
                javaBranches.add("\\b" + escaped);
                pgBranches.add("\\m" + escaped);
            } else {
                javaBranches.add("\\b" + escaped + "\\b");
                pgBranches.add("\\m" + escaped + "\\M");
            }
        }

        String javaRegex = "(?:" + String.join("|", javaBranches) + ")";
        String pgRegex = "(?:" + String.join("|", pgBranches) + ")";
        return new SearchGroup(
                normalizedTerm,
                List.copyOf(exactCodes),
                Pattern.compile(javaRegex, Pattern.CASE_INSENSITIVE),
                pgRegex);
    }

    private static Map<String, List<String>> buildAliasGroups() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        registerBidirectional(map, List.of("ind", "india"));
        registerBidirectional(map, List.of("ind w", "indw", "in w", "india w", "india women", "india womens"));
        registerBidirectional(map, List.of("ind u19", "ind19", "india u19", "india under 19", "india under 19s"));
        registerBidirectional(map, List.of("ind w u19", "indw19", "india women u19", "india u19 women", "india women under 19s"));
        registerBidirectional(map, List.of("ind a", "inda", "india a"));
        registerBidirectional(map, List.of("ind a women", "india a women", "india women a", "ind w a"));

        registerBidirectional(map, List.of("sl", "sri lanka"));
        registerBidirectional(map, List.of("sl w", "slw", "sri lanka women"));
        registerBidirectional(map, List.of("aus", "australia"));
        registerBidirectional(map, List.of("aus w", "ausw", "australia women"));
        registerBidirectional(map, List.of("eng", "england"));
        registerBidirectional(map, List.of("eng w", "engw", "england women"));
        registerBidirectional(map, List.of("sa", "rsa", "south africa"));
        registerBidirectional(map, List.of("sa w", "rsaw", "rsa w", "south africa women"));
        registerBidirectional(map, List.of("nz", "new zealand"));
        registerBidirectional(map, List.of("nz w", "nzw", "new zealand women"));
        registerBidirectional(map, List.of("pak", "pakistan"));
        registerBidirectional(map, List.of("pak w", "pakw", "pakistan women"));
        registerBidirectional(map, List.of("ban", "bd", "bangladesh"));
        registerBidirectional(map, List.of("ban w", "bd w", "banw", "bangladesh women"));
        registerBidirectional(map, List.of("wi", "west indies", "windies"));
        registerBidirectional(map, List.of("wi w", "wiw", "west indies women"));
        registerBidirectional(map, List.of("afg", "afghanistan"));
        registerBidirectional(map, List.of("ire", "ireland"));
        registerBidirectional(map, List.of("zim", "zimbabwe"));
        registerBidirectional(map, List.of("sco", "scotland"));
        registerBidirectional(map, List.of("ned", "netherlands"));
        registerBidirectional(map, List.of("uae", "united arab emirates"));
        registerBidirectional(map, List.of("usa", "united states"));
        registerBidirectional(map, List.of("png", "papua new guinea"));
        registerBidirectional(map, List.of("nep", "nepal"));
        registerBidirectional(map, List.of("nam", "namibia"));
        registerBidirectional(map, List.of("omn", "oman"));

        registerBidirectional(map, List.of("ipl", "indian premier league"));
        registerBidirectional(map, List.of("wpl", "women s premier league", "womens premier league"));
        registerBidirectional(map, List.of("bbl", "big bash league", "big bash"));
        registerBidirectional(map, List.of("wbbl", "women s big bash league", "womens big bash", "women s big bash"));
        registerBidirectional(map, List.of("psl", "pakistan super league"));
        registerBidirectional(map, List.of("cpl", "caribbean premier league"));
        registerBidirectional(map, List.of("ilt20", "international league t20"));
        registerBidirectional(map, List.of("mlc", "major league cricket"));
        registerBidirectional(map, List.of("bpl", "bangladesh premier league"));
        registerBidirectional(map, List.of("lpl", "lanka premier league"));
        registerBidirectional(map, List.of("vht", "vijay hazare", "vijay hazare trophy"));
        registerBidirectional(map, List.of("smat", "syed mushtaq ali", "syed mushtaq ali trophy"));
        registerBidirectional(map, List.of("bgt", "border gavaskar", "border gavaskar trophy"));
        registerBidirectional(map, List.of("wtc", "world test championship"));

        registerBidirectional(map, List.of("csk", "chennai super kings"));
        registerBidirectional(map, List.of("mi", "mumbai indians"));
        registerBidirectional(map, List.of("rcb", "royal challengers bengaluru", "royal challengers bangalore"));
        registerBidirectional(map, List.of("kkr", "kolkata knight riders"));
        registerBidirectional(map, List.of("srh", "sunrisers hyderabad"));
        registerBidirectional(map, List.of("dc", "delhi capitals"));
        registerBidirectional(map, List.of("rr", "rajasthan royals"));
        registerBidirectional(map, List.of("pbks", "kxip", "punjab kings"));
        registerBidirectional(map, List.of("gt", "gujarat titans"));
        registerBidirectional(map, List.of("lsg", "lucknow super giants"));

        registerBidirectional(map, List.of("mum", "mumbai"));
        registerBidirectional(map, List.of("tn", "tamil nadu"));
        registerBidirectional(map, List.of("kar", "karnataka"));
        registerBidirectional(map, List.of("del", "delhi"));
        return Map.copyOf(map);
    }

    private static void registerBidirectional(Map<String, List<String>> map, List<String> synonyms) {
        for (String key : synonyms) {
            map.merge(key, synonyms, (existing, incoming) -> {
                LinkedHashSet<String> merged = new LinkedHashSet<>(existing);
                merged.addAll(incoming);
                return List.copyOf(merged);
            });
        }
    }

    private static Set<String> buildShortCodeSet() {
        Set<String> codes = new LinkedHashSet<>();
        for (String key : ALIAS_GROUPS.keySet()) {
            if (!key.contains(" ") && key.length() <= 5) {
                codes.add(key);
            }
        }
        return Set.copyOf(codes);
    }

    public record SearchGroup(
            String normalizedTerm,
            List<String> exactCodes,
            Pattern javaPattern,
            String postgresRegex) {
    }
}
