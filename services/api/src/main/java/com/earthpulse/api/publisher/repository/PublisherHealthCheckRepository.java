package com.earthpulse.api.publisher.repository;

import com.earthpulse.api.publisher.entity.PublisherHealthCheckEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PublisherHealthCheckRepository extends JpaRepository<PublisherHealthCheckEntity, UUID> {

    List<PublisherHealthCheckEntity> findByPublisherIdOrderByCheckedAtDesc(UUID publisherId, Pageable pageable);

    List<PublisherHealthCheckEntity> findBySourceIdOrderByCheckedAtDesc(UUID sourceId, Pageable pageable);
}
