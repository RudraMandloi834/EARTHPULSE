package com.earthpulse.api.cricket.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Database-backed scheduler lease. It is intentionally short-lived: a tick
 * acquires it, performs bounded provider work, then releases it. The lease
 * expiry protects against a crashed instance holding the scheduler forever.
 */
@Service
public class CricketSchedulerLeaseService {

    private static final Logger log = LoggerFactory.getLogger(CricketSchedulerLeaseService.class);
    public static final String LOCK_NAME = "adaptive-refresh";

    private final JdbcTemplate jdbcTemplate;

    public CricketSchedulerLeaseService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean tryAcquire(String ownerId, long ttlSeconds) {
        String sql = """
                INSERT INTO cricket_scheduler_leases
                    (lock_name, owner_id, locked_until, updated_at)
                VALUES (?, ?, clock_timestamp() + (? * INTERVAL '1 second'), clock_timestamp())
                ON CONFLICT (lock_name) DO UPDATE
                    SET owner_id = EXCLUDED.owner_id,
                        locked_until = EXCLUDED.locked_until,
                        updated_at = clock_timestamp()
                    WHERE cricket_scheduler_leases.locked_until < clock_timestamp()
                       OR cricket_scheduler_leases.owner_id = EXCLUDED.owner_id
                RETURNING owner_id
                """;
        try {
            String acquiredBy = jdbcTemplate.query(sql,
                    rs -> rs.next() ? rs.getString(1) : null,
                    LOCK_NAME, ownerId, Math.max(1L, ttlSeconds));
            return ownerId.equals(acquiredBy);
        } catch (DataAccessException e) {
            log.warn("Cricket scheduler lease unavailable: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public void release(String ownerId) {
        try {
            jdbcTemplate.update("""
                    UPDATE cricket_scheduler_leases
                    SET locked_until = clock_timestamp(), updated_at = clock_timestamp()
                    WHERE lock_name = ? AND owner_id = ?
                    """, LOCK_NAME, ownerId);
        } catch (DataAccessException e) {
            log.warn("Cricket scheduler lease release failed: {}", e.getClass().getSimpleName());
        }
    }
}
