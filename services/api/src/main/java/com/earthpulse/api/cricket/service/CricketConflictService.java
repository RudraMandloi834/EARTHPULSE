package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketDiscrepancyEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records provider disagreements without averaging or merging scores.
 * Big Balls remains authoritative for live scores; the conflict is persisted
 * for audit instead of being silently overwritten.
 */
@Service
public class CricketConflictService {

    private final CricketDiscrepancyRepository repository;
    private final ObjectMapper objectMapper;

    public CricketConflictService(CricketDiscrepancyRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public boolean recordScoreDiscrepancy(String matchId, CricketProvider providerA, CricketScore scoreA,
                                          Instant providerARecordedAt, CricketProvider providerB, CricketScore scoreB,
                                          Instant providerBRecordedAt) {
        if (scoreA == null || scoreB == null || sameScore(scoreA, scoreB)) {
            return false;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", "score");
        details.put("scoreA", scoreA);
        details.put("scoreB", scoreB);
        details.put("providerARecordedAt", providerARecordedAt == null ? null : providerARecordedAt.toString());
        details.put("providerBRecordedAt", providerBRecordedAt == null ? null : providerBRecordedAt.toString());
        details.put("observedAt", Instant.now().toString());
        details.put("policy", "BIGBALLS_AUTHORITATIVE_FOR_LIVE_SCORES");

        String id = discrepancyId(matchId, "score", providerA.name(), providerB.name(),
                String.valueOf(scoreA), String.valueOf(scoreB));
        saveIfAbsent(id, matchId, "score", providerA, providerB, details);
        return true;
    }

    public void recordMappingAmbiguity(CricketProvider provider, String providerId, MatchIdentity identity,
                                       List<String> candidateInternalIds) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("providerId", providerId);
        details.put("teams", identity == null ? List.of() : identity.normalizedTeams());
        details.put("format", identity == null || identity.format() == null ? null : identity.format().name());
        details.put("scheduledAt", identity == null || identity.scheduledAt() == null
                ? null : identity.scheduledAt().toString());
        details.put("series", identity == null ? null : identity.series());
        details.put("candidateInternalIds", candidateInternalIds == null ? List.of() : candidateInternalIds);
        details.put("policy", "NO_MERGE_ON_AMBIGUITY");
        details.put("observedAt", Instant.now().toString());

        String id = discrepancyId(null, "mapping", provider.name(), "EARTHPULSE",
                providerId, String.join(",", candidateInternalIds == null ? List.of() : candidateInternalIds));
        saveIfAbsent(id, null, "mapping", provider, null, details);
    }

    public void recordFieldDiscrepancy(String matchId, String field, CricketProvider providerA, Object valueA,
                                       CricketProvider providerB, Object valueB) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", field);
        details.put("valueA", valueA);
        details.put("valueB", valueB);
        details.put("observedAt", Instant.now().toString());
        String id = discrepancyId(matchId, field, providerA.name(), providerB.name(),
                String.valueOf(valueA), String.valueOf(valueB));
        saveIfAbsent(id, matchId, field, providerA, providerB, details);
    }

    public List<CricketDiscrepancyEntity> findForMatch(String matchId) {
        return repository.findByMatchIdOrderByRecordedAtDesc(matchId);
    }

    private void saveIfAbsent(String id, String matchId, String field, CricketProvider providerA,
                              CricketProvider providerB, Map<String, Object> details) {
        if (repository.existsById(id)) {
            return;
        }
        CricketDiscrepancyEntity entity = new CricketDiscrepancyEntity();
        entity.setId(id);
        entity.setMatchId(matchId);
        entity.setField(field);
        entity.setProviderA(providerA.name());
        entity.setProviderB(providerB == null ? null : providerB.name());
        entity.setDetails(toJson(details));
        entity.setRecordedAt(Instant.now());
        repository.save(entity);
    }

    private boolean sameScore(CricketScore a, CricketScore b) {
        if (!java.util.Objects.equals(a.total(), b.total())
                || !java.util.Objects.equals(a.wickets(), b.wickets())) {
            return false;
        }
        if (a.homeScore() != null && b.homeScore() != null && !a.homeScore().equals(b.homeScore())) {
            return false;
        }
        if (a.awayScore() != null && b.awayScore() != null && !a.awayScore().equals(b.awayScore())) {
            return false;
        }
        return true;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "{\"error\":\"serialization_failed\"}";
        }
    }

    private String discrepancyId(String matchId, String field, String providerA, String providerB,
                                 String valueA, String valueB) {
        String raw = String.join("|",
                matchId == null ? "" : matchId,
                field == null ? "" : field,
                providerA == null ? "" : providerA,
                providerB == null ? "" : providerB,
                valueA == null ? "" : valueA,
                valueB == null ? "" : valueB);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(raw.hashCode());
        }
    }
}
