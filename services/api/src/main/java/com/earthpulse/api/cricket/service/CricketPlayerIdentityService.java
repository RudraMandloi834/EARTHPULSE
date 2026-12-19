package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Canonical player identity across providers.
 *
 * <p>Earthpulse keeps one canonical player row and links every provider id to
 * it through {@code cricket_player_provider_mappings}. A Highlightly player and
 * a Big Balls player are only merged when a normalised full name matches
 * <em>and</em> a second verified identifier agrees (date of birth, or the same
 * current team). Name-only matches are never merged: an uncertain pair stays
 * two separate canonical players so no profile is ever shown for the wrong
 * person.</p>
 */
@Service
public class CricketPlayerIdentityService {

    /** Maximum canonical id length ({@code cricket_players.id} is VARCHAR(64)). */
    private static final int MAX_ID_LENGTH = 64;

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    private final CricketPlayerRepository playerRepository;
    private final CricketPlayerProviderMappingRepository mappingRepository;
    private final ObjectMapper objectMapper;

    @Autowired
    public CricketPlayerIdentityService(CricketPlayerRepository playerRepository,
                                        CricketPlayerProviderMappingRepository mappingRepository,
                                        ObjectMapper objectMapper) {
        this.playerRepository = playerRepository;
        this.mappingRepository = mappingRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Identity facts a provider supplies about one player.
     *
     * @param providerPlayerId provider-native id (never null)
     * @param name             provider-supplied display name
     * @param dateOfBirth      date of birth as Unix milliseconds, when supplied
     * @param teamIds          provider team ids the player is associated with
     * @param teamAbbreviations provider team abbreviations the player is associated with
     * @param team             provider-supplied display team, when supplied
     */
    public record ProviderPlayerIdentity(
            String providerPlayerId,
            String name,
            Long dateOfBirth,
            List<String> teamIds,
            List<String> teamAbbreviations,
            String team) {

        /** Backward-compatible constructor without a display team. */
        public ProviderPlayerIdentity(String providerPlayerId, String name, Long dateOfBirth,
                                      List<String> teamIds, List<String> teamAbbreviations) {
            this(providerPlayerId, name, dateOfBirth, teamIds, teamAbbreviations, null);
        }
    }

    /**
     * Stores a provider player and returns its canonical Earthpulse player id.
     * Existing canonical records are preserved; only provider-owned fields are
     * refreshed.
     */
    @Transactional
    public String persist(CricketProvider provider, ProviderPlayerIdentity identity,
                          Map<String, Object> profile, List<PlayerFormatSummary> formats) {
        if (provider == null || identity == null || identity.providerPlayerId() == null
                || identity.providerPlayerId().isBlank()) {
            return null;
        }
        String providerPlayerId = identity.providerPlayerId().trim();
        String canonicalId = mappingRepository
                .findByProviderAndProviderPlayerId(provider.name(), providerPlayerId)
                .map(CricketPlayerProviderMappingEntity::getPlayerId)
                .orElseGet(() -> resolveByName(provider, identity));

        if (canonicalId == null) {
            canonicalId = newCanonicalId(provider, providerPlayerId);
        }
        final String resolvedCanonicalId = canonicalId;

        CricketPlayerEntity entity = playerRepository.findById(resolvedCanonicalId).orElseGet(() -> {
            CricketPlayerEntity created = new CricketPlayerEntity();
            created.setId(resolvedCanonicalId);
            return created;
        });
        if (identity.name() != null && !identity.name().isBlank()) {
            entity.setName(identity.name().trim());
        }
        if ((entity.getTeam() == null || entity.getTeam().isBlank())
                && identity.team() != null && !identity.team().isBlank()) {
            entity.setTeam(identity.team().trim());
        }
        if (entity.getProvider() == null || entity.getProvider().isBlank()) {
            entity.setProvider(provider.name());
        }
        if (entity.getProviderPlayerId() == null || entity.getProviderPlayerId().isBlank()) {
            entity.setProviderPlayerId(providerPlayerId);
        }
        entity.setProfile(toJson(profile));
        entity.setUpdatedAt(Instant.now());
        playerRepository.save(entity);

        CricketPlayerProviderMappingEntity mapping = mappingRepository
                .findByProviderAndProviderPlayerId(provider.name(), providerPlayerId)
                .orElseGet(() -> {
                    CricketPlayerProviderMappingEntity created = new CricketPlayerProviderMappingEntity();
                    created.setProvider(provider.name());
                    created.setProviderPlayerId(providerPlayerId);
                    return created;
                });
        mapping.setPlayerId(canonicalId);
        mapping.setProviderName(entity.getName());
        mapping.setTeamId(entity.getTeamId());
        mapping.setConfidence(1.0);
        mapping.setUpdatedAt(Instant.now());
        mappingRepository.save(mapping);
        return canonicalId;
    }

    /**
     * Finds the canonical id of an already-known provider player.
     */
    public Optional<String> findCanonicalId(CricketProvider provider, String providerPlayerId) {
        if (provider == null || providerPlayerId == null || providerPlayerId.isBlank()) {
            return Optional.empty();
        }
        return mappingRepository
                .findByProviderAndProviderPlayerId(provider.name(), providerPlayerId.trim())
                .map(CricketPlayerProviderMappingEntity::getPlayerId);
    }

    /**
     * Canonical id of a player whose provider id is unknown but whose name is
     * known. Only exact normalised full names are considered.
     */
    public Optional<String> findCanonicalIdByName(String name) {
        return findCanonicalIdByName(name, null);
    }

    /**
     * Canonical id of a player whose provider id is unknown but whose name is
     * known. When several players share the name, the team is used to
     * disambiguate; if that still leaves more than one candidate, no link is
     * returned.
     */
    public Optional<String> findCanonicalIdByName(String name, String teamName) {
        String normalized = CricketPlayerNameNormalizer.normalize(name);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        List<CricketPlayerEntity> candidates =
                playerRepository.findAllByNameIgnoreCase(name == null ? "" : name.trim());
        List<String> matches = new ArrayList<>();
        for (CricketPlayerEntity candidate : candidates) {
            if (!CricketPlayerNameNormalizer.sameName(candidate.getName(), name)) {
                continue;
            }
            if (matches.size() > 1) {
                return Optional.empty();
            }
            matches.add(candidate.getId());
        }
        if (matches.size() == 1) {
            return Optional.of(matches.get(0));
        }
        if (matches.isEmpty() || teamName == null || teamName.isBlank()) {
            return Optional.empty();
        }
        // Ambiguous name: only link when exactly one candidate belongs to the team.
        String normalizedTeam = CricketPlayerNameNormalizer.normalize(teamName);
        List<String> teamMatches = new ArrayList<>();
        for (CricketPlayerEntity candidate : candidates) {
            if (!CricketPlayerNameNormalizer.sameName(candidate.getName(), name)) {
                continue;
            }
            Set<String> teams = candidateTeams(candidate);
            for (String team : teams) {
                if (!team.isEmpty() && team.equals(normalizedTeam)) {
                    teamMatches.add(candidate.getId());
                    break;
                }
            }
        }
        return teamMatches.size() == 1 ? Optional.of(teamMatches.get(0)) : Optional.empty();
    }

    /** Team identifiers known for a stored canonical player. */
    private Set<String> candidateTeams(CricketPlayerEntity candidate) {
        Set<String> teams = readTeams(parseProfile(candidate.getProfile()));
        if (candidate.getTeam() != null && !candidate.getTeam().isBlank()) {
            teams.add(CricketPlayerNameNormalizer.normalize(candidate.getTeam()));
        }
        return teams;
    }

    /**
     * Provider player id of a canonical player, when that provider is linked.
     */
    public Optional<String> findProviderPlayerId(CricketProvider provider, String canonicalPlayerId) {
        if (provider == null || canonicalPlayerId == null || canonicalPlayerId.isBlank()) {
            return Optional.empty();
        }
        return mappingRepository.findByPlayerId(canonicalPlayerId).stream()
                .filter(mapping -> provider.name().equalsIgnoreCase(mapping.getProvider()))
                .map(CricketPlayerProviderMappingEntity::getProviderPlayerId)
                .findFirst();
    }

    /**
     * Resolves an existing canonical player for a provider record.
     *
     * <p>Returns {@code null} when no safe match exists, which means the caller
     * creates a new canonical record instead of merging on name alone.</p>
     */
    private String resolveByName(CricketProvider provider, ProviderPlayerIdentity identity) {
        String name = identity.name();
        if (name == null || name.isBlank()) {
            return null;
        }
        List<CricketPlayerEntity> candidates = playerRepository.findAllByNameIgnoreCase(name.trim());
        List<CricketPlayerEntity> nameMatches = new ArrayList<>();
        for (CricketPlayerEntity candidate : candidates) {
            if (CricketPlayerNameNormalizer.sameName(candidate.getName(), name)) {
                nameMatches.add(candidate);
            }
        }
        if (nameMatches.size() != 1) {
            // No candidate, or an ambiguous name: never merge.
            return null;
        }
        CricketPlayerEntity candidate = nameMatches.get(0);
        if (!isCorroborated(candidate, identity)) {
            return null;
        }
        // The candidate may already belong to this provider under another id.
        boolean alreadyLinked = mappingRepository.findByPlayerId(candidate.getId()).stream()
                .anyMatch(mapping -> provider.name().equalsIgnoreCase(mapping.getProvider()));
        if (alreadyLinked) {
            return null;
        }
        return candidate.getId();
    }

    /**
     * A second verified identifier has to agree before two provider records are
     * treated as the same person.
     */
    private boolean isCorroborated(CricketPlayerEntity candidate, ProviderPlayerIdentity identity) {
        Map<String, Object> storedProfile = parseProfile(candidate.getProfile());
        Long storedDob = readLong(storedProfile.get("dateOfBirth"));
        if (storedDob != null && identity.dateOfBirth() != null && storedDob.equals(identity.dateOfBirth())) {
            return true;
        }
        Set<String> storedTeams = readTeams(storedProfile);
        if (candidate.getTeam() != null && !candidate.getTeam().isBlank()) {
            storedTeams.add(CricketPlayerNameNormalizer.normalize(candidate.getTeam()));
        }
        Set<String> incomingTeams = new LinkedHashSet<>();
        for (String abbreviation : identity.teamAbbreviations()) {
            if (abbreviation != null && !abbreviation.isBlank()) {
                incomingTeams.add(CricketPlayerNameNormalizer.normalize(abbreviation));
            }
        }
        for (String teamId : identity.teamIds()) {
            if (teamId != null && !teamId.isBlank()) {
                incomingTeams.add(teamId.trim());
            }
        }
        if (storedTeams.isEmpty() || incomingTeams.isEmpty()) {
            return false;
        }
        for (String incoming : incomingTeams) {
            for (String stored : storedTeams) {
                if (!stored.isEmpty() && stored.equals(incoming)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Set<String> readTeams(Map<String, Object> profile) {
        Set<String> teams = new LinkedHashSet<>();
        Object raw = profile.get("teams");
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object abbreviation = map.get("abbreviation");
                    if (abbreviation instanceof String text && !text.isBlank()) {
                        teams.add(CricketPlayerNameNormalizer.normalize(text));
                    }
                    Object name = map.get("name");
                    if (name instanceof String text && !text.isBlank()) {
                        teams.add(CricketPlayerNameNormalizer.normalize(text));
                    }
                    Object id = map.get("id");
                    if (id != null) {
                        teams.add(String.valueOf(id));
                    }
                }
            }
        }
        return teams;
    }

    private static Long readLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Canonical id for a brand new player. The provider id is used unchanged so
     * existing links keep working; a provider-prefixed id is only used when the
     * provider id is already taken by another provider's record.
     */
    private String newCanonicalId(CricketProvider provider, String providerPlayerId) {
        String candidate = providerPlayerId.length() > MAX_ID_LENGTH
                ? providerPlayerId.substring(0, MAX_ID_LENGTH)
                : providerPlayerId;
        Optional<CricketPlayerEntity> existing = playerRepository.findById(candidate);
        if (existing.isEmpty()) {
            return candidate;
        }
        String owner = existing.get().getProvider();
        if (owner != null && owner.equalsIgnoreCase(provider.name())) {
            return candidate;
        }
        String prefix = provider.name().toLowerCase(Locale.ROOT) + "-";
        String prefixed = prefix + providerPlayerId;
        return prefixed.length() > MAX_ID_LENGTH
                ? prefixed.substring(0, MAX_ID_LENGTH)
                : prefixed;
    }

    private Map<String, Object> parseProfile(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, MAP_TYPE);
            return parsed == null ? Map.of() : parsed;
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }
}
