package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketStandingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CricketStandingRepository extends JpaRepository<CricketStandingEntity, CricketStandingEntity.PK> {

    Optional<CricketStandingEntity> findByLeagueIdAndSeason(String leagueId, int season);
}
