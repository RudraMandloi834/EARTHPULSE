package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
public interface CricketScorecardRepository extends JpaRepository<CricketScorecardEntity, String> {

    long deleteByUpdatedAtBefore(Instant cutoff);
}
