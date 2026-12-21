package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.scheduler.CricketLivePhase;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Safe, repeatable, idempotent backfill and audit repair for stored cricket
 * match statuses, live states, and missing formats.
 *
 * <p>Never deletes records, never resets scorecards, and never guesses when
 * evidence is ambiguous. All applied corrections and reasons are logged and
 * returned in {@link BackfillReport}.</p>
 */
@Service
public class CricketStatusBackfillService {

    private static final Logger log = LoggerFactory.getLogger(CricketStatusBackfillService.class);

    private final CricketMatchRepository matchRepository;
    private final CricketLiveStateRepository liveStateRepository;
    private final ObjectMapper objectMapper;
    private final Environment environment;
    private final Clock clock;

    @Autowired
    public CricketStatusBackfillService(CricketMatchRepository matchRepository,
                                        CricketLiveStateRepository liveStateRepository,
                                        ObjectMapper objectMapper,
                                        Environment environment) {
        this(matchRepository, liveStateRepository, objectMapper, environment, Clock.systemUTC());
    }

    CricketStatusBackfillService(CricketMatchRepository matchRepository,
                                 CricketLiveStateRepository liveStateRepository,
                                 ObjectMapper objectMapper,
                                 Environment environment,
                                 Clock clock) {
        this.matchRepository = matchRepository;
        this.liveStateRepository = liveStateRepository;
        this.objectMapper = objectMapper;
        this.environment = environment;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        boolean runOnStartup = environment != null
                && Boolean.parseBoolean(environment.getProperty("earthpulse.cricket.backfill.on-startup", "false"));
        if (!runOnStartup) {
            return;
        }
        BackfillReport report = repairStoredStatuses();
        log.info("Cricket status backfill startup check: scannedMatches={}, statusCorrections={}, liveStateUpdates={}, formatUpdates={}",
                report.scannedMatches(), report.corrections().size(),
                report.liveStateUpdates(), report.formatUpdates());
    }

