package com.earthpulse.api.publisher.repository;

import com.earthpulse.api.publisher.entity.PublisherPolicyCheckEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PublisherPolicyCheckRepository extends JpaRepository<PublisherPolicyCheckEntity, UUID> {

    List<PublisherPolicyCheckEntity> findByPublisherIdOrderByCheckedAtDesc(UUID publisherId, Pageable pageable);

    List<PublisherPolicyCheckEntity> findBySourceIdOrderByCheckedAtDesc(UUID sourceId, Pageable pageable);
}
