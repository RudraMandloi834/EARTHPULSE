package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.common.ErrorResponse;
import com.earthpulse.api.cricket.event.CricketSseCapacityException;
import com.earthpulse.api.cricket.event.CricketSseService;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketDiagnostics;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketSeries;
import com.earthpulse.api.cricket.model.CricketSquad;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.model.FeaturedMatch;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketDiagnosticsService;
import com.earthpulse.api.cricket.service.CricketHighlightlySquadService;
import com.earthpulse.api.cricket.service.CricketMatchReadService;
import com.earthpulse.api.cricket.service.CricketPlayerReadService;
import com.earthpulse.api.cricket.service.CricketScorecardService;
import com.earthpulse.api.cricket.service.CricketSeriesReadService;
import com.earthpulse.api.cricket.service.FeaturedMatchService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Database-first normalized cricket API. All public GET endpoints read directly
 * from the shared cache and PostgreSQL read services and never block on external
 * provider calls.
 */
@RestController
@RequestMapping("/api/v1/cricket")
@Validated
public class CricketController {

    private final CricketMatchReadService matchReadService;
    private final CricketScorecardService scorecardService;
    private final CricketSeriesReadService seriesReadService;
    private final CricketPlayerReadService playerReadService;
    private final CricketDataService fallbackFacade;
    private final CricketSseService cricketSseService;
    private FeaturedMatchService featuredMatchService;
    private CricketHighlightlySquadService squadService;
    private CricketDiagnosticsService diagnosticsService;

    /**
     * Optional setter injection keeps both existing constructors (and every
     * existing controller test) untouched while wiring the featured selection
     * into the Spring context.
     */
    @Autowired(required = false)
    public void setFeaturedMatchService(FeaturedMatchService featuredMatchService) {
        this.featuredMatchService = featuredMatchService;
    }

    @Autowired(required = false)
    public void setSquadService(CricketHighlightlySquadService squadService) {
        this.squadService = squadService;
    }

    @Autowired(required = false)
    public void setDiagnosticsService(CricketDiagnosticsService diagnosticsService) {
        this.diagnosticsService = diagnosticsService;
    }

    @Autowired
    public CricketController(CricketMatchReadService matchReadService,
                             CricketScorecardService scorecardService,
                             CricketSeriesReadService seriesReadService,
                             CricketPlayerReadService playerReadService,
                             CricketSseService cricketSseService) {
        this.matchReadService = matchReadService;
        this.scorecardService = scorecardService;
        this.seriesReadService = seriesReadService;
        this.playerReadService = playerReadService;
        this.fallbackFacade = null;
        this.cricketSseService = cricketSseService;
    }

    /**
     * Backward-compatible constructor used in isolated unit tests.
     */
    public CricketController(CricketDataService cricketDataService, CricketSseService cricketSseService) {
        this.matchReadService = null;
        this.scorecardService = null;
        this.seriesReadService = null;
        this.playerReadService = null;
        this.fallbackFacade = cricketDataService;
        this.cricketSseService = cricketSseService;
    }