    @Transactional
    public BackfillReport repairStoredStatuses() {
        Instant nowInstant = clock.instant();
        OffsetDateTime nowUtc = nowInstant.atOffset(ZoneOffset.UTC);

        List<CricketMatchEntity> matches = matchRepository.findAll();
        Map<String, CricketMatchEntity> matchesById = new LinkedHashMap<>();
        List<StatusCorrection> corrections = new ArrayList<>();
        List<CricketMatchEntity> dirtyMatches = new ArrayList<>();
        int formatUpdates = 0;

        for (CricketMatchEntity entity : matches) {
            matchesById.put(entity.getId(), entity);
            boolean modified = false;

            CricketScore score = parseScore(entity.getScore());
            CricketStatusNormalizer.NormalizedStatus normalized = CricketStatusNormalizer.normalizeStored(
                    entity.getStatus(), entity.getMatchPhase(), score);

            String oldStatus = entity.getStatus();
            String oldPhase = entity.getMatchPhase();
            String targetStatus = oldStatus;
            String targetPhase = oldPhase;
            String reason = null;

            if (normalized.status().isTerminal()) {
                String expectedDbStatus = normalized.status().toDbStatus();
                if (!Objects.equals(oldStatus, expectedDbStatus)
                        || !Objects.equals(oldPhase, CricketLivePhase.COMPLETED.name())) {
                    targetStatus = expectedDbStatus;
                    targetPhase = CricketLivePhase.COMPLETED.name();
                    reason = normalized.reason();
                }
            } else if (normalized.status() == CricketMatchStatus.STUMPS
                    && (!Objects.equals(oldStatus, CricketMatchStatus.STUMPS.name())
                    || !Objects.equals(oldPhase, CricketLivePhase.STUMPS.name()))) {
                targetStatus = CricketMatchStatus.STUMPS.name();
                targetPhase = CricketLivePhase.STUMPS.name();
                reason = "normalized_stumps_status";
            } else if ("LIVE".equalsIgnoreCase(oldStatus)
                    && "NOT_STARTED".equalsIgnoreCase(oldPhase)
                    && score == null
                    && entity.getScheduledAt() != null
                    && entity.getScheduledAt().isAfter(nowUtc)) {
                // Only repair NOT_STARTED future matches without scores; ambiguous past rows remain untouched.
                targetStatus = CricketMatchStatus.SCHEDULED.name();
                targetPhase = CricketLivePhase.NOT_STARTED.name();
                reason = "not_started_future_scheduled";
            }

            if (reason != null) {
                entity.setStatus(targetStatus);
                entity.setMatchPhase(targetPhase);
                entity.setUpdatedAt(nowInstant);
                dirtyMatches.add(entity);
                modified = true;
                StatusCorrection correction = new StatusCorrection(
                        entity.getId(), oldStatus, targetStatus, oldPhase, targetPhase, reason);
                corrections.add(correction);
                log.info("Cricket status backfill corrected matchId={} headline='{}' {}({}) -> {}({}) reason={}",
                        entity.getId(), entity.getHeadline(), oldStatus, oldPhase,
                        targetStatus, targetPhase, reason);
            }

            if (entity.getFormat() == null) {
                CricketMatchFormat inferredFormat = CricketMatchFormat.from(entity.getSeries());
                if (inferredFormat != null && inferredFormat != CricketMatchFormat.UNKNOWN) {
                    entity.setFormat(inferredFormat.name());
                    entity.setUpdatedAt(nowInstant);
                    if (!modified) {
                        dirtyMatches.add(entity);
                    }
                    formatUpdates++;
                    log.info("Cricket format backfill matchId={} series='{}' -> format={}",
                            entity.getId(), entity.getSeries(), inferredFormat.name());
                }
            }
        }

        if (!dirtyMatches.isEmpty()) {
            matchRepository.saveAll(dirtyMatches);
        }

        List<CricketLiveStateEntity> liveStates = liveStateRepository.findAll();
        List<CricketLiveStateEntity> dirtyLiveStates = new ArrayList<>();
        for (CricketLiveStateEntity live : liveStates) {
            CricketMatchEntity parent = matchesById.get(live.getMatchId());
            if (parent == null) {
                continue;
            }
            CricketMatchStatus parentStatus = CricketStatusNormalizer
                    .normalizeStored(parent.getStatus(), parent.getMatchPhase(), parseScore(parent.getScore()))
                    .status();
            if (parentStatus.isTerminal()
                    && (!Objects.equals(live.getMatchStatus(), parentStatus.name())
                    || !Objects.equals(live.getMatchPhase(), CricketLivePhase.COMPLETED.name()))) {
                live.setMatchStatus(parentStatus.name());
                live.setMatchPhase(CricketLivePhase.COMPLETED.name());
                live.setUpdatedAt(nowInstant);
                dirtyLiveStates.add(live);
            } else if (parentStatus == CricketMatchStatus.STUMPS
                    && (!Objects.equals(live.getMatchStatus(), CricketMatchStatus.STUMPS.name())
                    || !Objects.equals(live.getMatchPhase(), CricketLivePhase.STUMPS.name()))) {
                live.setMatchStatus(CricketMatchStatus.STUMPS.name());
                live.setMatchPhase(CricketLivePhase.STUMPS.name());
                live.setUpdatedAt(nowInstant);
                dirtyLiveStates.add(live);
            }
        }

        if (!dirtyLiveStates.isEmpty()) {
            liveStateRepository.saveAll(dirtyLiveStates);
            log.info("Cricket live-state backfill synced {} row(s) with parent match status",
                    dirtyLiveStates.size());
        }

        return new BackfillReport(
                matches.size(),
                List.copyOf(corrections),
                dirtyLiveStates.size(),
                formatUpdates);
    }

    private CricketScore parseScore(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return com.earthpulse.api.cricket.model.CricketScoreValidator.sanitize(
                    objectMapper.readValue(json, CricketScore.class));
        } catch (Exception e) {
            return null;
        }
    }

    public record StatusCorrection(
            String matchId,
            String oldStatus,
            String newStatus,
            String oldPhase,
            String newPhase,
            String reason) {
    }

    public record BackfillReport(
            int scannedMatches,
            List<StatusCorrection> corrections,
            int liveStateUpdates,
            int formatUpdates) {
    }
}
