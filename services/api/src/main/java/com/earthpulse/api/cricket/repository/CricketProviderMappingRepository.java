package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketProviderMappingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CricketProviderMappingRepository extends JpaRepository<CricketProviderMappingEntity, CricketProviderMappingEntity.PK> {

    Optional<CricketProviderMappingEntity> findByProviderAndProviderId(String provider, String providerId);

    List<CricketProviderMappingEntity> findByMatchKey(String matchKey);

    List<CricketProviderMappingEntity> findByInternalId(String internalId);
}
