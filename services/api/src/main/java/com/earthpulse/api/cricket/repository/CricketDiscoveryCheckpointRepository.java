package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CricketDiscoveryCheckpointRepository
        extends JpaRepository<CricketDiscoveryCheckpointEntity, String> {
}
