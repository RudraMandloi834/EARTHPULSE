package com.earthpulse.api.cricket.client;

import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerPageDto;
import com.earthpulse.api.cricket.dto.HighlightlyStandingGroupDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamPageDto;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Highlightly Cricket adapter.
 *
 * <p>Provider split: Highlightly is the dedicated cricket <em>player</em>
 * source (directory, squads, profiles, career statistics); Big Balls remains
 * the source for fixtures, live scores, innings and match status.</p>
 *
 * <p>Verified Cricket API contract (BASIC plan, {@code cricket.highlightly.net}):
 * <ul>
 *   <li>{@code GET /players} — paginated directory, general information only,
 *       refresh interval once a day, {@code limit}/{@code offset} paging plus
 *       optional {@code name} and {@code teamId} filters.</li>
 *   <li>{@code GET /players/{id}} — single-element array with the per-format,
 *       per-season career breakdown.</li>
 *   <li>{@code GET /teams} — paginated team directory.</li>
 *   <li>{@code GET /matches/{id}} — detail view including the team squad and
 *       the innings statistics cards.</li>
 * </ul>
 *
 * <p>Highlightly publishes no scorecard endpoint and is never used for live
 * score polling.</p>
 */
@Component
public class HighlightlyCricketClient extends BaseCricketProviderClient {

    public static final String PROVIDER = "HIGHLIGHTLY";

    private final CricketProviderProperties properties;

