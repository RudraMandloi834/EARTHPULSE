package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.HighlightlyInningsBatsmanDto;
import com.earthpulse.api.cricket.dto.HighlightlyInningsBowlerDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStatisticsDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerRefDto;
import com.earthpulse.api.cricket.dto.HighlightlySquadDto;
import com.earthpulse.api.cricket.dto.HighlightlySquadPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamDto;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketMatchSquadEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketSquad;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketMatchSquadRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketHighlightlySquadServiceTest {

    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketMatchSquadRepository squadRepository;
    @Mock private HighlightlyCricketClient client;
    @Mock private CricketCacheService cacheService;
    @Mock private CricketProviderHealthService healthService;
    @Mock private CricketHighlightlyPlayerService playerService;
    @Mock private CricketPlayerIdentityService identityService;

    private CricketHighlightlySquadService service;

    @BeforeEach
    void setUp() {
        lenient().when(cacheService.get(anyString(), any(Duration.class), any()))
                .thenAnswer(invocation -> {
                    @SuppressWarnings("unchecked")
                    Supplier<Object> loader = invocation.getArgument(2);
                    return loader.get();
                });
        lenient().when(squadRepository.findByMatchId(anyString())).thenReturn(List.of());
        lenient().when(squadRepository.findByMatchIdAndProviderAndSource(anyString(), anyString(), anyString()))
                .thenReturn(Optional.empty());
        lenient().when(squadRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(identityService.findCanonicalIdByName(anyString(), any()))
                .thenReturn(Optional.empty());
        service = new CricketHighlightlySquadService(matchRepository, squadRepository, client, cacheService,
                CricketQuotaGuard.NO_OP, healthService, playerService, identityService,
                new ObjectMapper().findAndRegisterModules(),
                Runnable::run, java.time.Clock.systemUTC());
    }

    @Test
    @DisplayName("Maps the provider match squad into team panels and never claims a confirmed XI")
    void mapsMatchSquad() {
        CricketMatchEntity canonical = canonicalMatch("canonical-1", "BIGBALLS", "bb-match-1");
        when(matchRepository.findById("canonical-1")).thenReturn(Optional.of(canonical));
        when(matchRepository.findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(anyString(), any(), any()))
                .thenReturn(List.of(canonicalMatch("hl-internal-1", "HIGHLIGHTLY", "hl-match-1")));
        when(client.fetchMatch("hl-match-1")).thenReturn(new HighlightlyMatchDto(
                "hl-match-1", "T20", null, null, null, null, null, null, null,
                null, null, null,
                List.of(new HighlightlySquadDto(
                        new HighlightlyTeamDto("11759092", "https://example.com/rcb.png",
                                "Royal Challengers Bangalore", "RCB"),
                        List.of(
                                new HighlightlySquadPlayerDto("Virat Kohli", List.of("rhb"), List.of("rm"),
                                        List.of("captain", "top-order batter")),
                                new HighlightlySquadPlayerDto("Player One", List.of("lhb"), List.of(),
                                        List.of("wicketkeeper"))))),
                List.of()));

        var result = service.refreshSquads("canonical-1");

        assertThat(result).isPresent();
        CricketSquad squad = result.orElseThrow();
        assertThat(squad.source()).isEqualTo(CricketSquad.SOURCE_MATCH_SQUAD);
        assertThat(squad.confirmedPlayingXi()).isFalse();
        assertThat(squad.teams()).hasSize(1);
        assertThat(squad.teams().get(0).name()).isEqualTo("Royal Challengers Bangalore");
        assertThat(squad.teams().get(0).abbreviation()).isEqualTo("RCB");
        assertThat(squad.teams().get(0).lineupStatus()).isEqualTo(CricketSquad.SOURCE_MATCH_SQUAD);
        assertThat(squad.teams().get(0).players()).hasSize(2);
        assertThat(squad.teams().get(0).players().get(0).captain()).isTrue();
        assertThat(squad.teams().get(0).players().get(0).wicketkeeper()).isNull();
        assertThat(squad.teams().get(0).players().get(0).confirmedXi()).isFalse();
        assertThat(squad.teams().get(0).players().get(0).imageUrl()).isNull();
        assertThat(squad.teams().get(0).players().get(1).wicketkeeper()).isTrue();
        assertThat(squad.teams().get(0).players().get(1).captain()).isNull();
        verify(squadRepository).save(any(CricketMatchSquadEntity.class));
    }

    @Test
    @DisplayName("Reports an unavailable squad when the provider publishes none for the fixture")
    void reportsUnavailableSquad() {
        CricketMatchEntity canonical = canonicalMatch("canonical-2", "BIGBALLS", "bb-match-2");
        when(matchRepository.findById("canonical-2")).thenReturn(Optional.of(canonical));
        when(matchRepository.findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(anyString(), any(), any()))
                .thenReturn(List.of(canonicalMatch("hl-internal-2", "HIGHLIGHTLY", "hl-match-2")));
        when(client.fetchMatch("hl-match-2")).thenReturn(new HighlightlyMatchDto(
                "hl-match-2", "T20", null, null, null, null, null, null, null,
                null, null, null,
                null, List.of()));

        var result = service.refreshSquads("canonical-2");

        assertThat(result).isPresent();
        CricketSquad squad = result.orElseThrow();
        assertThat(squad.source()).isEqualTo(CricketSquad.SOURCE_NONE);
        assertThat(squad.availability()).isEqualTo(CricketSquad.AVAILABILITY_UNAVAILABLE);
        assertThat(squad.teams()).isEmpty();
        assertThat(squad.confirmedPlayingXi()).isFalse();
        assertThat(squad.note()).contains("does not publish a squad");
    }

    @Test
    @DisplayName("Uses an already persisted Highlightly fixture with the same teams")
    void resolvesHighlightlyMatchFromStoredFixture() {
        CricketMatchEntity canonical = canonicalMatch("canonical-3", "BIGBALLS", "bb-match-3");
        CricketMatchEntity highlightlyFixture = canonicalMatch("hl-internal-3", "HIGHLIGHTLY", "hl-match-3");
        when(matchRepository.findById("canonical-3")).thenReturn(Optional.of(canonical));
        when(matchRepository.findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(anyString(), any(), any()))
                .thenReturn(List.of(highlightlyFixture));
        when(client.fetchMatch("hl-match-3")).thenReturn(new HighlightlyMatchDto(
                "hl-match-3", "T20", null, null, null, null, null, null, null,
                null, null, null,
                List.of(new HighlightlySquadDto(
                        new HighlightlyTeamDto("1", null, "Royal Challengers Bangalore", "RCB"),
                        List.of(new HighlightlySquadPlayerDto("Virat Kohli", List.of(), List.of(), List.of())))),
                List.of()));

        var result = service.refreshSquads("canonical-3");

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().teams()).hasSize(1);
        verify(client).fetchMatch("hl-match-3");
    }

    @Test
    @DisplayName("Matches two team lists regardless of order")
    void matchesTeamsInAnyOrder() {
        assertThat(CricketHighlightlySquadService.sameTeams(
                List.of("Royal Challengers Bangalore", "Mumbai Indians"),
                List.of("mumbai indians", "ROYAL CHALLENGERS BANGALORE"))).isTrue();
        assertThat(CricketHighlightlySquadService.sameTeams(
                List.of("Royal Challengers Bangalore", "Mumbai Indians"),
                List.of("Mumbai Indians", "Delhi Capitals"))).isFalse();
    }

    @Test
    @DisplayName("Stores the provider match cards with the squad and serves them from the database")
    void storesAndServesMatchPerformance() {
        CricketMatchEntity canonical = canonicalMatch("canonical-4", "BIGBALLS", "bb-match-4");
        when(matchRepository.findById("canonical-4")).thenReturn(Optional.of(canonical));
        when(matchRepository.findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(anyString(), any(), any()))
                .thenReturn(List.of(canonicalMatch("hl-internal-4", "HIGHLIGHTLY", "hl-match-4")));
        when(client.fetchMatch("hl-match-4")).thenReturn(new HighlightlyMatchDto(
                "hl-match-4", "T20", null, null, null, null, null, null, null,
                null, null, null,
                List.of(new HighlightlySquadDto(
                        new HighlightlyTeamDto("1", null, "Royal Challengers Bangalore", "RCB"),
                        List.of(new HighlightlySquadPlayerDto("Virat Kohli", List.of(), List.of(), List.of())))),
                List.of(new HighlightlyMatchStatisticsDto(
                        "Royal Challengers Bangalore", "RCB", 1,
                        List.of(new HighlightlyInningsBatsmanDto(42, 30, 4, 1, 140.0, null,
                                new HighlightlyPlayerRefDto("Virat Kohli", List.of(), List.of(), List.of()))),
                        List.of(new HighlightlyInningsBowlerDto("4.0",
                                new HighlightlyPlayerRefDto("Player One", List.of(), List.of(), List.of()),
                                6.0, 0, 1, 24)),
                        null))));

        var result = service.refreshSquads("canonical-4");

        assertThat(result).isPresent();
        CricketSquad squad = result.orElseThrow();
        assertThat(squad.playerPerformances()).containsKey("virat kohli");
        assertThat(squad.playerPerformances().get("virat kohli").batting().runs()).isEqualTo(42);
        assertThat(squad.playerPerformances().get("player one").bowling().wickets()).isEqualTo(1);
        assertThat(squad.playerPerformances().get("player one").batting()).isNull();
        assertThat(squad.performanceFor("Virat Kohli").batting().runs()).isEqualTo(42);
        assertThat(squad.performanceFor("Nobody")).isNull();
    }

    private CricketMatchEntity canonicalMatch(String id, String provider, String providerId) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(provider);
        entity.setProviderId(providerId);
        entity.setScheduledAt(OffsetDateTime.of(2026, 12, 18, 10, 0, 0, 0, ZoneOffset.UTC));
        entity.setTeams("[{\"name\":\"Royal Challengers Bangalore\"},{\"name\":\"Mumbai Indians\"}]");
        return entity;
    }
}
