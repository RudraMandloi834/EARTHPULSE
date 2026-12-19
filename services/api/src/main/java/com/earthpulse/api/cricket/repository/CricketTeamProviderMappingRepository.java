package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketTeamProviderMappingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CricketTeamProviderMappingRepository
        extends JpaRepository<CricketTeamProviderMappingEntity, CricketTeamProviderMappingEntity.PK> {

    Optional<CricketTeamProviderMappingEntity> findByProviderAndProviderTeamId(String provider, String providerTeamId);
}
