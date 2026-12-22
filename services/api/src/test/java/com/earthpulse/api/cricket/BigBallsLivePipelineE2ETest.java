package com.earthpulse.api.cricket;

import com.earthpulse.api.config.AdminAuthFilter;
import com.earthpulse.api.config.AdminAuthProperties;
import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.CricketHttpClients;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.service.CricketCacheService;
import com.earthpulse.api.cricket.service.CricketConflictService;
import com.earthpulse.api.cricket.service.CricketMatchRefreshService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketTeamIdentityService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end verification of the BigBalls /v1/scores -> PostgreSQL ->
 * CricketStatusAuthority -> public /live and /diagnostics pipeline.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BigBallsLivePipelineE2ETest {

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private MockMvc mockMvc;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketProviderMappingRepository mappingRepository;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketStandingRepository standingRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketDiscrepancyRepository discrepancyRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private CricketConflictService conflictService;
    @Autowired private CricketProviderHealthService healthService;
    @Autowired private CricketTeamIdentityService teamIdentityService;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketCacheService cacheService;
    @Autowired private ObjectMapper objectMapper;

    private HttpServer server;
    private String baseUrl;
    private final Queue<String> queuedBodies = new ConcurrentLinkedQueue<>();
    private CricketMatchRefreshService refreshService;
    private CricketProviderRegistry registry;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = queuedBodies.poll();
            if (body == null) {
                body = "{\"data\":{\"scores\":{\"value\":[]}}}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        CricketProviderProperties props = new CricketProviderProperties();
        props.setBigBallsApiKey("test-bb-secret-key");
        props.setHighlightlyApiKey("test-hl-secret-key");
        props.setConnectTimeoutMs(1000);
        props.setReadTimeoutMs(2000);

        BigBallsCricketClient bbClient = new BigBallsCricketClient(
                props, objectMapper, CricketHttpClients.create(1000, 2000), baseUrl);
        HighlightlyCricketClient hlClient = new HighlightlyCricketClient(
                props, objectMapper, CricketHttpClients.create(1000, 2000), baseUrl);

        registry = mock(CricketProviderRegistry.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        when(registry.highlightly()).thenReturn(hlClient);

        refreshService = new CricketMatchRefreshService(
                registry,
                mappingService,
                conflictService,
                healthService,
                cacheService,
                matchRepository,
                liveStateRepository,
                scorecardRepository,
                seriesRepository,
                standingRepository,
                playerRepository,
                objectMapper,
                CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP,
                teamIdentityService,
                seriesMappingRepository);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void tracesUpdatedAtFromNestedScoresEnvelopeToPostgresAndPublicLiveApi() throws Exception {
        String token = "e2e-" + UUID.randomUUID().toString().substring(0, 8);
        String id1 = token + "-live1";
        String id2 = token + "-live2";
        String idDone = token + "-done";
        String idNoTs = token + "-nots";
        String idBadTs = token + "-badts";

        seedMatch(id1, "bb-" + id1, CricketMatchStatus.SCHEDULED.name(), null, null, token + " Match 1");
        seedMatch(id2, "bb-" + id2, CricketMatchStatus.SCHEDULED.name(), null, null, token + " Match 2");
        seedMatch(idDone, "bb-" + idDone, CricketMatchStatus.LIVE.name(),
                Instant.now().minusSeconds(180), CricketProvider.BIGBALLS.name(), token + " Done Match");
        seedMatch(idNoTs, "bb-" + idNoTs, CricketMatchStatus.SCHEDULED.name(), null, null, token + " NoTs Match");
        seedMatch(idBadTs, "bb-" + idBadTs, CricketMatchStatus.SCHEDULED.name(), null, null, token + " BadTs Match");

        Instant obs1 = Instant.now().minusSeconds(90);
        Instant obs1Older = Instant.now().minusSeconds(300);
        Instant obs2 = Instant.now().minusSeconds(45);
        Instant obsDone = Instant.now().minusSeconds(30);

        // Realistic nested BigBalls /v1/scores response with multiple live matches,
        // duplicate match_id (newer vs older), finished item in same envelope,
        // missing updated_at, and invalid updated_at.
        queuedBodies.add("""
                {
                  "data": {
                    "scores": {
                      "value": [
                        { "match_id": "bb-%s", "home": 120, "away": 3, "status": "live", "updated_at": "%s" },
                        { "match_id": "bb-%s", "home": 110, "away": 2, "status": "live", "updated_at": "%s" },
                        { "match_id": "bb-%s", "home": 85, "away": 1, "status": "live", "updated_at": "%s" },
                        { "match_id": "bb-%s", "home": 180, "away": 175, "status": "finished", "updated_at": "%s" },
                        { "match_id": "bb-%s", "home": 10, "away": 0, "status": "live" },
                        { "match_id": "bb-%s", "home": 12, "away": 0, "status": "live", "updated_at": "not-an-instant" }
                      ],
                      "source": "stored",
                      "via": "api",
                      "confidence": 1,
                      "fetchedAt": "%s",
                      "ttlSeconds": 0
                    }
                  },
                  "meta": { "source": "stored", "cached": false },
                  "error": null
                }
                """.formatted(
                id1, obs1.toString(),
                id1, obs1Older.toString(),
                id2, obs2.toString(),
                idDone, obsDone.toString(),
                idNoTs,
                idBadTs,
                Instant.now().toString()));

        var result = refreshService.refreshLiveSnapshot(50);
        matchRepository.flush();
        assertThat(result.snapshotAvailable()).isTrue();

        // 1. Verify exact provider timestamp preserved in PostgreSQL (not Earthpulse fetch time)
        CricketMatchEntity persisted1 = matchRepository.findById(id1).orElseThrow();
        assertThat(persisted1.getStatus()).isEqualTo(CricketMatchStatus.LIVE.name());
        assertThat(persisted1.getStatusProvider()).isEqualTo(CricketProvider.BIGBALLS.name());
        assertThat(persisted1.getStatusObservedAt()).isEqualTo(obs1);

        CricketMatchEntity persisted2 = matchRepository.findById(id2).orElseThrow();
        assertThat(persisted2.getStatusObservedAt()).isEqualTo(obs2);

        // 2. Finished item in same scores envelope reconciled to COMPLETED
        CricketMatchEntity persistedDone = matchRepository.findById(idDone).orElseThrow();
        assertThat(persistedDone.getStatus()).isEqualTo(CricketMatchStatus.COMPLETED.name());
        assertThat(persistedDone.getStatusObservedAt()).isEqualTo(obsDone);

        // 3. Missing and invalid updated_at never fabricate status_observed_at and cannot certify LIVE
        CricketMatchEntity persistedNoTs = matchRepository.findById(idNoTs).orElseThrow();
        assertThat(persistedNoTs.getStatusObservedAt()).isNull();
        assertThat(CricketStatusAuthority.classifyActive(
                CricketMatchStatus.LIVE, persistedNoTs.getStatusObservedAt(), CricketProvider.BIGBALLS, Instant.now()))
                .isEqualTo(CricketStatusVerification.UNVERIFIED);

        CricketMatchEntity persistedBadTs = matchRepository.findById(idBadTs).orElseThrow();
        assertThat(persistedBadTs.getStatusObservedAt()).isNull();

        // 4. Public /api/v1/cricket/live returns only the 2 genuinely fresh LIVE matches
        mockMvc.perform(get("/api/v1/cricket/live").param("q", token).param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // 5. Out-of-order BigBalls update (older than obs1) must not overwrite obs1
        // and repeated refreshes do not duplicate rows.
        queuedBodies.add("""
                {
                  "data": {
                    "scores": {
                      "value": [
                        { "match_id": "bb-%s", "home": 90, "away": 1, "status": "finished", "updated_at": "%s" }
                      ]
                    }
                  }
                }
                """.formatted(id1, obs1Older.toString()));
        refreshService.refreshLiveSnapshot(50);
        CricketMatchEntity afterOutOfOrder = matchRepository.findById(id1).orElseThrow();
        assertThat(afterOutOfOrder.getStatus()).isEqualTo(CricketMatchStatus.LIVE.name());
        assertThat(afterOutOfOrder.getStatusObservedAt()).isEqualTo(obs1);
        assertThat(matchRepository.findAll().stream().filter(m -> id1.equals(m.getId())).count()).isEqualTo(1);

        // 6. When observation expires (> 15m), match becomes STALE and disappears from /live
        persisted1.setStatusObservedAt(Instant.now().minusSeconds(1200));
        matchRepository.saveAndFlush(persisted1);
        assertThat(CricketStatusAuthority.classifyActive(
                CricketMatchStatus.LIVE, persisted1.getStatusObservedAt(), CricketProvider.BIGBALLS, Instant.now()))
                .isEqualTo(CricketStatusVerification.STALE);
    }

    @Test
    void malformedScoresPayloadMarksBigBallsDownNotUp() {
        queuedBodies.add("""
                {
                  "data": {
                    "unexpected": []
                  }
                }
                """);
        var result = refreshService.refreshLiveSnapshot(20);
        assertThat(result.snapshotAvailable()).isFalse();
        assertThat(result.unavailableProviders()).contains(CricketProvider.BIGBALLS.name());
        var health = healthService.findHealth(CricketProvider.BIGBALLS).orElseThrow();
        assertThat(health.getStatus()).isEqualTo("DOWN");
    }

    @Test
    void diagnosticsEndpointRequiresAdminAuthWhenConfiguredAndExposesNoSecrets() throws Exception {
        AdminAuthProperties authProps = new AdminAuthProperties();
        authProps.setApiKey("admin-secret-for-test");
        AdminAuthFilter filter = new AdminAuthFilter(authProps, new MockEnvironment());
        MockMvc securedMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(filter)
                .build();

        securedMvc.perform(get("/api/v1/cricket/diagnostics"))
                .andExpect(status().isUnauthorized());

        securedMvc.perform(get("/api/v1/cricket/diagnostics")
                        .header("Authorization", "Bearer wrong-key"))
                .andExpect(status().isUnauthorized());

        String body = securedMvc.perform(get("/api/v1/cricket/diagnostics")
                        .header("Authorization", "Bearer admin-secret-for-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers").isArray())
                .andExpect(jsonPath("$.liveVerification").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("test-bb-secret-key");
        assertThat(body).doesNotContain("test-hl-secret-key");
        assertThat(body).doesNotContain("admin-secret-for-test");
    }

    private void seedMatch(String internalId,
                           String bbProviderId,
                           String status,
                           Instant observedAt,
                           String statusProvider,
                           String headline) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(internalId);
        entity.setProvider(CricketProvider.BIGBALLS.name());
        entity.setPrimaryProvider(CricketProvider.BIGBALLS.name());
        entity.setProviderId(bbProviderId);
        entity.setStatus(status);
        entity.setStatusObservedAt(observedAt);
        entity.setStatusProvider(statusProvider);
        entity.setScheduledAt(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1));
        entity.setUpdatedAt(Instant.now());
        entity.setHeadline(headline);
        matchRepository.saveAndFlush(entity);

        CricketProviderMappingEntity mapping = new CricketProviderMappingEntity();
        mapping.setProvider(CricketProvider.BIGBALLS.name());
        mapping.setProviderId(bbProviderId);
        mapping.setInternalId(internalId);
        mapping.setMatchKey("key-" + internalId);
        mapping.setConfidence(1.0);
        mapping.setEvidence("{\"source\":\"SEED\"}");
        mappingRepository.saveAndFlush(mapping);
    }
}
