package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketPlayerIdentityServiceTest {

    @Mock private CricketPlayerRepository playerRepository;
    @Mock private CricketPlayerProviderMappingRepository mappingRepository;

    private CricketPlayerIdentityService service;
    private final List<CricketPlayerEntity> savedPlayers = new ArrayList<>();
    private final List<CricketPlayerProviderMappingEntity> savedMappings = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new CricketPlayerIdentityService(playerRepository, mappingRepository, new ObjectMapper());
        lenient().when(mappingRepository.findByProviderAndProviderPlayerId(any(), any()))
                .thenAnswer(invocation -> savedMappings.stream()
                        .filter(m -> m.getProvider().equals(invocation.getArgument(0))
                                && m.getProviderPlayerId().equals(invocation.getArgument(1)))
                        .findFirst());
        lenient().when(playerRepository.findById(any())).thenAnswer(invocation -> savedPlayers.stream()
                .filter(p -> p.getId().equals(invocation.getArgument(0)))
                .findFirst());
        lenient().when(playerRepository.save(any())).thenAnswer(invocation -> {
            CricketPlayerEntity entity = invocation.getArgument(0);
            savedPlayers.removeIf(p -> p.getId().equals(entity.getId()));
            savedPlayers.add(entity);
            return entity;
        });
        lenient().when(mappingRepository.save(any())).thenAnswer(invocation -> {
            CricketPlayerProviderMappingEntity entity = invocation.getArgument(0);
            savedMappings.removeIf(m -> m.getProvider().equals(entity.getProvider())
                    && m.getProviderPlayerId().equals(entity.getProviderPlayerId()));
            savedMappings.add(entity);
            return entity;
        });
        lenient().when(playerRepository.findAllByNameIgnoreCase(anyString())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Stores a new provider player and links the provider id to the canonical record")
    void storesNewPlayer() {
        String canonicalId = service.persist(CricketProvider.HIGHLIGHTLY,
                identity("hl-1", "Virat Kohli", 594691200000L, List.of("RCB")),
                Map.of("longName", "Virat Kohli"), List.of());

        assertThat(canonicalId).isEqualTo("hl-1");
        assertThat(savedPlayers).hasSize(1);
        assertThat(savedPlayers.get(0).getName()).isEqualTo("Virat Kohli");
        assertThat(savedPlayers.get(0).getProvider()).isEqualTo("HIGHLIGHTLY");
        assertThat(savedMappings).hasSize(1);
        assertThat(savedMappings.get(0).getPlayerId()).isEqualTo("hl-1");
        assertThat(savedMappings.get(0).getProviderPlayerId()).isEqualTo("hl-1");
    }

    @Test
    @DisplayName("Never merges two provider records on the name alone")
    void doesNotMergeOnNameAlone() {
        CricketPlayerEntity existing = new CricketPlayerEntity();
        existing.setId("bb-canonical");
        existing.setName("Virat Kohli");
        existing.setProvider("BIGBALLS");
        existing.setProviderPlayerId("bb-1");
        existing.setProfile("{\"name\":\"Virat Kohli\"}");
        savedPlayers.add(existing);
        when(playerRepository.findAllByNameIgnoreCase("Virat Kohli")).thenReturn(List.of(existing));

        String canonicalId = service.persist(CricketProvider.HIGHLIGHTLY,
                identity("hl-1", "Virat Kohli", null, List.of()),
                Map.of("longName", "Virat Kohli"), List.of());

        assertThat(canonicalId).isEqualTo("hl-1");
        assertThat(savedPlayers).hasSize(2);
        assertThat(savedMappings).hasSize(1);
        assertThat(savedMappings.get(0).getPlayerId()).isEqualTo("hl-1");
    }

    @Test
    @DisplayName("Merges provider records when the date of birth agrees")
    void mergesOnCorroboratedIdentity() {
        CricketPlayerEntity existing = new CricketPlayerEntity();
        existing.setId("bb-canonical");
        existing.setName("Virat Kohli");
        existing.setProvider("BIGBALLS");
        existing.setProviderPlayerId("bb-1");
        existing.setProfile("{\"dateOfBirth\":594691200000}");
        savedPlayers.add(existing);
        when(playerRepository.findAllByNameIgnoreCase("Virat Kohli")).thenReturn(List.of(existing));

        String canonicalId = service.persist(CricketProvider.HIGHLIGHTLY,
                identity("hl-1", "Virat Kohli", 594691200000L, List.of()),
                Map.of("longName", "Virat Kohli", "dateOfBirth", 594691200000L), List.of());

        assertThat(canonicalId).isEqualTo("bb-canonical");
        assertThat(savedPlayers).hasSize(1);
        assertThat(savedMappings).hasSize(1);
        assertThat(savedMappings.get(0).getPlayerId()).isEqualTo("bb-canonical");
        assertThat(savedMappings.get(0).getProviderPlayerId()).isEqualTo("hl-1");
    }

    @Test
    @DisplayName("Keeps an existing canonical record and never overwrites a foreign provider id")
    void preservesExistingCanonicalRecord() {
        CricketPlayerEntity existing = new CricketPlayerEntity();
        existing.setId("hl-1");
        existing.setName("Old Name");
        existing.setProvider("HIGHLIGHTLY");
        existing.setProviderPlayerId("hl-1");
        savedPlayers.add(existing);

        String canonicalId = service.persist(CricketProvider.HIGHLIGHTLY,
                identity("hl-1", "New Name", 1L, List.of()),
                Map.of("longName", "New Name"), List.of());

        assertThat(canonicalId).isEqualTo("hl-1");
        assertThat(savedPlayers).hasSize(1);
        assertThat(savedPlayers.get(0).getProviderPlayerId()).isEqualTo("hl-1");
    }

    @Test
    @DisplayName("Does not merge two different players that share a name")
    void keepsAmbiguousNamesSeparate() {
        CricketPlayerEntity first = new CricketPlayerEntity();
        first.setId("bb-1");
        first.setName("Kumar");
        CricketPlayerEntity second = new CricketPlayerEntity();
        second.setId("bb-2");
        second.setName("Kumar");
        when(playerRepository.findAllByNameIgnoreCase("Kumar")).thenReturn(List.of(first, second));

        String canonicalId = service.persist(CricketProvider.HIGHLIGHTLY,
                identity("hl-1", "Kumar", 1L, List.of()),
                Map.of("longName", "Kumar"), List.of());

        assertThat(canonicalId).isEqualTo("hl-1");
        assertThat(savedMappings.get(0).getPlayerId()).isEqualTo("hl-1");
    }

    @Test
    @DisplayName("Links a squad player only when the name is unambiguous")
    void resolvesCanonicalIdByName() {
        CricketPlayerEntity existing = new CricketPlayerEntity();
        existing.setId("hl-1");
        existing.setName("Virat Kohli");
        when(playerRepository.findAllByNameIgnoreCase(anyString())).thenReturn(List.of(existing));

        assertThat(service.findCanonicalIdByName("virat kohli")).contains("hl-1");
        assertThat(service.findCanonicalIdByName("Someone Else")).isEmpty();
    }

    private CricketPlayerIdentityService.ProviderPlayerIdentity identity(
            String providerPlayerId, String name, Long dob, List<String> abbreviations) {
        return new CricketPlayerIdentityService.ProviderPlayerIdentity(
                providerPlayerId, name, dob, List.of(), abbreviations);
    }
}
