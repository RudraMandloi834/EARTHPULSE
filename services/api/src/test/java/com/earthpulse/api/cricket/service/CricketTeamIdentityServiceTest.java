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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketTeamIdentityServiceTest {

    @Mock private CricketTeamRepository teamRepository;
    @Mock private CricketTeamAliasRepository aliasRepository;
    @Mock private CricketTeamProviderMappingRepository teamMappingRepository;

    private CricketTeamIdentityService service;

    @BeforeEach
    void setUp() {
        service = new CricketTeamIdentityService(teamRepository, aliasRepository, teamMappingRepository);
        lenient().when(teamMappingRepository.findByProviderAndProviderTeamId(any(), any())).thenReturn(Optional.empty());
        lenient().when(aliasRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(teamRepository.findByNormalizedKey(any())).thenReturn(Optional.empty());
        lenient().when(teamRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("India Men's, Women's, U19, Women U19, India A, A Women, Domestic, IPL/WPL, and Slots remain strictly separate")
    void separatesAllIndiaHierarchiesAndQualifiers() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();
        List<CricketTeamIdentityService.ResolvedTeam> teams = List.of(
                fallback.resolveFromName("India", "IND", "Border-Gavaskar Trophy"),
                fallback.resolveFromName("India Women", "IND-W", "ICC Women's Championship"),
                fallback.resolveFromName("India U19", "IND19", "ICC Under-19 World Cup"),
                fallback.resolveFromName("India U19 Women", "INDW19", "U19 Women's T20 World Cup"),
                fallback.resolveFromName("India A", "INDA", "India A tour"),
                fallback.resolveFromName("India A Women", "INDWA", "England A Women in India"),
                fallback.resolveFromName("Mumbai", "MUM", "Ranji Trophy"),
                fallback.resolveFromName("Mumbai Indians", "MI", "IPL"),
                fallback.resolveFromName("Mumbai Indians Women", "MI-W", "WPL"),
                fallback.resolveFromName("A1 (IND)", null, "ICC Champions Trophy")
        );

        Set<String> distinctIds = new LinkedHashSet<>();
        for (CricketTeamIdentityService.ResolvedTeam team : teams) {
            distinctIds.add(team.teamId());
        }
        assertThat(distinctIds).hasSize(teams.size());

        CricketTeamIdentityService.ResolvedTeam qualifierSlot = teams.get(teams.size() - 1);
        assertThat(qualifierSlot.teamScope()).isEqualTo("TOURNAMENT_SLOT");
        assertThat(qualifierSlot.indiaTeam()).isFalse();
    }

    @Test
    @DisplayName("Never classifies Indonesia, West Indies, Windies, or Indiana as India via substring match")
    void preventsIndiaSubstringFalsePositives() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();
        for (String name : List.of("Indonesia", "Indonesia Women", "West Indies", "West Indies Women",
                "Windies", "Indiana Strikers", "Independent XI")) {
            CricketTeamIdentityService.ResolvedTeam team = fallback.resolveFromName(name, null, "ODI Cricket");
            assertThat(team.indiaTeam())
                    .as("Team '%s' must not be marked India", name)
                    .isFalse();
        }
    }

    @Test
    @DisplayName("U.S.A. is not misclassified as an A team")
    void usaNotClassifiedAsATeam() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();
        CricketTeamIdentityService.ResolvedTeam usa = fallback.resolveFromName("U.S.A.", "USA", "ICC Cricket World Cup League 2");
        assertThat(usa.ageGroup()).isEqualTo("SENIOR");
    }

    @Test
    @DisplayName("Controlled aliases and context resolve India variants accurately without colliding")
    void resolvesAliasesAndContextSafely() {
        CricketTeamEntity rcb = team("team-in-fran-rcb", "Royal Challengers Bengaluru", "MENS", "SENIOR", "FRANCHISE", true);
        CricketTeamAliasEntity alias = new CricketTeamAliasEntity();
        alias.setAliasKey("royal challengers bangalore");
        alias.setTeamId("team-in-fran-rcb");
        when(aliasRepository.findById("royal challengers bangalore")).thenReturn(Optional.of(alias));
        when(teamRepository.findById("team-in-fran-rcb")).thenReturn(Optional.of(rcb));

        CricketTeamIdentityService.ResolvedTeam resolved = service.resolveTeam(
                CricketProvider.BIGBALLS,
                new TeamDto("bb-rcb", "Royal Challengers Bangalore", "RCB", "https://img/rcb.png"),
                "IPL");

        assertThat(resolved.teamId()).isEqualTo("team-in-fran-rcb");
        assertThat(resolved.canonicalName()).isEqualTo("Royal Challengers Bengaluru");
        assertThat(resolved.providerTeamId()).isEqualTo("bb-rcb");
        assertThat(resolved.logoUrl()).isEqualTo("https://img/rcb.png");
        assertThat(resolved.indiaTeam()).isTrue();
    }

    @Test
    @DisplayName("Provider team ID mappings are reused unless incoming gender/age traits conflict")
    void providerTeamMappingPreservedAndGuarded() {
        CricketTeamEntity indiaMen = team("team-in-india-mens-senior", "India", "MENS", "SENIOR", "INTERNATIONAL", true);
        CricketTeamProviderMappingEntity mapping = new CricketTeamProviderMappingEntity();
        mapping.setProvider("BIGBALLS");
        mapping.setProviderTeamId("bb-ind");
        mapping.setTeamId("team-in-india-mens-senior");
        mapping.setConfidence(1.0);
        when(teamMappingRepository.findByProviderAndProviderTeamId("BIGBALLS", "bb-ind")).thenReturn(Optional.of(mapping));
        when(teamRepository.findById("team-in-india-mens-senior")).thenReturn(Optional.of(indiaMen));

        CricketTeamIdentityService.ResolvedTeam ok = service.resolveTeam(
                CricketProvider.BIGBALLS, new TeamDto("bb-ind", "India", "IND", null), "Test Cricket");
        assertThat(ok.teamId()).isEqualTo("team-in-india-mens-senior");
        assertThat(ok.matchMethod()).isEqualTo("PROVIDER_ID");

        // Incompatible incoming women's team on a corrupted mapping ID must not resolve to Men's team
        CricketTeamIdentityService.ResolvedTeam guarded = service.resolveTeam(
                CricketProvider.BIGBALLS, new TeamDto("bb-ind", "India Women", "IND-W", null), "Women's ODI");
        assertThat(guarded.teamId()).isNotEqualTo("team-in-india-mens-senior");
        assertThat(guarded.gender()).isEqualTo("WOMENS");
    }

    @Test
    @DisplayName("Match classification tags India Men's, Women's, U19, Domestic and Franchise categories properly")
    void classifiesIndiaMatchCategories() {
        CricketTeamIdentityService fallback = CricketTeamIdentityService.inMemoryFallback();
        CricketTeamIdentityService.ResolvedTeam indW = fallback.resolveFromName("IND-W", null, "WODI");
        CricketTeamIdentityService.ResolvedTeam ausW = fallback.resolveFromName("Australia Women", null, "WODI");
        CricketTeamIdentityService.MatchClassification cls =
                fallback.classifyMatch(indW, ausW, "Women's ODI Series", CricketMatchFormat.ODI);

        assertThat(cls.isIndiaMatch()).isTrue();
        assertThat(cls.category()).isEqualTo("WOMENS");
        assertThat(cls.scope()).isEqualTo("INTERNATIONAL");
        assertThat(cls.indiaCategory()).isEqualTo("WOMENS_INTERNATIONAL");
    }

    private CricketTeamEntity team(String id, String name, String gender, String age, String scope, boolean india) {
        CricketTeamEntity e = new CricketTeamEntity();
        e.setId(id);
        e.setCanonicalName(name);
        e.setNormalizedKey(name.toLowerCase() + "|" + gender + "|" + age + "|" + scope);
        e.setGender(gender);
        e.setAgeGroup(age);
        e.setTeamScope(scope);
        e.setIndiaTeam(india);
        return e;
    }
}
