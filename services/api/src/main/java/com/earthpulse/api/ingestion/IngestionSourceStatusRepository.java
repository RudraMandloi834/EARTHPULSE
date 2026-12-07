package com.earthpulse.api.ingestion;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface IngestionSourceStatusRepository extends JpaRepository<IngestionSourceStatusEntity, String> {

    Optional<IngestionSourceStatusEntity> findBySourceId(String sourceId);
}
