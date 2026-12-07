package com.earthpulse.api.processing.service;

import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessingRunEntity;
import com.earthpulse.api.processing.repository.ProcessingRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tracks batch processing execution metrics, records runs in PostgreSQL, and generates
 * high-veracity execution reports for CI/CD, scheduled jobs, and operational dashboards.
 */
@Service
public class ProcessingMetricsService {

    private static final Logger log = LoggerFactory.getLogger(ProcessingMetricsService.class);

    private final ProcessingRunRepository runRepository;

    public ProcessingMetricsService(ProcessingRunRepository runRepository) {
        this.runRepository = runRepository;
    }

    /**
     * Initializes and persists a new processing run record.
     */
    @Transactional
    public ProcessingRunEntity startRun(String workerId, int articlesClaimed) {
        ProcessingRunEntity run = new ProcessingRunEntity(workerId);
        run.setArticlesClaimed(articlesClaimed);
        return runRepository.save(run);
    }

    /**
     * Completes and persists the final metrics for a processing run.
     */
    @Transactional
    public ProcessingRunEntity completeRun(
            UUID runId,
            String finalStatus,
            int processed,
            int failed,
            int reviewRequired,
            int syndicated,
            String errorSummary
    ) {
        Optional<ProcessingRunEntity> optRun = runRepository.findById(runId);
        if (optRun.isEmpty()) {
            log.warn("Cannot find processing run record for ID: {}", runId);
            return null;
        }

        ProcessingRunEntity run = optRun.get();
        run.setArticlesProcessed(processed);
        run.setArticlesFailed(failed);
        run.setArticlesReviewRequired(reviewRequired);
        run.setArticlesSyndicated(syndicated);
        run.setErrorSummary(errorSummary);
        run.complete(finalStatus);

        return runRepository.save(run);
    }

    /**
     * Formats and prints a structured, high-veracity console summary suitable for GitHub Actions logs.
     */
    public void printConsoleSummary(ProcessingRunEntity run) {
        String divider = "=".repeat(80);
        String subDivider = "-".repeat(80);

        long durationMs = run.getDurationMs() != null ? run.getDurationMs() : 0L;
        double durationSec = durationMs / 1000.0;

        StringBuilder sb = new StringBuilder("\n");
        sb.append(divider).append("\n");
        sb.append(String.format("%52s\n", "EARTHPULSE NEWS PROCESSING SUMMARY"));
        sb.append(divider).append("\n");
        sb.append(String.format(" Run ID                  : %s\n", run.getId()));
        sb.append(String.format(" Worker ID               : %s\n", run.getWorkerId()));
        sb.append(String.format(" Run Status              : %s\n", run.getStatus()));
        sb.append(String.format(" Started At              : %s\n", run.getStartedAt()));
        sb.append(String.format(" Finished At             : %s\n", run.getFinishedAt()));
        sb.append(String.format(" Total Duration          : %.2f seconds (%d ms)\n", durationSec, durationMs));
        sb.append(subDivider).append("\n");
        sb.append(String.format(" Articles Claimed        : %d\n", run.getArticlesClaimed()));
        sb.append(String.format(" Articles Processed      : %d\n", run.getArticlesProcessed()));
        sb.append(String.format(" Articles Review Req'd   : %d\n", run.getArticlesReviewRequired()));
        sb.append(String.format(" Articles Syndicated     : %d\n", run.getArticlesSyndicated()));
        sb.append(String.format(" Articles Failed         : %d\n", run.getArticlesFailed()));
        if (run.getErrorSummary() != null && !run.getErrorSummary().isBlank()) {
            sb.append(subDivider).append("\n");
            sb.append(String.format(" Error Summary           : %s\n", run.getErrorSummary()));
        }
        sb.append(divider).append("\n");

        log.info(sb.toString());
    }

    /**
     * Retrieves the latest processing run metrics.
     */
    @Transactional(readOnly = true)
    public Optional<ProcessingRunMetricsDto> getLatestRun() {
        return runRepository.findTopByOrderByStartedAtDesc().map(ProcessingRunMetricsDto::fromEntity);
    }

    /**
     * Retrieves recent processing runs with pagination limit.
     */
    @Transactional(readOnly = true)
    public List<ProcessingRunMetricsDto> getRecentRuns(int limit) {
        return runRepository.findAllByOrderByStartedAtDesc(PageRequest.of(0, Math.max(1, limit)))
                .stream()
                .map(ProcessingRunMetricsDto::fromEntity)
                .collect(Collectors.toList());
    }
}
