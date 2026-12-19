package com.earthpulse.api.cricket.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CricketSchedulerLeaseServiceTest {

    @Autowired
    private CricketSchedulerLeaseService leaseService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("Only one owner can hold the scheduler lease at a time")
    void onlyOneOwnerHoldsTheLease() {
        jdbcTemplate.update("DELETE FROM cricket_scheduler_leases WHERE lock_name = ?",
                CricketSchedulerLeaseService.LOCK_NAME);

        assertThat(leaseService.tryAcquire("instance-a", 60)).isTrue();
        assertThat(leaseService.tryAcquire("instance-b", 60)).isFalse();
        assertThat(leaseService.tryAcquire("instance-a", 60)).isTrue();
    }

    @Test
    @DisplayName("Releasing the lease allows another instance to take over")
    void releaseAllowsTakeover() {
        jdbcTemplate.update("DELETE FROM cricket_scheduler_leases WHERE lock_name = ?",
                CricketSchedulerLeaseService.LOCK_NAME);

        assertThat(leaseService.tryAcquire("instance-a", 60)).isTrue();
        leaseService.release("instance-a");

        assertThat(leaseService.tryAcquire("instance-b", 60)).isTrue();
    }

    @Test
    @DisplayName("An expired lease can be stolen so a crashed instance cannot block polling forever")
    void expiredLeaseCanBeStolen() {
        jdbcTemplate.update("DELETE FROM cricket_scheduler_leases WHERE lock_name = ?",
                CricketSchedulerLeaseService.LOCK_NAME);
        assertThat(leaseService.tryAcquire("crashed-instance", 60)).isTrue();
        jdbcTemplate.update("""
                UPDATE cricket_scheduler_leases
                SET locked_until = clock_timestamp() - INTERVAL '1 second'
                WHERE lock_name = ?
                """, CricketSchedulerLeaseService.LOCK_NAME);

        assertThat(leaseService.tryAcquire("healthy-instance", 60)).isTrue();
    }
}
