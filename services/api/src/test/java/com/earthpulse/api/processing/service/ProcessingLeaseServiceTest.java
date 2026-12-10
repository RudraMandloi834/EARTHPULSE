package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ProcessingLeaseServiceTest {

    private CollectedArticleRepository collectedRepository;
    private ProcessingProperties properties;
    private ProcessingLeaseService leaseService;

    @BeforeEach
    void setUp() {
        collectedRepository = mock(CollectedArticleRepository.class);
        properties = new ProcessingProperties();
        properties.setLeaseDurationMinutes(5);
        leaseService = new ProcessingLeaseService(collectedRepository, properties);
    }

    @Test
    @DisplayName("Should reclaim expired leases before claiming due articles")
    void testReclaimExpiredLeases() {
        when(collectedRepository.reclaimExpiredProcessingLeases(any(Instant.class))).thenReturn(3);
        when(collectedRepository.findDueForProcessingIdsForUpdate(any(Instant.class), eq(25)))
                .thenReturn(Collections.emptyList());

        List<CollectedArticleEntity> claimed = leaseService.claimDueArticles("worker-1", 25);

        assertThat(claimed).isEmpty();
        verify(collectedRepository).reclaimExpiredProcessingLeases(any(Instant.class));
        verify(collectedRepository).findDueForProcessingIdsForUpdate(any(Instant.class), eq(25));
    }

    @Test
    @DisplayName("Should claim leases atomically for due articles")
    void testClaimDueArticles() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        List<UUID> dueIds = List.of(id1, id2);

        CollectedArticleEntity a1 = new CollectedArticleEntity();
        a1.setId(id1);
        CollectedArticleEntity a2 = new CollectedArticleEntity();
        a2.setId(id2);

        when(collectedRepository.reclaimExpiredProcessingLeases(any(Instant.class))).thenReturn(0);
        when(collectedRepository.findDueForProcessingIdsForUpdate(any(Instant.class), eq(10)))
                .thenReturn(dueIds);
        when(collectedRepository.findAllById(dueIds)).thenReturn(List.of(a1, a2));

        List<CollectedArticleEntity> claimed = leaseService.claimDueArticles("worker-1", 10);

        assertThat(claimed).hasSize(2);
        verify(collectedRepository).claimProcessingLeases(eq(dueIds), eq("worker-1"), any(Instant.class));
    }

    @Test
    @DisplayName("Should release all leases for worker on shutdown")
    void testReleaseAllLeasesForWorker() {
        when(collectedRepository.releaseAllProcessingLeasesForWorker("worker-1")).thenReturn(2);

        leaseService.releaseAllLeasesForWorker("worker-1");

        verify(collectedRepository).releaseAllProcessingLeasesForWorker("worker-1");
    }

    @Test
    @DisplayName("Should bulk release specified leases in one statement and ignore empty lists")
    void testBulkReleaseLeases() {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        when(collectedRepository.releaseProcessingLeases(ids, "worker-1")).thenReturn(2);

        assertThat(leaseService.releaseLeases(Collections.emptyList(), "worker-1")).isZero();
        assertThat(leaseService.releaseLeases(ids, "worker-1")).isEqualTo(2);

        verify(collectedRepository, times(1)).releaseProcessingLeases(ids, "worker-1");
    }
}
