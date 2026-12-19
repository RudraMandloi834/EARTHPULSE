package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketTeamAliasEntity;
import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketSearchSpec;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketTeamAliasRepository;
import com.earthpulse.api.cricket.repository.CricketTeamRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CricketPhase3ClassificationAndSearchTest {

    @Autowired private CricketTeamIdentityService identityService;
    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketTeamRepository teamRepository;
    @Autowired private CricketTeamAliasRepository aliasRepository;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Classification: Domestic and franchise competitions stay DOMESTIC/FRANCHISE even in TEST/ODI/T20I format")
    void domesticAndFranchiseNotPromotedToInternationalByFormat() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();

        // 1. Plunket Shield TEST -> DOMESTIC
        var canterbury = fallback.resolveFromName("Canterbury", "CAN", "Plunket Shield");
        var wellington = fallback.resolveFromName("Wellington", "WEL", "Plunket Shield");
        var plunketCls = fallback.classifyMatch(canterbury, wellington, "Plunket Shield", CricketMatchFormat.TEST);
        assertThat(plunketCls.scope()).isEqualTo("DOMESTIC");
        assertThat(plunketCls.isIndiaMatch()).isFalse();

        // 2. WNCL ODI -> DOMESTIC (and WOMENS)
        var saWomen = fallback.resolveFromName("South Australia Women", null, "Women's National Cricket League");
        var waWomen = fallback.resolveFromName("Western Australia", null, "Women's National Cricket League");
        var wnclCls = fallback.classifyMatch(saWomen, waWomen, "Women's National Cricket League", CricketMatchFormat.ODI);
        assertThat(wnclCls.scope()).isEqualTo("DOMESTIC");
        assertThat(wnclCls.category()).isEqualTo("WOMENS");
        assertThat(wnclCls.isIndiaMatch()).isFalse();

        // 3. BBL teams labeled T20I Cricket / T20I -> FRANCHISE
        var thunder = fallback.resolveFromName("Sydney Thunder", "ST", "T20I Cricket");
        var strikers = fallback.resolveFromName("Adelaide Strikers", "AS", "T20I Cricket");
        var bblCls = fallback.classifyMatch(thunder, strikers, "T20I Cricket", CricketMatchFormat.T20I);
        assertThat(bblCls.scope()).isEqualTo("FRANCHISE");
        assertThat(bblCls.isIndiaMatch()).isFalse();

        // 4. CSA 3-Day Series TEST -> DOMESTIC
        var border = fallback.resolveFromName("Border", null, "CSA 3-Day Series Division 2");
        var easterns = fallback.resolveFromName("Easterns", null, "CSA 3-Day Series Division 2");
        var csaCls = fallback.classifyMatch(border, easterns, "CSA 3-Day Series Division 2", CricketMatchFormat.TEST);
        assertThat(csaCls.scope()).isEqualTo("DOMESTIC");

        // 5. Indian Street Premier League ODI -> FRANCHISE_INDIA
        var singams = fallback.resolveFromName("Chennai Singams", null, "Indian Street Premier League");
        var keVeer = fallback.resolveFromName("Srinagar Ke Veer", null, "Indian Street Premier League");
        var isplCls = fallback.classifyMatch(singams, keVeer, "Indian Street Premier League", CricketMatchFormat.ODI);
        assertThat(isplCls.scope()).isEqualTo("FRANCHISE");
        assertThat(isplCls.isIndiaMatch()).isTrue();
        assertThat(isplCls.indiaCategory()).isEqualTo("FRANCHISE_INDIA");

        // 6. Unknown domestic teams in generic Test Cricket must NOT be promoted to INTERNATIONAL
        var wp = fallback.resolveFromName("Western Province", null, "Test Cricket");
        var boland = fallback.resolveFromName("Boland", null, "Test Cricket");
        var unknownTestCls = fallback.classifyMatch(wp, boland, "Test Cricket", CricketMatchFormat.TEST);
        assertThat(unknownTestCls.scope()).isEqualTo("UNKNOWN");

        // 7. Genuine India vs Sri Lanka senior ODI -> INTERNATIONAL (even under generic ODI Cricket series)
        var ind = fallback.resolveFromName("India", "IND", "ODI Cricket");
        var sl = fallback.resolveFromName("Sri Lanka", "SL", "ODI Cricket");
        var indSlCls = fallback.classifyMatch(ind, sl, "ODI Cricket", CricketMatchFormat.ODI);
        assertThat(indSlCls.scope()).isEqualTo("INTERNATIONAL");
        assertThat(indSlCls.category()).isEqualTo("MENS");
        assertThat(indSlCls.isIndiaMatch()).isTrue();
        assertThat(indSlCls.indiaCategory()).isEqualTo("MENS_INTERNATIONAL");

        // 8. Verified teams stay distinct: India Women, India U19, India A, IPL, Domestic
        var indW = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India Women", "IND-W", null), "Women's ODI");
        var ausW = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Australia Women", "AUS-W", null), "Women's ODI");
        var indWCls = fallback.classifyMatch(indW, ausW, "Women's ODI", CricketMatchFormat.ODI);
        assertThat(indWCls.scope()).isEqualTo("INTERNATIONAL");
        assertThat(indWCls.indiaCategory()).isEqualTo("WOMENS_INTERNATIONAL");

        var indU19 = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "India U19", "IND19", null), "U19 Asia Cup");
        var slU19 = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Sri Lanka U19", "SL19", null), "U19 Asia Cup");
        var u19Cls = fallback.classifyMatch(indU19, slU19, "U19 Asia Cup", CricketMatchFormat.ODI);
        assertThat(u19Cls.indiaCategory()).isEqualTo("YOUTH_U19");
        assertThat(u19Cls.category()).isEqualTo("YOUTH");
    }

    @Test
    @DisplayName("Stage 1: Gujarat Titans keeps FRANCHISE_INDIA while CSA Titans Women and bare Titans stay out of FRANCHISE")
    void gujaratTitansVsCsaTitansSeparation() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();

        // 1. Genuine Gujarat Titans (IPL and generic T20 series) -> FRANCHISE / FRANCHISE_INDIA
        var gt = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Gujarat Titans", "GT", null), "IPL");
        var csk = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Chennai Super Kings", "CSK", null), "IPL");
        var gtIpl = fallback.classifyMatch(csk, gt, "IPL", CricketMatchFormat.T20);
        assertThat(gt.teamScope()).isEqualTo("FRANCHISE");
        assertThat(gt.indiaTeam()).isTrue();
        assertThat(gtIpl.scope()).isEqualTo("FRANCHISE");
        assertThat(gtIpl.isIndiaMatch()).isTrue();
        assertThat(gtIpl.indiaCategory()).isEqualTo("FRANCHISE_INDIA");

        var gtGeneric = fallback.resolveTeam(CricketProvider.BIGBALLS, new TeamDto(null, "Gujarat Titans", "GT", null), "T20 Cricket");
        assertThat(gtGeneric.teamScope()).isEqualTo("FRANCHISE");
        assertThat(gtGeneric.indiaTeam()).isTrue();

        // 2. CSA Titans Women -> DOMESTIC, WOMENS, non-India (never Gujarat Titans)
        var titansW = fallback.resolveTeam(CricketProvider.HIGHLIGHTLY, new TeamDto(null, "Titans Women", null, null), "CSA Women Pro50 Series");
        var epW = fallback.resolveTeam(CricketProvider.HIGHLIGHTLY, new TeamDto(null, "Eastern Province Women", "EPR-W", null), "CSA Women Pro50 Series");
        var csaPro50 = fallback.classifyMatch(titansW, epW, "CSA Women Pro50 Series", CricketMatchFormat.ODI);
        assertThat(titansW.teamScope()).isEqualTo("DOMESTIC");
        assertThat(titansW.indiaTeam()).isFalse();
        assertThat(titansW.gender()).isEqualTo("WOMENS");
        assertThat(csaPro50.scope()).isEqualTo("DOMESTIC");
        assertThat(csaPro50.category()).isEqualTo("WOMENS");
        assertThat(csaPro50.isIndiaMatch()).isFalse();
        assertThat(csaPro50.indiaCategory()).isNull();

        // 3. Even when an existing persisted team record still holds stale FRANCHISE scope, CSA domestic series context classifies match as DOMESTIC
        var staleDbTitansW = new CricketTeamIdentityService.ResolvedTeam(
                "team-0143ae608da26dc9", "Titans Women", null, null, null,
                "WOMENS", "SENIOR", "FRANCHISE", false, null, "Titans Women", null, 0.95, "EXACT_ALIAS");
        var swdW = fallback.resolveFromName("South Western Districts Women", null, "CSA Women Pro50 Series");
        var csaWithStaleTeam = fallback.classifyMatch(swdW, staleDbTitansW, "CSA Women Pro50 Series", CricketMatchFormat.ODI);
        assertThat(csaWithStaleTeam.scope()).isEqualTo("DOMESTIC");
        assertThat(csaWithStaleTeam.category()).isEqualTo("WOMENS");
        assertThat(csaWithStaleTeam.isIndiaMatch()).isFalse();

        // 4. Bare SA "Titans" in generic "Test Cricket" is NOT forced to FRANCHISE or INTERNATIONAL
        var bareTitans = fallback.resolveFromName("Titans", null, "Test Cricket");
        var dolphins = fallback.resolveFromName("Dolphins", null, "Test Cricket");
        var bareTestCls = fallback.classifyMatch(bareTitans, dolphins, "Test Cricket", CricketMatchFormat.TEST);
        assertThat(bareTitans.teamScope()).isEqualTo("UNKNOWN");
        assertThat(bareTestCls.scope()).isEqualTo("UNKNOWN");
    }

    @Test
    @DisplayName("Server SQL and MockMvc search support IND vs SL, SL vs IND, IPL, Women, DB aliases, and reject IND substring false positives")
    void aliasAndTokenAwareSearchEndToEnd() throws Exception {
        // Persist canonical RCB team + alias to verify DB alias resolution when headline only says "Bengaluru"
        CricketTeamEntity rcb = new CricketTeamEntity();
        rcb.setId("p3-team-rcb");
        rcb.setCanonicalName("Royal Challengers Bengaluru");
        rcb.setNormalizedKey("p3 rcb|MENS|SENIOR|FRANCHISE");
        rcb.setShortName("RCB");
        rcb.setGender("MENS");
        rcb.setAgeGroup("SENIOR");
        rcb.setTeamScope("FRANCHISE");
        rcb.setIndiaTeam(true);
        rcb.setCreatedAt(Instant.now());
        rcb.setUpdatedAt(Instant.now());
        teamRepository.saveAndFlush(rcb);

        CricketTeamAliasEntity rcbOldAlias = new CricketTeamAliasEntity();
        rcbOldAlias.setAliasKey("royal challengers bangalore");
        rcbOldAlias.setRawAlias("Royal Challengers Bangalore");
        rcbOldAlias.setTeamId("p3-team-rcb");
        rcbOldAlias.setAliasSource("SEED");
        rcbOldAlias.setCreatedAt(Instant.now());
        aliasRepository.saveAndFlush(rcbOldAlias);

        CricketMatchEntity slVsInd = buildMatch("p3-sl-ind", "SCHEDULED", "ODI",
                "Sri Lanka tour of India", "Sri Lanka vs India",
                "Sri Lanka", "SL", "India", "IND",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2096-05-10T08:30:00Z");

        CricketMatchEntity indVsAus = buildMatch("p3-ind-aus", "SCHEDULED", "ODI",
                "Border-Gavaskar ODI", "India vs Australia",
                "India", "IND", "Australia", "AUS",
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", "2096-05-10T10:30:00Z");

        CricketMatchEntity indWomenVsAus = buildMatch("p3-ind-w", "SCHEDULED", "T20I",
                "India Women tour of Australia", "Australia Women vs India Women",
                "Australia Women", "AUS-W", "India Women", "IND-W",
                "WOMENS", "INTERNATIONAL", true, "WOMENS_INTERNATIONAL", "2096-05-10T12:30:00Z");

        CricketMatchEntity windiesMatch = buildMatch("p3-wi", "SCHEDULED", "T20I",
                "Windies Tour", "Windies vs England",
                "Windies", "WI", "England", "ENG",
                "MENS", "INTERNATIONAL", false, null, "2096-05-10T14:00:00Z");

        CricketMatchEntity indonesiaMatch = buildMatch("p3-idn", "SCHEDULED", "T20I",
                "Asia Sub-Regional", "Indonesia vs Malaysia",
                "Indonesia", "IDN", "Malaysia", "MAS",
                "MENS", "INTERNATIONAL", false, null, "2096-05-10T14:30:00Z");

        CricketMatchEntity iplRcb = buildMatch("p3-ipl-rcb", "SCHEDULED", "T20",
                "Indian Premier League 2096", "Royal Challengers Bengaluru vs Mumbai Indians",
                "Royal Challengers Bengaluru", "RCB", "Mumbai Indians", "MI",
                "MENS", "FRANCHISE", true, "FRANCHISE_INDIA", "2096-05-10T15:00:00Z");
        iplRcb.setHomeTeamId("p3-team-rcb");

        CricketMatchEntity domesticVht = buildMatch("p3-dom-vht", "SCHEDULED", "LIST_A",
                "Vijay Hazare Trophy", "Mumbai vs Baroda",
                "Mumbai", "MUM", "Baroda", "BDA",
                "MENS", "DOMESTIC", true, "DOMESTIC_INDIA", "2096-05-10T04:00:00Z");

        matchRepository.saveAllAndFlush(List.of(
                slVsInd, indVsAus, indWomenVsAus, windiesMatch, indonesiaMatch, iplRcb, domesticVht));

        // 1. Reversed matchup & abbreviation matchups ("India vs Sri Lanka", "Sri Lanka vs India", "IND vs SL", "SL vs IND")
        for (String q : List.of("India vs Sri Lanka", "Sri Lanka vs India", "IND vs SL", "SL vs IND")) {
            mockMvc.perform(get("/api/v1/cricket/matches")
                            .param("status", "SCHEDULED")
                            .param("from", "2096-05-10")
                            .param("to", "2096-05-10")
                            .param("tz", "UTC")
                            .param("q", q))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].id", contains("p3-sl-ind")));
        }

        // 2. "IND" includes genuine India national teams, preserves relevance ranking, excludes Windies, Indonesia, and Mumbai Indians!
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("q", "IND"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-sl-ind", "p3-ind-aus", "p3-ind-w")))
                .andExpect(jsonPath("$.data[*].id", not(hasItem("p3-wi"))))
                .andExpect(jsonPath("$.data[*].id", not(hasItem("p3-idn"))))
                .andExpect(jsonPath("$.data[*].id", not(hasItem("p3-ipl-rcb"))));

        // 3. "IPL" expands cleanly to "Indian Premier League"
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("q", "IPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-ipl-rcb")));

        // 4. "India Women" and "IND-W" isolate Women's match without matching Senior Men's
        for (String wq : List.of("India Women", "IND-W")) {
            mockMvc.perform(get("/api/v1/cricket/matches")
                            .param("status", "SCHEDULED")
                            .param("from", "2096-05-10")
                            .param("to", "2096-05-10")
                            .param("tz", "UTC")
                            .param("q", wq))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].id", contains("p3-ind-w")));
        }

        // 5. DB team alias "Royal Challengers Bangalore" matches "Royal Challengers Bengaluru"
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("q", "Royal Challengers Bangalore"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-ipl-rcb")));

        // 6. Domestic alias ("VHT") matches Vijay Hazare Trophy
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("q", "VHT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-dom-vht")));

        // 7. Category filter + search + server pagination interact accurately
        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("indiaCategory", "MENS_INTERNATIONAL")
                        .param("q", "IND")
                        .param("limit", "1")
                        .param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-sl-ind")))
                .andExpect(jsonPath("$.pagination.totalItems", is(2)))
                .andExpect(jsonPath("$.pagination.hasNext", is(true)));

        mockMvc.perform(get("/api/v1/cricket/matches")
                        .param("status", "SCHEDULED")
                        .param("from", "2096-05-10")
                        .param("to", "2096-05-10")
                        .param("tz", "UTC")
                        .param("indiaCategory", "MENS_INTERNATIONAL")
                        .param("q", "IND")
                        .param("limit", "1")
                        .param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains("p3-ind-aus")))
                .andExpect(jsonPath("$.pagination.hasPrevious", is(true)));
    }

    @Test
    @DisplayName("CricketSearchSpec in-memory evaluation matches IND vs SL and blocks short-code false positives")
    void searchSpecInMemoryParity() {
        CricketMatch slInd = new CricketMatch(
                "m-1", "Sri Lanka vs India",
                List.of(new TeamRef("Sri Lanka", "SL", null), new TeamRef("India", "IND", null)),
                CricketMatchFormat.ODI, "Sri Lanka tour of India", "Mumbai",
                OffsetDateTime.parse("2096-05-10T08:30:00Z"),
                CricketMatchStatus.SCHEDULED, null, List.of(), false, null, null,
                "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL", false);
        CricketMatch windies = new CricketMatch(
                "m-2", "Windies vs England",
                List.of(new TeamRef("Windies", "WI", null), new TeamRef("England", "ENG", null)),
                CricketMatchFormat.T20I, "Windies Tour", "Barbados",
                OffsetDateTime.parse("2096-05-10T12:30:00Z"),
                CricketMatchStatus.SCHEDULED, null, List.of(), false, null, null,
                "MENS", "INTERNATIONAL", false, null, false);

        assertThat(CricketSearchSpec.parse("IND vs SL").matches(slInd)).isTrue();
        assertThat(CricketSearchSpec.parse("SL vs IND").matches(slInd)).isTrue();
        assertThat(CricketSearchSpec.parse("India vs Sri Lanka").matches(slInd)).isTrue();
        assertThat(CricketSearchSpec.parse("IND").matches(slInd)).isTrue();
        assertThat(CricketSearchSpec.parse("IND").matches(windies)).isFalse();
    }

    @Test
    @DisplayName("Search requests with zero matches never trigger upstream provider refreshes")
    void searchMissNeverTriggersProviderRefresh() {
        CricketMatchRepository mockRepo = mock(CricketMatchRepository.class);
        CricketLiveStateRepository mockLiveRepo = mock(CricketLiveStateRepository.class);
        CricketMatchRefreshService mockRefresh = mock(CricketMatchRefreshService.class);
        CricketProviderHealthService mockHealth = mock(CricketProviderHealthService.class);
        when(mockHealth.findHealth(org.mockito.ArgumentMatchers.any())).thenReturn(Optional.empty());
        when(mockRepo.queryMatchesForStatuses(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), anyInt()))
                .thenReturn(Optional.empty());
        when(mockRepo.findByStatusOrderByScheduledAtAsc(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(List.of());
        when(mockRepo.findByStatusInOrderByScheduledAtAsc(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(List.of());

        CricketMatchReadService readService = new CricketMatchReadService(
                mockRepo,
                mockLiveRepo,
                new CricketCacheService(64),
                mockRefresh,
                mockHealth,
                new ObjectMapper().registerModule(new JavaTimeModule()));

        CricketMatchFilter searchFilter = new CricketMatchFilter(
                null, null, null, null, "NonExistentTeamQuery", null, null, null, null, null, "Asia/Kolkata", 0);

        readService.getMatches(CricketMatchStatus.SCHEDULED, 12, searchFilter);
        readService.getLive(12, searchFilter);

        verifyNoInteractions(mockRefresh);
    }

    private CricketMatchEntity buildMatch(String id, String status, String format, String series, String headline,
                                          String t1Name, String t1Short, String t2Name, String t2Short,
                                          String category, String scope, boolean indiaMatch, String indiaCategory,
                                          String scheduledIso) throws Exception {
        CricketMatchEntity e = new CricketMatchEntity();
        e.setId(id);
        e.setProvider("BIGBALLS");
        e.setProviderId("bb-" + id);
        e.setPrimaryProvider("BIGBALLS");
        e.setStatus(status);
        e.setFormat(format);
        e.setSeries(series);
        e.setHeadline(headline);
        e.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef(t1Name, t1Short, null),
                new TeamRef(t2Name, t2Short, null))));
        e.setCategory(category);
        e.setScope(scope);
        e.setIndiaMatch(indiaMatch);
        e.setIndiaCategory(indiaCategory);
        e.setScheduledAt(OffsetDateTime.parse(scheduledIso));
        e.setUpdatedAt(Instant.now());
        return e;
    }
}
