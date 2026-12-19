package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CricketPlayerProviderMappingRepository
        extends JpaRepository<CricketPlayerProviderMappingEntity, CricketPlayerProviderMappingEntity.PK> {

    Optional<CricketPlayerProviderMappingEntity> findByProviderAndProviderPlayerId(
            String provider, String providerPlayerId);

    List<CricketPlayerProviderMappingEntity> findByPlayerId(String playerId);
}
