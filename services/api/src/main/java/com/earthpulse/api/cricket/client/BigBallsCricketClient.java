package com.earthpulse.api.cricket.client;

import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsPlayerDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresMetaDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsSeriesDto;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Big Balls Sports Data adapter. Big Balls is the authoritative source for
 * cricket live scores and the only provider with full scorecards.
 */
@Component
public class BigBallsCricketClient extends BaseCricketProviderClient {

    public static final String PROVIDER = "BIGBALLS";

    private final CricketProviderProperties properties;

    @Autowired
    public BigBallsCricketClient(CricketProviderProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper,
                CricketHttpClients.create(properties.getConnectTimeoutMs(), properties.getReadTimeoutMs()),
                properties.getBigBallsBaseUrl());
    }

    public BigBallsCricketClient(CricketProviderProperties properties, ObjectMapper objectMapper,
                                 RestClient restClient, String baseUrl) {
        super(PROVIDER, restClient, objectMapper, baseUrl, properties.getMaxConcurrentRequests());
        this.properties = properties;
    }

    public List<BigBallsMatchDto> fetchMatches(int limit) {
        return fetchMatches(null, null, limit);
    }

    public List<BigBallsMatchDto> fetchMatchesByDate(String date, int limit) {
        return fetchMatches(date, null, limit);
    }

    public List<BigBallsMatchDto> fetchMatchesBySeries(String series, int limit) {
        return fetchMatches(null, series, limit);
    }

    /**
     * Queries verified {@code GET /v1/cricket/matches} parameters only
     * ({@code limit}, optional {@code date}, optional {@code series}).
     */
    public List<BigBallsMatchDto> fetchMatches(String date, String series, int limit) {
        Map<String, String> query = new java.util.LinkedHashMap<>();
        query.put("limit", String.valueOf(Math.max(1, limit)));
        if (date != null && !date.isBlank()) {
            query.put("date", date.trim());
        }
        if (series != null && !series.isBlank()) {
            query.put("series", series.trim());
        }
        JsonNode root = get("/v1/cricket/matches", query, headers());
        JsonNode array = firstArray(unwrap(root), "matches");
        if (array == null) {
            throw new CricketProviderException("BIGBALLS matches payload did not contain an array",
                    PROVIDER, "/v1/cricket/matches", 502);
        }
        return parseList(array, BigBallsMatchDto.class);
    }

    public BigBallsMatchDto fetchMatch(String matchId) {
        JsonNode root = get("/v1/cricket/matches/" + encode(matchId), Map.of(), headers());
        JsonNode object = firstObject(unwrap(root), "match");
        if (object == null) {
            throw new CricketProviderException("BIGBALLS match payload was empty",
                    PROVIDER, "/v1/cricket/matches/{id}", 502);
        }
        return parse(object, BigBallsMatchDto.class);
    }

    public BigBallsMatchStateResponseDto fetchState(String matchId) {
        String path = "/v1/cricket/matches/" + encode(matchId) + "/state";
        JsonNode root = get(path, Map.of(), headers());
        JsonNode object = unwrap(root);
        if (object == null || !object.isObject()) {
            throw new CricketProviderException("BIGBALLS live-state payload was empty",
                    PROVIDER, path, 502);
        }
        return parse(object, BigBallsMatchStateResponseDto.class);
    }

    public BigBallsScorecardResponseDto fetchScorecard(String matchId) {
        String path = "/v1/cricket/matches/" + encode(matchId) + "/scorecard";
        JsonNode root = get(path, Map.of(), headers());
        JsonNode object = firstObject(unwrap(root));
        if (object == null) {
            throw new CricketProviderException("BIGBALLS scorecard payload was empty",
                    PROVIDER, path, 502);
        }
        BigBallsScorecardResponseDto parsed = parse(object, BigBallsScorecardResponseDto.class);
        // The live provider envelope carries `meta` as a sibling of `data`
        // ({"data":{...},"meta":{"available":false,...}}), so the availability
        // flag would otherwise be dropped and every response treated as
        // available. Preserve it while still tolerating meta nested in data.
        if (parsed.meta() == null && root != null && root.hasNonNull("meta") && root.get("meta").isObject()) {
            BigBallsScorecardMetaDto envelopeMeta = parse(root.get("meta"), BigBallsScorecardMetaDto.class);
            return new BigBallsScorecardResponseDto(parsed.matchId(), parsed.innings(), envelopeMeta);
        }
        return parsed;
    }

    public List<BigBallsSeriesDto> fetchSeries(int limit) {
        JsonNode root = get("/v1/cricket/series",
                Map.of("limit", String.valueOf(Math.max(1, limit))), headers());
        JsonNode array = firstArray(unwrap(root), "series");
        if (array == null) {
            throw new CricketProviderException("BIGBALLS series payload did not contain an array",
                    PROVIDER, "/v1/cricket/series", 502);
        }
        return parseList(array, BigBallsSeriesDto.class);
    }

    public BigBallsPlayerDto fetchPlayer(String playerId) {
        String path = "/v1/cricket/players/" + encode(playerId);
        JsonNode root = get(path, Map.of(), headers());
        JsonNode object = firstObject(unwrap(root), "player");
        if (object == null) {
            throw new CricketProviderException("BIGBALLS player payload was empty",
                    PROVIDER, path, 502);
        }
        return parse(object, BigBallsPlayerDto.class);
    }

    public BigBallsScoresResponseDto fetchLiveScores(int limit) {
        return fetchScores("live", limit, true);
    }

    public BigBallsScoresResponseDto fetchFinishedScores(int limit) {
        return fetchScores("finished", limit, false);
    }

    private BigBallsScoresResponseDto fetchScores(String status, int limit, boolean liveRequest) {
        JsonNode root = get("/v1/scores", Map.of(
                "sport", "cricket",
                "status", status,
                "limit", String.valueOf(Math.max(1, limit))), headers());
        JsonNode data = unwrap(root);

        List<BigBallsLiveScoreDto> live = new ArrayList<>();
        List<BigBallsLiveScoreDto> finished = new ArrayList<>();
        BigBallsScoresMetaDto meta = null;
        boolean foundScoresContainer = false;

        if (data != null && data.isArray()) {
            foundScoresContainer = true;
            addParsedScores(parseList(data, BigBallsLiveScoreDto.class), liveRequest, live, finished);
        } else if (data != null && data.isObject()) {
            JsonNode liveNode = data.get("live");
            if (liveNode != null && liveNode.isArray()) {
                foundScoresContainer = true;
                live.addAll(parseList(liveNode, BigBallsLiveScoreDto.class));
            }
            JsonNode finishedNode = data.get("finished");
            if (finishedNode != null && finishedNode.isArray()) {
                foundScoresContainer = true;
                finished.addAll(parseList(finishedNode, BigBallsLiveScoreDto.class));
            }
            JsonNode scoresNode = data.get("scores");
            JsonNode scoresArray = null;
            if (scoresNode != null && scoresNode.isArray()) {
                scoresArray = scoresNode;
            } else if (scoresNode != null && scoresNode.isObject()) {
                JsonNode valueNode = scoresNode.get("value");
                if (valueNode != null && valueNode.isArray()) {
                    scoresArray = valueNode;
                }
            }
            if (scoresArray != null) {
                foundScoresContainer = true;
                addParsedScores(parseList(scoresArray, BigBallsLiveScoreDto.class), liveRequest, live, finished);
            }
            JsonNode metaNode = data.get("meta");
            if (metaNode == null && root != null) {
                metaNode = root.get("meta");
            }
            if (metaNode != null && metaNode.isObject()) {
                meta = parse(metaNode, BigBallsScoresMetaDto.class);
            }
        }
        if (!foundScoresContainer) {
            throw new CricketProviderException(
                    "BIGBALLS scores payload did not contain a valid scores array",
                    PROVIDER, "/v1/scores", 502);
        }
        return new BigBallsScoresResponseDto(List.copyOf(live), List.copyOf(finished), meta);
    }

    private static void addParsedScores(List<BigBallsLiveScoreDto> parsedScores,
                                        boolean liveRequest,
                                        List<BigBallsLiveScoreDto> live,
                                        List<BigBallsLiveScoreDto> finished) {
        for (BigBallsLiveScoreDto item : parsedScores) {
            String itemStatus = item == null || item.status() == null
                    ? "" : item.status().trim().toLowerCase(java.util.Locale.ROOT);
            if ("finished".equals(itemStatus) || "completed".equals(itemStatus)) {
                finished.add(item);
            } else if (liveRequest) {
                live.add(item);
            } else {
                finished.add(item);
            }
        }
    }

    private Map<String, String> headers() {
        String key = properties.requireBigBallsApiKey();
        return Map.of(
                "Authorization", "Bearer " + key,
                "Accept", "application/json");
    }

    private static String encode(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }
}
