package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.dto.CollectionMetricsDto;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.repository.CollectionRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks batch execution metrics, records runs in PostgreSQL, and generates
 * high-veracity execution reports for CI/CD and production background workers.
 */
@Service
public class CollectionMetricsService {

    private static final Logger log = LoggerFactory.getLogger(CollectionMetricsService.class);

    private final CollectionRunRepository runRepository;

    public CollectionMetricsService(CollectionRunRepository runRepository) {
        this.runRepository = runRepository;
    }

    /**
     * Initializes and persists a new collection run record.
     */
    @Transactional
    public CollectionRunEntity startRun(CollectionExecutionMode mode, String workerId, int dueCount) {
        CollectionRunEntity run = new CollectionRunEntity(mode, workerId);
        run.setSourcesDue(dueCount);
        return runRepository.save(run);
    }

    /**
     * Completes and persists the final metrics for a collection run.
     */
    @Transactional
    public CollectionRunEntity completeRun(
            UUID runId,
            CollectionRunStatus finalStatus,
            int attempted,
            int succeeded,
            int notModified,
            int failed,
            int discovered,
            int accepted,
            int duplicate,
            String errorSummary
    ) {
        Optional<CollectionRunEntity> optRun = runRepository.findById(runId);
        if (optRun.isEmpty()) {
            log.warn("Cannot find collection run record for ID: {}", runId);
            return null;
        }

        CollectionRunEntity run = optRun.get();
        run.setSourcesAttempted(attempted);
        run.setSourcesSucceeded(succeeded);
        run.setSourcesNotModified(notModified);
        run.setSourcesFailed(failed);
        run.setArticlesDiscovered(discovered);
        run.setArticlesAccepted(accepted);
        run.setArticlesDuplicate(duplicate);
        run.setErrorSummary(errorSummary);
        run.complete(finalStatus);

        return runRepository.save(run);
    }

    /**
     * Formats and prints a structured, high-veracity console summary suitable for GitHub Actions logs.
     */
    public void printConsoleSummary(CollectionRunEntity run, long avgFetchDurationMs, long maxFetchDurationMs) {
        String divider = "=".repeat(80);
        String subDivider = "-".repeat(80);

        long durationMs = run.getDurationMs() != null ? run.getDurationMs() : 0;
        double durationSec = durationMs / 1000.0;

        StringBuilder sb = new StringBuilder("\n");
        sb.append(divider).append("\n");
        sb.append(String.format("%48s\n", "EARTHPULSE NEWS COLLECTION SUMMARY"));
        sb.append(divider).append("\n");
        sb.append(String.format(" Run ID              : %s\n", run.getId()));
        sb.append(String.format(" Execution Mode      : %s\n", run.getExecutionMode()));
        sb.append(String.format(" Worker ID           : %s\n", run.getWorkerId()));
        sb.append(String.format(" Final Status        : %s\n", run.getStatus()));
        sb.append(String.format(" Total Batch Duration: %.2f seconds (%d ms)\n", durationSec, durationMs));
        sb.append(subDivider).append("\n");
        sb.append(String.format(" Sources Due         : %d\n", run.getSourcesDue()));
        sb.append(String.format(" Sources Claimed/Att : %d\n", run.getSourcesAttempted()));
        sb.append(String.format(" Sources Succeeded   : %d\n", run.getSourcesSucceeded()));
        sb.append(String.format(" Sources 304 Not Mod : %d\n", run.getSourcesNotModified()));
        sb.append(String.format(" Sources Failed      : %d\n", run.getSourcesFailed()));
        sb.append(subDivider).append("\n");
        sb.append(String.format(" Articles Discovered : %d\n", run.getArticlesDiscovered()));
        sb.append(String.format(" Articles Accepted   : %d\n", run.getArticlesAccepted()));
        sb.append(String.format(" Articles Duplicate  : %d\n", run.getArticlesDuplicate()));
        sb.append(subDivider).append("\n");
        sb.append(String.format(" Avg Fetch Latency   : %d ms\n", avgFetchDurationMs));
        sb.append(String.format(" Max Fetch Latency   : %d ms\n", maxFetchDurationMs));
        if (run.getErrorSummary() != null && !run.getErrorSummary().isBlank()) {
            sb.append(subDivider).append("\n");
            sb.append(String.format(" Error Summary       : %s\n", run.getErrorSummary()));
        }
        sb.append(divider).append("\n");

        System.out.println(sb.toString());
        log.info("News collection run completed: status={}, durationMs={}, discovered={}, accepted={}",
                run.getStatus(), durationMs, run.getArticlesDiscovered(), run.getArticlesAccepted());
    }

    /**
     * Retrieves the latest run metrics snapshot.
     */
    @Transactional(readOnly = true)
    public Optional<CollectionMetricsDto> getLatestMetrics() {
        return runRepository.findTopByOrderByStartedAtDesc()
                .map(this::toDto);
    }

    /**
     * Retrieves recent collection runs.
     */
    @Transactional(readOnly = true)
    public List<CollectionMetricsDto> getRecentRuns(Pageable pageable) {
        return runRepository.findAllByOrderByStartedAtDesc(pageable)
                .stream()
                .map(this::toDto)
                .toList();
    }

    private CollectionMetricsDto toDto(CollectionRunEntity entity) {
        return new CollectionMetricsDto(
                entity.getId(),
                entity.getExecutionMode(),
                entity.getStatus(),
                entity.getSourcesDue(),
                entity.getSourcesAttempted(),
                entity.getSourcesSucceeded(),
                entity.getSourcesNotModified(),
                entity.getSourcesFailed(),
                entity.getArticlesDiscovered(),
                entity.getArticlesAccepted(),
                entity.getArticlesDuplicate(),
                0, // rate limited
                0, // cooldown
                0.0,
                0,
                entity.getDurationMs() != null ? entity.getDurationMs() : 0,
                entity.getStartedAt(),
                entity.getFinishedAt()
        );
    }
}
