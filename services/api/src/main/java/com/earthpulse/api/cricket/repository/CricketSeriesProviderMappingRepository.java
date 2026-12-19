package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketSeriesProviderMappingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CricketSeriesProviderMappingRepository
        extends JpaRepository<CricketSeriesProviderMappingEntity, CricketSeriesProviderMappingEntity.PK> {

    Optional<CricketSeriesProviderMappingEntity> findByProviderAndProviderSeriesId(String provider, String providerSeriesId);
}
