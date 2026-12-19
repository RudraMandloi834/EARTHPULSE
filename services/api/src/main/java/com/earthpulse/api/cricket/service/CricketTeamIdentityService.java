package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketTeamAliasEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.entity.CricketTeamProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.repository.CricketTeamAliasRepository;
import com.earthpulse.api.cricket.repository.CricketTeamProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canonical team identity resolution and hierarchy separation.
 *
 * <p>Strictly separates India Men's, India Women's, India U19, India Women's
 * U19, India A, India A Women, Indian domestic associations, IPL/WPL
 * franchises, and tournament qualifier placeholders. Never classifies a team as
 * India based on substrings like {@code "ind"} (e.g. Indonesia, West Indies,
 * Windies).</p>
 */
@Service
public class CricketTeamIdentityService {

    private static final Pattern WOMEN_PATTERN =
            Pattern.compile(".*\\b(women|womens|woman|wmns|wpl)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern MENS_EXPLICIT_PATTERN =
            Pattern.compile(".*\\b(men|mens)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern U19_PATTERN =
            Pattern.compile(".*\\b(under\\s*-?\\s*19s?|u\\s*-?\\s*19s?)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern U23_PATTERN =
            Pattern.compile(".*\\b(under\\s*-?\\s*23s?|u\\s*-?\\s*23s?)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMERGING_PATTERN =
            Pattern.compile(".*\\b(emerging|colts)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern A_TEAM_PATTERN =
            Pattern.compile("^(?:england\\s+lions|(?!team\\s+a\\b)(?!group\\s+a\\b)(?:[a-z]{3,}(?:\\s+[a-z]{2,})*)\\s+a(?:\\s+(?:women|womens|men|mens))?)$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern SLOT_PATTERN =
            Pattern.compile("^(?:[ab]\\d+(?:\\s+[a-z]{2,4})?|tbc|tbd|qualifier(?:\\s+\\d+|\\s+[ab]|\\s+winner)?|winner\\s+.*|loser\\s+.*|runner\\s*-?\\s*up.*|group\\s+[ab]\\d+|(?:[a-z]{1,2}\\d)\\s*(?:vs?|/)?)$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern EXPLICIT_INDIA_NAME =
            Pattern.compile("^india(?:\\s+(?:men|mens|women|womens|under\\s*-?\\s*19s?|u\\s*-?\\s*19s?|a))+$|^india$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD_INDIA =
            Pattern.compile(".*\\bindia\\b.*", Pattern.CASE_INSENSITIVE);

    private static final Set<String> NON_INDIA_COUNTRIES = Set.of(
            "indonesia", "indiana", "west indies", "windies"
    );

    private static final Set<String> SENIOR_INTERNATIONAL_ROOTS = Set.of(
            "india", "australia", "england", "new zealand", "south africa", "pakistan",
            "sri lanka", "bangladesh", "afghanistan", "west indies", "windies", "ireland",
            "zimbabwe", "scotland", "netherlands", "nepal", "united arab emirates", "uae",
            "namibia", "oman", "usa", "u s a", "united states", "canada",
            "papua new guinea", "hong kong", "kenya", "uganda", "nigeria", "tanzania",
            "kuwait", "bahrain", "qatar", "saudi arabia", "bhutan", "maldives",
            "malaysia", "singapore", "thailand", "indonesia", "japan", "jersey",
            "guernsey", "italy", "germany", "denmark", "bermuda", "cayman islands",
            "gambia", "mali", "rwanda", "botswana", "malawi", "ghana", "sierra leone",
            "england lions"
    );

    private static final Map<String, String> SAFE_STATIC_ALIASES = Map.ofEntries(
            Map.entry("india", "team-in-india-mens-senior"),
            Map.entry("team india", "team-in-india-mens-senior"),
            Map.entry("india men", "team-in-india-mens-senior"),
            Map.entry("india women", "team-in-india-womens-senior"),
            Map.entry("india women s", "team-in-india-womens-senior"),
            Map.entry("india w", "team-in-india-womens-senior"),
            Map.entry("ind w", "team-in-india-womens-senior"),
            Map.entry("india under 19s", "team-in-india-mens-u19"),
            Map.entry("india under 19", "team-in-india-mens-u19"),
            Map.entry("india u19", "team-in-india-mens-u19"),
            Map.entry("india u 19", "team-in-india-mens-u19"),
            Map.entry("india women under 19s", "team-in-india-womens-u19"),
            Map.entry("india women u19", "team-in-india-womens-u19"),
            Map.entry("india under 19s women", "team-in-india-womens-u19"),
            Map.entry("india u19 women", "team-in-india-womens-u19"),
            Map.entry("india a", "team-in-india-mens-a"),
            Map.entry("india a women", "team-in-india-womens-a"),
            Map.entry("india women a", "team-in-india-womens-a"),
            Map.entry("ind a women", "team-in-india-womens-a"),
            Map.entry("ind w a", "team-in-india-womens-a"),
            Map.entry("royal challengers bangalore", "team-in-fran-rcb"),
            Map.entry("royal challengers bengaluru", "team-in-fran-rcb"),
            Map.entry("royal challengers bangalore women", "team-in-fran-rcb-w"),
            Map.entry("royal challengers bengaluru women", "team-in-fran-rcb-w"),
            Map.entry("mumbai indians", "team-in-fran-mi"),
            Map.entry("mumbai indians women", "team-in-fran-mi-w"),
            Map.entry("mumbai", "team-in-dom-mumbai"),
            Map.entry("delhi capitals", "team-in-fran-dc"),
            Map.entry("delhi capitals women", "team-in-fran-dc-w"),
            Map.entry("delhi", "team-in-dom-delhi"),
            Map.entry("chennai super kings", "team-in-fran-csk"),
            Map.entry("kolkata knight riders", "team-in-fran-kkr"),
            Map.entry("gujarat titans", "team-in-fran-gt"),
            Map.entry("gujarat giants", "team-in-fran-gg-w"),
            Map.entry("gujarat giants women", "team-in-fran-gg-w"),
            Map.entry("up warriorz", "team-in-fran-upw-w"),
            Map.entry("up warriorz women", "team-in-fran-upw-w")
    );

    private static final Set<String> INDIA_DOMESTIC_SERIES_HINTS = Set.of(
            "ranji", "vijay hazare", "syed mushtaq", "duleep", "irani", "deodhar",
            "indian domestic", "maharaja", "tnpl", "kpl", "up t20", "delhi premier league",
            "senior women s one day", "senior women s t20", "cooch behar", "ck nayudu", "col c k nayudu"
    );

    private static final Set<String> GLOBAL_DOMESTIC_SERIES_HINTS = Set.of(
            "plunket shield", "ford trophy", "super smash", "hallyburton johnstone", "nzc women",
            "sheffield shield", "women s national cricket league", "womens national cricket league", "wncl",
            "marsh cup", "dean jones", "csa 3 day", "csa 4 day", "csa provincial", "csa women pro",
            "csa t20", "county championship", "vitality blast", "royal london", "metro bank",
            "rachel heyhoe", "charlotte edwards", "bob willis", "quaid e azam", "logan cup",
            "pro50", "major league tournament", "pm cup", "pakistan cup", "president s trophy",
            "national t20", "regional four day", "super50"
    );

    private static final Set<String> FRANCHISE_SERIES_HINTS = Set.of(
            "ipl", "indian premier league", "indian street premier league", "wpl",
            "womens premier league", "women s premier league", "bbl", "big bash", "wbbl",
            "psl", "pakistan super league", "cpl", "caribbean premier league", "sa20", "ilt20",
            "international league t20", "mlc", "major league cricket", "the hundred",
            "bpl", "bangladesh premier league", "lpl", "lanka premier league",
            "nepal premier league", "global t20", "ispl", "abu dhabi t10", "legends league"
    );

    private static final Set<String> FRANCHISE_TEAM_HINTS = Set.of(
            "super kings", "knight riders", "indians", "capitals", "royals", "challengers",
            "sunrisers", "gujarat titans", "warriorz", "super giants", "punjab kings",
            "hobart hurricanes", "brisbane heat", "sydney sixers", "sydney thunder",
            "adelaide strikers", "perth scorchers", "melbourne stars", "melbourne renegades",
            "desert vipers", "gulf giants", "mi emirates", "mi cape town", "mi new york",
            "san francisco unicorns", "seattle orcas", "washington freedom",
            "lahore qalandars", "karachi kings", "islamabad united", "peshawar zalmi",
            "multan sultans", "quetta gladiators", "trent rockets", "oval invincibles",
            "southern brave", "northern superchargers", "welsh fire", "manchester originals",
            "birmingham phoenix", "london spirit"
    );

    private static final Set<String> INDIA_FRANCHISE_TEAM_HINTS = Set.of(
            "mumbai indians", "chennai super kings", "royal challengers", "kolkata knight riders",
            "sunrisers hyderabad", "delhi capitals", "rajasthan royals", "punjab kings",
            "gujarat titans", "lucknow super giants", "gujarat giants", "up warriorz"
    );

    private static final Set<String> EXPLICIT_INTERNATIONAL_SERIES_HINTS = Set.of(
            "icc ", "world cup", "champions trophy", "asia cup", "world test championship",
            "the ashes", "border gavaskar", "women s championship", "womens championship"
    );

    private final CricketTeamRepository teamRepository;
    private final CricketTeamAliasRepository aliasRepository;
    private final CricketTeamProviderMappingRepository teamMappingRepository;

    public CricketTeamIdentityService() {
        this(null, null, null);
    }

    @Autowired
    public CricketTeamIdentityService(CricketTeamRepository teamRepository,
                                      CricketTeamAliasRepository aliasRepository,
                                      CricketTeamProviderMappingRepository teamMappingRepository) {
        this.teamRepository = teamRepository;
        this.aliasRepository = aliasRepository;
        this.teamMappingRepository = teamMappingRepository;
    }

    /** Lightweight isolated-test instance without repository persistence. */
    public static CricketTeamIdentityService inMemoryFallback() {
        return new CricketTeamIdentityService(null, null, null);
    }

    public ResolvedTeam resolveTeam(CricketProvider provider, TeamDto dto, String seriesContext) {
        if (dto == null || dto.name() == null || dto.name().isBlank()) {
            return null;
        }
        String rawName = dto.name().trim();
        String providerTeamId = blankToNull(dto.id());
        String shortName = blankToNull(dto.shortName());
        String logoUrl = blankToNull(dto.logoUrl());
        String normName = CricketIdentityUtils.normalize(rawName);
        if (normName.isBlank()) {
            return null;
        }

        // Compute explicit traits from name + cautious series disambiguation
        ClassifiedTraits traits = classifyNameAndContext(rawName, normName, seriesContext);

        // 1. Provider team ID lookup (when DB is wired and provider ID exists)
        if (teamMappingRepository != null && teamRepository != null
                && provider != null && providerTeamId != null) {
            Optional<CricketTeamProviderMappingEntity> existingMap =
                    teamMappingRepository.findByProviderAndProviderTeamId(provider.name(), providerTeamId);
            if (existingMap.isPresent()) {
                Optional<CricketTeamEntity> existingTeam = teamRepository.findById(existingMap.get().getTeamId());
                if (existingTeam.isPresent() && isCompatibleTeamTraits(existingTeam.get(), traits)) {
                    CricketTeamEntity upgraded = upgradeUnknownScopeIfSafe(existingTeam.get(), traits);
                    persistProviderTeamMapping(provider, providerTeamId, upgraded.getId(),
                            rawName, shortName, logoUrl, existingMap.get().getConfidence());
                    return toResolvedTeam(upgraded, providerTeamId, rawName, shortName, logoUrl,
                            existingMap.get().getConfidence(), "PROVIDER_ID");
                }
            }
        }

        // 2. Context-disambiguated alias lookup (e.g., "India" inside Women's / U19 / A series)
        CricketTeamEntity resolved = lookupAliasHierarchy(normName, traits, seriesContext);
        if (resolved != null) {
            CricketTeamEntity upgraded = upgradeUnknownScopeIfSafe(resolved, traits);
            if (provider != null && providerTeamId != null) {
                persistProviderTeamMapping(provider, providerTeamId, upgraded.getId(),
                        rawName, shortName, logoUrl, 0.95);
            }
            return toResolvedTeam(upgraded, providerTeamId, rawName, shortName, logoUrl, 0.95, "EXACT_ALIAS");
        }

        // 3. Deterministic structured identity (persisted when repositories exist, pure in-memory otherwise)
        String normalizedKey = traits.normalizedRoot() + "|" + traits.gender() + "|" + traits.ageGroup() + "|" + traits.teamScope();
        String deterministicId = "team-" + sha256Prefix(normalizedKey, 16);

        if (teamRepository != null) {
            CricketTeamEntity entity = teamRepository.findByNormalizedKey(normalizedKey)
                    .map(existing -> upgradeUnknownScopeIfSafe(existing, traits))
                    .orElseGet(() -> createTeamEntity(deterministicId, rawName, normalizedKey, shortName, logoUrl, traits));
            if (aliasRepository != null && !traits.contextPromoted()) {
                persistAliasIfAbsent(normName, rawName, entity.getId());
            }
            if (provider != null && providerTeamId != null) {
                persistProviderTeamMapping(provider, providerTeamId, entity.getId(),
                        rawName, shortName, logoUrl, 0.85);
            }
            return toResolvedTeam(entity, providerTeamId, rawName, shortName, logoUrl, 0.85, "STRUCTURED_NEW");
        }

        CricketTeamEntity inMem = new CricketTeamEntity();
        inMem.setId(Optional.ofNullable(SAFE_STATIC_ALIASES.get(normName)).orElse(deterministicId));
        inMem.setCanonicalName(rawName);
        inMem.setNormalizedKey(normalizedKey);
        inMem.setShortName(shortName);
        inMem.setCountryCode(traits.countryCode());
        inMem.setGender(traits.gender());
        inMem.setAgeGroup(traits.ageGroup());
        inMem.setTeamScope(traits.teamScope());
        inMem.setIndiaTeam(traits.indiaTeam());
        inMem.setLogoUrl(logoUrl);
        return toResolvedTeam(inMem, providerTeamId, rawName, shortName, logoUrl, 0.85, "STRUCTURED_IN_MEMORY");
    }

    public ResolvedTeam resolveFromName(String teamName, String shortName, String seriesContext) {
        return resolveTeam(null, new TeamDto(null, teamName, shortName, null), seriesContext);
    }

    public MatchClassification classifyMatch(ResolvedTeam home,
                                             ResolvedTeam away,
                                             String seriesContext,
                                             CricketMatchFormat format) {
        String seriesLower = CricketIdentityUtils.normalize(seriesContext);
        String category;
        if ((home != null && "WOMENS".equals(home.gender()))
                || (away != null && "WOMENS".equals(away.gender()))
                || WOMEN_PATTERN.matcher(seriesLower).matches()) {
            category = "WOMENS";
        } else if ((home != null && ("U19".equals(home.ageGroup()) || "U23".equals(home.ageGroup())))
                || (away != null && ("U19".equals(away.ageGroup()) || "U23".equals(away.ageGroup())))
                || U19_PATTERN.matcher(seriesLower).matches()
                || U23_PATTERN.matcher(seriesLower).matches()) {
            category = "YOUTH";
        } else if ((home != null && "MENS".equals(home.gender()))
                || (away != null && "MENS".equals(away.gender()))) {
            category = "MENS";
        } else {
            category = "UNKNOWN";
        }

        String scope;
        if ((home != null && "TOURNAMENT_SLOT".equals(home.teamScope()))
                || (away != null && "TOURNAMENT_SLOT".equals(away.teamScope()))) {
            scope = "TOURNAMENT_SLOT";
        } else if (containsAnyHint(seriesLower, FRANCHISE_SERIES_HINTS)) {
            scope = "FRANCHISE";
        } else if (containsAnyHint(seriesLower, INDIA_DOMESTIC_SERIES_HINTS)
                || containsAnyHint(seriesLower, GLOBAL_DOMESTIC_SERIES_HINTS)) {
            scope = "DOMESTIC";
        } else if ((home != null && "FRANCHISE".equals(home.teamScope()))
                || (away != null && "FRANCHISE".equals(away.teamScope()))) {
            scope = "FRANCHISE";
        } else if ((home != null && "DOMESTIC".equals(home.teamScope()))
                || (away != null && "DOMESTIC".equals(away.teamScope()))) {
            scope = "DOMESTIC";
        } else if (hasConfirmedInternationalMatch(home, away, seriesLower)) {
            scope = "INTERNATIONAL";
        } else {
            scope = "UNKNOWN";
        }

        boolean isIndia = (home != null && home.indiaTeam()) || (away != null && away.indiaTeam());
        String indiaCategory = resolveIndiaCategory(home, away, isIndia, scope, category);
        return new MatchClassification(category, scope, isIndia, indiaCategory);
    }

    private static boolean hasConfirmedInternationalMatch(ResolvedTeam home,
                                                         ResolvedTeam away,
                                                         String seriesLower) {
        boolean homeIntl = home != null && "INTERNATIONAL".equals(home.teamScope());
        boolean awayIntl = away != null && "INTERNATIONAL".equals(away.teamScope());
        if (homeIntl && awayIntl) {
            return true;
        }
        if ((homeIntl || awayIntl) && containsAnyHint(seriesLower, EXPLICIT_INTERNATIONAL_SERIES_HINTS)) {
            return true;
        }
        return (homeIntl || awayIntl)
                && (home == null || "INTERNATIONAL".equals(home.teamScope()) || "UNKNOWN".equals(home.teamScope()))
                && (away == null || "INTERNATIONAL".equals(away.teamScope()) || "UNKNOWN".equals(away.teamScope()));
    }

    private String resolveIndiaCategory(ResolvedTeam home,
                                        ResolvedTeam away,
                                        boolean isIndia,
                                        String scope,
                                        String category) {
        if (!isIndia) {
            return null;
        }
        ResolvedTeam indiaSide = (home != null && home.indiaTeam()) ? home : away;
        if (indiaSide == null) {
            return null;
        }
        if ("U19".equals(indiaSide.ageGroup()) || "U23".equals(indiaSide.ageGroup()) || "YOUTH".equals(category)) {
            return "YOUTH_U19";
        }
        if ("A_TEAM".equals(indiaSide.ageGroup())) {
            return "INDIA_A";
        }
        if ("FRANCHISE".equals(indiaSide.teamScope()) || "FRANCHISE".equals(scope)) {
            return "FRANCHISE_INDIA";
        }
        if ("DOMESTIC".equals(indiaSide.teamScope()) || "DOMESTIC".equals(scope)) {
            return "DOMESTIC_INDIA";
        }
        if ("WOMENS".equals(indiaSide.gender()) || "WOMENS".equals(category)) {
            return "WOMENS_INTERNATIONAL";
        }
        if ("INTERNATIONAL".equals(indiaSide.teamScope()) || "INTERNATIONAL".equals(scope)) {
            return "MENS_INTERNATIONAL";
        }
        return null;
    }

    private CricketTeamEntity lookupAliasHierarchy(String normName, ClassifiedTraits traits, String seriesContext) {
        if (traits.contextPromoted()) {
            // Try context-qualified alias before bare national alias (e.g. "india" in Women's U19 series)
            String qualifiedAlias = buildContextAlias(traits.normalizedRoot(), traits.gender(), traits.ageGroup());
            CricketTeamEntity qualified = findTeamByAlias(qualifiedAlias);
            if (qualified != null) {
                return qualified;
            }
            if (aliasRepository == null && teamRepository == null) {
                return staticFallbackTeam(qualifiedAlias, traits);
            }
            return null;
        }
        CricketTeamEntity direct = findTeamByAlias(normName);
        if (direct != null) {
            return direct;
        }
        if (aliasRepository == null && teamRepository == null) {
            return staticFallbackTeam(normName, traits);
        }
        return null;
    }

    private CricketTeamEntity findTeamByAlias(String aliasKey) {
        if (aliasKey == null || aliasKey.isBlank() || aliasRepository == null || teamRepository == null) {
            return null;
        }
        return aliasRepository.findById(aliasKey)
                .flatMap(alias -> teamRepository.findById(alias.getTeamId()))
                .orElse(null);
    }

    private CricketTeamEntity staticFallbackTeam(String aliasKey, ClassifiedTraits traits) {
        String id = SAFE_STATIC_ALIASES.get(aliasKey);
        if (id == null) {
            return null;
        }
        CricketTeamEntity entity = new CricketTeamEntity();
        entity.setId(id);
        entity.setCanonicalName(aliasKey);
        entity.setNormalizedKey(traits.normalizedRoot() + "|" + traits.gender() + "|" + traits.ageGroup() + "|" + traits.teamScope());
        entity.setCountryCode(traits.countryCode());
        String effectiveGender = traits.gender();
        if ("UNKNOWN".equals(effectiveGender)) {
            if (id.contains("-mens-")) {
                effectiveGender = "MENS";
            } else if (id.contains("-womens-") || id.endsWith("-w")) {
                effectiveGender = "WOMENS";
            }
        }
        entity.setGender(effectiveGender);
        entity.setAgeGroup(traits.ageGroup());
        entity.setTeamScope(traits.teamScope());
        entity.setIndiaTeam(traits.indiaTeam() || id.startsWith("team-in-"));
        return entity;
    }

    private CricketTeamEntity createTeamEntity(String id,
                                               String rawName,
                                               String normalizedKey,
                                               String shortName,
                                               String logoUrl,
                                               ClassifiedTraits traits) {
        CricketTeamEntity entity = new CricketTeamEntity();
        entity.setId(id);
        entity.setCanonicalName(rawName);
        entity.setNormalizedKey(normalizedKey);
        entity.setShortName(truncate(shortName, 32));
        entity.setCountryCode(traits.countryCode());
        entity.setGender(traits.gender());
        entity.setAgeGroup(traits.ageGroup());
        entity.setTeamScope(traits.teamScope());
        entity.setIndiaTeam(traits.indiaTeam());
        entity.setLogoUrl(truncate(logoUrl, 500));
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        try {
            return teamRepository.save(entity);
        } catch (DataAccessException e) {
            return teamRepository.findByNormalizedKey(normalizedKey).orElse(entity);
        }
    }

    private void persistAliasIfAbsent(String aliasKey, String rawName, String teamId) {
        if (aliasRepository == null || aliasKey.isBlank()) {
            return;
        }
        if (aliasRepository.existsById(aliasKey)) {
            return;
        }
        CricketTeamAliasEntity alias = new CricketTeamAliasEntity();
        alias.setAliasKey(truncate(aliasKey, 255));
        alias.setRawAlias(truncate(rawName, 255));
        alias.setTeamId(teamId);
        alias.setAliasSource("PROVIDER");
        alias.setCreatedAt(Instant.now());
        try {
            aliasRepository.save(alias);
        } catch (DataAccessException ignored) {
            // Another transaction already inserted the same normalized alias.
        }
    }

    private void persistProviderTeamMapping(CricketProvider provider,
                                            String providerTeamId,
                                            String teamId,
                                            String rawName,
                                            String shortName,
                                            String logoUrl,
                                            double confidence) {
        if (teamMappingRepository == null || provider == null || providerTeamId == null) {
            return;
        }
        CricketTeamProviderMappingEntity mapping = teamMappingRepository
                .findByProviderAndProviderTeamId(provider.name(), providerTeamId)
                .orElseGet(() -> {
                    CricketTeamProviderMappingEntity created = new CricketTeamProviderMappingEntity();
                    created.setProvider(provider.name());
                    created.setProviderTeamId(providerTeamId);
                    return created;
                });
        mapping.setTeamId(teamId);
        if (rawName != null && !rawName.isBlank()) {
            mapping.setProviderTeamName(truncate(rawName, 255));
        }
        if (shortName != null && !shortName.isBlank()) {
            mapping.setProviderShortName(truncate(shortName, 32));
        }
        if (logoUrl != null && !logoUrl.isBlank()) {
            mapping.setLogoUrl(truncate(logoUrl, 500));
        }
        mapping.setConfidence(Math.max(mapping.getConfidence(), confidence));
        mapping.setUpdatedAt(Instant.now());
        try {
            teamMappingRepository.save(mapping);
        } catch (DataAccessException ignored) {
            // Concurrent upsert; preserve safety without breaking match ingest.
        }
    }

    static ClassifiedTraits classifyNameAndContext(String rawName, String normName, String seriesContext) {
        String normSeries = CricketIdentityUtils.normalize(seriesContext);

        // 1. Tournament qualifier slots (never merge with real countries; never mark India)
        if (SLOT_PATTERN.matcher(normName).matches()) {
            return new ClassifiedTraits(normName, "UNKNOWN", "UNKNOWN", "TOURNAMENT_SLOT", false, null, false);
        }

        // 2. Explicit name traits
        String nameGender = WOMEN_PATTERN.matcher(normName).matches() ? "WOMENS"
                : MENS_EXPLICIT_PATTERN.matcher(normName).matches() ? "MENS" : "UNKNOWN";
        String nameAge = U19_PATTERN.matcher(normName).matches() ? "U19"
                : U23_PATTERN.matcher(normName).matches() ? "U23"
                : EMERGING_PATTERN.matcher(normName).matches() ? "EMERGING"
                : isATeamName(normName) ? "A_TEAM" : "SENIOR";

        // 3. Guard against false-positive non-India countries containing "ind"
        boolean nonIndiaExplicit = NON_INDIA_COUNTRIES.stream().anyMatch(normName::contains);
        boolean indiaWord = !nonIndiaExplicit && (EXPLICIT_INDIA_NAME.matcher(normName).matches()
                || (WORD_INDIA.matcher(normName).matches() && !normName.contains("indies")));

        // 4. Series-context promotion for bare national names like "India" in Women's/U19 tournaments
        String gender = nameGender;
        String ageGroup = nameAge;
        boolean contextPromoted = false;
        if ("UNKNOWN".equals(gender) && WOMEN_PATTERN.matcher(normSeries).matches()) {
            gender = "WOMENS";
            contextPromoted = true;
        } else if ("UNKNOWN".equals(gender) && MENS_EXPLICIT_PATTERN.matcher(normSeries).matches()) {
            gender = "MENS";
        }
        if ("SENIOR".equals(ageGroup) && U19_PATTERN.matcher(normSeries).matches()) {
            ageGroup = "U19";
            contextPromoted = true;
        } else if ("SENIOR".equals(ageGroup) && U23_PATTERN.matcher(normSeries).matches()) {
            ageGroup = "U23";
            contextPromoted = true;
        } else if ("SENIOR".equals(ageGroup) && isATeamSeriesForTeam(normName, normSeries)) {
            ageGroup = "A_TEAM";
            contextPromoted = true;
        }

        String baseRoot = stripModifiers(normName, "A_TEAM".equals(nameAge));
        String teamScope = "UNKNOWN";
        if (containsAnyHint(normSeries, FRANCHISE_SERIES_HINTS)) {
            teamScope = "FRANCHISE";
        } else if (containsAnyHint(normSeries, INDIA_DOMESTIC_SERIES_HINTS)
                || containsAnyHint(normSeries, GLOBAL_DOMESTIC_SERIES_HINTS)) {
            teamScope = "DOMESTIC";
        } else if (containsAnyHint(normName, FRANCHISE_TEAM_HINTS)) {
            teamScope = "FRANCHISE";
        } else if (indiaWord
                || nonIndiaExplicit
                || SENIOR_INTERNATIONAL_ROOTS.contains(baseRoot)
                || ("england lions".equals(normName))
                || containsAnyHint(normSeries, EXPLICIT_INTERNATIONAL_SERIES_HINTS)) {
            teamScope = "INTERNATIONAL";
        }

        boolean isIndiaTeam = indiaWord
                || (!nonIndiaExplicit && "DOMESTIC".equals(teamScope) && containsAnyHint(normSeries, INDIA_DOMESTIC_SERIES_HINTS))
                || (!nonIndiaExplicit && "FRANCHISE".equals(teamScope)
                    && (normSeries.contains("ipl") || normSeries.contains("indian premier")
                        || normSeries.contains("indian street premier")
                        || normSeries.contains("wpl") || normSeries.contains("womens premier")
                        || containsAnyHint(normName, INDIA_FRANCHISE_TEAM_HINTS)));

        String countryCode = isIndiaTeam ? "IN" : null;
        return new ClassifiedTraits(baseRoot, gender, ageGroup, teamScope, isIndiaTeam, countryCode, contextPromoted);
    }

    private CricketTeamEntity upgradeUnknownScopeIfSafe(CricketTeamEntity existing, ClassifiedTraits incoming) {
        if (existing == null || incoming == null) {
            return existing;
        }
        String existingScope = existing.getTeamScope();
        String incomingScope = incoming.teamScope();
        if ((existingScope == null || "UNKNOWN".equals(existingScope))
                && incomingScope != null
                && !"UNKNOWN".equals(incomingScope)) {
            existing.setTeamScope(incomingScope);
            if (!existing.isIndiaTeam() && incoming.indiaTeam()) {
                existing.setIndiaTeam(true);
                existing.setCountryCode("IN");
            }
            if (teamRepository != null) {
                try {
                    return teamRepository.save(existing);
                } catch (DataAccessException ignored) {
                    return existing;
                }
            }
        }
        return existing;
    }

    private static boolean isCompatibleTeamTraits(CricketTeamEntity existing, ClassifiedTraits incoming) {
        if ("WOMENS".equals(incoming.gender()) && !"WOMENS".equals(existing.getGender())) {
            return false;
        }
        if ("MENS".equals(incoming.gender()) && "WOMENS".equals(existing.getGender())) {
            return false;
        }
        if ("WOMENS".equals(existing.getGender()) && "MENS".equals(incoming.gender())) {
            return false;
        }
        if (!Objects.equals(incoming.ageGroup(), existing.getAgeGroup())) {
            if ("U19".equals(incoming.ageGroup()) || "U23".equals(incoming.ageGroup()) || "A_TEAM".equals(incoming.ageGroup())) {
                return false;
            }
            if (("U19".equals(existing.getAgeGroup()) || "U23".equals(existing.getAgeGroup()) || "A_TEAM".equals(existing.getAgeGroup()))
                    && "SENIOR".equals(incoming.ageGroup())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isATeamName(String normName) {
        return A_TEAM_PATTERN.matcher(normName).matches();
    }

    private static boolean isATeamSeriesForTeam(String normName, String normSeries) {
        if (normSeries == null || normSeries.isBlank()) {
            return false;
        }
        Matcher matcher = Pattern.compile("\\b(?!team\\s+a\\b)(?!group\\s+a\\b)(?!list\\s+a\\b)([a-z]{3,})\\s+a\\b")
                .matcher(normSeries);
        boolean matchedOtherATeam = false;
        while (matcher.find()) {
            String teamInSeries = matcher.group(1);
            if (normName.equals(teamInSeries)) {
                return true;
            }
            matchedOtherATeam = true;
        }
        // Only promote a bare national team if the series did NOT name another country's A side
        // (e.g. "India A in Nepal" must never turn "Nepal" into "Nepal A").
        return !matchedOtherATeam && false;
    }

    private static String stripModifiers(String normName, boolean stripStandaloneA) {
        String stripped = normName
                .replaceAll("\\b(women|womens|woman|wmns)\\b", " ")
                .replaceAll("\\b(under\\s*-?\\s*19s?|u\\s*-?\\s*19s?|under\\s*-?\\s*23s?|u\\s*-?\\s*23s?|emerging)\\b", " ");
        if (stripStandaloneA) {
            stripped = stripped.replaceAll("\\ba\\b", " ");
        }
        stripped = stripped.replaceAll("\\s+", " ").trim();
        return stripped.isEmpty() ? normName : stripped;
    }

    private static String buildContextAlias(String root, String gender, String ageGroup) {
        StringBuilder sb = new StringBuilder(root);
        if ("WOMENS".equals(gender)) {
            sb.append(" women");
        }
        if ("U19".equals(ageGroup)) {
            sb.append(" under 19s");
        } else if ("U23".equals(ageGroup)) {
            sb.append(" under 23s");
        } else if ("A_TEAM".equals(ageGroup)) {
            sb.append(" a");
        }
        return sb.toString().trim();
    }

    private static boolean containsAnyHint(String text, Set<String> hints) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (String hint : hints) {
            if (text.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private static ResolvedTeam toResolvedTeam(CricketTeamEntity entity,
                                               String providerTeamId,
                                               String rawName,
                                               String shortName,
                                               String logoUrl,
                                               double confidence,
                                               String matchMethod) {
        return new ResolvedTeam(
                entity.getId(),
                entity.getCanonicalName(),
                shortName != null ? shortName : entity.getShortName(),
                logoUrl != null ? logoUrl : entity.getLogoUrl(),
                entity.getCountryCode(),
                entity.getGender(),
                entity.getAgeGroup(),
                entity.getTeamScope(),
                entity.isIndiaTeam(),
                providerTeamId,
                rawName,
                shortName,
                confidence,
                matchMethod);
    }

    private static String sha256Prefix(String value, int hexChars) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().formatHex(digest);
            return hex.substring(0, Math.min(hexChars, hex.length()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    record ClassifiedTraits(
            String normalizedRoot,
            String gender,
            String ageGroup,
            String teamScope,
            boolean indiaTeam,
            String countryCode,
            boolean contextPromoted) {
    }

    public record ResolvedTeam(
            String teamId,
            String canonicalName,
            String shortName,
            String logoUrl,
            String countryCode,
            String gender,
            String ageGroup,
            String teamScope,
            boolean indiaTeam,
            String providerTeamId,
            String providerTeamName,
            String providerShortName,
            double confidence,
            String matchMethod) {
    }

    public record MatchClassification(
            String category,
            String scope,
            boolean isIndiaMatch,
            String indiaCategory) {
    }
}
