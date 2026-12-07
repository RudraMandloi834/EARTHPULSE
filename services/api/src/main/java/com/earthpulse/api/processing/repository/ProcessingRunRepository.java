package com.earthpulse.api.processing.repository;

import com.earthpulse.api.processing.entity.ProcessingRunEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProcessingRunRepository extends JpaRepository<ProcessingRunEntity, UUID> {

    List<ProcessingRunEntity> findAllByOrderByStartedAtDesc(Pageable pageable);

    Optional<ProcessingRunEntity> findTopByOrderByStartedAtDesc();
}
