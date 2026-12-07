package com.earthpulse.api.collection;

import com.earthpulse.api.collection.service.CollectionLeaseService;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CollectionLeaseServiceTest {

    private PublisherSourceRepository sourceRepository;
    private CollectionProperties properties;
    private CollectionLeaseService leaseService;

    @BeforeEach
    void setUp() {
        sourceRepository = mock(PublisherSourceRepository.class);
        properties = new CollectionProperties();
        properties.setLeaseDurationMinutes(5);
        leaseService = new CollectionLeaseService(sourceRepository, properties);
    }

    @Test
    @DisplayName("Should reclaim expired leases before claiming due sources")
    void testReclaimsExpiredLeases() {
        when(sourceRepository.reclaimExpiredLeases(any(Instant.class))).thenReturn(2);
        when(sourceRepository.findDueSourceIdsForUpdate(any(Instant.class), eq(10))).thenReturn(Collections.emptyList());

        List<PublisherSourceEntity> claimed = leaseService.claimDueSources("worker-1", 10);

        assertThat(claimed).isEmpty();
        verify(sourceRepository).reclaimExpiredLeases(any(Instant.class));
        verify(sourceRepository).findDueSourceIdsForUpdate(any(Instant.class), eq(10));
    }

    @Test
    @DisplayName("Should atomically claim leases for due source IDs")
    void testClaimsDueSources() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        List<UUID> dueIds = List.of(id1, id2);

        PublisherSourceEntity s1 = new PublisherSourceEntity(UUID.randomUUID(), "https://a.com/rss", AccessMethod.RSS);
        PublisherSourceEntity s2 = new PublisherSourceEntity(UUID.randomUUID(), "https://b.com/rss", AccessMethod.RSS);

        when(sourceRepository.reclaimExpiredLeases(any(Instant.class))).thenReturn(0);
        when(sourceRepository.findDueSourceIdsForUpdate(any(Instant.class), eq(10))).thenReturn(dueIds);
        when(sourceRepository.findAllWithPublisherByIdIn(dueIds)).thenReturn(List.of(s1, s2));

        List<PublisherSourceEntity> claimed = leaseService.claimDueSources("worker-test", 10);

        assertThat(claimed).hasSize(2);
        verify(sourceRepository).claimLeases(eq(dueIds), eq("worker-test"), any(Instant.class), any(Instant.class));
    }

    @Test
    @DisplayName("Should release specific lease")
    void testReleaseLease() {
        UUID sourceId = UUID.randomUUID();
        leaseService.releaseLease(sourceId, "worker-1");

        verify(sourceRepository).releaseLease(sourceId, "worker-1");
    }

    @Test
    @DisplayName("Should release all leases held by worker during shutdown")
    void testReleaseAllLeasesForWorker() {
        when(sourceRepository.releaseAllLeasesForWorker("worker-1")).thenReturn(3);

        leaseService.releaseAllLeasesForWorker("worker-1");

        verify(sourceRepository).releaseAllLeasesForWorker("worker-1");
    }
}
