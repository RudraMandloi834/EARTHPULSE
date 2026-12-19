package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CricketPlayerRepository extends JpaRepository<CricketPlayerEntity, String> {

    Optional<CricketPlayerEntity> findByProviderAndProviderPlayerId(String provider, String providerPlayerId);

    Optional<CricketPlayerEntity> findFirstByNameIgnoreCase(String name);

    /** All players with exactly this name (case-insensitive), used for identity matching. */
    List<CricketPlayerEntity> findAllByNameIgnoreCase(String name);
}
