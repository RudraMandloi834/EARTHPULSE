package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * Retention for high-churn cricket tables only. The Phase 4 scheduler invokes
 * it at a bounded interval; the manual method remains available. Canonical
 * matches, series, players, mappings and historical highlights are not deleted.
 */
@Service
public class CricketRetentionService {

    private final CricketDiscrepancyRepository discrepancyRepository;
    private final CricketLiveStateRepository liveStateRepository;
    private final CricketScorecardRepository scorecardRepository;
    private final CricketUsageRepository usageRepository;
    private final CricketMatchRepository matchRepository;
    private final int retentionDays;

    public CricketRetentionService(CricketDiscrepancyRepository discrepancyRepository,
                                   CricketLiveStateRepository liveStateRepository,
                                   CricketScorecardRepository scorecardRepository,
                                   CricketUsageRepository usageRepository,
                                   @Value("${CRICKET_RETENTION_DAYS:30}") int retentionDays) {
        this(discrepancyRepository, liveStateRepository, scorecardRepository,
                usageRepository, null, retentionDays);
    }

    @Autowired
    public CricketRetentionService(CricketDiscrepancyRepository discrepancyRepository,
                                   CricketLiveStateRepository liveStateRepository,
                                   CricketScorecardRepository scorecardRepository,
                                   CricketUsageRepository usageRepository,
                                   CricketMatchRepository matchRepository,
                                   @Value("${CRICKET_RETENTION_DAYS:30}") int retentionDays) {
        this.discrepancyRepository = discrepancyRepository;
        this.liveStateRepository = liveStateRepository;
        this.scorecardRepository = scorecardRepository;
        this.usageRepository = usageRepository;
        this.matchRepository = matchRepository;
        this.retentionDays = Math.max(1, retentionDays);
    }

    @Transactional
    public RetentionResult purgeExpired() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        long discrepancies = discrepancyRepository.deleteByRecordedAtBefore(cutoff);
        long liveStates = liveStateRepository.deleteByUpdatedAtBefore(cutoff);
        if (matchRepository != null) {
            matchRepository.resetScorecardAvailabilityForExpired(cutoff);
        }
        long scorecards = scorecardRepository.deleteByUpdatedAtBefore(cutoff);
        long providerUsage = usageRepository.deleteOlderThan(cutoff.atZone(ZoneOffset.UTC).toLocalDate());
        return new RetentionResult(cutoff, discrepancies, liveStates, scorecards, providerUsage);
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public record RetentionResult(Instant cutoff, long discrepancies,
                                  long liveStates, long scorecards, long providerUsage) {
    }
}
