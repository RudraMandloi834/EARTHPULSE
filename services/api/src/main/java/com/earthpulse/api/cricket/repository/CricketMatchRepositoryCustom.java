package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;

import java.util.List;
import java.util.Optional;

public interface CricketMatchRepositoryCustom {

    Optional<CricketMatchPageResult> queryMatches(CricketMatchStatus status,
                                                CricketMatchFilter filter,
                                                int limit);

    /**
     * Multi-status variant used by the authoritative ranked+paged contract. When
     * {@code statuses} is null/empty the query returns all statuses; when it holds
     * more than one value the predicates are OR-combined so counts, totals and
     * rows all share the same status criteria.
     */
    Optional<CricketMatchPageResult> queryMatchesForStatuses(List<CricketMatchStatus> statuses,
                                                CricketMatchFilter filter,
                                                int limit);

    Optional<List<CricketCompetitionSummaryProjection>> aggregateCompetitions(int limit);
}
