package com.earthpulse.api.cricket.quota;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;

/**
 * Atomic per-provider, per-UTC-day request accounting. All updates are single
 * statements against a primary-key row, so multiple API instances cannot
 * overspend the same budget through a read-then-write race.
 */
@Repository
public class CricketUsageRepository {

    public enum Outcome {
        SUCCESS("success_count"),
        FAILURE("failure_count"),
        RATE_LIMITED("rate_limited_count");

        private final String column;

        Outcome(String column) {
            this.column = column;
        }
    }

    private final JdbcTemplate jdbcTemplate;

    public CricketUsageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Reserves one request if the provider/day count is below {@code limit}.
     * Returns true only when this call reserved a slot.
     */
    public boolean tryAcquire(String provider, LocalDate utcDay, int limit) {
        if (limit <= 0) {
            return false;
        }
        String sql = """
                INSERT INTO cricket_provider_usage
                    (provider, utc_day, request_count, updated_at)
                SELECT ?, ?, 1, CURRENT_TIMESTAMP
                WHERE ? > 0
                ON CONFLICT (provider, utc_day) DO UPDATE
                    SET request_count = cricket_provider_usage.request_count + 1,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE cricket_provider_usage.request_count < ?
                RETURNING request_count
                """;
        Integer count = jdbcTemplate.query(sql,
                rs -> rs.next() ? rs.getInt(1) : null,
                provider, Date.valueOf(utcDay), limit, limit);
        return count != null;
    }

    public void recordOutcome(String provider, LocalDate utcDay, Outcome outcome) {
        String sql = """
                INSERT INTO cricket_provider_usage
                    (provider, utc_day, request_count, %1$s, updated_at)
                VALUES (?, ?, 0, 1, CURRENT_TIMESTAMP)
                ON CONFLICT (provider, utc_day) DO UPDATE
                    SET %1$s = cricket_provider_usage.%1$s + 1,
                        updated_at = CURRENT_TIMESTAMP
                """.formatted(outcome.column);
        jdbcTemplate.update(sql, provider, Date.valueOf(utcDay));
    }

    public void recordSkipped(String provider, LocalDate utcDay) {
        String sql = """
                INSERT INTO cricket_provider_usage
                    (provider, utc_day, request_count, skipped_count, updated_at)
                VALUES (?, ?, 0, 1, CURRENT_TIMESTAMP)
                ON CONFLICT (provider, utc_day) DO UPDATE
                    SET skipped_count = cricket_provider_usage.skipped_count + 1,
                        updated_at = CURRENT_TIMESTAMP
                """;
        jdbcTemplate.update(sql, provider, Date.valueOf(utcDay));
    }

    public List<UsageRow> findByDay(LocalDate utcDay) {
        String sql = """
                SELECT provider, utc_day, request_count, success_count, failure_count,
                       rate_limited_count, skipped_count
                FROM cricket_provider_usage
                WHERE utc_day = ?
                ORDER BY provider
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new UsageRow(
                rs.getString("provider"),
                rs.getDate("utc_day").toLocalDate(),
                rs.getInt("request_count"),
                rs.getInt("success_count"),
                rs.getInt("failure_count"),
                rs.getInt("rate_limited_count"),
                rs.getInt("skipped_count")), Date.valueOf(utcDay));
    }

    public long deleteOlderThan(LocalDate utcDay) {
        return jdbcTemplate.update(
                "DELETE FROM cricket_provider_usage WHERE utc_day < ?",
                Date.valueOf(utcDay));
    }

    public record UsageRow(String provider, LocalDate utcDay, int requestCount, int successCount,
                           int failureCount, int rateLimitedCount, int skippedCount) {
    }
}
