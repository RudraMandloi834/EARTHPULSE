package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDate;
import java.util.List;

/**
 * Explicit server-applied discovery filter metadata returned with paginated
 * cricket match responses so callers can verify exact backend filter semantics
 * (including Asia/Kolkata date windows and verified India classification).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CricketAppliedFilters(
        CricketMatchStatus status,
        CricketMatchFormat format,
        List<CricketMatchFormat> formats,
        LocalDate from,
        LocalDate to,
        String timezone,
        String series,
        String team,
        String query,
        String category,
        Boolean indiaOnly,
        String indiaCategory,
        String scope,
        Integer page,
        Boolean excludeOverdue,
        Boolean overdueOnly) {

    public CricketAppliedFilters(CricketMatchStatus status, CricketMatchFormat format,
                                 LocalDate from, LocalDate to, String timezone,
                                 String series, String team, String query, String category,
                                 Boolean indiaOnly, String indiaCategory, String scope, Integer page) {
        this(status, format, null, from, to, timezone, series, team, query, category,
                indiaOnly, indiaCategory, scope, page, null, null);
    }

    public static CricketAppliedFilters from(CricketMatchStatus status, CricketMatchFilter filter) {
        CricketMatchFilter safe = filter == null ? CricketMatchFilter.EMPTY : filter;
        List<CricketMatchFormat> effectiveFormats = safe.effectiveFormats();
        CricketMatchFormat primaryFormat = safe.format() != null
                ? safe.format()
                : (effectiveFormats.isEmpty() ? null : effectiveFormats.get(0));
        return new CricketAppliedFilters(
                status,
                primaryFormat,
                effectiveFormats.isEmpty() ? null : effectiveFormats,
                safe.from(),
                safe.to(),
                safe.resolvedZoneId().getId(),
                blankToNull(safe.series()),
                blankToNull(safe.team()),
                blankToNull(safe.query()),
                blankToNull(safe.category()),
                safe.indiaOnly(),
                blankToNull(safe.indiaCategory()),
                blankToNull(safe.scope()),
                safe.safePage(),
                safe.excludeOverdue(),
                safe.overdueOnly());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