    @Autowired
    public HighlightlyCricketClient(CricketProviderProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper,
                CricketHttpClients.create(properties.getConnectTimeoutMs(), properties.getReadTimeoutMs()),
                properties.getHighlightlyBaseUrl());
    }

    public HighlightlyCricketClient(CricketProviderProperties properties, ObjectMapper objectMapper,
                                    RestClient restClient, String baseUrl) {
        super(PROVIDER, restClient, objectMapper, baseUrl, properties.getMaxConcurrentRequests());
        this.properties = properties;
    }

    public List<HighlightlyMatchDto> fetchMatches(String date, int limit, int offset) {
        Map<String, String> query = new HashMap<>();
        query.put("limit", String.valueOf(Math.max(1, limit)));
        query.put("offset", String.valueOf(Math.max(0, offset)));
        if (date != null && !date.isBlank()) {
            query.put("date", date);
        }
        JsonNode root = get("/matches", query, headers());
        JsonNode array = firstArray(unwrap(root), "matches");
        if (array == null) {
            throw new CricketProviderException("HIGHLIGHTLY matches payload did not contain an array",
                    PROVIDER, "/matches", 502);
        }
        return parseList(array, HighlightlyMatchDto.class);
    }

    public List<HighlightlyLeagueDto> fetchLeagues(int limit, int offset) {
        Map<String, String> query = new HashMap<>();
        query.put("limit", String.valueOf(Math.max(1, limit)));
        query.put("offset", String.valueOf(Math.max(0, offset)));
        JsonNode root = get("/leagues", query, headers());
        JsonNode array = firstArray(unwrap(root), "leagues");
        if (array == null) {
            throw new CricketProviderException("HIGHLIGHTLY leagues payload did not contain an array",
                    PROVIDER, "/leagues", 502);
        }
        return parseList(array, HighlightlyLeagueDto.class);
    }

    /**
     * Match detail. Carries the team squad and the innings statistics cards
     * when the provider supplies them for that match.
     */
    public HighlightlyMatchDto fetchMatch(String matchId) {
        JsonNode root = get("/matches/" + encode(matchId), Map.of(), headers());
        JsonNode object = firstObject(unwrap(root), "match");
        if (object == null) {
            throw new CricketProviderException("HIGHLIGHTLY match payload was empty",
                    PROVIDER, "/matches/{id}", 502);
        }
        return parse(object, HighlightlyMatchDto.class);
    }

    public List<HighlightlyStandingGroupDto> fetchStandings(String leagueId, int season) {
        JsonNode root = get("/standings", Map.of(
                "leagueId", String.valueOf(leagueId),
                "season", String.valueOf(season)), headers());
        JsonNode array = firstArray(unwrap(root), "standings", "groups");
        if (array == null) {
            throw new CricketProviderException("HIGHLIGHTLY standings payload did not contain an array",
                    PROVIDER, "/standings", 502);
        }
        return parseList(array, HighlightlyStandingGroupDto.class);
    }

    /**
     * One page of the player directory.
     *
     * <p>The provider paginates with {@code limit}/{@code offset} and reports
     * the total number of matching players, so callers must keep paging until
     * the offset reaches {@code pagination.totalCount}.</p>
     */
    public HighlightlyPlayerPageDto fetchPlayersPage(int limit, int offset, String name, Long teamId) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("limit", String.valueOf(Math.max(1, limit)));
        query.put("offset", String.valueOf(Math.max(0, offset)));
        if (name != null && !name.isBlank()) {
            query.put("name", name.trim());
        }
        if (teamId != null) {
            query.put("teamId", String.valueOf(teamId));
        }
        JsonNode root = get("/players", query, headers());
        if (root == null || root.isNull()) {
            throw new CricketProviderException("HIGHLIGHTLY players payload was empty",
                    PROVIDER, "/players", 502);
        }
        if (root.isArray()) {
            // Defensive: tolerate a bare array instead of the documented envelope.
            return new HighlightlyPlayerPageDto(parseList(root, HighlightlyPlayerDto.class), null, null);
        }
        HighlightlyPlayerPageDto page = parse(root, HighlightlyPlayerPageDto.class);
        if (page == null) {
            throw new CricketProviderException("HIGHLIGHTLY players payload could not be read",
                    PROVIDER, "/players", 502);
        }
        return page;
    }

    /**
     * Single player with the per-format, per-season career breakdown. The
     * provider answers with a one-element array.
     */
    public HighlightlyPlayerDto fetchPlayer(String playerId) {
        String path = "/players/" + encode(playerId);
        JsonNode root = get(path, Map.of(), headers());
        JsonNode node = null;
        if (root != null && root.isArray()) {
            node = root.isEmpty() ? null : root.get(0);
        } else if (root != null) {
            node = firstObject(unwrap(root), "player");
        }
        if (node == null) {
            throw new CricketProviderException("HIGHLIGHTLY player payload was empty",
                    PROVIDER, path, 404);
        }
        return parse(node, HighlightlyPlayerDto.class);
    }

    /** One page of the team directory, used to resolve Highlightly team ids. */
    public HighlightlyTeamPageDto fetchTeamsPage(int limit, int offset, String name, String abbreviation) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("limit", String.valueOf(Math.max(1, limit)));
        query.put("offset", String.valueOf(Math.max(0, offset)));
        if (name != null && !name.isBlank()) {
            query.put("name", name.trim());
        }
        if (abbreviation != null && !abbreviation.isBlank()) {
            query.put("abbreviation", abbreviation.trim());
        }
        JsonNode root = get("/teams", query, headers());
        if (root == null || root.isNull()) {
            throw new CricketProviderException("HIGHLIGHTLY teams payload was empty",
                    PROVIDER, "/teams", 502);
        }
        if (root.isArray()) {
            return new HighlightlyTeamPageDto(
                    parseList(root, com.earthpulse.api.cricket.dto.HighlightlyTeamDto.class), null, null);
        }
        HighlightlyTeamPageDto page = parse(root, HighlightlyTeamPageDto.class);
        if (page == null) {
            throw new CricketProviderException("HIGHLIGHTLY teams payload could not be read",
                    PROVIDER, "/teams", 502);
        }
        return page;
    }

    private Map<String, String> headers() {
        String key = properties.requireHighlightlyApiKey();
        return Map.of(
                "x-rapidapi-key", key,
                "Accept", "application/json");
    }

    private static String encode(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }
}
