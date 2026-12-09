package com.earthpulse.api.collection.repository;

import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CollectionRunRepository extends JpaRepository<CollectionRunEntity, UUID> {

    List<CollectionRunEntity> findAllByOrderByStartedAtDesc(Pageable pageable);

    Optional<CollectionRunEntity> findTopByOrderByStartedAtDesc();

    Optional<CollectionRunEntity> findTopByExecutionModeOrderByStartedAtDesc(CollectionExecutionMode executionMode);

    Optional<CollectionRunEntity> findTopByStatusOrderByStartedAtDesc(CollectionRunStatus status);

    Optional<CollectionRunEntity> findTopByExecutionModeAndStatusOrderByStartedAtDesc(
            CollectionExecutionMode executionMode,
            CollectionRunStatus status);
}