    /**
     * Featured "next big match" selection. Pure database-first read: the
     * featured service performs no provider calls and triggers no refreshes;
     * it serves the deterministic ranking of persisted candidates from the
     * shared featured cache (invalidated by every material match change).
     * Exact mapping declared ahead of {@code /matches/{matchId}}.
     */
    @GetMapping("/matches/featured")
    public ResponseEntity<?> getFeaturedMatch(HttpServletRequest request) {
        if (featuredMatchService == null) {
            // Isolated legacy test wiring only; never reaches production Spring context.
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ErrorResponse(
                            "FEATURED_UNAVAILABLE",
                            "Featured match selection is not available.",
                            HttpStatus.SERVICE_UNAVAILABLE.value(),
                            request.getRequestURI()));
        }
        return ResponseEntity.ok(featuredMatchService.getFeaturedMatch());
    }

    @GetMapping("/matches")
    public ResponseEntity<CricketResponse<List<CricketMatch>>> getMatches(
            @RequestParam(value = "status", required = false) List<CricketMatchStatus> status,
            @RequestParam(value = "limit", defaultValue = "10")
            @Min(1) @Max(50) int limit,
            @RequestParam(value = "format", required = false) List<CricketMatchFormat> format,
            @RequestParam(value = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "series", required = false) @Size(max = 120) String series,
            @RequestParam(value = "q", required = false) @Size(max = 120) String q,
            @RequestParam(value = "team", required = false) @Size(max = 120) String team,
            @RequestParam(value = "category", required = false) @Size(max = 32) String category,
            @RequestParam(value = "indiaOnly", required = false) Boolean indiaOnly,
            @RequestParam(value = "indiaCategory", required = false) @Size(max = 32) String indiaCategory,
            @RequestParam(value = "scope", required = false) @Size(max = 32) String scope,
            @RequestParam(value = "tz", required = false) @Size(max = 64) String tz,
            @RequestParam(value = "page", required = false) @Min(0) @Max(1000) Integer page,
            @RequestParam(value = "excludeOverdue", required = false) Boolean excludeOverdue,
            @RequestParam(value = "overdueOnly", required = false) Boolean overdueOnly) {
        CricketMatchFilter filter = new CricketMatchFilter(
                primaryFormat(format), from, to, series, q, team, category, indiaOnly, indiaCategory,
                scope, tz, page, excludeOverdue, overdueOnly, multiFormats(format));
        CricketResponse<List<CricketMatch>> body;
        if (status != null && status.size() == 1) {
            body = matchReadService != null
                    ? matchReadService.getMatches(status.get(0), limit, filter)
                    : fallbackFacade.getMatches(status.get(0), limit, filter);
        } else {
            body = matchReadService != null
                    ? matchReadService.getMatchesForStatuses(status, limit, filter)
                    : fallbackFacade.getMatchesForStatuses(status, limit, filter);
        }
        return ResponseEntity.ok(body);
    }

    private static CricketMatchFormat primaryFormat(List<CricketMatchFormat> formats) {
        if (formats == null || formats.isEmpty()) {
            return null;
        }
        return formats.get(0);
    }

    /**
     * Only expose the multi-format list when more than one format is requested,
     * so a single-format request keeps its exact single-value filter contract.
     */
    private static List<CricketMatchFormat> multiFormats(List<CricketMatchFormat> formats) {
        return formats != null && formats.size() > 1 ? formats : null;
    }

    @GetMapping("/matches/{matchId}")
    public ResponseEntity<CricketResponse<CricketMatchDetail>> getMatch(@PathVariable String matchId) {
        CricketResponse<CricketMatchDetail> body = matchReadService != null
                ? matchReadService.getMatch(matchId)
                : fallbackFacade.getMatch(matchId);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/matches/{matchId}/scorecard")
    public ResponseEntity<CricketResponse<CricketScorecard>> getScorecard(@PathVariable String matchId) {
        CricketResponse<CricketScorecard> body = scorecardService != null
                ? scorecardService.getScorecard(matchId)
                : fallbackFacade.getScorecard(matchId);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/live")
    public ResponseEntity<CricketResponse<List<CricketMatch>>> getLive(
            @RequestParam(value = "limit", defaultValue = "10")
            @Min(1) @Max(50) int limit,
            @RequestParam(value = "format", required = false) List<CricketMatchFormat> format,
            @RequestParam(value = "team", required = false) @Size(max = 120) String team,
            @RequestParam(value = "category", required = false) @Size(max = 32) String category,
            @RequestParam(value = "indiaOnly", required = false) Boolean indiaOnly,
            @RequestParam(value = "indiaCategory", required = false) @Size(max = 32) String indiaCategory,
            @RequestParam(value = "scope", required = false) @Size(max = 32) String scope,
            @RequestParam(value = "q", required = false) @Size(max = 120) String q,
            @RequestParam(value = "page", required = false) @Min(0) @Max(1000) Integer page) {
        CricketMatchFilter filter = new CricketMatchFilter(
                primaryFormat(format), null, null, null, q, team, category, indiaOnly, indiaCategory,
                scope, null, page, null, null, format);
        boolean hasExtra = (format != null && !format.isEmpty()) || team != null || category != null
                || indiaOnly != null || indiaCategory != null || scope != null || q != null
                || (page != null && page > 0);
        CricketResponse<List<CricketMatch>> body;
        if (matchReadService != null) {
            body = hasExtra ? matchReadService.getLive(limit, filter) : matchReadService.getLive(limit);
        } else {
            body = hasExtra ? fallbackFacade.getLive(limit, filter) : fallbackFacade.getLive(limit);
        }
        return ResponseEntity.ok(body);
    }

    @GetMapping("/series")
    public ResponseEntity<CricketResponse<List<CricketSeries>>> getSeries(
            @RequestParam(value = "limit", defaultValue = "10")
            @Min(1) @Max(50) int limit,
            @RequestParam(value = "page", defaultValue = "0")
            @Min(0) @Max(1000) int page) {
        CricketResponse<List<CricketSeries>> body = seriesReadService != null
                ? (page == 0 ? seriesReadService.getSeries(limit) : seriesReadService.getSeries(limit, page))
                : fallbackFacade.getSeries(limit);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/competitions")
    public ResponseEntity<CricketResponse<List<CricketCompetition>>> getCompetitions(
            @RequestParam(value = "limit", defaultValue = "50")
            @Min(1) @Max(50) int limit) {
        CricketResponse<List<CricketCompetition>> body = seriesReadService != null
                ? seriesReadService.getCompetitions(limit)
                : fallbackFacade.getCompetitions(limit);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/standings")
    public ResponseEntity<CricketResponse<CricketStanding>> getStandings(
            @RequestParam("leagueId")
            @Pattern(regexp = "[A-Za-z0-9._-]{1,64}", message = "leagueId is invalid") String leagueId,
            @RequestParam(value = "season", required = false)
            @Min(1900) @Max(2100) Integer season) {
        CricketResponse<CricketStanding> body = seriesReadService != null
                ? seriesReadService.getStandings(leagueId, season)
                : fallbackFacade.getStandings(leagueId, season);
        return ResponseEntity.ok(body);
    }

    /**
     * Match squads. Served from the persisted provider payload; the request
     * never blocks on a provider call. Highlightly publishes the team squad but
     * not a confirmed playing XI, so the response states which of the two it is.
     */
    @GetMapping("/matches/{matchId}/squads")
    public ResponseEntity<CricketResponse<CricketSquad>> getMatchSquads(
            @PathVariable @Size(max = 64) String matchId) {
        if (squadService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new CricketResponse<>(
                            null,
                            CricketDataStatus.of(true, false, List.of(CricketProvider.HIGHLIGHTLY.name()),
                                    Instant.now(), CricketDataFreshness.UNAVAILABLE, null,
                                    List.of(CricketProvider.HIGHLIGHTLY.name()), "UNAVAILABLE")));
        }
        return ResponseEntity.ok(squadService.getSquads(matchId));
    }

    /**
     * Player profile. Highlightly is the dedicated cricket player source, so a
     * request without an explicit provider is served from the Highlightly
     * profile when one is stored. {@code matchId} adds the provider's
     * match-specific figures for that player.
     */
    @GetMapping("/players/{playerId}")
    public ResponseEntity<CricketResponse<CricketPlayer>> getPlayer(
            @PathVariable @Size(max = 255) String playerId,
            @RequestParam(value = "provider", required = false) CricketProvider provider,
            @RequestParam(value = "matchId", required = false) @Size(max = 64) String matchId) {
        CricketResponse<CricketPlayer> body;
        if (playerReadService == null) {
            body = fallbackFacade.getPlayer(playerId, provider);
        } else if (matchId == null || matchId.isBlank()) {
            body = playerReadService.getPlayer(playerId, provider);
        } else {
            body = playerReadService.getPlayer(playerId, provider, matchId);
        }
        return ResponseEntity.ok(body);
    }

    /**
     * Cricket-only SSE stream. Events are published only for persisted
     * material changes. The connection never holds a database connection.
     */
    @GetMapping("/diagnostics")
    public ResponseEntity<?> getDiagnostics(HttpServletRequest request) {
        if (diagnosticsService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ErrorResponse(
                            "CRICKET_DIAGNOSTICS_UNAVAILABLE",
                            "Cricket operational diagnostics are not available.",
                            HttpStatus.SERVICE_UNAVAILABLE.value(),
                            request.getRequestURI()));
        }
        return ResponseEntity.ok(diagnosticsService.getDiagnostics());
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        SseEmitter emitter = cricketSseService.register(lastEventId);
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, "no-cache");
        headers.set("X-Accel-Buffering", "no");
        headers.set(HttpHeaders.CONNECTION, "keep-alive");
        return new ResponseEntity<>(emitter, headers, HttpStatus.OK);
    }

    @ExceptionHandler(CricketSseCapacityException.class)
    public ResponseEntity<ErrorResponse> handleSseCapacity(CricketSseCapacityException ex,
                                                           HttpServletRequest request) {
        ErrorResponse error = new ErrorResponse(
                "CRICKET_SSE_CAPACITY",
                ex.getMessage(),
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                request.getRequestURI());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(error);
    }

    @ExceptionHandler(CricketProviderException.class)
    public ResponseEntity<ErrorResponse> handleProviderException(CricketProviderException ex,
                                                                 HttpServletRequest request) {
        HttpStatus status = switch (ex.getHttpStatus()) {
            case 404 -> HttpStatus.NOT_FOUND;
            case 429, 503 -> HttpStatus.SERVICE_UNAVAILABLE;
            case 504 -> HttpStatus.GATEWAY_TIMEOUT;
            case 401, 403 -> HttpStatus.BAD_GATEWAY;
            default -> HttpStatus.BAD_GATEWAY;
        };
        String message = ex.getProviderName() == null
                ? "Cricket provider request failed"
                : ex.getProviderName() + " provider request failed"
                + (ex.getHttpStatus() > 0 ? " (HTTP " + ex.getHttpStatus() + ")" : "");
        ErrorResponse error = new ErrorResponse(
                "CRICKET_PROVIDER_ERROR",
                message,
                status.value(),
                request.getRequestURI());
        return ResponseEntity.status(status).body(error);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleConfigurationException(IllegalStateException ex,
                                                                      HttpServletRequest request) {
        ErrorResponse error = new ErrorResponse(
                "CRICKET_PROVIDER_NOT_CONFIGURED",
                ex.getMessage(),
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                request.getRequestURI());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(error);
    }
}
