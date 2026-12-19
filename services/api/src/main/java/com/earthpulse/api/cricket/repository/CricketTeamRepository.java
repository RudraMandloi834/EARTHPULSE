package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketTeamEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CricketTeamRepository extends JpaRepository<CricketTeamEntity, String> {

    Optional<CricketTeamEntity> findByNormalizedKey(String normalizedKey);
}
