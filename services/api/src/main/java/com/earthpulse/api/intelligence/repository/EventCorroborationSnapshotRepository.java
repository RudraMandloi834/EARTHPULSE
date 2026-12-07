package com.earthpulse.api.intelligence.repository;

import com.earthpulse.api.intelligence.entity.EventCorroborationSnapshotEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EventCorroborationSnapshotRepository extends JpaRepository<EventCorroborationSnapshotEntity, UUID> {

    Optional<EventCorroborationSnapshotEntity> findByClusterId(String clusterId);

    List<EventCorroborationSnapshotEntity> findByIsBreakingTrueOrderByBreakingVelocityDesc(Pageable pageable);

    List<EventCorroborationSnapshotEntity> findByBreakingNewsStateOrderByCalculatedAtDesc(String breakingNewsState, Pageable pageable);

    Page<EventCorroborationSnapshotEntity> findAllByOrderByCalculatedAtDesc(Pageable pageable);

    long countByIsBreakingTrue();

    long countByCorroborationStrength(String corroborationStrength);

    long countByCorroborationStrengthIn(List<String> strengths);

    List<EventCorroborationSnapshotEntity> findByDistinctCountriesCountGreaterThan(int count);
}
